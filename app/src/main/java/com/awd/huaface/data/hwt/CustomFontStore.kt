package com.awd.huaface.data.hwt

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.FileOutputStream

/**
 * Penyimpanan font kustom impor pengguna (.ttf/.otf) di `filesDir/fonts`.
 *
 * Design hanya menyimpan nama file ([com.awd.huaface.data.model.WatchfaceDesign.customFontFileName]);
 * renderer/preview yang tidak punya Context memakai konteks aplikasi yang
 * didaftarkan lewat [init] dari editor/preview. Font tidak pernah ikut masuk
 * ke file .hwt — angka digambar menjadi sprite bitmap saat compile.
 */
object CustomFontStore {

    const val MAX_FONT_BYTES: Long = 5L * 1024L * 1024L

    enum class ImportError {
        UNSUPPORTED_EXTENSION,
        TOO_LARGE,
        UNREADABLE,
        INVALID_FONT,
        MISSING_DIGITS,
        IO_ERROR
    }

    sealed interface ImportResult {
        data class Success(val fileName: String) : ImportResult
        data class Failure(val error: ImportError) : ImportResult
    }

    @Volatile
    private var appContext: Context? = null

    private val typefaceCache = object : LinkedHashMap<String, Typeface>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Typeface>?): Boolean =
            size > 8
    }

    /** Daftarkan konteks aplikasi (idempoten); dipanggil editor & preview canvas. */
    fun init(context: Context) {
        appContext = context.applicationContext
    }

    fun fontsDir(context: Context): File =
        File(context.filesDir, "fonts").apply { mkdirs() }

    fun fontFile(context: Context, fileName: String): File =
        File(fontsDir(context), File(fileName).name)

    /**
     * Impor font dari [uri] picker ke filesDir/fonts dengan validasi:
     * ekstensi .ttf/.otf, ukuran maks 5 MB, magic bytes font, bisa dimuat
     * [Typeface.createFromFile], dan punya glyph angka 0-9.
     * Nama file dibuat unik agar undo ke font sebelumnya tetap valid.
     * Panggil dari background thread (IO).
     */
    fun importFont(context: Context, uri: Uri): ImportResult {
        init(context)
        val resolver = context.contentResolver

        var displayName: String? = null
        var declaredSize: Long = -1L
        try {
            resolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIdx >= 0) displayName = cursor.getString(nameIdx)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        declaredSize = cursor.getLong(sizeIdx)
                    }
                }
            }
        } catch (_: Exception) {
            // Nama/ukuran tidak terbaca; validasi isi file tetap berjalan di bawah.
        }

        val rawName = displayName?.substringAfterLast('/')?.trim().orEmpty()
        val extension = rawName.substringAfterLast('.', "").lowercase()
        if (extension != "ttf" && extension != "otf") {
            return ImportResult.Failure(ImportError.UNSUPPORTED_EXTENSION)
        }
        if (declaredSize > MAX_FONT_BYTES) {
            return ImportResult.Failure(ImportError.TOO_LARGE)
        }

        val baseName = rawName.substringBeforeLast('.')
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .trim('_', '.', '-')
            .ifBlank { "font" }
            .take(48)
        val fileName = "$baseName-${System.currentTimeMillis()}.$extension"
        val target = File(fontsDir(context), fileName)

        try {
            val input = resolver.openInputStream(uri)
                ?: return ImportResult.Failure(ImportError.UNREADABLE)
            input.use { stream ->
                FileOutputStream(target).use { out ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val read = stream.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_FONT_BYTES) {
                            out.close()
                            target.delete()
                            return ImportResult.Failure(ImportError.TOO_LARGE)
                        }
                        out.write(buffer, 0, read)
                    }
                    if (total == 0L) {
                        out.close()
                        target.delete()
                        return ImportResult.Failure(ImportError.UNREADABLE)
                    }
                }
            }
        } catch (_: Exception) {
            target.delete()
            return ImportResult.Failure(ImportError.IO_ERROR)
        }

        if (!hasFontMagic(target)) {
            target.delete()
            return ImportResult.Failure(ImportError.INVALID_FONT)
        }
        val typeface = loadTypeface(target)
        if (typeface == null) {
            target.delete()
            return ImportResult.Failure(ImportError.INVALID_FONT)
        }
        if (!hasDigitGlyphs(typeface)) {
            target.delete()
            return ImportResult.Failure(ImportError.MISSING_DIGITS)
        }

        synchronized(typefaceCache) { typefaceCache[fileName] = typeface }
        return ImportResult.Success(fileName)
    }

    /** Typeface font kustom untuk renderer/preview; null bila belum init/file hilang/rusak. */
    fun typefaceFor(fileName: String?): Typeface? {
        if (fileName.isNullOrBlank()) return null
        val context = appContext ?: return null
        return typefaceFor(context, fileName)
    }

    fun typefaceFor(context: Context, fileName: String?): Typeface? {
        if (fileName.isNullOrBlank()) return null
        init(context)
        val safeName = File(fileName).name
        synchronized(typefaceCache) { typefaceCache[safeName]?.let { return it } }
        val file = fontFile(context, safeName)
        if (!file.exists() || file.length() == 0L || file.length() > MAX_FONT_BYTES) return null
        val typeface = loadTypeface(file) ?: return null
        synchronized(typefaceCache) { typefaceCache[safeName] = typeface }
        return typeface
    }

    private fun loadTypeface(file: File): Typeface? = try {
        Typeface.createFromFile(file)
    } catch (_: Exception) {
        null
    }

    /** Magic bytes sfnt: TrueType 0x00010000/'true'/'typ1', OpenType CFF 'OTTO', koleksi 'ttcf'. */
    private fun hasFontMagic(file: File): Boolean = try {
        val header = ByteArray(4)
        file.inputStream().use { stream ->
            if (stream.read(header) < 4) return false
        }
        val tag = String(header, Charsets.US_ASCII)
        tag == "OTTO" || tag == "true" || tag == "typ1" || tag == "ttcf" ||
            (header[0].toInt() == 0 && header[1].toInt() == 1 &&
                header[2].toInt() == 0 && header[3].toInt() == 0)
    } catch (_: Exception) {
        false
    }

    private fun hasDigitGlyphs(typeface: Typeface): Boolean {
        val paint = Paint().apply { this.typeface = typeface }
        return ('0'..'9').all { digit -> paint.hasGlyph(digit.toString()) }
    }
}

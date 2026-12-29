package com.awd.huaface.data.catalog

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.awd.huaface.data.hwt.HwtArchiveEngine
import com.awd.huaface.data.model.CatalogEntry
import com.awd.huaface.data.model.CatalogFeed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest

/**
 * Fetches a dynamic remote watchface catalog (`catalog.json`, e.g. from GitHub Raw / GitHub Pages / R2),
 * downloads preview thumbnails into cache, and downloads `.hwt` packages into local storage.
 *
 * Security rules:
 * - Catalog, preview, and `.hwt` URLs must be HTTPS. Plain `http://` is rejected
 *   (including an HTTPS URL that redirects down to HTTP).
 * - `sha256` is MANDATORY for downloads: an entry without a valid 64-hex
 *   checksum is refused before any network request, and the downloaded file
 *   is hashed while streaming and deleted if the digest does not match.
 *   Entries without a checksum still appear in the feed so the UI can mark
 *   them honestly as not downloadable.
 */
object CatalogRepository {

    private fun t(lang: String, id: String, en: String): String =
        if (lang == "en") en else id

    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 18_000
    private const val MAX_JSON_BYTES = 2 * 1024 * 1024
    private const val MAX_PREVIEW_BYTES = 3 * 1024 * 1024
    private const val MAX_HWT_BYTES = 35L * 1024L * 1024L
    private const val MAX_REDIRECTS = 5

    val SAMPLE_CATALOG_JSON = """
        {
          "name": "Koleksi Watchface Huawei Saya",
          "updatedAt": "2026-12-28",
          "items": [
            {
              "id": "horizon-gt5",
              "title": "Horizon Teal GT5",
              "author": "Nama Anda",
              "version": "1.0.0",
              "screen": "HWHD09",
              "models": ["GT 5", "GT 4", "GT 3"],
              "category": "Sport",
              "description": "Hybrid sport teal dengan langkah, detak, dan baterai.",
              "tags": ["sport", "teal", "hybrid"],
              "hasAod": true,
              "sha256": "GANTI_DENGAN_SHA256_64_HEX_FILE_HWT_INI",
              "sizeBytes": 1843200,
              "previewUrl": "https://raw.githubusercontent.com/USERNAME/REPO/main/previews/horizon-gt5.jpg",
              "downloadUrl": "https://raw.githubusercontent.com/USERNAME/REPO/main/faces/Horizon_Teal_GT5.hwt"
            },
            {
              "id": "minimal-band10",
              "title": "Minimal Band Dark",
              "author": "Nama Anda",
              "version": "1.1.0",
              "screen": "HWHD07",
              "models": ["Band 8", "Band 9", "Band 10"],
              "category": "Minimal",
              "description": "Digital minimal gelap untuk Huawei Band.",
              "tags": ["minimal", "gelap"],
              "hasAod": false,
              "sha256": "GANTI_DENGAN_SHA256_64_HEX_FILE_HWT_INI",
              "sizeBytes": 420000,
              "previewUrl": "https://raw.githubusercontent.com/USERNAME/REPO/main/previews/minimal-band10.jpg",
              "downloadUrl": "https://raw.githubusercontent.com/USERNAME/REPO/main/faces/Minimal_Band_Dark.hwt"
            }
          ]
        }
    """.trimIndent()

    fun sampleCatalogJson(lang: String): String =
        if (lang != "en") SAMPLE_CATALOG_JSON else SAMPLE_CATALOG_JSON
            .replace("Koleksi Watchface Huawei Saya", "My Huawei Watchface Collection")
            .replace("Nama Anda", "Your Name")
            .replace("Hybrid sport teal dengan langkah, detak, dan baterai.", "Teal hybrid sport with steps, heart rate, and battery.")
            .replace("Digital minimal gelap untuk Huawei Band.", "Dark minimal digital for Huawei Band.")
            .replace("GANTI_DENGAN_SHA256_64_HEX_FILE_HWT_INI", "REPLACE_WITH_THIS_HWT_FILE_64_HEX_SHA256")

    /** Pure JSON parser so it can be unit-tested directly on JVM. */
    fun parseCatalogJson(jsonText: String, sourceUrl: String, lang: String = "id"): Result<CatalogFeed> {
        return try {
            val trimmed = jsonText.trim()
            val rootName: String
            val updatedAt: String
            val arr: JSONArray

            if (trimmed.startsWith("[")) {
                rootName = t(lang, "Katalog Watchface", "Watchface Catalog")
                updatedAt = ""
                arr = JSONArray(trimmed)
            } else {
                val root = JSONObject(trimmed)
                rootName = root.optString("name", root.optString("title", t(lang, "Katalog Watchface", "Watchface Catalog")))
                updatedAt = root.optString("updatedAt", root.optString("updated_at", ""))
                arr = root.optJSONArray("items")
                    ?: root.optJSONArray("watchfaces")
                    ?: root.optJSONArray("faces")
                    ?: JSONArray()
            }

            val items = mutableListOf<CatalogEntry>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val downloadUrl = o.optString("downloadUrl", o.optString("url", "")).trim()
                if (downloadUrl.isEmpty()) continue
                val title = o.optString("title", o.optString("name", "Watchface ${i + 1}")).trim()
                val id = o.optString("id", "").trim().ifEmpty { "${title.lowercase().replace(Regex("[^a-z0-9]+"), "_")}_$i" }
                val modelsArr = o.optJSONArray("models")
                val models = buildList {
                    if (modelsArr != null) {
                        for (m in 0 until modelsArr.length()) {
                            val label = modelsArr.optString(m).trim()
                            if (label.isNotEmpty()) add(label)
                        }
                    }
                }
                items.add(
                    CatalogEntry(
                        id = id,
                        title = title,
                        author = o.optString("author", t(lang, "Komunitas", "Community")).ifBlank { t(lang, "Komunitas", "Community") },
                        version = o.optString("version", "1.0.0").ifBlank { "1.0.0" },
                        screen = o.optString("screen", "HWHD09").ifBlank { "HWHD09" },
                        models = models,
                        category = o.optString("category", t(lang, "Umum", "General")).ifBlank { t(lang, "Umum", "General") },
                        sizeBytes = o.optLong("sizeBytes", o.optLong("size", 0L)).coerceAtLeast(0L),
                        previewUrl = o.optString("previewUrl", o.optString("preview", "")).trim().takeIf { it.isNotEmpty() },
                        downloadUrl = downloadUrl,
                        description = o.optString(
                            "description",
                            o.optString("desc", o.optString("briefInfo", ""))
                        ).trim(),
                        tags = parseTags(o),
                        sha256 = normalizeSha256(
                            o.optString("sha256", o.optString("sha-256", o.optString("checksumSha256", "")))
                        ),
                        hasAod = parseHasAod(o)
                    )
                )
            }
            Result.success(
                CatalogFeed(
                    name = rootName,
                    updatedAt = updatedAt,
                    sourceUrl = sourceUrl,
                    items = items
                )
            )
        } catch (e: Exception) {
            Result.failure(IllegalArgumentException(t(lang, "Format catalog.json tidak valid: ${e.message}", "Invalid catalog.json format: ${e.message}")))
        }
    }

    /** Tags may be a JSON array or a comma-separated string. */
    private fun parseTags(o: JSONObject): List<String> {
        val arr = o.optJSONArray("tags")
        val raw: List<String> = if (arr != null) {
            buildList {
                for (i in 0 until arr.length()) add(arr.optString(i))
            }
        } else {
            o.optString("tags", "").split(',')
        }
        return raw.map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase() }
    }

    /**
     * Normalizes a catalog-provided SHA-256 (lowercase, no spaces / `sha256:` prefix).
     * Blank means "not provided" (null). A non-blank malformed value is kept as-is
     * so the download fails loudly instead of silently skipping verification.
     */
    private fun normalizeSha256(raw: String): String? {
        val cleaned = raw.trim()
            .removePrefix("sha256:")
            .removePrefix("SHA256:")
            .replace(Regex("\\s+"), "")
            .lowercase()
        return cleaned.takeIf { it.isNotEmpty() }
    }

    /**
     * True only when [raw] is a usable SHA-256 checksum: exactly 64 hex
     * characters after normalization. Shared by the download gate and the
     * catalog UI so both apply the exact same rule.
     */
    fun isValidSha256(raw: String?): Boolean =
        normalizeSha256(raw.orEmpty())?.matches(Regex("[0-9a-f]{64}")) == true

    /** True when [entry] may be downloaded (it carries a valid `sha256`). */
    fun hasValidSha256(entry: CatalogEntry): Boolean = isValidSha256(entry.sha256)

    private fun parseHasAod(o: JSONObject): Boolean {
        return when {
            o.has("hasAod") -> o.optBoolean("hasAod", o.optString("hasAod").equals("true", ignoreCase = true))
            o.has("has_aod") -> o.optBoolean("has_aod", o.optString("has_aod").equals("true", ignoreCase = true))
            o.has("aod") -> o.optBoolean("aod", o.optString("aod").equals("true", ignoreCase = true))
            else -> false
        }
    }

    suspend fun fetchCatalog(rawUrl: String, lang: String = "id"): Result<CatalogFeed> = withContext(Dispatchers.IO) {
        val url = rawUrl.trim()
        httpsError(url, "URL katalog", "Catalog URL", lang)?.let { return@withContext Result.failure(IllegalArgumentException(it)) }
        try {
            val conn = openHttpsConnection(url, acceptJson = true, lang = lang)
            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    return@withContext Result.failure(IllegalStateException(t(lang, "Server mengembalikan HTTP $code", "Server returned HTTP $code")))
                }
                val bytes = conn.inputStream.use { it.readBytesBounded(MAX_JSON_BYTES, lang) }
                parseCatalogJson(String(bytes, Charsets.UTF_8), url, lang)
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            Result.failure(IllegalStateException(t(lang, "Gagal memuat katalog: ${e.message ?: "periksa koneksi"}", "Could not load catalog: ${e.message ?: "check your connection"}")))
        }
    }

    suspend fun downloadHwtFile(
        entry: CatalogEntry,
        destDir: File,
        lang: String = "id"
    ): Result<File> = withContext(Dispatchers.IO) {
        httpsError(entry.downloadUrl.trim(), "URL unduhan \"${entry.title}\"", "Download URL \"${entry.title}\"", lang)?.let {
            return@withContext Result.failure(IllegalArgumentException(it))
        }
        // SHA-256 is mandatory: refuse before touching the network when the
        // catalog entry has no checksum or a malformed one.
        val expectedSha256 = entry.sha256?.let { normalizeSha256(it) }
            ?: return@withContext Result.failure(
                IllegalStateException(
                    t(lang,
                        "Unduhan \"${entry.title}\" ditolak: katalog tidak mencantumkan sha256 untuk file ini. " +
                            "Demi keamanan, HuaFace hanya mengunduh watchface yang checksum SHA-256-nya tercantum di katalog. " +
                            "Minta pengelola katalog menambahkan sha256 (64 karakter heksadesimal) file .hwt tersebut, lalu muat ulang katalog.",
                        "Download \"${entry.title}\" refused: the catalog lists no sha256 for this file. " +
                            "For safety, HuaFace only downloads watchfaces whose SHA-256 checksum is listed in the catalog. " +
                            "Ask the catalog maintainer to add the .hwt file sha256 (64 hex characters), then reload the catalog.")
                )
            )
        if (!expectedSha256.matches(Regex("[0-9a-f]{64}"))) {
            return@withContext Result.failure(
                IllegalStateException(
                    t(lang,
                        "Unduhan \"${entry.title}\" ditolak: sha256 di katalog tidak valid " +
                            "(harus tepat 64 karakter heksadesimal). Perbaiki checksum di katalog, lalu muat ulang katalog.",
                        "Download \"${entry.title}\" refused: the catalog sha256 is invalid " +
                            "(must be exactly 64 hex characters). Fix the checksum in the catalog, then reload it.")
                )
            )
        }
        var target: File? = null
        try {
            destDir.mkdirs()
            val fileName = HwtArchiveEngine.copyAndSanitizeFileName(
                rawName = entry.downloadUrl.substringBefore('?').substringAfterLast('/'),
                fallbackTitle = entry.title
            )
            val outFile = File(destDir, "${System.currentTimeMillis()}_$fileName")
            target = outFile
            val digest = MessageDigest.getInstance("SHA-256")
            var total = 0L
            var tooLarge = false
            val conn = openHttpsConnection(entry.downloadUrl.trim(), acceptJson = false, lang = lang)
            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    return@withContext Result.failure(IllegalStateException(t(lang, "Gagal mengunduh file (HTTP $code)", "Could not download file (HTTP $code)")))
                }
                if (conn.contentLengthLong > MAX_HWT_BYTES) {
                    return@withContext Result.failure(IllegalStateException(t(lang, "File melebihi batas aman 35 MB", "File exceeds the 35 MB safety limit")))
                }
                conn.inputStream.use { input ->
                    FileOutputStream(outFile).use { output ->
                        val buf = ByteArray(8192)
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            total += read
                            if (total > MAX_HWT_BYTES) {
                                tooLarge = true
                                break
                            }
                            digest.update(buf, 0, read)
                            output.write(buf, 0, read)
                        }
                    }
                }
            } finally {
                conn.disconnect()
            }
            if (tooLarge) {
                outFile.delete()
                return@withContext Result.failure(IllegalStateException(t(lang, "File melebihi batas aman 35 MB", "File exceeds the 35 MB safety limit")))
            }
            val actualSha256 = digest.digest().joinToString("") { "%02x".format(it) }
            if (!MessageDigest.isEqual(actualSha256.toByteArray(Charsets.US_ASCII), expectedSha256.toByteArray(Charsets.US_ASCII))) {
                outFile.delete()
                return@withContext Result.failure(
                    IllegalStateException(
                        t(lang,
                            "Verifikasi SHA-256 gagal untuk \"${entry.title}\": file tidak cocok dengan katalog " +
                                "(diharapkan ${expectedSha256.take(16)}…, didapat ${actualSha256.take(16)}…). " +
                                "File dihapus, coba unduh lagi atau periksa katalognya.",
                            "SHA-256 verification failed for \"${entry.title}\": file does not match the catalog " +
                                "(expected ${expectedSha256.take(16)}…, got ${actualSha256.take(16)}…). " +
                                "File deleted; try downloading again or check the catalog.")
                    )
                )
            }
            Result.success(outFile)
        } catch (e: Exception) {
            target?.delete()
            Result.failure(IllegalStateException(t(lang, "Gagal mengunduh .hwt: ${e.message}", "Could not download .hwt: ${e.message}")))
        }
    }

    suspend fun loadPreviewBitmap(url: String, cacheDir: File): Bitmap? = withContext(Dispatchers.IO) {
        try {
            val trimmed = url.trim()
            if (httpsError(trimmed, "URL preview", "Preview URL", "id") != null) return@withContext null
            val safeKey = MessageDigest.getInstance("SHA-256")
                .digest(trimmed.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
                .take(24)
            val cached = File(cacheDir, "cat_$safeKey.jpg")
            if (cached.exists() && cached.length() > 0L) {
                return@withContext BitmapFactory.decodeFile(cached.absolutePath)
            }
            val conn = openHttpsConnection(trimmed, acceptJson = false, connectTimeoutMs = 8_000, readTimeoutMs = 10_000)
            val bytes = try {
                if (conn.responseCode !in 200..299) return@withContext null
                conn.inputStream.use { it.readBytesBounded(MAX_PREVIEW_BYTES, "id") }
            } finally {
                conn.disconnect()
            }
            val bmp = decodeBitmapSampled(bytes, 640) ?: return@withContext null
            cacheDir.mkdirs()
            cached.writeBytes(bytes)
            bmp
        } catch (_: Exception) {
            null
        }
    }

    private fun decodeBitmapSampled(bytes: ByteArray, maxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0) return null
        var sample = 1
        while (w / sample > maxDim * 2 || h / sample > maxDim * 2) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    /** Returns an honest error message when [url] is not a valid HTTPS URL, else null. */
    private fun httpsError(url: String, whatId: String, whatEn: String, lang: String): String? {
        val what = t(lang, whatId, whatEn)
        if (url.isBlank()) return t(lang, "$what kosong. Isi URL https:// yang valid.", "$what is empty. Enter a valid https:// URL.")
        val uri = try {
            URI(url)
        } catch (_: Exception) {
            return t(lang, "$what tidak valid: \"$url\".", "$what is invalid: \"$url\".")
        }
        return when {
            uri.scheme.equals("http", ignoreCase = true) ->
                t(lang,
                    "$what memakai http:// yang tidak aman dan ditolak. Gunakan alamat https:// (mis. raw.githubusercontent.com atau GitHub Pages).",
                    "$what uses insecure http:// and was refused. Use an https:// address (e.g. raw.githubusercontent.com or GitHub Pages).")
            !uri.scheme.equals("https", ignoreCase = true) ->
                t(lang,
                    "$what harus diawali https:// (skema \"${uri.scheme ?: "?"}\" tidak didukung).",
                    "$what must start with https:// (scheme \"${uri.scheme ?: "?"}\" is not supported).")
            uri.host.isNullOrBlank() ->
                t(lang, "$what tidak valid: host tidak ditemukan pada \"$url\".", "$what is invalid: no host found in \"$url\".")
            else -> null
        }
    }

    private fun rejectPrivateHost(host: String, lang: String) {
        val lower = host.lowercase()
        if (lower == "localhost" || lower.endsWith(".local")) {
            throw IllegalStateException(
                t(lang, "Host lokal \"$host\" ditolak demi keamanan.", "Local host \"$host\" refused for safety.")
            )
        }
        val addrs = try {
            java.net.InetAddress.getAllByName(host)
        } catch (_: Exception) {
            return
        }
        for (addr in addrs) {
            if (addr.isLoopbackAddress || addr.isLinkLocalAddress || addr.isSiteLocalAddress || addr.isAnyLocalAddress || addr.isMulticastAddress) {
                throw IllegalStateException(
                    t(lang, "Alamat jaringan privat ($host) ditolak demi keamanan.", "Private network address ($host) refused for safety.")
                )
            }
        }
    }

    /**
     * Opens a GET connection, following redirects manually so every hop
     * (including the final one) is required to stay on HTTPS and public hosts.
     */
    private fun openHttpsConnection(
        url: String,
        acceptJson: Boolean,
        connectTimeoutMs: Int = CONNECT_TIMEOUT_MS,
        readTimeoutMs: Int = READ_TIMEOUT_MS,
        lang: String = "id"
    ): HttpURLConnection {
        var current = url
        repeat(MAX_REDIRECTS + 1) { hop ->
            httpsError(current, "URL", "URL", lang)?.let { throw IllegalStateException(it) }
            URI(current).host?.let { rejectPrivateHost(it, lang) }
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "HuaFace/${com.awd.huaface.BuildConfig.VERSION_NAME} (Android)")
                if (acceptJson) setRequestProperty("Accept", "application/json")
            }
            val code = try {
                conn.responseCode
            } catch (e: Exception) {
                conn.disconnect()
                throw e
            }
            if (code in 300..399) {
                val location = conn.getHeaderField("Location")?.trim()
                conn.disconnect()
                if (location.isNullOrEmpty()) {
                    throw IllegalStateException(t(lang, "Server mengalihkan (HTTP $code) tanpa alamat tujuan.", "Server redirected (HTTP $code) without a destination."))
                }
                if (hop == MAX_REDIRECTS) {
                    throw IllegalStateException(t(lang, "Terlalu banyak pengalihan (lebih dari $MAX_REDIRECTS kali).", "Too many redirects (more than $MAX_REDIRECTS)."))
                }
                current = URI(current).resolve(location).toString()
                httpsError(current, "URL pengalihan", "Redirect URL", lang)?.let { throw IllegalStateException(it) }
            } else {
                return conn
            }
        }
        throw IllegalStateException(t(lang, "Terlalu banyak pengalihan (lebih dari $MAX_REDIRECTS kali).", "Too many redirects (more than $MAX_REDIRECTS)."))
    }

    private fun java.io.InputStream.readBytesBounded(maxBytes: Int, lang: String): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(4096)
        var total = 0
        while (true) {
            val read = read(buf)
            if (read <= 0) break
            total += read
            if (total > maxBytes) {
                throw IllegalStateException(t(lang, "Respons melebihi batas aman ${maxBytes / (1024 * 1024)} MB.", "Response exceeds the ${maxBytes / (1024 * 1024)} MB safety limit."))
            }
            out.write(buf, 0, read)
        }
        return out.toByteArray()
    }
}

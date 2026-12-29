package com.awd.huaface.data.hwt

import com.awd.huaface.data.model.HwtEntryInfo
import com.awd.huaface.data.model.HwtInspectionResult
import com.awd.huaface.data.model.HwtMetadata
import com.awd.huaface.data.model.WatchModel
import com.awd.huaface.data.model.WatchfaceDesign
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.StringReader
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Real .hwt (Huawei Watch Theme) archive inspector, XML metadata parser, and repacker.
 * All zip operations guard against path traversal (Zip Slip) and bound entry reads.
 */
object HwtArchiveEngine {

    private const val MAX_TEXT_ENTRY_BYTES = 512 * 1024 // 512 KB cap for XML inspection

    // Batas keamanan impor .hwt (file watchface asli jauh di bawah batas ini).
    const val MAX_ARCHIVE_BYTES = 64L * 1024L * 1024L // 64 MB ukuran file .hwt
    const val MAX_ENTRIES = 512 // jumlah entry maksimum di arsip luar
    const val MAX_TOTAL_UNCOMPRESSED_BYTES = 128L * 1024L * 1024L // anti zip-bomb
    const val MAX_SINGLE_ENTRY_BYTES = 64L * 1024L * 1024L
    private const val MAX_ENTRY_NAME_LENGTH = 512
    private const val MAX_PREVIEW_BYTES = 8L * 1024L * 1024L
    private const val LARGE_FILE_WARNING_BYTES = 15L * 1024L * 1024L

    /** Awalan issue yang berarti file tidak boleh diimpor (bukan sekadar peringatan). */
    const val BLOCKING_ISSUE_PREFIX = "Tidak bisa diimpor: "

    /** English counterpart of [BLOCKING_ISSUE_PREFIX]. */
    const val BLOCKING_ISSUE_PREFIX_EN = "Cannot import: "

    /** Pilih string tampil-ke-pengguna sesuai bahasa ("en" = Inggris, selain itu Indonesia). */
    private fun t(lang: String, id: String, en: String): String =
        if (lang == "en") en else id

    private const val DESCRIPTION_XML = "description.xml"
    private const val WATCHFACE_BINARY = "com.huawei.watchface"
    private const val HONOR_WATCHFACE_BINARY = "com.honor.watchface"
    private const val PREVIEW_COVER = "preview/cover.jpg"
    private const val PREVIEW_ICON_SMALL = "preview/icon_small.jpg"
    private const val INNER_CONFIG_XML = "watchface_config.xml"

    /**
     * Normalisasi nama entry ZIP dan tolak path traversal (Zip Slip):
     * path absolut, drive Windows, segmen `..`, dan karakter kontrol.
     * Nama sah seperti `preview/cover.jpg` atau `file..jpg` tetap diterima.
     */
    fun sanitizeEntryName(rawName: String): String {
        require(rawName.isNotBlank()) { "Nama entry ZIP kosong" }
        require(rawName.length <= MAX_ENTRY_NAME_LENGTH) { "Nama entry ZIP terlalu panjang" }
        require(rawName.none { it.code < 0x20 || it.code == 0x7F }) {
            "Nama entry ZIP mengandung karakter kontrol"
        }
        val normalized = rawName.replace('\\', '/')
        require(!normalized.startsWith("/")) { "Path entry ZIP absolut ditolak: $rawName" }
        require(!Regex("^[A-Za-z]:/").containsMatchIn(normalized)) {
            "Path entry ZIP absolut ditolak: $rawName"
        }
        val segments = normalized.split('/').filter { it.isNotEmpty() && it != "." }
        require(segments.isNotEmpty()) { "Nama entry ZIP kosong" }
        require(segments.none { it == ".." }) {
            "Path traversal pada entry ZIP ditolak: $rawName"
        }
        return segments.joinToString("/")
    }

    /** Issue yang menghalangi impor (description/payload hilang, zip-bomb, traversal, dst.). */
    fun importBlockingIssues(result: HwtInspectionResult): List<String> =
        result.issues.filter {
            it.startsWith(BLOCKING_ISSUE_PREFIX) || it.startsWith(BLOCKING_ISSUE_PREFIX_EN)
        }

    /** True bila arsip sah diimpor: ZIP valid dan tidak ada issue penghalang. */
    fun isImportable(result: HwtInspectionResult): Boolean =
        result.isValidZip && importBlockingIssues(result).isEmpty()

    /**
     * Periksa arsip .hwt untuk impor.
     *
     * [HwtInspectionResult.isValidZip] false berarti file tidak boleh diimpor
     * (bukan ZIP, atau ada issue berawalan [BLOCKING_ISSUE_PREFIX]:
     * description.xml/payload wajib hilang atau rusak, entry tidak aman,
     * atau batas ukuran/jumlah entry terlampaui). Peringatan non-penghalang
     * (preview hilang, file besar, kode layar tidak dikenal) tetap dilaporkan
     * di issues setelah issue penghalang. Repack template internal tidak
     * bergantung pada isValidZip (lihat isStructurallyReadableZip).
     *
     * [lang] "en" menghasilkan issue berbahasa Inggris (prefix
     * [BLOCKING_ISSUE_PREFIX_EN]); selain itu Indonesia (default).
     */
    fun inspectArchive(file: File, lang: String = "id"): HwtInspectionResult {
        val blockingPrefix = t(lang, BLOCKING_ISSUE_PREFIX, BLOCKING_ISSUE_PREFIX_EN)
        val warningPrefix = t(lang, "Peringatan: ", "Warning: ")
        fun invalid(issues: List<String>): HwtInspectionResult = HwtInspectionResult(
            isValidZip = false,
            hasDescriptionXml = false,
            hasWatchfaceBinary = false,
            hasPreviewCover = false,
            metadata = HwtMetadata(title = file.nameWithoutExtension),
            rawDescriptionXml = "",
            entries = emptyList(),
            detectedModel = WatchModel.GT_5_PRO, // placeholder resolusi; file invalid tidak diimpor
            totalUncompressedBytes = 0L,
            issues = issues
        )

        if (!file.exists() || !file.isFile || file.length() == 0L) {
            return invalid(
                listOf(
                    blockingPrefix + t(
                        lang,
                        "file .hwt tidak ditemukan atau kosong. Pilih file .hwt yang utuh lalu coba lagi.",
                        "the .hwt file was not found or is empty. Choose a complete .hwt file and try again."
                    )
                )
            )
        }
        if (file.length() > MAX_ARCHIVE_BYTES) {
            return invalid(
                listOf(
                    blockingPrefix + t(
                        lang,
                        "ukuran file ${formatBytes(file.length())} melebihi batas " +
                            "${formatBytes(MAX_ARCHIVE_BYTES)}. File watchface Huawei/Honor asli jauh lebih kecil; " +
                            "periksa apakah file yang dipilih benar-benar .hwt.",
                        "the file size ${formatBytes(file.length())} exceeds the " +
                            "${formatBytes(MAX_ARCHIVE_BYTES)} limit. Genuine Huawei/Honor watchface files are far smaller; " +
                            "check that the selected file really is a .hwt."
                    )
                )
            )
        }

        val entries = mutableListOf<HwtEntryInfo>()
        val blocking = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        var hasDescription = false
        var descriptionBytes = 0L
        var hasWatchfaceBinary = false
        var payloadBytes = 0L
        var hasPreviewCover = false
        var rawXml = ""
        var innerIsZip = false
        var innerConfigText = ""
        var totalUncompressed = 0L
        var entryCount = 0
        val seenNames = mutableSetOf<String>()

        return try {
            ZipFile(file).use { zip ->
                val enumeration = zip.entries()
                while (enumeration.hasMoreElements()) {
                    val entry = enumeration.nextElement()
                    entryCount++
                    if (entryCount > MAX_ENTRIES) {
                        blocking.add(
                            blockingPrefix + t(
                                lang,
                                "arsip berisi lebih dari $MAX_ENTRIES entry. " +
                                    "File .hwt asli hanya berisi segelintir entry; file ini ditolak demi keamanan.",
                                "the archive contains more than $MAX_ENTRIES entries. " +
                                    "A genuine .hwt file contains only a handful of entries; this file was rejected for safety."
                            )
                        )
                        break
                    }
                    val safeName = try {
                        sanitizeEntryName(entry.name)
                    } catch (e: IllegalArgumentException) {
                        val reasonId = e.message ?: "path tidak valid"
                        val reasonEn = when {
                            reasonId.startsWith("Nama entry ZIP kosong") -> "empty ZIP entry name"
                            reasonId.startsWith("Nama entry ZIP terlalu panjang") -> "ZIP entry name too long"
                            reasonId.startsWith("Nama entry ZIP mengandung karakter kontrol") ->
                                "ZIP entry name contains control characters"
                            reasonId.startsWith("Path entry ZIP absolut ditolak") ->
                                "absolute ZIP entry path rejected"
                            reasonId.startsWith("Path traversal pada entry ZIP ditolak") ->
                                "ZIP entry path traversal rejected"
                            else -> "invalid path"
                        }
                        blocking.add(
                            blockingPrefix + t(
                                lang,
                                "entry tidak aman di dalam arsip (${entry.name.take(80)}): " +
                                    "$reasonId. File ditolak demi keamanan.",
                                "unsafe entry inside the archive (${entry.name.take(80)}): " +
                                    "$reasonEn. The file was rejected for safety."
                            )
                        )
                        continue
                    }

                    val size = entry.size.coerceAtLeast(0L)
                    totalUncompressed += size
                    if (size > MAX_SINGLE_ENTRY_BYTES) {
                        blocking.add(
                            blockingPrefix + t(
                                lang,
                                "entry '$safeName' berukuran ${formatBytes(size)} setelah dibuka, " +
                                    "melebihi batas ${formatBytes(MAX_SINGLE_ENTRY_BYTES)}.",
                                "entry '$safeName' is ${formatBytes(size)} when extracted, " +
                                    "exceeding the ${formatBytes(MAX_SINGLE_ENTRY_BYTES)} limit."
                            )
                        )
                    }
                    if (totalUncompressed > MAX_TOTAL_UNCOMPRESSED_BYTES) {
                        blocking.add(
                            blockingPrefix + t(
                                lang,
                                "total isi arsip setelah dibuka melebihi " +
                                    "${formatBytes(MAX_TOTAL_UNCOMPRESSED_BYTES)} (terindikasi zip-bomb). File ditolak demi keamanan.",
                                "the total extracted size of the archive exceeds " +
                                    "${formatBytes(MAX_TOTAL_UNCOMPRESSED_BYTES)} (possible zip bomb). The file was rejected for safety."
                            )
                        )
                        break
                    }

                    val lowerName = safeName.lowercase()
                    if (!entry.isDirectory && !seenNames.add(lowerName)) {
                        val critical = lowerName == DESCRIPTION_XML ||
                            lowerName == WATCHFACE_BINARY || lowerName == HONOR_WATCHFACE_BINARY
                        val msg = t(
                            lang,
                            "entry ganda '$safeName' di dalam arsip; isi yang dipakai bisa tidak terduga.",
                            "duplicate entry '$safeName' inside the archive; which contents get used may be unpredictable."
                        )
                        if (critical) blocking.add(blockingPrefix + msg) else warnings.add(warningPrefix + msg)
                        continue
                    }

                    entries.add(
                        HwtEntryInfo(
                            path = safeName,
                            compressedSize = entry.compressedSize.coerceAtLeast(0L),
                            uncompressedSize = size,
                            isDirectory = entry.isDirectory
                        )
                    )

                    when {
                        safeName.equals(DESCRIPTION_XML, ignoreCase = true) -> {
                            hasDescription = true
                            val bytes = readBounded(zip.getInputStream(entry), MAX_TEXT_ENTRY_BYTES)
                            descriptionBytes = bytes.size.toLong()
                            rawXml = bytes.toString(StandardCharsets.UTF_8)
                        }

                        safeName.equals(WATCHFACE_BINARY, ignoreCase = true) ||
                            safeName.equals(HONOR_WATCHFACE_BINARY, ignoreCase = true) -> {
                            hasWatchfaceBinary = true
                            val wfBytes = readBounded(zip.getInputStream(entry), MAX_INSPECT_WF_BYTES, throwOnOverflow = false)
                            payloadBytes = size.coerceAtLeast(wfBytes.size.toLong())
                            if (wfBytes.size < MAX_INSPECT_WF_BYTES) {
                                val innerCheck = inspectInnerWatchface(wfBytes, lang)
                                innerIsZip = innerCheck.first
                                innerConfigText = innerCheck.second
                            } else {
                                warnings.add(
                                    warningPrefix + t(
                                        lang,
                                        "isi '$safeName' melebihi batas inspeksi cepat (${formatBytes(MAX_INSPECT_WF_BYTES.toLong())}); inspeksi dalam dilewati.",
                                        "'$safeName' exceeds quick inspection limit (${formatBytes(MAX_INSPECT_WF_BYTES.toLong())}); inner inspection skipped."
                                    )
                                )
                            }
                        }

                        safeName.equals(PREVIEW_COVER, ignoreCase = true) ||
                            safeName.equals("preview/cover.png", ignoreCase = true) -> {
                            hasPreviewCover = true
                        }
                    }
                }
            }

            // Rasio kompresi ekstrem = ciri zip-bomb walau total belum lewat batas.
            if (totalUncompressed > 20L * 1024L * 1024L && file.length() > 0 &&
                totalUncompressed / file.length() > 100
            ) {
                blocking.add(
                    blockingPrefix + t(
                        lang,
                        "isi arsip mengembang lebih dari 100x ukuran file " +
                            "(${formatBytes(totalUncompressed)} dari ${formatBytes(file.length())}), terindikasi zip-bomb. " +
                            "File ditolak demi keamanan.",
                        "the archive contents expand to more than 100x the file size " +
                            "(${formatBytes(totalUncompressed)} from ${formatBytes(file.length())}), indicating a zip bomb. " +
                            "The file was rejected for safety."
                    )
                )
            }

            val metadata = if (rawXml.isNotBlank()) {
                parseDescriptionXml(rawXml, fallbackTitle = file.nameWithoutExtension)
            } else {
                HwtMetadata(title = file.nameWithoutExtension)
            }

            if (!hasDescription) {
                blocking.add(
                    blockingPrefix + t(
                        lang,
                        "description.xml tidak ditemukan di root arsip. " +
                            "File .hwt Huawei/Honor yang sah wajib memilikinya; unduh ulang file dari sumber aslinya.",
                        "description.xml was not found at the archive root. " +
                            "A valid Huawei/Honor .hwt file must contain one; download the file again from its original source."
                    )
                )
            } else if (descriptionBytes == 0L || rawXml.isBlank()) {
                blocking.add(
                    blockingPrefix + t(
                        lang,
                        "description.xml kosong/tidak terbaca. " +
                            "Unduh ulang file .hwt yang utuh dari sumber aslinya.",
                        "description.xml is empty or unreadable. " +
                            "Download a complete .hwt file again from its original source."
                    )
                )
            } else if (descriptionBytes > MAX_TEXT_ENTRY_BYTES) {
                blocking.add(
                    blockingPrefix + t(
                        lang,
                        "description.xml terlalu besar (${formatBytes(descriptionBytes)}); " +
                            "file ini tidak wajar untuk watchface.",
                        "description.xml is too large (${formatBytes(descriptionBytes)}); " +
                            "this file is not plausible for a watchface."
                    )
                )
            } else {
                val screenRaw = Regex("""<screen>\s*(.*?)\s*</screen>""", RegexOption.IGNORE_CASE)
                    .find(rawXml)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                if (screenRaw.isBlank()) {
                    blocking.add(
                        blockingPrefix + t(
                            lang,
                            "description.xml tidak memuat kode layar <screen>, " +
                                "jadi kecocokan dengan jam tidak bisa dipastikan.",
                            "description.xml does not contain a <screen> screen code, " +
                                "so compatibility with the watch cannot be confirmed."
                        )
                    )
                } else if (WatchModel.fromScreenCodeOrNull(screenRaw) == null) {
                    warnings.add(
                        warningPrefix + t(
                            lang,
                            "kode layar '$screenRaw' tidak dikenal aplikasi. " +
                                "Watchface mungkin untuk model yang lebih baru; pemasangan akan ditahan sampai kecocokannya jelas.",
                            "screen code '$screenRaw' is not recognized by the app. " +
                                "The watchface may be for a newer model; installation will be held until compatibility is clear."
                        )
                    )
                }
            }
            if (!hasWatchfaceBinary) {
                blocking.add(
                    blockingPrefix + t(
                        lang,
                        "payload watchface (com.huawei.watchface / com.honor.watchface) tidak ditemukan. " +
                            "Tanpa payload tidak ada yang bisa dipasang ke jam; unduh ulang file .hwt yang utuh.",
                        "the watchface payload (com.huawei.watchface / com.honor.watchface) was not found. " +
                            "Without a payload there is nothing to install on the watch; download a complete .hwt file again."
                    )
                )
            } else if (payloadBytes < 16L) {
                blocking.add(
                    blockingPrefix + t(
                        lang,
                        "payload watchface terlalu kecil (${formatBytes(payloadBytes)}) dan hampir pasti rusak. " +
                            "Unduh ulang file .hwt yang utuh.",
                        "the watchface payload is too small (${formatBytes(payloadBytes)}) and almost certainly corrupt. " +
                            "Download a complete .hwt file again."
                    )
                )
            }
            if (!hasPreviewCover) {
                warnings.add(
                    warningPrefix + t(
                        lang,
                        "gambar preview/cover.jpg belum tersedia (akan di-render otomatis).",
                        "the preview/cover.jpg image is not available yet (it will be rendered automatically)."
                    )
                )
            }
            if (file.length() > LARGE_FILE_WARNING_BYTES) {
                warnings.add(
                    warningPrefix + t(
                        lang,
                        "ukuran file ${formatBytes(file.length())} di atas 15 MB; " +
                            "sebagian jam Huawei/Honor membatasi ukuran watchface dan bisa menolaknya.",
                        "the file size ${formatBytes(file.length())} is over 15 MB; " +
                            "some Huawei/Honor watches limit watchface size and may reject it."
                    )
                )
            }

            val detectedModel = WatchModel.fromScreenCode(metadata.screen)

            HwtInspectionResult(
                isValidZip = blocking.isEmpty(),
                hasDescriptionXml = hasDescription,
                hasWatchfaceBinary = hasWatchfaceBinary,
                hasPreviewCover = hasPreviewCover,
                metadata = metadata,
                rawDescriptionXml = if (rawXml.isNotBlank()) rawXml else buildDescriptionXml(metadata),
                entries = entries.sortedBy { it.path },
                detectedModel = detectedModel,
                totalUncompressedBytes = totalUncompressed,
                issues = blocking + warnings,
                innerWatchfaceIsZip = innerIsZip,
                innerConfigPreview = innerConfigText
            )
        } catch (e: Exception) {
            invalid(
                listOf(
                    blockingPrefix + t(
                        lang,
                        "arsip bukan ZIP/.hwt yang valid (${e.message ?: "format rusak"}). " +
                            "Pastikan file berekstensi .hwt dan tidak rusak saat diunduh.",
                        "the archive is not a valid ZIP/.hwt (${e.message ?: "corrupt format"}). " +
                            "Make sure the file has a .hwt extension and was not corrupted while downloading."
                    )
                )
            )
        }
    }

    private fun inspectInnerWatchface(bytes: ByteArray, lang: String): Pair<Boolean, String> {
        if (bytes.size < 4) return false to ""
        if (HwtBinaryCompiler.looksLikeCompiledBinary(bytes)) {
            val report = HwtBinaryCompiler.verifyContainer(bytes)
            val status = if (report.ok) "valid" else t(
                lang,
                "peringatan: ${report.problems.joinToString(", ")}",
                "warning: ${report.problems.joinToString(", ")}"
            )
            return false to t(
                lang,
                "Compiled Watchface v${report.version} binary (${report.imageCount} gambar, ${formatBytes(bytes.size.toLong())}) — $status",
                "Compiled Watchface v${report.version} binary (${report.imageCount} images, ${formatBytes(bytes.size.toLong())}) — $status"
            )
        }
        val looksLikeZip = bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()
        if (!looksLikeZip) return false to ""

        return try {
            val foundPaths = mutableListOf<String>()
            var configXml = ""
            var innerEntryCount = 0
            var skippedUnsafe = 0
            ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    innerEntryCount++
                    if (innerEntryCount > MAX_ENTRIES) break
                    val safe = try {
                        sanitizeEntryName(entry.name)
                    } catch (_: IllegalArgumentException) {
                        skippedUnsafe++
                        entry = zis.nextEntry
                        continue
                    }
                    foundPaths.add(safe)
                    if (safe.endsWith(INNER_CONFIG_XML, ignoreCase = true) ||
                        safe.endsWith("watch_face_config.xml", ignoreCase = true)
                    ) {
                        configXml = readBounded(zis, MAX_TEXT_ENTRY_BYTES).toString(StandardCharsets.UTF_8)
                    }
                    entry = zis.nextEntry
                }
            }
            val notes = buildString {
                if (innerEntryCount > MAX_ENTRIES) append(
                    t(
                        lang,
                        "\n[Entry payload dalam melebihi $MAX_ENTRIES; sisanya tidak diperiksa]",
                        "\n[Inner payload entries exceed $MAX_ENTRIES; the rest were not inspected]"
                    )
                )
                if (skippedUnsafe > 0) append(
                    t(
                        lang,
                        "\n[$skippedUnsafe entry payload dalam tidak aman dan diabaikan]",
                        "\n[$skippedUnsafe unsafe inner payload entries were ignored]"
                    )
                )
            }
            val summary = if (configXml.isNotBlank()) {
                configXml + notes
            } else {
                "Inner entries (${foundPaths.size}):\n" + foundPaths.take(25).joinToString("\n") + notes
            }
            true to summary
        } catch (_: Exception) {
            false to ""
        }
    }

    fun parseDescriptionXml(xml: String, fallbackTitle: String = "Watchface"): HwtMetadata {
        return try {
            val factory = DocumentBuilderFactory.newInstance().apply {
                // Harden XML parser against XXE
                setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
                setFeature("http://xml.org/sax/features/external-general-entities", false)
                setFeature("http://xml.org/sax/features/external-parameter-entities", false)
                isExpandEntityReferences = false
            }
            val doc: Document = factory.newDocumentBuilder()
                .parse(InputSource(StringReader(xml.trim())))

            fun tag(name: String, default: String = ""): String {
                val list = doc.getElementsByTagName(name)
                if (list.length == 0) return default
                return list.item(0).textContent?.trim().orEmpty().ifEmpty { default }
            }

            HwtMetadata(
                title = tag("title", fallbackTitle),
                titleCn = tag("title-cn", tag("title", fallbackTitle)),
                author = tag("author", "Unknown"),
                designer = tag("designer", tag("author", "Unknown")),
                version = tag("version", "1.0.0"),
                screen = tag("screen", "HWHD09"),
                briefInfo = tag("briefinfo", ""),
                font = tag("font", "Default")
            )
        } catch (_: Exception) {
            // Regex fallback for mildly malformed community .hwt description.xml files
            fun rxTag(name: String, default: String = ""): String {
                val regex = Regex("<$name>\\s*(.*?)\\s*</$name>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                return regex.find(xml)?.groupValues?.getOrNull(1)?.trim().orEmpty().ifEmpty { default }
            }
            HwtMetadata(
                title = rxTag("title", fallbackTitle),
                titleCn = rxTag("title-cn", rxTag("title", fallbackTitle)),
                author = rxTag("author", "Unknown"),
                designer = rxTag("designer", rxTag("author", "Unknown")),
                version = rxTag("version", "1.0.0"),
                screen = rxTag("screen", "HWHD02"),
                briefInfo = rxTag("briefinfo", ""),
                font = rxTag("font", "Default")
            )
        }
    }

    fun buildDescriptionXml(metadata: HwtMetadata): String {
        fun esc(s: String): String = s
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")

        return buildString {
            appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
            appendLine("<HwTheme>")
            appendLine("    <title>${esc(metadata.title)}</title>")
            appendLine("    <title-cn>${esc(metadata.titleCn.ifBlank { metadata.title })}</title-cn>")
            appendLine("    <author>${esc(metadata.author)}</author>")
            appendLine("    <designer>${esc(metadata.designer.ifBlank { metadata.author })}</designer>")
            appendLine("    <screen>${esc(metadata.screen)}</screen>")
            appendLine("    <version>${esc(metadata.version)}</version>")
            appendLine("    <font>${esc(metadata.font.ifBlank { "Default" })}</font>")
            appendLine("    <font-cn>${esc(metadata.font.ifBlank { "Default" })}</font-cn>")
            appendLine("    <briefinfo>${esc(metadata.briefInfo)}</briefinfo>")
            appendLine("</HwTheme>")
        }
    }

    fun buildDesignConfigJson(design: WatchfaceDesign, targetModel: WatchModel): String {
        val comps = design.enabledComplications.joinToString(",") { "\"${it.name}\"" }
        return buildString {
            appendLine("{")
            appendLine("  \"generator\": \"GT FaceLab Android\",")
            appendLine("  \"targetModel\": \"${targetModel.name}\",")
            appendLine("  \"resolutionPx\": ${targetModel.resolutionPx},")
            appendLine("  \"screenCode\": \"${targetModel.screenCode}\",")
            appendLine("  \"dialStyle\": \"${design.dialStyle.name}\",")
            appendLine("  \"backgroundPreset\": \"${design.backgroundPreset.name}\",")
            appendLine("  \"accentColorHex\": \"#${String.format("%08X", design.accentColorHex)}\",")
            appendLine("  \"secondaryColorHex\": \"#${String.format("%08X", design.secondaryColorHex)}\",")
            appendLine("  \"textColorHex\": \"#${String.format("%08X", design.textColorHex)}\",")
            appendLine("  \"showTicks\": ${design.showTicks},")
            appendLine("  \"showSecondHand\": ${design.showSecondHand},")
            appendLine("  \"smoothSecondHand\": ${design.smoothSecondHand},")
            appendLine("  \"showAodRing\": ${design.showAodRing},")
            appendLine("  \"vignetteStrength\": ${design.vignetteStrength},")
            appendLine("  \"complications\": [$comps]")
            appendLine("}")
        }
    }

    /**
     * Generates a valid .hwt archive containing description.xml, preview images,
     * and com.huawei.watchface payload (inner watch_face_config.xml + design metadata).
     */
    fun createWatchfaceArchive(
        outputFile: File,
        metadata: HwtMetadata,
        design: WatchfaceDesign,
        targetModel: WatchModel,
        coverJpegBytes: ByteArray,
        iconJpegBytes: ByteArray,
        rawXmlOverride: String? = null,
        compiledBinaryBytes: ByteArray? = null
    ) {
        outputFile.parentFile?.mkdirs()
        val xmlContent = rawXmlOverride?.takeIf { it.isNotBlank() } ?: buildDescriptionXml(metadata)
        val payloadBytes = compiledBinaryBytes?.takeIf { it.isNotEmpty() }
            ?: buildInnerWatchfaceZip(metadata, design, targetModel, coverJpegBytes)
        val designJson = buildDesignConfigJson(design, targetModel)

        ZipOutputStream(FileOutputStream(outputFile)).use { zos ->
            putBytes(zos, WATCHFACE_BINARY, payloadBytes)
            putBytes(zos, DESCRIPTION_XML, xmlContent.toByteArray(StandardCharsets.UTF_8))
            putBytes(zos, PREVIEW_COVER, coverJpegBytes)
            putBytes(zos, "preview/aod.jpg", coverJpegBytes)
            putBytes(zos, PREVIEW_ICON_SMALL, iconJpegBytes)
            putBytes(zos, "gtfacelab_design.json", designJson.toByteArray(StandardCharsets.UTF_8))
        }
    }

    /**
     * Repacks an existing .hwt archive while preserving all untouched original entries
     * (crucial for community .hwt files whose compiled binary resources must stay intact).
     */
    fun repackArchive(
        sourceFile: File,
        outputFile: File,
        metadata: HwtMetadata,
        design: WatchfaceDesign,
        targetModel: WatchModel,
        coverJpegBytes: ByteArray?,
        iconJpegBytes: ByteArray?,
        rawXmlOverride: String? = null,
        preserveOriginalBinary: Boolean = true,
        compiledBinaryBytes: ByteArray? = null
    ) {
        // Repack template internal harus tetap jalan walau arsip sumber belum
        // sah diimpor (mis. description.xml/payload akan dibuat ulang di sini),
        // jadi yang dicek hanya struktur ZIP + batas keamanan, bukan isValidZip.
        if (!sourceFile.exists() || !isStructurallyReadableZip(sourceFile)) {
            createWatchfaceArchive(
                outputFile = outputFile,
                metadata = metadata,
                design = design,
                targetModel = targetModel,
                coverJpegBytes = coverJpegBytes ?: ByteArray(0),
                iconJpegBytes = iconJpegBytes ?: ByteArray(0),
                rawXmlOverride = rawXmlOverride,
                compiledBinaryBytes = compiledBinaryBytes
            )
            return
        }

        val xmlBytes = (rawXmlOverride?.takeIf { it.isNotBlank() } ?: buildDescriptionXml(metadata))
            .toByteArray(StandardCharsets.UTF_8)
        val designBytes = buildDesignConfigJson(design, targetModel).toByteArray(StandardCharsets.UTF_8)

        val tempOut = File(outputFile.parentFile, "${outputFile.name}.tmp")
        tempOut.parentFile?.mkdirs()

        var wroteWatchfaceBinary = false
        val replaced = mutableSetOf(
            DESCRIPTION_XML.lowercase(),
            "gtfacelab_design.json"
        )
        if (coverJpegBytes != null) replaced.add(PREVIEW_COVER.lowercase())
        if (iconJpegBytes != null) replaced.add(PREVIEW_ICON_SMALL.lowercase())
        if (!preserveOriginalBinary) {
            replaced.add(WATCHFACE_BINARY.lowercase())
            replaced.add(HONOR_WATCHFACE_BINARY.lowercase())
        }

        ZipFile(sourceFile).use { zip ->
            ZipOutputStream(FileOutputStream(tempOut)).use { zos ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    val safeName = try {
                        sanitizeEntryName(entry.name)
                    } catch (_: IllegalArgumentException) {
                        continue
                    }
                    if (entry.isDirectory || safeName.lowercase() in replaced) {
                        continue
                    }
                    if (entry.size > MAX_SINGLE_ENTRY_BYTES) {
                        continue
                    }
                    zos.putNextEntry(ZipEntry(safeName))
                    val copied = zip.getInputStream(entry).use {
                        copyBounded(it, zos, MAX_SINGLE_ENTRY_BYTES)
                    }
                    zos.closeEntry()
                    if (copied && (safeName.equals(WATCHFACE_BINARY, ignoreCase = true) ||
                            safeName.equals(HONOR_WATCHFACE_BINARY, ignoreCase = true))
                    ) {
                        wroteWatchfaceBinary = true
                    }
                }

                putBytes(zos, DESCRIPTION_XML, xmlBytes)
                putBytes(zos, "gtfacelab_design.json", designBytes)
                if (coverJpegBytes != null && coverJpegBytes.isNotEmpty()) {
                    putBytes(zos, PREVIEW_COVER, coverJpegBytes)
                }
                if (iconJpegBytes != null && iconJpegBytes.isNotEmpty()) {
                    putBytes(zos, PREVIEW_ICON_SMALL, iconJpegBytes)
                }
                if (!wroteWatchfaceBinary || !preserveOriginalBinary) {
                    val payloadBytes = compiledBinaryBytes?.takeIf { it.isNotEmpty() }
                        ?: buildInnerWatchfaceZip(
                            metadata = metadata,
                            design = design,
                            targetModel = targetModel,
                            coverJpegBytes = coverJpegBytes ?: ByteArray(0)
                        )
                    putBytes(zos, WATCHFACE_BINARY, payloadBytes)
                }
            }
        }

        if (outputFile.exists()) outputFile.delete()
        if (!tempOut.renameTo(outputFile)) {
            tempOut.copyTo(outputFile, overwrite = true)
            tempOut.delete()
        }
    }

    /**
     * Extracts preview/cover.jpg (or cover.png) from a .hwt file if present.
     */
    fun extractPreviewCover(sourceFile: File, destFile: File): Boolean {
        if (!sourceFile.exists()) return false
        return try {
            ZipFile(sourceFile).use { zip ->
                val target = zip.getEntry("preview/cover.jpg")
                    ?: zip.getEntry("preview/cover.png")
                    ?: zip.getEntry("preview/icon_small.jpg")
                    ?: return false
                if (target.size > MAX_PREVIEW_BYTES) return false
                destFile.parentFile?.mkdirs()
                val copied = zip.getInputStream(target).use { input ->
                    FileOutputStream(destFile).use { output ->
                        copyBounded(input, output, MAX_PREVIEW_BYTES)
                    }
                }
                if (!copied) destFile.delete()
                copied
            }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Cek struktur ZIP untuk repack: bisa dibuka, jumlah entry dan total
     * ukuran terbukanya dalam batas keamanan. Tidak mensyaratkan
     * description.xml/payload (repack membuatnya ulang bila perlu).
     */
    private fun isStructurallyReadableZip(file: File): Boolean {
        if (!file.isFile || file.length() == 0L || file.length() > MAX_ARCHIVE_BYTES) return false
        return try {
            ZipFile(file).use { zip ->
                var count = 0
                var total = 0L
                val enumeration = zip.entries()
                while (enumeration.hasMoreElements()) {
                    val entry = enumeration.nextElement()
                    count++
                    if (count > MAX_ENTRIES) return false
                    total += entry.size.coerceAtLeast(0L)
                    if (total > MAX_TOTAL_UNCOMPRESSED_BYTES) return false
                }
                count > 0
            }
        } catch (_: Exception) {
            false
        }
    }

    /** Salin stream dengan batas byte; false bila batas terlampaui (output terpotong). */
    private fun copyBounded(input: java.io.InputStream, output: java.io.OutputStream, maxBytes: Long): Boolean {
        val chunk = ByteArray(8192)
        var total = 0L
        while (true) {
            val read = input.read(chunk)
            if (read <= 0) break
            total += read
            if (total > maxBytes) return false
            output.write(chunk, 0, read)
        }
        return true
    }

    private fun buildInnerWatchfaceZip(
        metadata: HwtMetadata,
        design: WatchfaceDesign,
        targetModel: WatchModel,
        coverJpegBytes: ByteArray
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        val xml = buildString {
            appendLine("""<?xml version="1.0" encoding="utf-8"?>""")
            appendLine("<watchface width=\"${targetModel.widthPx}\" height=\"${targetModel.heightPx}\" dpi=\"326\">")
            appendLine("    <metadata name=\"${escapeXmlAttr(metadata.title)}\" author=\"${escapeXmlAttr(metadata.author)}\" version=\"${escapeXmlAttr(metadata.version)}\" screen=\"${targetModel.screenCode}\" />")
            appendLine("    <style mode=\"${design.dialStyle.name}\" accent=\"#${String.format("%06X", design.accentColorHex and 0xFFFFFF)}\" secondary=\"#${String.format("%06X", design.secondaryColorHex and 0xFFFFFF)}\" />")
            appendLine("    <layer type=\"background\" preset=\"${design.backgroundPreset.name}\" vignette=\"${design.vignetteStrength}\" />")
            if (design.showTicks) {
                appendLine("    <layer type=\"ticks\" count=\"60\" />")
            }
            if (design.showAodRing) {
                appendLine("    <layer type=\"aod\" enabled=\"true\" />")
            }
            design.enabledComplications.forEach { comp ->
                appendLine("    <widget type=\"${comp.name}\" enabled=\"true\" />")
            }
            appendLine("</watchface>")
        }

        ZipOutputStream(baos).use { zos ->
            putBytes(zos, "watch_face_config.xml", xml.toByteArray(StandardCharsets.UTF_8))
            if (coverJpegBytes.isNotEmpty()) {
                putBytes(zos, "res/A100_001.jpg", coverJpegBytes)
            }
        }
        return baos.toByteArray()
    }

    private fun escapeXmlAttr(value: String): String = value
        .replace("&", "&amp;")
        .replace("\"", "&quot;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")

    private fun putBytes(zos: ZipOutputStream, name: String, data: ByteArray) {
        zos.putNextEntry(ZipEntry(sanitizeEntryName(name)))
        zos.write(data)
        zos.closeEntry()
    }

    private const val MAX_INSPECT_WF_BYTES = 2 * 1024 * 1024

    private fun readBounded(input: java.io.InputStream, maxBytes: Int, throwOnOverflow: Boolean = true): ByteArray {
        val buffer = ByteArrayOutputStream()
        val chunk = ByteArray(4096)
        var total = 0
        while (true) {
            val toRead = if (total < maxBytes) minOf(chunk.size, maxBytes - total) else 1
            val read = input.read(chunk, 0, toRead)
            if (read <= 0) break
            if (total >= maxBytes) {
                if (throwOnOverflow) {
                    throw IllegalStateException("Entry exceeds safety limit (${formatBytes(maxBytes.toLong())})")
                }
                break
            }
            buffer.write(chunk, 0, read)
            total += read
        }
        return buffer.toByteArray()
    }

    fun isValidHwtExtension(fileName: String): Boolean {
        val lower = fileName.lowercase()
        return lower.endsWith(".hwt") || lower.endsWith(".zip")
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format("%.1f KB", kb)
        val mb = kb / 1024.0
        return String.format("%.2f MB", mb)
    }

    fun copyAndSanitizeFileName(rawName: String, fallbackTitle: String): String {
        val cleaned = rawName.ifBlank { fallbackTitle }
            .replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .trim('_')
            .ifBlank { "watchface" }
        return if (cleaned.lowercase().endsWith(".hwt")) cleaned else "$cleaned.hwt"
    }

    /** Generates a unique watchface title (e.g. "Desain Baru 01" or "SEDEF 2") not colliding with existing collection titles. */
    fun generateUniqueTitle(existingTitles: Collection<String>, baseName: String = "Desain Baru"): String {
        val used = existingTitles.map { it.trim().lowercase() }.toSet()
        val cleanBase = baseName.trim().ifBlank { "Desain Baru" }
        if (cleanBase != "Desain Baru" && cleanBase.lowercase() !in used) {
            return cleanBase
        }
        var idx = 1
        while (idx < 1000) {
            val candidate = if (cleanBase == "Desain Baru") {
                "$cleanBase ${idx.toString().padStart(2, '0')}"
            } else {
                "$cleanBase $idx"
            }
            if (candidate.lowercase() !in used) return candidate
            idx++
        }
        return "$cleanBase ${System.currentTimeMillis() % 10000}"
    }
}

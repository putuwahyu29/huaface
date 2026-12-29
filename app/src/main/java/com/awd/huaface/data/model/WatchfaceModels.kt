package com.awd.huaface.data.model

enum class ScreenShape(val label: String, val labelEn: String) {
    ROUND("Bulat", "Round"),
    ROUNDED_SQUARE("Kotak", "Square"),
    BAND_CAPSULE("Persegi Panjang", "Rectangle");

    fun labelFor(langCode: String): String = if (langCode == "en") labelEn else label
}

enum class BezelStyle {
    OCTAGONAL,
    TACHYMETER,
    CLASSIC,
    MINIMAL,
    RECT_ALUMINUM,
    BAND_SLIM
}

enum class WatchFamily(val label: String) {
    GT("Watch GT"),
    WATCH("Watch / Ultimate"),
    FIT("Watch Fit"),
    BAND("Huawei Band")
}

enum class SupportLevel(val labelId: String, val labelEn: String) {
    TESTED("Teruji", "Tested"),
    LIKELY("Kemungkinan cocok", "Likely compatible"),
    UNTESTED("Belum teruji", "Untested")
}

enum class WatchModel(
    val label: String,
    val shortLabel: String,
    val family: WatchFamily,
    val widthPx: Int,
    val heightPx: Int,
    val screenCode: String,
    val screenShape: ScreenShape,
    val bezelStyle: BezelStyle,
    val needsAccountIdHint: Boolean,
    val installTip: String,
    val supportLevel: SupportLevel = SupportLevel.LIKELY
) {
    GT_7(
        label = "Watch GT 7 / GT 7 Pro",
        shortLabel = "GT 7",
        family = WatchFamily.GT,
        widthPx = 466,
        heightPx = 466,
        screenCode = "HWHD09",
        screenShape = ScreenShape.ROUND,
        bezelStyle = BezelStyle.OCTAGONAL,
        needsAccountIdHint = true,
        installTip = "Layar bulat 466×466 (asumsi kelas GT, belum teruji di jam fisik). Isi Account ID (15–20 digit) dan kirim log jika gagal pairing.",
        supportLevel = SupportLevel.UNTESTED
    ),
    GT_6(
        label = "Watch GT 6 / GT 6 Pro (41/46mm)",
        shortLabel = "GT 6",
        family = WatchFamily.GT,
        widthPx = 466,
        heightPx = 466,
        screenCode = "HWHD09",
        screenShape = ScreenShape.ROUND,
        bezelStyle = BezelStyle.CLASSIC,
        needsAccountIdHint = true,
        installTip = "Layar bulat 466×466 (semua ukuran GT 6). Model baru: belum teruji di jam fisik oleh pengembang; isi Account ID dan laporkan hasilnya.",
        supportLevel = SupportLevel.UNTESTED
    ),
    GT_5_PRO(
        label = "Watch GT 5 / GT 5 Pro",
        shortLabel = "GT 5",
        family = WatchFamily.GT,
        widthPx = 466,
        heightPx = 466,
        screenCode = "HWHD09",
        screenShape = ScreenShape.ROUND,
        bezelStyle = BezelStyle.OCTAGONAL,
        needsAccountIdHint = true,
        installTip = "Tutup paksa Huawei Health sebelum menghubungkan. Jika gagal upload, isi Huawei Account ID (15–20 digit) lalu Pair ulang.",
        supportLevel = SupportLevel.TESTED
    ),
    GT_4(
        label = "Watch GT 4",
        shortLabel = "GT 4",
        family = WatchFamily.GT,
        widthPx = 466,
        heightPx = 466,
        screenCode = "HWHD09",
        screenShape = ScreenShape.ROUND,
        bezelStyle = BezelStyle.TACHYMETER,
        needsAccountIdHint = true,
        installTip = "Layar bulat 466×466. Sangat disarankan mengisi Huawei Account ID agar tidak ditolak oleh jam."
    ),
    GT_3(
        label = "Watch GT 3 / GT 3 Pro",
        shortLabel = "GT 3",
        family = WatchFamily.GT,
        widthPx = 466,
        heightPx = 466,
        screenCode = "HWHD09",
        screenShape = ScreenShape.ROUND,
        bezelStyle = BezelStyle.CLASSIC,
        needsAccountIdHint = false,
        installTip = "Layar bulat 466×466. Umumnya bisa langsung dipasang setelah pairing Bluetooth tanpa perlu reset pabrik."
    ),
    GT_2(
        label = "Watch GT 2 / GT 2 Pro (46mm)",
        shortLabel = "GT 2",
        family = WatchFamily.GT,
        widthPx = 454,
        heightPx = 454,
        screenCode = "HWHD02",
        screenShape = ScreenShape.ROUND,
        bezelStyle = BezelStyle.MINIMAL,
        needsAccountIdHint = false,
        installTip = "Layar bulat 454×454. Gunakan file .hwt khusus GT 2 (HWHD02) agar tidak terpotong."
    ),
    GT_2_42(
        label = "Watch GT 2 (42mm)",
        shortLabel = "GT 2 42",
        family = WatchFamily.GT,
        widthPx = 390,
        heightPx = 390,
        screenCode = "HWHD01",
        screenShape = ScreenShape.ROUND,
        bezelStyle = BezelStyle.CLASSIC,
        needsAccountIdHint = false,
        installTip = "Layar bulat 390×390 (HWHD01)."
    ),
    WATCH_SERIES(
        label = "Watch 3 / 4 / 5 / Ultimate",
        shortLabel = "Watch/Ult",
        family = WatchFamily.WATCH,
        widthPx = 466,
        heightPx = 466,
        screenCode = "HWHD09",
        screenShape = ScreenShape.ROUND,
        bezelStyle = BezelStyle.OCTAGONAL,
        needsAccountIdHint = true,
        installTip = "Seri HarmonyOS penuh biasanya memakai mode paket utuh (otomatis dipilih oleh aplikasi)."
    ),
    FIT_5_PRO(
        label = "Watch Fit 5 / Fit 5 Pro",
        shortLabel = "Fit 5 Pro",
        family = WatchFamily.FIT,
        widthPx = 408,
        heightPx = 480,
        screenCode = "HWHD13",
        screenShape = ScreenShape.ROUNDED_SQUARE,
        bezelStyle = BezelStyle.RECT_ALUMINUM,
        needsAccountIdHint = true,
        installTip = "Layar kotak 408×480 (asumsi seri Fit terbaru, belum teruji di jam fisik). Isi Account ID (15–20 digit) dan laporkan hasilnya.",
        supportLevel = SupportLevel.UNTESTED
    ),
    FIT_3_4(
        label = "Watch Fit 3 / Fit 4",
        shortLabel = "Fit 3/4",
        family = WatchFamily.FIT,
        widthPx = 408,
        heightPx = 480,
        screenCode = "HWHD13",
        screenShape = ScreenShape.ROUNDED_SQUARE,
        bezelStyle = BezelStyle.RECT_ALUMINUM,
        needsAccountIdHint = true,
        installTip = "Layar kotak 408×480 (HWHD13). Tutup Huawei Health & masukkan Account ID bila diminta jam."
    ),
    FIT_2(
        label = "Watch Fit 2",
        shortLabel = "Fit 2",
        family = WatchFamily.FIT,
        widthPx = 336,
        heightPx = 480,
        screenCode = "HWHD11",
        screenShape = ScreenShape.ROUNDED_SQUARE,
        bezelStyle = BezelStyle.RECT_ALUMINUM,
        needsAccountIdHint = false,
        installTip = "Layar persegi panjang 336×480 (HWHD11)."
    ),
    FIT_1(
        label = "Watch Fit / Fit SE",
        shortLabel = "Fit 1",
        family = WatchFamily.FIT,
        widthPx = 280,
        heightPx = 456,
        screenCode = "HWHD06",
        screenShape = ScreenShape.BAND_CAPSULE,
        bezelStyle = BezelStyle.BAND_SLIM,
        needsAccountIdHint = false,
        installTip = "Layar persegi panjang 280×456 (HWHD06)."
    ),
    BAND_11_SERIES(
        label = "Huawei Band 11 / 11 Pro",
        shortLabel = "Band 11",
        family = WatchFamily.BAND,
        widthPx = 286,
        heightPx = 482,
        screenCode = "HWHD14",
        screenShape = ScreenShape.BAND_CAPSULE,
        bezelStyle = BezelStyle.BAND_SLIM,
        needsAccountIdHint = true,
        installTip = "Layar 286×482 (HWHD14). Isi Huawei Account ID (15–20 digit) agar tidak muncul error 100004."
    ),
    BAND_SERIES(
        label = "Huawei Band 6 / 7 / 8 / 9 / 10",
        shortLabel = "Band 6–10",
        family = WatchFamily.BAND,
        widthPx = 194,
        heightPx = 368,
        screenCode = "HWHD07",
        screenShape = ScreenShape.BAND_CAPSULE,
        bezelStyle = BezelStyle.BAND_SLIM,
        needsAccountIdHint = true,
        installTip = "Layar 194×368 (HWHD07). Untuk Band 9/10, isi Huawei Account ID agar tidak muncul error 100004."
    );

    /** Backward-compatible single dimension helper used by square preview renderers. */
    val resolutionPx: Int get() = maxOf(widthPx, heightPx)
    val resolutionLabel: String get() = "${widthPx}×${heightPx}"

    val installTipEn: String
        get() = when (this) {
            GT_7 -> "Round 466×466 screen (assumed GT-class resolution, not yet tested on a physical watch). Enter your Account ID (15–20 digits) and share logs if pairing fails."
            GT_6 -> "Round 466×466 screen (all GT 6 sizes). New model: not yet tested on a physical watch by the developer; enter your Account ID and report the result."
            GT_5_PRO -> "Force-stop Huawei Health before connecting. If upload fails, enter your Huawei Account ID (15–20 digits) and pair again."
            GT_4 -> "Round 466×466 screen. Entering your Huawei Account ID is strongly recommended so the watch does not reject installs."
            GT_3 -> "Round 466×466 screen. Usually installs right after Bluetooth pairing, no factory reset needed."
            GT_2 -> "Round 454×454 screen. Use a GT 2-specific .hwt file (HWHD02) so nothing is cropped."
            GT_2_42 -> "Round 390×390 screen (HWHD01)."
            WATCH_SERIES -> "Full HarmonyOS series usually use whole-package mode (selected automatically by the app)."
            FIT_5_PRO -> "Square 408×480 screen (assumed Fit-class resolution, not yet tested on a physical watch). Enter your Account ID (15–20 digits) and report the result."
            FIT_3_4 -> "Square 408×480 screen (HWHD13). Close Huawei Health and enter your Account ID if the watch asks."
            FIT_2 -> "Rectangular 336×480 screen (HWHD11)."
            FIT_1 -> "Rectangular 280×456 screen (HWHD06)."
            BAND_11_SERIES -> "286×482 screen (HWHD14). Enter your Huawei Account ID (15–20 digits) to avoid error 100004."
            BAND_SERIES -> "194×368 screen (HWHD07). For Band 9/10, enter your Huawei Account ID to avoid error 100004."
        }

    fun installTipFor(langCode: String): String = if (langCode == "en") installTipEn else installTip

    companion object {
        fun fromScreenCodeOrNull(code: String): WatchModel? {
            val normalized = code.trim().uppercase()
            if (normalized.isEmpty()) return null
            return when {
                normalized.contains("HWHD14") ||
                    (normalized.contains("286") && normalized.contains("482")) -> BAND_11_SERIES
                normalized.contains("HWHD07") || normalized.contains("HNHD02") ||
                    (normalized.contains("194") && normalized.contains("368")) -> BAND_SERIES
                normalized.contains("HWHD13") ||
                    (normalized.contains("408") && normalized.contains("480")) -> FIT_3_4
                normalized.contains("HWHD11") ||
                    (normalized.contains("336") && normalized.contains("480")) -> FIT_2
                normalized.contains("HWHD06") ||
                    (normalized.contains("280") && normalized.contains("456")) -> FIT_1
                normalized.contains("HWHD01") || normalized.contains("390") -> GT_2_42
                normalized.contains("HWHD02") || normalized.contains("HNHD04") || normalized.contains("454") -> GT_2
                normalized.contains("HWHD09") || normalized.contains("HNHD01") || normalized.contains("466") -> GT_5_PRO // grup layar 466x466 (GT 3/4/5/6); GT 5 wakil teruji, bukan klaim model persis
                else -> null
            }
        }

        /**
         * Legacy fallback ONLY for internal resolution guessing of imported files.
         * UI must use fromScreenCodeOrNull and show "model belum dikenal" +
         * manual model picker instead of silently assuming GT 4.
         */
        fun fromScreenCode(code: String): WatchModel = fromScreenCodeOrNull(code) ?: GT_5_PRO
        fun isKnownScreenCode(code: String): Boolean = fromScreenCodeOrNull(code) != null

        /**
         * Model wakil untuk resolusi layar perangkat yang benar-benar
         * terhubung (dibaca dari DeviceParams saat connect). Prioritas
         * eksplisit agar grup 466×466 selalu GT 5 (wakil teruji), bukan
         * GT 6, dan 194×368 selalu Band. Null bila resolusi tidak dikenal
         * — UI wajib menampilkan nama perangkat + resolusi terbaca,
         * bukan menebak model.
         */
        fun fromResolutionOrNull(widthPx: Int, heightPx: Int): WatchModel? {
            if (widthPx <= 0 || heightPx <= 0) return null
            val priority = listOf(
                GT_5_PRO, BAND_SERIES, FIT_3_4, FIT_2, FIT_1,
                BAND_11_SERIES, GT_2, GT_2_42
            )
            return priority.firstOrNull {
                WatchCompatibility.sameResolution(it.widthPx, it.heightPx, widthPx, heightPx)
            }
        }
    }
}

data class CompatibilityResult(
    val isCompatible: Boolean,
    val isUnknownScreen: Boolean = false,
    val reason: String,
    val reasonEn: String = reason,
    val faceShape: ScreenShape,
    val faceResolutionLabel: String,
    val targetShape: ScreenShape,
    val targetResolutionLabel: String
)

fun CompatibilityResult.reasonFor(langCode: String): String =
    if (langCode == "en") reasonEn else reason

/**
 * Perangkat efektif untuk header/filter/penanda kecocokan: perangkat
 * terhubung selalu menang atas pilihan manual. Bila belum terhubung,
 * [isConnected] false dan model = pilihan manual terakhir (UI wajib
 * melabelinya sebagai pilihan, bukan perangkat terhubung). Bila
 * terhubung tetapi resolusi tidak dikenal, [model] null dan UI
 * menampilkan [deviceName] + resolusi terbaca tanpa menebak model.
 */
data class EffectiveDevice(
    val isConnected: Boolean,
    val deviceName: String?,
    val model: WatchModel?,
    val widthPx: Int,
    val heightPx: Int,
    val shape: ScreenShape
) {
    val resolutionLabel: String get() = "${widthPx}×${heightPx}"
    val isKnownModel: Boolean get() = model != null
}

object DeviceDetection {
    fun resolve(
        isConnected: Boolean,
        deviceName: String?,
        deviceWidthPx: Int?,
        deviceHeightPx: Int?,
        manualModel: WatchModel
    ): EffectiveDevice {
        if (isConnected && deviceWidthPx != null && deviceHeightPx != null &&
            deviceWidthPx > 0 && deviceHeightPx > 0
        ) {
            val model = WatchModel.fromResolutionOrNull(deviceWidthPx, deviceHeightPx)
            // Normalisasi orientasi ke profil model (Band 194×368, bukan 368×194).
            val w = model?.widthPx ?: deviceWidthPx
            val h = model?.heightPx ?: deviceHeightPx
            return EffectiveDevice(
                isConnected = true,
                deviceName = deviceName,
                model = model,
                widthPx = w,
                heightPx = h,
                shape = model?.screenShape ?: WatchCompatibility.inferShape(w, h)
            )
        }
        if (isConnected) {
            // Terhubung tetapi resolusi belum terbaca: jangan tampilkan
            // profil manual seolah-olah perangkat ini; pakai nama saja
            // dengan resolusi manual hanya sebagai placeholder dimensi
            // dan model null agar UI tidak mengklaim model.
            return EffectiveDevice(
                isConnected = true,
                deviceName = deviceName,
                model = null,
                widthPx = manualModel.widthPx,
                heightPx = manualModel.heightPx,
                shape = manualModel.screenShape
            )
        }
        return EffectiveDevice(
            isConnected = false,
            deviceName = null,
            model = manualModel,
            widthPx = manualModel.widthPx,
            heightPx = manualModel.heightPx,
            shape = manualModel.screenShape
        )
    }
}

/**
 * Single source of truth for watchface shape & resolution compatibility across:
 * - import preview dialog
 * - Collection / Online Store cards & filters
 * - Home wizard install button
 * - final pre-upload guard against the real connected watch's screen dimensions
 */
object WatchCompatibility {

    private fun sortedPair(w: Int, h: Int): Pair<Int, Int> = minOf(w, h) to maxOf(w, h)

    fun sameResolution(w1: Int, h1: Int, w2: Int, h2: Int): Boolean =
        sortedPair(w1, h1) == sortedPair(w2, h2)

    fun inferShape(w: Int, h: Int): ScreenShape {
        val (small, large) = sortedPair(w, h)
        if (small == large) return ScreenShape.ROUND
        val ratio = large.toFloat() / small.toFloat().coerceAtLeast(1f)
        return if (ratio >= 1.55f) ScreenShape.BAND_CAPSULE else ScreenShape.ROUNDED_SQUARE
    }

    fun checkAgainstModel(
        screenCode: String,
        fallbackModel: WatchModel,
        targetModel: WatchModel
    ): CompatibilityResult {
        val knownFaceModel = WatchModel.fromScreenCodeOrNull(screenCode)
        val faceModel = knownFaceModel ?: fallbackModel
        val unknown = knownFaceModel == null && screenCode.isNotBlank() &&
            !screenCode.equals(fallbackModel.screenCode, ignoreCase = true)

        if (unknown) {
            return CompatibilityResult(
                isCompatible = false,
                isUnknownScreen = true,
                reason = "Kode layar '$screenCode' tidak dikenali untuk ${targetModel.shortLabel} (${targetModel.screenShape.label} ${targetModel.resolutionLabel}).",
                reasonEn = "Screen code '$screenCode' is not recognized for ${targetModel.shortLabel} (${targetModel.screenShape.labelEn} ${targetModel.resolutionLabel}).",
                faceShape = faceModel.screenShape,
                faceResolutionLabel = screenCode,
                targetShape = targetModel.screenShape,
                targetResolutionLabel = targetModel.resolutionLabel
            )
        }

        val shapeMatches = faceModel.screenShape == targetModel.screenShape
        val resMatches = sameResolution(faceModel.widthPx, faceModel.heightPx, targetModel.widthPx, targetModel.heightPx)

        return if (shapeMatches && resMatches) {
            CompatibilityResult(
                isCompatible = true,
                reason = "Cocok • ${targetModel.screenShape.label} ${targetModel.resolutionLabel}",
                reasonEn = "Fits • ${targetModel.screenShape.labelEn} ${targetModel.resolutionLabel}",
                faceShape = faceModel.screenShape,
                faceResolutionLabel = faceModel.resolutionLabel,
                targetShape = targetModel.screenShape,
                targetResolutionLabel = targetModel.resolutionLabel
            )
        } else if (!shapeMatches) {
            CompatibilityResult(
                isCompatible = false,
                reason = "Beda bentuk layar: file ${faceModel.screenShape.label} (${faceModel.resolutionLabel}) ≠ ${targetModel.shortLabel} ${targetModel.screenShape.label} (${targetModel.resolutionLabel}).",
                reasonEn = "Different screen shape: file is ${faceModel.screenShape.labelEn} (${faceModel.resolutionLabel}) ≠ ${targetModel.shortLabel} ${targetModel.screenShape.labelEn} (${targetModel.resolutionLabel}).",
                faceShape = faceModel.screenShape,
                faceResolutionLabel = faceModel.resolutionLabel,
                targetShape = targetModel.screenShape,
                targetResolutionLabel = targetModel.resolutionLabel
            )
        } else {
            CompatibilityResult(
                isCompatible = false,
                reason = "Beda resolusi: file ${faceModel.resolutionLabel} ≠ ${targetModel.shortLabel} (${targetModel.resolutionLabel}).",
                reasonEn = "Different resolution: file is ${faceModel.resolutionLabel} ≠ ${targetModel.shortLabel} (${targetModel.resolutionLabel}).",
                faceShape = faceModel.screenShape,
                faceResolutionLabel = faceModel.resolutionLabel,
                targetShape = targetModel.screenShape,
                targetResolutionLabel = targetModel.resolutionLabel
            )
        }
    }

    fun checkAgainstDevice(
        screenCode: String,
        fallbackModel: WatchModel,
        targetModel: WatchModel,
        deviceWidthPx: Int?,
        deviceHeightPx: Int?
    ): CompatibilityResult {
        if (deviceWidthPx == null || deviceHeightPx == null || deviceWidthPx <= 0 || deviceHeightPx <= 0) {
            return checkAgainstModel(screenCode, fallbackModel, targetModel)
        }
        val knownFaceModel = WatchModel.fromScreenCodeOrNull(screenCode)
        val faceModel = knownFaceModel ?: fallbackModel
        val (dw, dh) = sortedPair(deviceWidthPx, deviceHeightPx)
        val deviceShape = inferShape(dw, dh)
        val deviceLabel = "${dw}×${dh}"

        val resMatches = sameResolution(faceModel.widthPx, faceModel.heightPx, dw, dh)
        val shapeMatches = faceModel.screenShape == deviceShape

        return if (knownFaceModel == null && screenCode.isNotBlank() &&
            !screenCode.equals(fallbackModel.screenCode, ignoreCase = true)
        ) {
            CompatibilityResult(
                isCompatible = false,
                isUnknownScreen = true,
                reason = "Kode layar '$screenCode' tidak cocok / tidak dikenali untuk jam yang terhubung (${deviceShape.label} $deviceLabel).",
                reasonEn = "Screen code '$screenCode' does not match / is not recognized for the connected watch (${deviceShape.labelEn} $deviceLabel).",
                faceShape = faceModel.screenShape,
                faceResolutionLabel = screenCode,
                targetShape = deviceShape,
                targetResolutionLabel = deviceLabel
            )
        } else if (resMatches && shapeMatches) {
            CompatibilityResult(
                isCompatible = true,
                reason = "Cocok dengan jam (${deviceShape.label} $deviceLabel)",
                reasonEn = "Fits the watch (${deviceShape.labelEn} $deviceLabel)",
                faceShape = faceModel.screenShape,
                faceResolutionLabel = faceModel.resolutionLabel,
                targetShape = deviceShape,
                targetResolutionLabel = deviceLabel
            )
        } else if (!shapeMatches) {
            CompatibilityResult(
                isCompatible = false,
                reason = "Diblokir: file ${faceModel.screenShape.label} (${faceModel.resolutionLabel}) ≠ jam yang terhubung ${deviceShape.label} ($deviceLabel).",
                reasonEn = "Blocked: file is ${faceModel.screenShape.labelEn} (${faceModel.resolutionLabel}) ≠ connected watch ${deviceShape.labelEn} ($deviceLabel).",
                faceShape = faceModel.screenShape,
                faceResolutionLabel = faceModel.resolutionLabel,
                targetShape = deviceShape,
                targetResolutionLabel = deviceLabel
            )
        } else {
            CompatibilityResult(
                isCompatible = false,
                reason = "Diblokir: resolusi file ${faceModel.resolutionLabel} ≠ jam yang terhubung $deviceLabel.",
                reasonEn = "Blocked: file resolution ${faceModel.resolutionLabel} ≠ connected watch $deviceLabel.",
                faceShape = faceModel.screenShape,
                faceResolutionLabel = faceModel.resolutionLabel,
                targetShape = deviceShape,
                targetResolutionLabel = deviceLabel
            )
        }
    }
}

enum class DialStyle(val label: String, val labelEn: String) {
    DIGITAL_MINIMAL("Digital Simpel", "Simple Digital"),
    ANALOG_CLASSIC("Analog Klasik", "Classic Analog"),
    HYBRID_SPORT("Hybrid Sport", "Hybrid Sport"),
    CHRONO_TACTICAL("Chrono Taktis", "Tactical Chrono");

    fun labelFor(langCode: String): String = if (langCode == "en") labelEn else label
}

enum class WatchComplication(val label: String, val labelEn: String, val sampleValue: String) {
    STEPS("Langkah", "Steps", "8.420"),
    HEART_RATE("Detak", "Heart rate", "72 bpm"),
    BATTERY("Baterai", "Battery", "86%"),
    DATE("Tanggal", "Date", "SEN 28"),
    WEATHER("Cuaca", "Weather", "29°C"),
    CALORIES("Kalori", "Calories", "418 kcal");

    fun labelFor(langCode: String): String = if (langCode == "en") labelEn else label
}

enum class WatchfaceSourceType(val label: String, val labelEn: String) {
    BUILT_IN("Bawaan", "Built-in"),
    LOCAL_UPLOAD("Upload", "Upload"),
    SHARED("Share", "Shared"),
    STORE("Store", "Store"),
    EDITED("Editan", "Edited");

    fun labelFor(langCode: String): String = if (langCode == "en") labelEn else label
}

enum class BackgroundPreset(
    val label: String,
    val startColorHex: Long,
    val endColorHex: Long
) {
    OBSIDIAN("Obsidian", 0xFF0B0F17, 0xFF1A2230),
    DEEP_TEAL("Deep Teal", 0xFF062026, 0xFF0F3D46),
    CARBON_AMBER("Amber", 0xFF14110D, 0xFF312413),
    MIDNIGHT_BLUE("Midnight", 0xFF091224, 0xFF162C54),
    TITANIUM_SLATE("Titanium", 0xFF151920, 0xFF2B3442),
    CRIMSON_NIGHT("Crimson", 0xFF1A0D12, 0xFF381622),
    FOREST_EMERALD("Emerald", 0xFF06150E, 0xFF123524),
    ROYAL_VIOLET("Violet", 0xFF120A24, 0xFF2B1B52),
    SUNSET_CORAL("Sunset", 0xFF1C0E12, 0xFF4A2130),
    OCEAN_DEPTH("Ocean", 0xFF04121F, 0xFF0B3552),
    GRAPHITE_GOLD("Graphite Gold", 0xFF111111, 0xFF2E2A20),
    ARCTIC_MIST("Arctic", 0xFF0D1620, 0xFF274156)
}

enum class DigitFontStyle(val label: String) {
    MODERN("Modern"),
    ROUNDED("Rounded"),
    MONO("Mono"),
    SERIF("Serif"),
    CONDENSED("Condensed"),
    LIGHT("Light")
}

enum class HandStyle(val label: String, val labelEn: String) {
    CLASSIC("Klasik", "Classic"),
    SPORT("Sport", "Sport"),
    MINIMAL("Minimal", "Minimal"),
    DAUPHINE("Dauphine", "Dauphine");

    fun labelFor(langCode: String): String = if (langCode == "en") labelEn else label
}

data class HwtMetadata(
    val title: String = "Horizon",
    val titleCn: String = "Horizon",
    val author: String = "Saya",
    val designer: String = "GT FaceLab",
    val version: String = "1.0.0",
    val screen: String = "HWHD09",
    val briefInfo: String = "Watchface kustom untuk jam & band Huawei",
    val font: String = "Default"
)

data class WatchfaceDesign(
    val dialStyle: DialStyle = DialStyle.DIGITAL_MINIMAL,
    val backgroundPreset: BackgroundPreset = BackgroundPreset.DEEP_TEAL,
    val accentColorHex: Long = 0xFF2DD4BF,
    val secondaryColorHex: Long = 0xFFF59E0B,
    val textColorHex: Long = 0xFFF8FAFC,
    val showTicks: Boolean = true,
    val showSecondHand: Boolean = true,
    /** Detik menyapu smooth (eksperimental): preview menyapu; .hwt tetap value_type 154
     *  karena format/firmware GT/Band tidak punya mekanisme smooth terbukti (render 1 fps). */
    val smoothSecondHand: Boolean = false,
    val showAodRing: Boolean = true,
    val showTitle: Boolean = false,
    val showComplicationPills: Boolean = true,
    val timeOffsetY: Float = 0f,
    val timeScale: Float = 1f,
    val vignetteStrength: Float = 0.45f,
    val customBackgroundPath: String? = null,
    val digitFontStyle: DigitFontStyle = DigitFontStyle.MODERN,
    val handStyle: HandStyle = HandStyle.CLASSIC,
    val complicationColorHex: Long = 0xFFF8FAFC,
    val photoZoom: Float = 1f,
    val photoOffsetX: Float = 0f,
    val photoOffsetY: Float = 0f,
    /** Nama file font kustom di filesDir/fonts (impor pengguna), null = font sistem. */
    val customFontFileName: String? = null,
    val enabledComplications: Set<WatchComplication> = setOf(
        WatchComplication.STEPS,
        WatchComplication.HEART_RATE,
        WatchComplication.BATTERY,
        WatchComplication.DATE
    )
)

data class WatchfaceItem(
    val id: String,
    val fileName: String,
    val filePath: String,
    val fileSizeBytes: Long,
    val metadata: HwtMetadata,
    val targetModel: WatchModel,
    val sourceType: WatchfaceSourceType,
    val sourceLabel: String,
    val design: WatchfaceDesign,
    val addedAtMillis: Long,
    val previewImagePath: String? = null,
    val isFavorite: Boolean = false
)

data class HwtEntryInfo(
    val path: String,
    val compressedSize: Long,
    val uncompressedSize: Long,
    val isDirectory: Boolean
)

data class HwtInspectionResult(
    val isValidZip: Boolean,
    val hasDescriptionXml: Boolean,
    val hasWatchfaceBinary: Boolean,
    val hasPreviewCover: Boolean,
    val metadata: HwtMetadata,
    val rawDescriptionXml: String,
    val entries: List<HwtEntryInfo>,
    val detectedModel: WatchModel,
    val totalUncompressedBytes: Long,
    val issues: List<String>,
    val innerWatchfaceIsZip: Boolean = false,
    val innerConfigPreview: String = ""
)

data class CatalogEntry(
    val id: String,
    val title: String,
    val author: String,
    val version: String,
    val screen: String,
    val models: List<String> = emptyList(),
    val category: String = "Umum",
    val sizeBytes: Long = 0L,
    val previewUrl: String? = null,
    val downloadUrl: String,
    val description: String = "",
    val tags: List<String> = emptyList(),
    val sha256: String? = null,
    val hasAod: Boolean = false
)

data class CatalogFeed(
    val name: String,
    val updatedAt: String,
    val sourceUrl: String,
    val items: List<CatalogEntry>
)

data class InstallRecord(
    val id: String,
    val watchfaceId: String,
    val title: String,
    val fileName: String,
    val modelLabel: String,
    val method: String,
    val timestampMillis: Long,
    val status: String
)

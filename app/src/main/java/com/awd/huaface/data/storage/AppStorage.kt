package com.awd.huaface.data.storage

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import com.awd.huaface.data.hwt.HwtArchiveEngine
import com.awd.huaface.data.hwt.WatchfaceBitmapRenderer
import com.awd.huaface.data.model.BackgroundPreset
import com.awd.huaface.data.model.DialStyle
import com.awd.huaface.data.model.DigitFontStyle
import com.awd.huaface.data.model.HandStyle
import com.awd.huaface.data.model.HwtMetadata
import com.awd.huaface.data.model.InstallRecord
import com.awd.huaface.data.model.WatchComplication
import com.awd.huaface.data.model.WatchModel
import com.awd.huaface.data.model.WatchfaceDesign
import com.awd.huaface.data.model.WatchfaceItem
import com.awd.huaface.data.model.WatchfaceSourceType
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

data class CompanionAppStatus(
    val packageName: String,
    val label: String,
    val isInstalled: Boolean,
    val roleDescription: String
)

/**
 * Local persistence layer for watchface collection, catalog URL & cache,
 * installation history, and Bluetooth companion detection.
 */
class AppStorage(private val context: Context) {

    private val prefs = context.getSharedPreferences("gt_facelab_prefs", Context.MODE_PRIVATE)
    val watchfacesDir = File(context.filesDir, "watchfaces").apply { mkdirs() }
    val previewsDir = File(context.filesDir, "previews").apply { mkdirs() }
    val catalogCacheDir = File(context.cacheDir, "catalog_previews").apply { mkdirs() }
    val backgroundsDir = File(context.filesDir, "backgrounds").apply { mkdirs() }
    val exportsDir = File(context.filesDir, "exports").apply { mkdirs() }

    private val libraryFile = File(context.filesDir, "library.json")
    private val historyFile = File(context.filesDir, "install_history.json")

    private companion object {
        /** Bump to regenerate the built-in catalog on existing installs. */
        const val BUILT_IN_FORMAT_VERSION = 6
    }

    fun getCatalogUrl(): String = prefs.getString("catalog_url", "").orEmpty()

    fun setCatalogUrl(url: String) {
        prefs.edit().putString("catalog_url", url.trim()).apply()
    }

    /** Snapshot JSON of favorite DialSwap faces (see DialSwapClient.serializeFaces). */
    fun getDialSwapFavoritesJson(): String =
        prefs.getString("dialswap_favorites_json", "").orEmpty()

    fun setDialSwapFavoritesJson(json: String) {
        prefs.edit().putString("dialswap_favorites_json", json).apply()
    }

    fun getSelectedModel(): WatchModel {
        val raw = prefs.getString("selected_model", WatchModel.GT_5_PRO.name) ?: WatchModel.GT_5_PRO.name
        return WatchModel.entries.firstOrNull { it.name == raw } ?: WatchModel.GT_5_PRO
    }

    fun setSelectedModel(model: WatchModel) {
        prefs.edit().putString("selected_model", model.name).apply()
    }

    fun isDarkTheme(): Boolean = prefs.getBoolean("dark_theme", true)

    fun setDarkTheme(enabled: Boolean) {
        prefs.edit().putBoolean("dark_theme", enabled).apply()
    }

    fun getLanguageCode(): String = prefs.getString("app_language", "id") ?: "id"

    fun setLanguageCode(code: String) {
        prefs.edit().putString("app_language", code.trim().lowercase()).apply()
    }

    fun hasCompletedOnboarding(): Boolean = prefs.getBoolean("onboarding_completed", false)

    fun setOnboardingCompleted(completed: Boolean) {
        prefs.edit().putBoolean("onboarding_completed", completed).apply()
    }

    /**
     * Built-in catalog, generated locally from presets (compiled .hwt per template).
     * Format v6 ships 20 original variants across 466×466 (GT 6/GT 5/GT 4/Watch),
     * 454×454 (GT 2), 390×390 (GT 2 42mm), 408×480 (Fit 3/4), 336×480 (Fit 2),
     * and 194×368 (Band 6–10), including four Indonesian-inspired originals
     * (Batik Mega Mendung, Alam Nusantara, Senja Jakarta, Garuda Emas) built
     * from the existing presets/colors/complications/fonts/hands. Upgrading
     * replaces only BUILT_IN items: user watchfaces are kept untouched and
     * favorite status is carried over by title.
     */
    fun ensureDefaultWatchfaces(): List<WatchfaceItem> {
        val currentVersion = prefs.getInt("built_in_format_version", 1)
        val existing = loadWatchfaces()
        if (existing.isNotEmpty() && currentVersion >= BUILT_IN_FORMAT_VERSION) return existing

        val userWatchfaces = existing.filter { it.sourceType != WatchfaceSourceType.BUILT_IN }
        // Preserve favorites from the previous built-in set (matched by title).
        val previousFavorites = existing
            .filter { it.isFavorite }
            .map { it.metadata.title.trim().lowercase() }
            .toSet()
        existing.filter { it.sourceType == WatchfaceSourceType.BUILT_IN }.forEach { old ->
            File(old.filePath).delete()
            old.previewImagePath?.let { File(it).delete() }
        }
        val isFreshInstall = existing.isEmpty()

        val generated = builtInTemplates().mapIndexedNotNull { idx, (meta, model, design) ->
            try {
                val fileName = HwtArchiveEngine.copyAndSanitizeFileName(meta.title, "bawaan_$idx")
                val outFile = File(watchfacesDir, fileName)
                // Preview capped at 466px long edge + 240px icon: enough for cards
                // and the .hwt cover without slowing first-launch generation.
                val coverBytes = WatchfaceBitmapRenderer.renderPreviewJpeg(
                    design, meta, model, minOf(model.resolutionPx, 466)
                )
                val iconBytes = WatchfaceBitmapRenderer.renderPreviewJpeg(design, meta, model, 240)
                val compiledBin = WatchfaceBitmapRenderer.compileWatchfaceBinary(design, meta, model)
                HwtArchiveEngine.createWatchfaceArchive(
                    outputFile = outFile,
                    metadata = meta,
                    design = design,
                    targetModel = model,
                    coverJpegBytes = coverBytes,
                    iconJpegBytes = iconBytes,
                    compiledBinaryBytes = compiledBin
                )
                val previewFile = File(previewsDir, "${outFile.nameWithoutExtension}.jpg")
                previewFile.writeBytes(coverBytes)

                WatchfaceItem(
                    id = UUID.randomUUID().toString(),
                    fileName = fileName,
                    filePath = outFile.absolutePath,
                    fileSizeBytes = outFile.length(),
                    metadata = meta,
                    targetModel = model,
                    sourceType = WatchfaceSourceType.BUILT_IN,
                    sourceLabel = "Katalog Bawaan HuaFace",
                    design = design,
                    addedAtMillis = System.currentTimeMillis() - (idx * 60_000L),
                    previewImagePath = previewFile.absolutePath,
                    isFavorite = meta.title.trim().lowercase() in previousFavorites ||
                        (isFreshInstall && idx == 0)
                )
            } catch (_: Exception) {
                // One broken template must not block the rest of the catalog.
                null
            }
        }
        val combined = userWatchfaces + generated
        saveWatchfaces(combined)
        if (generated.isNotEmpty()) {
            prefs.edit().putInt("built_in_format_version", BUILT_IN_FORMAT_VERSION).apply()
        }
        return combined
    }

    private fun builtInTemplates(): List<Triple<HwtMetadata, WatchModel, WatchfaceDesign>> {
        fun template(
            title: String,
            model: WatchModel,
            briefInfo: String,
            design: WatchfaceDesign
        ): Triple<HwtMetadata, WatchModel, WatchfaceDesign> = Triple(
            HwtMetadata(
                title = title,
                author = "HuaFace Studio",
                designer = "HuaFace Studio",
                version = "1.0.0",
                screen = model.screenCode,
                briefInfo = briefInfo
            ),
            model,
            design
        )

        return listOf(
            // ---- 466×466: Watch GT 5 / GT 4 / Watch series ----
            template(
                "GT Horizon Teal", WatchModel.GT_5_PRO,
                "Hybrid sport teal 466×466 untuk Watch GT 3 / GT 4 / GT 5: langkah, detak, cuaca, baterai.",
                WatchfaceDesign(
                    dialStyle = DialStyle.HYBRID_SPORT,
                    backgroundPreset = BackgroundPreset.DEEP_TEAL,
                    accentColorHex = 0xFF2DD4BF,
                    secondaryColorHex = 0xFFF59E0B,
                    complicationColorHex = 0xFF99F6E4,
                    digitFontStyle = DigitFontStyle.MODERN,
                    handStyle = HandStyle.SPORT,
                    enabledComplications = setOf(
                        WatchComplication.DATE, WatchComplication.STEPS,
                        WatchComplication.HEART_RATE, WatchComplication.WEATHER,
                        WatchComplication.BATTERY
                    )
                )
            ),
            template(
                "Chrono Amber Pro", WatchModel.GT_4,
                "Analog kronograf taktis amber 466×466 untuk Watch GT 4 / GT 5, jarum dauphine.",
                WatchfaceDesign(
                    dialStyle = DialStyle.CHRONO_TACTICAL,
                    backgroundPreset = BackgroundPreset.CARBON_AMBER,
                    accentColorHex = 0xFFF59E0B,
                    secondaryColorHex = 0xFF38BDF8,
                    complicationColorHex = 0xFFFDE68A,
                    digitFontStyle = DigitFontStyle.CONDENSED,
                    handStyle = HandStyle.DAUPHINE,
                    enabledComplications = setOf(
                        WatchComplication.DATE, WatchComplication.HEART_RATE,
                        WatchComplication.BATTERY
                    )
                )
            ),
            template(
                "Samudra Biru", WatchModel.WATCH_SERIES,
                "Digital minimal biru samudra 466×466 untuk Watch / Ultimate, fokus cuaca dan langkah.",
                WatchfaceDesign(
                    dialStyle = DialStyle.DIGITAL_MINIMAL,
                    backgroundPreset = BackgroundPreset.OCEAN_DEPTH,
                    accentColorHex = 0xFF38BDF8,
                    secondaryColorHex = 0xFF2DD4BF,
                    textColorHex = 0xFFE0F2FE,
                    complicationColorHex = 0xFF7DD3FC,
                    digitFontStyle = DigitFontStyle.LIGHT,
                    handStyle = HandStyle.MINIMAL,
                    showSecondHand = false,
                    enabledComplications = setOf(
                        WatchComplication.DATE, WatchComplication.WEATHER,
                        WatchComplication.STEPS, WatchComplication.BATTERY
                    )
                )
            ),
            template(
                "Rimba Emerald", WatchModel.GT_5_PRO,
                "Analog klasik hijau rimba 466×466 untuk Watch GT 5, angka serif dan langkah harian.",
                WatchfaceDesign(
                    dialStyle = DialStyle.ANALOG_CLASSIC,
                    backgroundPreset = BackgroundPreset.FOREST_EMERALD,
                    accentColorHex = 0xFF34D399,
                    secondaryColorHex = 0xFFFBBF24,
                    complicationColorHex = 0xFFA7F3D0,
                    digitFontStyle = DigitFontStyle.SERIF,
                    handStyle = HandStyle.CLASSIC,
                    enabledComplications = setOf(
                        WatchComplication.DATE, WatchComplication.STEPS,
                        WatchComplication.CALORIES
                    )
                )
            ),
            template(
                "Senja Violet", WatchModel.GT_4,
                "Hybrid ungu senja 466×466 untuk Watch GT 4 / GT 5, digit rounded dan cuaca.",
                WatchfaceDesign(
                    dialStyle = DialStyle.HYBRID_SPORT,
                    backgroundPreset = BackgroundPreset.ROYAL_VIOLET,
                    accentColorHex = 0xFFA78BFA,
                    secondaryColorHex = 0xFFFB7185,
                    textColorHex = 0xFFF5F3FF,
                    complicationColorHex = 0xFFDDD6FE,
                    digitFontStyle = DigitFontStyle.ROUNDED,
                    handStyle = HandStyle.SPORT,
                    enabledComplications = setOf(
                        WatchComplication.DATE, WatchComplication.HEART_RATE,
                        WatchComplication.WEATHER, WatchComplication.BATTERY
                    )
                )
            ),
            template(
                "Grafit Emas Klasik", WatchModel.WATCH_SERIES,
                "Analog elegan grafit-emas 466×466 untuk Watch / Ultimate, jarum dauphine.",
                WatchfaceDesign(
                    dialStyle = DialStyle.ANALOG_CLASSIC,
                    backgroundPreset = BackgroundPreset.GRAPHITE_GOLD,
                    accentColorHex = 0xFFD4AF37,
                    secondaryColorHex = 0xFFF8FAFC,
                    textColorHex = 0xFFFEF3C7,
                    complicationColorHex = 0xFFFDE68A,
                    digitFontStyle = DigitFontStyle.SERIF,
                    handStyle = HandStyle.DAUPHINE,
                    enabledComplications = setOf(
                        WatchComplication.DATE, WatchComplication.BATTERY
                    )
                )
            ),
            // ---- Template orisinal terinspirasi Indonesia (466×466) ----
            template(
                "Batik Mega Mendung", WatchModel.GT_5_PRO,
                "Palet biru berlapis terinspirasi motif Mega Mendung Cirebon, analog klasik 466×466 untuk Watch GT 5: tanggal, langkah, cuaca.",
                WatchfaceDesign(
                    dialStyle = DialStyle.ANALOG_CLASSIC,
                    backgroundPreset = BackgroundPreset.OCEAN_DEPTH,
                    accentColorHex = 0xFF60A5FA,
                    secondaryColorHex = 0xFFBAE6FD,
                    textColorHex = 0xFFEFF6FF,
                    complicationColorHex = 0xFFBFDBFE,
                    digitFontStyle = DigitFontStyle.SERIF,
                    handStyle = HandStyle.CLASSIC,
                    enabledComplications = setOf(
                        WatchComplication.DATE, WatchComplication.STEPS,
                        WatchComplication.WEATHER
                    )
                )
            ),
            template(
                "Senja Jakarta", WatchModel.GT_6,
                "Gradasi jingga senja ibu kota, hybrid 466×466 untuk Watch GT 6 (belum teruji di jam fisik): cuaca, langkah, detak, baterai.",
                WatchfaceDesign(
                    dialStyle = DialStyle.HYBRID_SPORT,
                    backgroundPreset = BackgroundPreset.SUNSET_CORAL,
                    accentColorHex = 0xFFFB923C,
                    secondaryColorHex = 0xFFFDE68A,
                    textColorHex = 0xFFFFF7ED,
                    complicationColorHex = 0xFFFED7AA,
                    digitFontStyle = DigitFontStyle.ROUNDED,
                    handStyle = HandStyle.SPORT,
                    enabledComplications = setOf(
                        WatchComplication.DATE, WatchComplication.WEATHER,
                        WatchComplication.STEPS, WatchComplication.HEART_RATE,
                        WatchComplication.BATTERY
                    )
                )
            ),
            template(
                "Garuda Emas", WatchModel.GT_4,
                "Hitam-arang dengan aksen emas terinspirasi lambang Garuda, krono taktis 466×466 untuk Watch GT 4 / GT 5, jarum dauphine.",
                WatchfaceDesign(
                    dialStyle = DialStyle.CHRONO_TACTICAL,
                    backgroundPreset = BackgroundPreset.CARBON_AMBER,
                    accentColorHex = 0xFFD4AF37,
                    secondaryColorHex = 0xFFF59E0B,
                    textColorHex = 0xFFFEF3C7,
                    complicationColorHex = 0xFFFDE68A,
                    digitFontStyle = DigitFontStyle.CONDENSED,
                    handStyle = HandStyle.DAUPHINE,
                    enabledComplications = setOf(
                        WatchComplication.DATE, WatchComplication.HEART_RATE,
                        WatchComplication.BATTERY
                    )
                )
            ),
            // ---- 454×454: Watch GT 2 (46mm) ----
            template(
                "Obsidian Classic 454", WatchModel.GT_2,
                "Digital minimal kontras tinggi 454×454 khusus Huawei Watch GT 2 (46mm).",
                WatchfaceDesign(
                    dialStyle = DialStyle.DIGITAL_MINIMAL,
                    backgroundPreset = BackgroundPreset.OBSIDIAN,
                    accentColorHex = 0xFF38BDF8,
                    secondaryColorHex = 0xFF2DD4BF,
                    complicationColorHex = 0xFFBAE6FD,
                    digitFontStyle = DigitFontStyle.MONO,
                    handStyle = HandStyle.MINIMAL,
                    showSecondHand = false,
                    enabledComplications = setOf(
                        WatchComplication.DATE, WatchComplication.STEPS,
                        WatchComplication.BATTERY
                    )
                )
            ),
            template(
                "Arktik Mist 454", WatchModel.GT_2,
                "Hybrid sejuk arktik 454×454 untuk Watch GT 2 (46mm), lengkap dengan cuaca.",
                WatchfaceDesign(
                    dialStyle = DialStyle.HYBRID_SPORT,
                    backgroundPreset = BackgroundPreset.ARCTIC_MIST,
                    accentColorHex = 0xFF7DD3FC,
                    secondaryColorHex = 0xFFF0F9FF,
                    textColorHex = 0xFFF0F9FF,
                    complicationColorHex = 0xFFE0F2FE,
                    digitFontStyle = DigitFontStyle.MODERN,
                    handStyle = HandStyle.SPORT,
                    enabledComplications = setOf(
                        WatchComplication.DATE, WatchComplication.WEATHER,
                        WatchComplication.HEART_RATE, WatchComplication.BATTERY
                    )
                )
            ),
            // ---- 390×390: Watch GT 2 (42mm) ----
            template(
                "Titanium 42 Klasik", WatchModel.GT_2_42,
                "Analog titanium ramping 390×390 untuk Watch GT 2 (42mm), jarum minimal.",
                WatchfaceDesign(
                    dialStyle = DialStyle.ANALOG_CLASSIC,
                    backgroundPreset = BackgroundPreset.TITANIUM_SLATE,
                    accentColorHex = 0xFFCBD5E1,
                    secondaryColorHex = 0xFF38BDF8,
                    complicationColorHex = 0xFFE2E8F0,
                    digitFontStyle = DigitFontStyle.LIGHT,
                    handStyle = HandStyle.MINIMAL,
                    enabledComplications = setOf(
                        WatchComplication.DATE, WatchComplication.STEPS
                    )
                )
            ),
            template(
                "Crimson Pulse 42", WatchModel.GT_2_42,
                "Hybrid merah crimson 390×390 untuk Watch GT 2 (42mm), fokus detak dan langkah.",
                WatchfaceDesign(
                    dialStyle = DialStyle.HYBRID_SPORT,
                    backgroundPreset = BackgroundPreset.CRIMSON_NIGHT,
                    accentColorHex = 0xFFFB7185,
                    secondaryColorHex = 0xFFF59E0B,
                    textColorHex = 0xFFFFF1F2,
                    complicationColorHex = 0xFFFECDD3,
                    digitFontStyle = DigitFontStyle.CONDENSED,
                    handStyle = HandStyle.SPORT,
                    enabledComplications = setOf(
                        WatchComplication.DATE, WatchComplication.HEART_RATE,
                        WatchComplication.CALORIES, WatchComplication.BATTERY
                    )
                )
            ),
            // ---- 408×480: Watch Fit 3 / Fit 4 ----
            template(
                "Fit Neon Coral", WatchModel.FIT_3_4,
                "Digital coral cerah 408×480 untuk Watch Fit 3 / Fit 4, langkah dan cuaca di depan.",
                WatchfaceDesign(
                    dialStyle = DialStyle.DIGITAL_MINIMAL,
                    backgroundPreset = BackgroundPreset.SUNSET_CORAL,
                    accentColorHex = 0xFFFB923C,
                    secondaryColorHex = 0xFFFB7185,
                    textColorHex = 0xFFFFF7ED,
                    complicationColorHex = 0xFFFED7AA,
                    digitFontStyle = DigitFontStyle.ROUNDED,
                    handStyle = HandStyle.MINIMAL,
                    showTicks = false,
                    showSecondHand = false,
                    enabledComplications = setOf(
                        WatchComplication.DATE, WatchComplication.STEPS,
                        WatchComplication.HEART_RATE, WatchComplication.WEATHER
                    )
                )
            ),
            template(
                "Alam Nusantara", WatchModel.FIT_3_4,
                "Hijau hutan dan aksen kuning terinspirasi alam Nusantara, digital 408×480 untuk Watch Fit 3 / Fit 4: langkah, detak, cuaca.",
                WatchfaceDesign(
                    dialStyle = DialStyle.DIGITAL_MINIMAL,
                    backgroundPreset = BackgroundPreset.FOREST_EMERALD,
                    accentColorHex = 0xFF34D399,
                    secondaryColorHex = 0xFFFBBF24,
                    textColorHex = 0xFFECFDF5,
                    complicationColorHex = 0xFFA7F3D0,
                    digitFontStyle = DigitFontStyle.ROUNDED,
                    handStyle = HandStyle.MINIMAL,
                    showTicks = false,
                    showSecondHand = false,
                    enabledComplications = setOf(
                        WatchComplication.DATE, WatchComplication.STEPS,
                        WatchComplication.HEART_RATE, WatchComplication.CALORIES,
                        WatchComplication.WEATHER
                    )
                )
            ),
            template(
                "Fit Midnight Sport", WatchModel.FIT_3_4,
                "Hybrid biru tengah malam 408×480 untuk Watch Fit 3 / Fit 4, gaya sporty.",
                WatchfaceDesign(
                    dialStyle = DialStyle.HYBRID_SPORT,
                    backgroundPreset = BackgroundPreset.MIDNIGHT_BLUE,
                    accentColorHex = 0xFF60A5FA,
                    secondaryColorHex = 0xFF2DD4BF,
                    complicationColorHex = 0xFFBFDBFE,
                    digitFontStyle = DigitFontStyle.CONDENSED,
                    handStyle = HandStyle.SPORT,
                    enabledComplications = setOf(
                        WatchComplication.DATE, WatchComplication.STEPS,
                        WatchComplication.HEART_RATE, WatchComplication.BATTERY
                    )
                )
            ),
            // ---- 336×480: Watch Fit 2 ----
            template(
                "Fit2 Emerald Harian", WatchModel.FIT_2,
                "Digital emerald ringkas 336×480 untuk Watch Fit 2, untuk pemakaian harian.",
                WatchfaceDesign(
                    dialStyle = DialStyle.DIGITAL_MINIMAL,
                    backgroundPreset = BackgroundPreset.FOREST_EMERALD,
                    accentColorHex = 0xFF34D399,
                    secondaryColorHex = 0xFFFBBF24,
                    complicationColorHex = 0xFFA7F3D0,
                    digitFontStyle = DigitFontStyle.MODERN,
                    handStyle = HandStyle.MINIMAL,
                    showTicks = false,
                    showSecondHand = false,
                    enabledComplications = setOf(
                        WatchComplication.DATE, WatchComplication.STEPS,
                        WatchComplication.BATTERY
                    )
                )
            ),
            template(
                "Fit2 Amber Chrono", WatchModel.FIT_2,
                "Krono amber 336×480 untuk Watch Fit 2, jarum sport dan detak jantung.",
                WatchfaceDesign(
                    dialStyle = DialStyle.CHRONO_TACTICAL,
                    backgroundPreset = BackgroundPreset.CARBON_AMBER,
                    accentColorHex = 0xFFF59E0B,
                    secondaryColorHex = 0xFFFB923C,
                    complicationColorHex = 0xFFFDE68A,
                    digitFontStyle = DigitFontStyle.MONO,
                    handStyle = HandStyle.SPORT,
                    enabledComplications = setOf(
                        WatchComplication.DATE, WatchComplication.HEART_RATE,
                        WatchComplication.CALORIES
                    )
                )
            ),
            // ---- 194×368: Huawei Band 6–10 ----
            template(
                "Band Minimal Obsidian", WatchModel.BAND_SERIES,
                "Digital minimal obsidian 194×368 untuk Huawei Band 6 / 7 / 8 / 9 / 10.",
                WatchfaceDesign(
                    dialStyle = DialStyle.DIGITAL_MINIMAL,
                    backgroundPreset = BackgroundPreset.OBSIDIAN,
                    accentColorHex = 0xFF2DD4BF,
                    secondaryColorHex = 0xFFF8FAFC,
                    complicationColorHex = 0xFF99F6E4,
                    digitFontStyle = DigitFontStyle.MONO,
                    handStyle = HandStyle.MINIMAL,
                    showTicks = false,
                    showSecondHand = false,
                    enabledComplications = setOf(
                        WatchComplication.DATE, WatchComplication.STEPS,
                        WatchComplication.HEART_RATE, WatchComplication.BATTERY
                    )
                )
            ),
            template(
                "Band Violet Langkah", WatchModel.BAND_SERIES,
                "Hybrid violet 194×368 untuk Huawei Band 6–10, langkah dan cuaca.",
                WatchfaceDesign(
                    dialStyle = DialStyle.HYBRID_SPORT,
                    backgroundPreset = BackgroundPreset.ROYAL_VIOLET,
                    accentColorHex = 0xFFA78BFA,
                    secondaryColorHex = 0xFFFB7185,
                    textColorHex = 0xFFF5F3FF,
                    complicationColorHex = 0xFFDDD6FE,
                    digitFontStyle = DigitFontStyle.ROUNDED,
                    handStyle = HandStyle.SPORT,
                    showTicks = false,
                    showSecondHand = false,
                    enabledComplications = setOf(
                        WatchComplication.DATE, WatchComplication.STEPS,
                        WatchComplication.CALORIES, WatchComplication.WEATHER
                    )
                )
            )
        )
    }

    fun loadWatchfaces(): List<WatchfaceItem> {
        if (!libraryFile.exists()) return emptyList()
        return try {
            val arr = JSONArray(libraryFile.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val path = obj.optString("filePath")
                    if (path.isBlank() || !File(path).exists()) continue
                    add(parseWatchfaceJson(obj))
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun writeTextAtomic(file: File, content: String) {
        synchronized(this) {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(content)
            if (!tmp.renameTo(file)) {
                file.writeText(content)
                tmp.delete()
            }
        }
    }

    fun saveWatchfaces(items: List<WatchfaceItem>) {
        val arr = JSONArray()
        items.forEach { arr.put(watchfaceToJson(it)) }
        writeTextAtomic(libraryFile, arr.toString(2))
    }

    fun loadInstallHistory(): List<InstallRecord> {
        if (!historyFile.exists()) return emptyList()
        return try {
            val arr = JSONArray(historyFile.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        InstallRecord(
                            id = o.optString("id"),
                            watchfaceId = o.optString("watchfaceId"),
                            title = o.optString("title"),
                            fileName = o.optString("fileName"),
                            modelLabel = o.optString("modelLabel"),
                            method = o.optString("method"),
                            timestampMillis = o.optLong("timestampMillis"),
                            status = o.optString("status")
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveInstallHistory(history: List<InstallRecord>) {
        val arr = JSONArray()
        history.take(50).forEach { r ->
            arr.put(
                JSONObject().apply {
                    put("id", r.id)
                    put("watchfaceId", r.watchfaceId)
                    put("title", r.title)
                    put("fileName", r.fileName)
                    put("modelLabel", r.modelLabel)
                    put("method", r.method)
                    put("timestampMillis", r.timestampMillis)
                    put("status", r.status)
                }
            )
        }
        writeTextAtomic(historyFile, arr.toString(2))
    }

    fun importUriToDirectory(uri: Uri, targetDir: File, defaultExt: String = ".hwt"): Pair<File, String>? {
        return try {
            val displayName = resolveDisplayName(uri) ?: "imported_${System.currentTimeMillis()}$defaultExt"
            val safeName = if (defaultExt == ".hwt") {
                HwtArchiveEngine.copyAndSanitizeFileName(displayName, "imported")
            } else {
                displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            }
            targetDir.mkdirs()
            val outFile = File(targetDir, "${System.currentTimeMillis()}_$safeName")
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(outFile).use { output -> input.copyTo(output) }
            } ?: return null
            outFile to safeName
        } catch (_: Exception) {
            null
        }
    }

    private fun resolveDisplayName(uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                } ?: uri.lastPathSegment?.substringAfterLast('/')
        } catch (_: Exception) {
            uri.lastPathSegment?.substringAfterLast('/')
        }
    }

    fun detectCompanionApps(): List<CompanionAppStatus> {
        val candidates = listOf(
            Triple("com.huawei.health", "Huawei Health", "Aplikasi resmi Huawei (hentikan sementara agar Bluetooth tidak bentrok)")
        )
        return candidates.map { (pkg, label, role) ->
            val installed = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    context.packageManager.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    context.packageManager.getPackageInfo(pkg, 0)
                }
                true
            } catch (_: Exception) {
                false
            }
            CompanionAppStatus(pkg, label, installed, role)
        }
    }

    fun cacheSizeBytes(): Long {
        val dirs = listOf(exportsDir, previewsDir, catalogCacheDir)
        return dirs.sumOf { dir ->
            dir.listFiles()?.sumOf { it.length() } ?: 0L
        }
    }

    fun clearExportCache() {
        exportsDir.listFiles()?.forEach { it.delete() }
        catalogCacheDir.listFiles()?.forEach { it.delete() }
    }

    private fun watchfaceToJson(item: WatchfaceItem): JSONObject = JSONObject().apply {
        put("id", item.id)
        put("fileName", item.fileName)
        put("filePath", item.filePath)
        put("fileSizeBytes", item.fileSizeBytes)
        put("targetModel", item.targetModel.name)
        put("sourceType", item.sourceType.name)
        put("sourceLabel", item.sourceLabel)
        put("addedAtMillis", item.addedAtMillis)
        put("previewImagePath", item.previewImagePath ?: "")
        put("isFavorite", item.isFavorite)
        put("metadata", JSONObject().apply {
            put("title", item.metadata.title)
            put("titleCn", item.metadata.titleCn)
            put("author", item.metadata.author)
            put("designer", item.metadata.designer)
            put("version", item.metadata.version)
            put("screen", item.metadata.screen)
            put("briefInfo", item.metadata.briefInfo)
            put("font", item.metadata.font)
        })
        put("design", JSONObject().apply {
            put("dialStyle", item.design.dialStyle.name)
            put("backgroundPreset", item.design.backgroundPreset.name)
            put("accentColorHex", item.design.accentColorHex)
            put("secondaryColorHex", item.design.secondaryColorHex)
            put("textColorHex", item.design.textColorHex)
            put("showTicks", item.design.showTicks)
            put("showSecondHand", item.design.showSecondHand)
            put("smoothSecondHand", item.design.smoothSecondHand)
            put("showAodRing", item.design.showAodRing)
            put("showTitle", item.design.showTitle)
            put("showComplicationPills", item.design.showComplicationPills)
            put("timeOffsetY", item.design.timeOffsetY.toDouble())
            put("timeScale", item.design.timeScale.toDouble())
            put("vignetteStrength", item.design.vignetteStrength.toDouble())
            put("customBackgroundPath", item.design.customBackgroundPath ?: "")
            put("digitFontStyle", item.design.digitFontStyle.name)
            put("handStyle", item.design.handStyle.name)
            put("complicationColorHex", item.design.complicationColorHex)
            put("photoZoom", item.design.photoZoom.toDouble())
            put("photoOffsetX", item.design.photoOffsetX.toDouble())
            put("photoOffsetY", item.design.photoOffsetY.toDouble())
            // Font kustom: simpan nama filenya saja (di filesDir/fonts), "" = font sistem.
            put(
                "customFontFileName",
                item.design.customFontFileName
                    ?.substringAfterLast('/')?.substringAfterLast('\\')?.trim().orEmpty()
            )
            val comps = JSONArray()
            item.design.enabledComplications.forEach { comps.put(it.name) }
            put("enabledComplications", comps)
        })
    }

    private fun isInsideAppStorage(path: String): Boolean {
        return try {
            val canonical = File(path).canonicalFile
            val root = context.filesDir.canonicalFile
            val cache = context.cacheDir.canonicalFile
            canonical.path.startsWith(root.path + File.separator) ||
                canonical.path.startsWith(cache.path + File.separator)
        } catch (_: Exception) {
            false
        }
    }

    private fun parseWatchfaceJson(obj: JSONObject): WatchfaceItem {
        val m = obj.optJSONObject("metadata") ?: JSONObject()
        val d = obj.optJSONObject("design") ?: JSONObject()
        val compsArr = d.optJSONArray("enabledComplications")
        val comps = buildSet {
            if (compsArr != null) {
                for (i in 0 until compsArr.length()) {
                    WatchComplication.entries.firstOrNull { it.name == compsArr.optString(i) }?.let(::add)
                }
            }
            if (isEmpty()) {
                add(WatchComplication.DATE)
                add(WatchComplication.STEPS)
                add(WatchComplication.BATTERY)
            }
        }
        val rawSrc = obj.optString("sourceType")
        val sourceType = if (rawSrc == "TELEGRAM") {
            WatchfaceSourceType.SHARED
        } else {
            WatchfaceSourceType.entries.firstOrNull { it.name == rawSrc }
                ?: WatchfaceSourceType.LOCAL_UPLOAD
        }
        return WatchfaceItem(
            id = obj.optString("id", UUID.randomUUID().toString()),
            fileName = obj.optString("fileName"),
            filePath = obj.optString("filePath"),
            fileSizeBytes = obj.optLong("fileSizeBytes"),
            targetModel = WatchModel.entries.firstOrNull { it.name == obj.optString("targetModel") }
                ?: WatchModel.GT_5_PRO,
            sourceType = sourceType,
            sourceLabel = obj.optString("sourceLabel", "Lokal"),
            addedAtMillis = obj.optLong("addedAtMillis", System.currentTimeMillis()),
            previewImagePath = obj.optString("previewImagePath").takeIf { it.isNotBlank() && isInsideAppStorage(it) && File(it).exists() },
            isFavorite = obj.optBoolean("isFavorite", false),
            metadata = HwtMetadata(
                title = m.optString("title", "Watchface"),
                titleCn = m.optString("titleCn", m.optString("title", "Watchface")),
                author = m.optString("author", "Unknown"),
                designer = m.optString("designer", "Unknown"),
                version = m.optString("version", "1.0.0"),
                screen = m.optString("screen", "HWHD09"),
                briefInfo = m.optString("briefInfo", ""),
                font = m.optString("font", "Default")
            ),
            design = WatchfaceDesign(
                dialStyle = DialStyle.entries.firstOrNull { it.name == d.optString("dialStyle") }
                    ?: DialStyle.HYBRID_SPORT,
                backgroundPreset = BackgroundPreset.entries.firstOrNull { it.name == d.optString("backgroundPreset") }
                    ?: BackgroundPreset.DEEP_TEAL,
                accentColorHex = d.optLong("accentColorHex", 0xFF2DD4BF),
                secondaryColorHex = d.optLong("secondaryColorHex", 0xFFF59E0B),
                textColorHex = d.optLong("textColorHex", 0xFFF8FAFC),
                showTicks = d.optBoolean("showTicks", true),
                showSecondHand = d.optBoolean("showSecondHand", true),
                smoothSecondHand = d.optBoolean("smoothSecondHand", false),
                showAodRing = d.optBoolean("showAodRing", true),
                showTitle = d.optBoolean("showTitle", true),
                showComplicationPills = d.optBoolean("showComplicationPills", true),
                timeOffsetY = d.optDouble("timeOffsetY", 0.0).toFloat().coerceIn(-0.35f, 0.35f),
                timeScale = d.optDouble("timeScale", 1.0).toFloat().coerceIn(0.7f, 1.35f),
                vignetteStrength = d.optDouble("vignetteStrength", 0.45).toFloat(),
                customBackgroundPath = obj.optString("customBackgroundPath").takeIf { it.isNotBlank() && isInsideAppStorage(it) && File(it).exists() },
                digitFontStyle = DigitFontStyle.entries.firstOrNull { it.name == d.optString("digitFontStyle") }
                    ?: DigitFontStyle.MODERN,
                handStyle = HandStyle.entries.firstOrNull { it.name == d.optString("handStyle") }
                    ?: HandStyle.CLASSIC,
                complicationColorHex = d.optLong("complicationColorHex", 0xFFF8FAFC),
                photoZoom = d.optDouble("photoZoom", 1.0).toFloat().coerceIn(0.1f, 10f),
                photoOffsetX = d.optDouble("photoOffsetX", 0.0).toFloat().coerceIn(-5f, 5f),
                photoOffsetY = d.optDouble("photoOffsetY", 0.0).toFloat().coerceIn(-5f, 5f),
                // Library lama tanpa kunci ini -> null (font sistem), bukan crash.
                // Hanya nama file yang diterima, tanpa komponen path.
                customFontFileName = d.optString("customFontFileName")
                    .substringAfterLast('/').substringAfterLast('\\').trim()
                    .takeIf { it.isNotBlank() },
                enabledComplications = comps
            )
        )
    }
}

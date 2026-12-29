package com.awd.huaface.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.CollectionsBookmark
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.awd.huaface.data.hwt.CustomFontStore
import com.awd.huaface.data.hwt.HwtArchiveEngine
import com.awd.huaface.data.model.BackgroundPreset
import com.awd.huaface.data.model.DialStyle
import com.awd.huaface.data.model.DigitFontStyle
import com.awd.huaface.data.model.HandStyle
import com.awd.huaface.data.model.HwtMetadata
import com.awd.huaface.data.model.ScreenShape
import com.awd.huaface.data.model.WatchComplication
import com.awd.huaface.data.model.WatchModel
import com.awd.huaface.data.model.WatchfaceDesign
import com.awd.huaface.data.model.WatchfaceItem
import com.awd.huaface.data.model.WatchfaceSourceType
import com.awd.huaface.ui.MainUiState
import com.awd.huaface.ui.components.ColorDot
import com.awd.huaface.ui.components.WatchfacePreviewCanvas
import com.awd.huaface.ui.i18n.LocalAppLanguage
import com.awd.huaface.ui.i18n.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class StudioTab(val labelId: String, val labelEn: String) {
    STYLE("Tampilan", "Style"),
    BACKGROUND("Latar", "Backdrop"),
    DATA("Data", "Data")
}

/**
 * Label lokal untuk enum model yang label bawaannya satu bahasa.
 * Nama template/watchface/model tidak diterjemahkan; yang di sini adalah
 * label UI (gaya, metrik, bentuk layar, gradien) sehingga mengikuti bahasa aktif.
 */
@Composable
private fun dialStyleLabel(style: DialStyle): String = when (style) {
    DialStyle.DIGITAL_MINIMAL -> tr("Digital Simpel", "Simple Digital")
    DialStyle.ANALOG_CLASSIC -> tr("Analog Klasik", "Classic Analog")
    DialStyle.HYBRID_SPORT -> tr("Hybrid Sport", "Hybrid Sport")
    DialStyle.CHRONO_TACTICAL -> tr("Chrono Taktis", "Tactical Chrono")
}

@Composable
private fun digitFontStyleLabel(style: DigitFontStyle): String = when (style) {
    DigitFontStyle.MODERN -> tr("Modern", "Modern")
    DigitFontStyle.ROUNDED -> tr("Membulat", "Rounded")
    DigitFontStyle.MONO -> tr("Mono", "Mono")
    DigitFontStyle.SERIF -> tr("Serif", "Serif")
    DigitFontStyle.CONDENSED -> tr("Ramping", "Condensed")
    DigitFontStyle.LIGHT -> tr("Ringan", "Light")
}

@Composable
private fun handStyleLabel(style: HandStyle): String = when (style) {
    HandStyle.CLASSIC -> tr("Klasik", "Classic")
    HandStyle.SPORT -> tr("Sport", "Sport")
    HandStyle.MINIMAL -> tr("Minimal", "Minimal")
    HandStyle.DAUPHINE -> tr("Dauphine", "Dauphine")
}

@Composable
private fun backgroundPresetLabel(preset: BackgroundPreset): String = when (preset) {
    BackgroundPreset.OBSIDIAN -> tr("Obsidian", "Obsidian")
    BackgroundPreset.DEEP_TEAL -> tr("Teal Gelap", "Deep Teal")
    BackgroundPreset.CARBON_AMBER -> tr("Amber", "Amber")
    BackgroundPreset.MIDNIGHT_BLUE -> tr("Tengah Malam", "Midnight")
    BackgroundPreset.TITANIUM_SLATE -> tr("Titanium", "Titanium")
    BackgroundPreset.CRIMSON_NIGHT -> tr("Merah Tua", "Crimson")
    BackgroundPreset.FOREST_EMERALD -> tr("Zamrud", "Emerald")
    BackgroundPreset.ROYAL_VIOLET -> tr("Ungu", "Violet")
    BackgroundPreset.SUNSET_CORAL -> tr("Senja", "Sunset")
    BackgroundPreset.OCEAN_DEPTH -> tr("Samudra", "Ocean")
    BackgroundPreset.GRAPHITE_GOLD -> tr("Grafit Emas", "Graphite Gold")
    BackgroundPreset.ARCTIC_MIST -> tr("Arktik", "Arctic")
}

/** Chip metrik live: label + nilai contoh, dua versi lengkap (termasuk Cuaca). */
@Composable
private fun complicationChipLabel(comp: WatchComplication): String = when (comp) {
    WatchComplication.DATE -> tr("Tanggal (SEN 28)", "Date (MON 28)")
    WatchComplication.STEPS -> tr("Langkah (8.420)", "Steps (8,420)")
    WatchComplication.HEART_RATE -> tr("Detak (72 bpm)", "Heart Rate (72 bpm)")
    WatchComplication.BATTERY -> tr("Baterai (86%)", "Battery (86%)")
    WatchComplication.WEATHER -> tr("Cuaca (29°C)", "Weather (29°C)")
    WatchComplication.CALORIES -> tr("Kalori (418 kcal)", "Calories (418 kcal)")
}

@Composable
private fun screenShapeLabel(shape: ScreenShape): String = when (shape) {
    ScreenShape.ROUND -> tr("Bulat", "Round")
    ScreenShape.ROUNDED_SQUARE -> tr("Kotak", "Square")
    ScreenShape.BAND_CAPSULE -> tr("Persegi Panjang", "Rectangle")
}

private data class QuickColorTheme(
    val name: String,
    val bg: BackgroundPreset,
    val accentHex: Long,
    val secondaryHex: Long,
    val textHex: Long,
    // Template penuh boleh ikut menyetel gaya; tema warna cepat membiarkannya null.
    val dialStyle: DialStyle? = null,
    val digitFontStyle: DigitFontStyle? = null,
    val handStyle: HandStyle? = null
)

/** Template bertema Indonesia dengan palet warna orisinal buatan sendiri. */
private val INDONESIA_TEMPLATES = listOf(
    QuickColorTheme(
        "Batik", BackgroundPreset.ROYAL_VIOLET, 0xFFD9A441, 0xFFB4552D, 0xFFF7EBD3,
        dialStyle = DialStyle.ANALOG_CLASSIC,
        digitFontStyle = DigitFontStyle.SERIF,
        handStyle = HandStyle.DAUPHINE
    ),
    QuickColorTheme(
        "Nusantara", BackgroundPreset.FOREST_EMERALD, 0xFF2FBF8F, 0xFFF2C14E, 0xFFEFFAF2,
        dialStyle = DialStyle.HYBRID_SPORT,
        digitFontStyle = DigitFontStyle.ROUNDED,
        handStyle = HandStyle.SPORT
    ),
    QuickColorTheme(
        "Senja Jakarta", BackgroundPreset.SUNSET_CORAL, 0xFFFF8A5C, 0xFFFFD166, 0xFFFFF3E8,
        dialStyle = DialStyle.DIGITAL_MINIMAL,
        digitFontStyle = DigitFontStyle.LIGHT
    ),
    QuickColorTheme(
        "Garuda Emas", BackgroundPreset.GRAPHITE_GOLD, 0xFFF2C14E, 0xFFC0392B, 0xFFFFF8E1,
        dialStyle = DialStyle.CHRONO_TACTICAL,
        digitFontStyle = DigitFontStyle.MODERN,
        handStyle = HandStyle.CLASSIC
    )
)

private val QUICK_THEMES = listOf(
    QuickColorTheme("Teal", BackgroundPreset.DEEP_TEAL, 0xFF2DD4BF, 0xFFF59E0B, 0xFFF8FAFC),
    QuickColorTheme("Amber", BackgroundPreset.CARBON_AMBER, 0xFFF59E0B, 0xFF38BDF8, 0xFFF8FAFC),
    QuickColorTheme("Sky", BackgroundPreset.MIDNIGHT_BLUE, 0xFF38BDF8, 0xFFFDE68A, 0xFFF8FAFC),
    QuickColorTheme("Rose", BackgroundPreset.CRIMSON_NIGHT, 0xFFF43F5E, 0xFFFDE68A, 0xFFF8FAFC),
    QuickColorTheme("Mint", BackgroundPreset.DEEP_TEAL, 0xFF34D399, 0xFF38BDF8, 0xFFECFDF5),
    QuickColorTheme("Pure", BackgroundPreset.TITANIUM_SLATE, 0xFFE2E8F0, 0xFF94A3B8, 0xFFFFFFFF),
    QuickColorTheme("Violet", BackgroundPreset.ROYAL_VIOLET, 0xFFA78BFA, 0xFF38BDF8, 0xFFF5F3FF),
    QuickColorTheme("Emerald", BackgroundPreset.FOREST_EMERALD, 0xFF34D399, 0xFFFDE68A, 0xFFECFDF5),
    QuickColorTheme("Sunset", BackgroundPreset.SUNSET_CORAL, 0xFFFB7185, 0xFFF59E0B, 0xFFFFF1F2),
    QuickColorTheme("Ocean", BackgroundPreset.OCEAN_DEPTH, 0xFF38BDF8, 0xFF2DD4BF, 0xFFF0F9FF),
    QuickColorTheme("Gold", BackgroundPreset.GRAPHITE_GOLD, 0xFFF59E0B, 0xFFE2E8F0, 0xFFFFFBEB),
    QuickColorTheme("Arctic", BackgroundPreset.ARCTIC_MIST, 0xFF7DD3FC, 0xFFE2E8F0, 0xFFF8FAFC)
)

private val ACCENT_PALETTE = listOf(
    0xFF2DD4BF,
    0xFFF59E0B,
    0xFF38BDF8,
    0xFFF43F5E,
    0xFFA78BFA,
    0xFF34D399,
    0xFFE2E8F0
)

private val TEXT_PALETTE = listOf(
    0xFFF8FAFC,
    0xFFE2E8F0,
    0xFF2DD4BF,
    0xFF38BDF8,
    0xFFFDE68A,
    0xFFFDA4AF,
    0xFF34D399
)

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    state: MainUiState,
    onCreateNew: () -> Unit,
    onOpenSavedDesign: (WatchfaceItem) -> Unit,
    onPickBackgroundImage: () -> Unit,
    onClearBackgroundImage: () -> Unit,
    onUpdateDesign: ((WatchfaceDesign) -> WatchfaceDesign) -> Unit,
    onUpdateMetadata: ((HwtMetadata) -> HwtMetadata) -> Unit,
    onSetDraftModel: (WatchModel) -> Unit,
    onToggleAod: () -> Unit,
    onSetPreserveBinary: (Boolean) -> Unit,
    onUpdateRawXml: (String) -> Unit,
    onResetRawXml: () -> Unit,
    onSaveHwt: (goToInstall: Boolean) -> Unit
) {
    val draft = state.editorDraft
    val isBand = draft.targetModel.screenShape == ScreenShape.BAND_CAPSULE
    val isRound = draft.targetModel.screenShape == ScreenShape.ROUND
    val savedDesigns = remember(state.watchfaces) {
        state.watchfaces.filter {
            it.sourceType == WatchfaceSourceType.EDITED || it.sourceType == WatchfaceSourceType.BUILT_IN
        }
    }

    var activeTab by remember { mutableStateOf(StudioTab.STYLE) }
    var simMinutes by remember { mutableFloatStateOf(10f * 60f + 8f) }
    var showTargetSheet by remember { mutableStateOf(false) }
    var showSavedSheet by remember { mutableStateOf(false) }
    var showAdvanced by remember { mutableStateOf(false) }
    // Target color picker bebas: "text" | "accent" | "complication"
    var colorPickerTarget by remember { mutableStateOf<String?>(null) }

    // --- Undo/redo design (maks 50 langkah; reset saat desain baru/dibuka) ---
    var historySession by remember { mutableIntStateOf(0) }
    var undoStack by remember(historySession) { mutableStateOf<List<WatchfaceDesign>>(emptyList()) }
    var redoStack by remember(historySession) { mutableStateOf<List<WatchfaceDesign>>(emptyList()) }
    var lastSeenDesign by remember(historySession) { mutableStateOf<WatchfaceDesign?>(draft.design) }
    var expectedDesign by remember(historySession) { mutableStateOf<WatchfaceDesign?>(null) }
    var sliderSnapshot by remember(historySession) { mutableStateOf<WatchfaceDesign?>(null) }

    fun pushUndo(snapshot: WatchfaceDesign) {
        undoStack = (undoStack + snapshot).takeLast(50)
        redoStack = emptyList()
    }

    // transform terakhir agar trailing-lambda applyDesign { ... } valid.
    fun applyDesign(
        record: Boolean = true,
        transform: (WatchfaceDesign) -> WatchfaceDesign
    ) {
        val current = draft.design
        val next = transform(current)
        if (next == current) return
        if (record) pushUndo(current)
        expectedDesign = next
        lastSeenDesign = next
        onUpdateDesign { latest -> transform(latest) }
    }

    // Slider: preview langsung berubah, riwayat dicatat sekali saat slider dilepas.
    fun applySliderDesign(transform: (WatchfaceDesign) -> WatchfaceDesign) {
        if (sliderSnapshot == null) sliderSnapshot = draft.design
        applyDesign(record = false, transform = transform)
    }

    fun commitSliderDesign() {
        val snapshot = sliderSnapshot
        sliderSnapshot = null
        if (snapshot != null && snapshot != draft.design) pushUndo(snapshot)
    }

    fun undoDesign() {
        val target = undoStack.lastOrNull() ?: return
        undoStack = undoStack.dropLast(1)
        redoStack = (redoStack + draft.design).takeLast(50)
        sliderSnapshot = null
        expectedDesign = target
        lastSeenDesign = target
        onUpdateDesign { target }
    }

    fun redoDesign() {
        val target = redoStack.lastOrNull() ?: return
        redoStack = redoStack.dropLast(1)
        undoStack = (undoStack + draft.design).takeLast(50)
        sliderSnapshot = null
        expectedDesign = target
        lastSeenDesign = target
        onUpdateDesign { target }
    }

    // Perubahan design dari luar editor (pilih/hapus foto latar) ikut tercatat;
    // perubahan yang kita mulai sendiri (expectedDesign) tidak dicatat dobel.
    LaunchedEffect(draft.design) {
        val current = draft.design
        when {
            lastSeenDesign == null -> lastSeenDesign = current
            current == expectedDesign -> {
                lastSeenDesign = current
                expectedDesign = null
            }
            current == lastSeenDesign -> Unit
            else -> {
                lastSeenDesign?.let { pushUndo(it) }
                lastSeenDesign = current
            }
        }
    }

    // --- Font kustom impor pengguna (.ttf/.otf) ---
    val editorContext = LocalContext.current
    LaunchedEffect(editorContext) { CustomFontStore.init(editorContext) }
    var fontError by remember { mutableStateOf<String?>(null) }
    var isImportingFont by remember { mutableStateOf(false) }
    val fontScope = rememberCoroutineScope()
    val editorLang = LocalAppLanguage.current
    val fontPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            isImportingFont = true
            fontError = null
            fontScope.launch {
                val result = withContext(Dispatchers.IO) {
                    CustomFontStore.importFont(editorContext, uri)
                }
                isImportingFont = false
                when (result) {
                    is CustomFontStore.ImportResult.Success ->
                        applyDesign { it.copy(customFontFileName = result.fileName) }
                    is CustomFontStore.ImportResult.Failure -> fontError = when (result.error) {
                        CustomFontStore.ImportError.UNSUPPORTED_EXTENSION -> tr(editorLang, 
                            "File ditolak: hanya font .ttf atau .otf yang didukung.",
                            "File rejected: only .ttf or .otf fonts are supported."
                        )
                        CustomFontStore.ImportError.TOO_LARGE -> tr(editorLang, 
                            "Font ditolak: ukuran melebihi batas 5 MB.",
                            "Font rejected: larger than the 5 MB limit."
                        )
                        CustomFontStore.ImportError.UNREADABLE -> tr(editorLang, 
                            "Font tidak bisa dibaca dari file yang dipilih.",
                            "The selected font file could not be read."
                        )
                        CustomFontStore.ImportError.INVALID_FONT -> tr(editorLang, 
                            "File bukan font yang valid / gagal dimuat.",
                            "The file is not a valid font / failed to load."
                        )
                        CustomFontStore.ImportError.MISSING_DIGITS -> tr(editorLang, 
                            "Font tidak punya glyph angka 0-9, jadi tidak bisa dipakai untuk jam.",
                            "The font has no 0-9 digit glyphs, so it cannot be used for the clock."
                        )
                        CustomFontStore.ImportError.IO_ERROR -> tr(editorLang, 
                            "Gagal menyimpan font ke penyimpanan aplikasi.",
                            "Failed to save the font to app storage."
                        )
                    }
                }
            }
        }
    }

    fun applyTheme(theme: QuickColorTheme) {
        applyDesign { current ->
            current.copy(
                backgroundPreset = theme.bg,
                customBackgroundPath = null,
                accentColorHex = theme.accentHex,
                secondaryColorHex = theme.secondaryHex,
                textColorHex = theme.textHex,
                complicationColorHex = theme.textHex,
                dialStyle = theme.dialStyle ?: current.dialStyle,
                digitFontStyle = theme.digitFontStyle ?: current.digitFontStyle,
                handStyle = theme.handStyle ?: current.handStyle,
                // Template yang menyetel gaya font melepas font kustom agar gayanya terlihat.
                customFontFileName = if (theme.digitFontStyle != null) null
                    else current.customFontFileName
            )
        }
    }

    val simHour = (simMinutes.toInt() / 60) % 24
    val simMinute = simMinutes.toInt() % 60

    Column(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Clean Top Action Row: Active Design + Saved Sheet + New Design
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = draft.metadata.title.ifBlank { tr("Desain Baru", "New Design") },
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { showTargetSheet = true }
                                .padding(vertical = 2.dp)
                        ) {
                            Icon(
                                Icons.Rounded.Watch,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "${draft.targetModel.shortLabel} • ${draft.targetModel.resolutionLabel}  ▾",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    IconButton(
                        onClick = { undoDesign() },
                        enabled = undoStack.isNotEmpty(),
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.Undo,
                            contentDescription = tr("Urungkan", "Undo"),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(
                        onClick = { redoDesign() },
                        enabled = redoStack.isNotEmpty(),
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.Redo,
                            contentDescription = tr("Ulangi", "Redo"),
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    OutlinedButton(
                        onClick = { showSavedSheet = true },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Rounded.CollectionsBookmark, contentDescription = tr("Desain tersimpan", "Saved designs"), modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("${savedDesigns.size}")
                    }

                    FilledTonalButton(
                        onClick = {
                            historySession++
                            onCreateNew()
                        },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(tr("Baru", "New"))
                    }
                }
            }

            // 2. Hero Live Watchface Preview Card
            item {
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        WatchfacePreviewCanvas(
                            design = draft.design,
                            title = draft.metadata.title,
                            model = draft.targetModel,
                            hour = simHour,
                            minute = simMinute,
                            second = 36,
                            isAodMode = draft.isAodPreview,
                            modifier = Modifier.size(216.dp)
                        )

                        Spacer(Modifier.height(8.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = draft.isAodPreview,
                                onClick = onToggleAod,
                                leadingIcon = {
                                    Icon(Icons.Rounded.DarkMode, contentDescription = null, modifier = Modifier.size(15.dp))
                                },
                                label = { Text(tr("AOD", "AOD")) }
                            )
                            Slider(
                                value = simMinutes,
                                onValueChange = { simMinutes = it },
                                valueRange = 0f..1439f,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = String.format("%02d:%02d", simHour, simMinute),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.width(42.dp),
                                textAlign = TextAlign.End
                            )
                        }

                        if (draft.isDirty) {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = tr("Ada perubahan belum disimpan", "Unsaved changes"),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            // 3. Simple 3-Tab Segmented Bar
            item {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    StudioTab.entries.forEachIndexed { idx, tab ->
                        SegmentedButton(
                            shape = SegmentedButtonDefaults.itemShape(
                                index = idx,
                                count = StudioTab.entries.size
                            ),
                            selected = activeTab == tab,
                            onClick = { activeTab = tab },
                            label = { Text(tr(tab.labelId, tab.labelEn)) }
                        )
                    }
                }
            }

            // 4. Clean Controls Panel
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        when (activeTab) {
                            StudioTab.STYLE -> {
                                Text(
                                    tr("Template Indonesia", "Indonesian Templates"),
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                                )
                                ThemeChipsRow(
                                    themes = INDONESIA_TEMPLATES,
                                    design = draft.design,
                                    onApply = { theme -> applyTheme(theme) }
                                )

                                Text(
                                    tr("Tema Warna Cepat", "Quick Color Themes"),
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                                )
                                ThemeChipsRow(
                                    themes = QUICK_THEMES,
                                    design = draft.design,
                                    onApply = { theme -> applyTheme(theme) }
                                )

                                if (!isBand) {
                                    Text(
                                        tr("Gaya Jam", "Dial Style"),
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        DialStyle.entries.forEach { style ->
                                            FilterChip(
                                                selected = draft.design.dialStyle == style,
                                                onClick = { applyDesign { it.copy(dialStyle = style) } },
                                                label = { Text(dialStyleLabel(style)) }
                                            )
                                        }
                                    }
                                }

                                ColorPaletteRow(
                                    label = tr("Warna Angka", "Digit Color"),
                                    palette = TEXT_PALETTE,
                                    selectedHex = draft.design.textColorHex,
                                    onPick = { hex -> applyDesign { it.copy(textColorHex = hex) } },
                                    onCustom = { colorPickerTarget = "text" }
                                )

                                ColorPaletteRow(
                                    label = tr("Warna Aksen", "Accent Color"),
                                    palette = ACCENT_PALETTE,
                                    selectedHex = draft.design.accentColorHex,
                                    onPick = { hex -> applyDesign { it.copy(accentColorHex = hex) } },
                                    onCustom = { colorPickerTarget = "accent" }
                                )

                                ColorPaletteRow(
                                    label = tr("Warna Komplikasi", "Complication Color"),
                                    palette = TEXT_PALETTE,
                                    selectedHex = draft.design.complicationColorHex,
                                    onPick = { hex -> applyDesign { it.copy(complicationColorHex = hex) } },
                                    onCustom = { colorPickerTarget = "complication" }
                                )

                                Text(
                                    tr("Gaya Font Angka", "Digit Font Style"),
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    DigitFontStyle.entries.forEach { style ->
                                        FilterChip(
                                            selected = draft.design.digitFontStyle == style,
                                            onClick = { applyDesign { it.copy(digitFontStyle = style, customFontFileName = null) } },
                                            label = {
                                                Text(
                                                    text = "12 ${digitFontStyleLabel(style)}",
                                                    fontFamily = when (style) {
                                                        DigitFontStyle.MONO -> FontFamily.Monospace
                                                        DigitFontStyle.SERIF -> FontFamily.Serif
                                                        else -> FontFamily.Default
                                                    },
                                                    fontWeight = if (style == DigitFontStyle.LIGHT)
                                                        FontWeight.Light else FontWeight.Bold
                                                )
                                            }
                                        )
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    OutlinedButton(
                                        onClick = { fontPickerLauncher.launch(arrayOf("*/*")) },
                                        enabled = !isImportingFont,
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        if (isImportingFont) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp
                                            )
                                            Spacer(Modifier.width(6.dp))
                                        }
                                        Text(tr("Impor Font (.ttf/.otf)", "Import Font (.ttf/.otf)"))
                                    }
                                    if (draft.design.customFontFileName != null) {
                                        TextButton(
                                            onClick = {
                                                applyDesign { it.copy(customFontFileName = null) }
                                            }
                                        ) { Text(tr("Hapus Font", "Remove Font")) }
                                    }
                                }
                                if (draft.design.customFontFileName != null) {
                                    Text(
                                        tr(
                                            "Font kustom aktif: ${draft.design.customFontFileName} (menggantikan gaya font angka di atas).",
                                            "Custom font active: ${draft.design.customFontFileName} (overrides the digit font style above)."
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                if (fontError != null) {
                                    Text(
                                        text = fontError!!,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                                Text(
                                    tr(
                                        "Font sistem mengikuti lisensi perangkat. Font kustom hanya disimpan di HP ini (maks 5 MB) dan angka digambar jadi sprite di file .hwt — pastikan Anda berhak memakai font yang diimpor.",
                                        "System fonts follow your device license. A custom font is stored only on this phone (max 5 MB) and digits are drawn as sprites in the .hwt file — make sure you have the right to use the imported font."
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                if (!isBand && draft.design.dialStyle != DialStyle.DIGITAL_MINIMAL) {
                                    Text(
                                        tr("Gaya Jarum", "Hand Style"),
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        HandStyle.entries.forEach { style ->
                                            FilterChip(
                                                selected = draft.design.handStyle == style,
                                                onClick = { applyDesign { it.copy(handStyle = style) } },
                                                label = { Text(handStyleLabel(style)) }
                                            )
                                        }
                                    }
                                }

                                if (isBand || draft.design.dialStyle == DialStyle.DIGITAL_MINIMAL || draft.design.dialStyle == DialStyle.HYBRID_SPORT) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                    Column {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                tr(
                                                    "Ukuran Jam: ${(draft.design.timeScale * 100).toInt()}%",
                                                    "Clock Size: ${(draft.design.timeScale * 100).toInt()}%"
                                                ),
                                                style = MaterialTheme.typography.labelLarge
                                            )
                                            if (draft.design.timeScale != 1f) {
                                                TextButton(
                                                    onClick = { applyDesign { it.copy(timeScale = 1f) } },
                                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                                                ) { Text(tr("Reset", "Reset")) }
                                            }
                                        }
                                        Slider(
                                            value = draft.design.timeScale,
                                            onValueChange = { v -> applySliderDesign { it.copy(timeScale = v) } },
                                            onValueChangeFinished = { commitSliderDesign() },
                                            valueRange = 0.72f..1.30f
                                        )
                                    }

                                    Column {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                tr(
                                                    "Posisi Vertikal: ${(draft.design.timeOffsetY * 100).toInt()}%",
                                                    "Vertical Offset: ${(draft.design.timeOffsetY * 100).toInt()}%"
                                                ),
                                                style = MaterialTheme.typography.labelLarge
                                            )
                                            if (draft.design.timeOffsetY != 0f) {
                                                TextButton(
                                                    onClick = { applyDesign { it.copy(timeOffsetY = 0f) } },
                                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                                                ) { Text(tr("Tengah", "Center")) }
                                            }
                                        }
                                        Slider(
                                            value = draft.design.timeOffsetY,
                                            onValueChange = { v -> applySliderDesign { it.copy(timeOffsetY = v) } },
                                            onValueChangeFinished = { commitSliderDesign() },
                                            valueRange = -0.25f..0.25f
                                        )
                                    }
                                }

                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                                EditorToggleRow(
                                    title = tr("Tampilkan Judul", "Show Title"),
                                    subtitle = tr("Matikan untuk tampilan minimal/foto bersih.", "Turn off for a clean minimal look."),
                                    checked = draft.design.showTitle,
                                    onCheckedChange = { v -> applyDesign { it.copy(showTitle = v) } }
                                )
                                if (isRound) {
                                    EditorToggleRow(
                                        title = tr("Indeks Menit & Jam", "Hour & Minute Ticks"),
                                        checked = draft.design.showTicks,
                                        onCheckedChange = { v -> applyDesign { it.copy(showTicks = v) } }
                                    )
                                }
                                if (!isBand && draft.design.dialStyle != DialStyle.DIGITAL_MINIMAL) {
                                    EditorToggleRow(
                                        title = tr("Jarum Detik", "Second Hand"),
                                        checked = draft.design.showSecondHand,
                                        onCheckedChange = { v -> applyDesign { it.copy(showSecondHand = v) } }
                                    )
                                    if (draft.design.showSecondHand) {
                                        EditorToggleRow(
                                            title = tr("Detik menyapu (smooth)", "Sweeping seconds (smooth)"),
                                            subtitle = tr(
                                                "Eksperimental: preview menyapu halus. Di jam GT/Band gerakan ditentukan firmware (umumnya 1 frame/detik) dan mati di AOD — perlu uji di jam Anda.",
                                                "Experimental: the preview sweeps smoothly. On GT/Band watches the firmware controls motion (usually 1 frame/sec) and it stays off in AOD — please test on your watch."
                                            ),
                                            checked = draft.design.smoothSecondHand,
                                            onCheckedChange = { v -> applyDesign { it.copy(smoothSecondHand = v) } }
                                        )
                                    }
                                }
                                EditorToggleRow(
                                    title = tr("Bingkai Mode AOD", "AOD Frame Ring"),
                                    checked = draft.design.showAodRing,
                                    onCheckedChange = { v -> applyDesign { it.copy(showAodRing = v) } }
                                )
                            }

                            StudioTab.BACKGROUND -> {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Button(
                                        onClick = onPickBackgroundImage,
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(14.dp)
                                    ) {
                                        Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(tr("Pilih Foto Sendiri", "Choose Photo"))
                                    }
                                    if (!draft.design.customBackgroundPath.isNullOrBlank()) {
                                        OutlinedButton(
                                            onClick = onClearBackgroundImage,
                                            shape = RoundedCornerShape(14.dp)
                                        ) {
                                            Text(tr("Hapus", "Clear"))
                                        }
                                    }
                                }

                                if (!draft.design.customBackgroundPath.isNullOrBlank()) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            tr("Atur Foto (Crop)", "Adjust Photo (Crop)"),
                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                                        )
                                        TextButton(
                                            onClick = {
                                                applyDesign {
                                                    it.copy(photoZoom = 1f, photoOffsetX = 0f, photoOffsetY = 0f)
                                                }
                                            },
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                                        ) { Text(tr("Reset Crop", "Reset Crop")) }
                                    }
                                    Column {
                                        Text(
                                            tr(
                                                "Zoom: ${String.format("%.2f", draft.design.photoZoom)}x",
                                                "Zoom: ${String.format("%.2f", draft.design.photoZoom)}x"
                                            ),
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                        Slider(
                                            value = draft.design.photoZoom.coerceIn(1f, 3f),
                                            onValueChange = { v -> applySliderDesign { it.copy(photoZoom = v) } },
                                            onValueChangeFinished = { commitSliderDesign() },
                                            valueRange = 1f..3f
                                        )
                                    }
                                    Column {
                                        Text(
                                            tr(
                                                "Geser Horizontal: ${(draft.design.photoOffsetX * 100).toInt()}%",
                                                "Horizontal Shift: ${(draft.design.photoOffsetX * 100).toInt()}%"
                                            ),
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                        Slider(
                                            value = draft.design.photoOffsetX.coerceIn(-0.5f, 0.5f),
                                            onValueChange = { v -> applySliderDesign { it.copy(photoOffsetX = v) } },
                                            onValueChangeFinished = { commitSliderDesign() },
                                            valueRange = -0.5f..0.5f
                                        )
                                    }
                                    Column {
                                        Text(
                                            tr(
                                                "Geser Vertikal: ${(draft.design.photoOffsetY * 100).toInt()}%",
                                                "Vertical Shift: ${(draft.design.photoOffsetY * 100).toInt()}%"
                                            ),
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                        Slider(
                                            value = draft.design.photoOffsetY.coerceIn(-0.5f, 0.5f),
                                            onValueChange = { v -> applySliderDesign { it.copy(photoOffsetY = v) } },
                                            onValueChangeFinished = { commitSliderDesign() },
                                            valueRange = -0.5f..0.5f
                                        )
                                    }
                                    Text(
                                        tr(
                                            "Foto selalu memenuhi layar; geseran otomatis dibatasi agar tidak ada area kosong.",
                                            "The photo always fills the screen; shifting is clamped so no empty area appears."
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                }

                                Text(
                                    tr("Gradien AMOLED", "AMOLED Gradients"),
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    BackgroundPreset.entries.forEach { preset ->
                                        val isSelected = draft.design.customBackgroundPath == null &&
                                            draft.design.backgroundPreset == preset
                                        Surface(
                                            shape = RoundedCornerShape(14.dp),
                                            border = BorderStroke(
                                                if (isSelected) 2.dp else 1.dp,
                                                if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                            ),
                                            modifier = Modifier
                                                .width(96.dp)
                                                .clickable {
                                                    applyDesign {
                                                        it.copy(
                                                            backgroundPreset = preset,
                                                            customBackgroundPath = null
                                                        )
                                                    }
                                                }
                                        ) {
                                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(40.dp)
                                                        .clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp))
                                                        .background(
                                                            Brush.linearGradient(
                                                                listOf(
                                                                    Color(preset.startColorHex),
                                                                    Color(preset.endColorHex)
                                                                )
                                                            )
                                                        )
                                                )
                                                Text(
                                                    text = backgroundPresetLabel(preset),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 5.dp)
                                                )
                                            }
                                        }
                                    }
                                }

                                Column {
                                    Text(
                                        tr(
                                            "Gelap Tepi (Vignette): ${(draft.design.vignetteStrength * 100).toInt()}%",
                                            "Edge Vignette: ${(draft.design.vignetteStrength * 100).toInt()}%"
                                        ),
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                    Slider(
                                        value = draft.design.vignetteStrength,
                                        onValueChange = { v -> applySliderDesign { it.copy(vignetteStrength = v) } },
                                            onValueChangeFinished = { commitSliderDesign() },
                                        valueRange = 0f..0.85f
                                    )
                                }
                            }

                            StudioTab.DATA -> {
                                OutlinedTextField(
                                    value = draft.metadata.title,
                                    onValueChange = { v -> onUpdateMetadata { it.copy(title = v, titleCn = v) } },
                                    label = { Text(tr("Nama Watchface", "Watchface Name")) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )

                                Text(
                                    tr("Widget Live di Layar", "Live Watch Widgets"),
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                                )
                                val liveWidgets = listOf(
                                    WatchComplication.DATE,
                                    WatchComplication.STEPS,
                                    WatchComplication.HEART_RATE,
                                    WatchComplication.BATTERY,
                                    WatchComplication.WEATHER
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    liveWidgets.forEach { comp ->
                                        val enabled = comp in draft.design.enabledComplications
                                        FilterChip(
                                            selected = enabled,
                                            onClick = {
                                                applyDesign { current ->
                                                    val next = current.enabledComplications.toMutableSet()
                                                    if (enabled) next.remove(comp) else next.add(comp)
                                                    current.copy(enabledComplications = next)
                                                }
                                            },
                                            label = { Text(complicationChipLabel(comp)) }
                                        )
                                    }
                                    // Kalori: value_type compiler .hwt belum terverifikasi,
                                    // jadi chip nonaktif — tidak ditampilkan seolah live.
                                    FilterChip(
                                        selected = false,
                                        onClick = {},
                                        enabled = false,
                                        label = {
                                            Text(
                                                tr(
                                                    "Kalori (belum didukung)",
                                                    "Calories (not supported yet)"
                                                )
                                            )
                                        }
                                    )
                                }
                                Text(
                                    tr(
                                        "Cuaca menampilkan suhu live dari jam (perlu diuji di jam fisik). Kalori belum bisa ditampilkan: format compiler .hwt saat ini belum mendukungnya, jadi tidak ditampilkan agar tidak ada angka palsu.",
                                        "Weather shows the live temperature from the watch (needs testing on a real watch). Calories cannot be shown yet: the current .hwt compiler format does not support it, so it is hidden instead of showing fake numbers."
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    tr(
                                        "Pada Band 10, semua widget aktif otomatis ditata rapi agar tidak bertumpuk dengan jam.",
                                        "On Band 10, all enabled widgets are automatically laid out with zero overlap."
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                                EditorToggleRow(
                                    title = tr("Kotak Latar Widget", "Widget Pill Backgrounds"),
                                    subtitle = tr(
                                        "Matikan jika ingin angka langsung menyatu dengan latar.",
                                        "Turn off for transparent floating numbers."
                                    ),
                                    checked = draft.design.showComplicationPills,
                                    onCheckedChange = { v -> applyDesign { it.copy(showComplicationPills = v) } }
                                )

                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                                // Collapsed Advanced Section (XML / .hwt binary inspector)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { showAdvanced = !showAdvanced }
                                        .padding(vertical = 2.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        tr("Opsi Lanjutan (.hwt & XML)", "Advanced (.hwt & XML)"),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Icon(
                                        if (showAdvanced) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                if (showAdvanced) {
                                    if (draft.sourceFilePath != null) {
                                        EditorToggleRow(
                                            title = tr(
                                                "Pertahankan Binary Asli",
                                                "Keep Original Binary"
                                            ),
                                            subtitle = tr(
                                                "Aktifkan hanya jika mengedit metadata/preview file impor komunitas.",
                                                "Enable only when editing metadata/preview of an imported file."
                                            ),
                                            checked = draft.preserveOriginalBinary,
                                            onCheckedChange = onSetPreserveBinary
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        OutlinedTextField(
                                            value = draft.metadata.author,
                                            onValueChange = { v -> onUpdateMetadata { it.copy(author = v) } },
                                            label = { Text(tr("Penulis", "Author")) },
                                            singleLine = true,
                                            modifier = Modifier.weight(1f)
                                        )
                                        OutlinedTextField(
                                            value = draft.metadata.version,
                                            onValueChange = { v -> onUpdateMetadata { it.copy(version = v) } },
                                            label = { Text(tr("Versi", "Version")) },
                                            singleLine = true,
                                            modifier = Modifier.weight(0.6f)
                                        )
                                    }
                                    OutlinedTextField(
                                        value = draft.rawXmlOverride,
                                        onValueChange = onUpdateRawXml,
                                        label = {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(Icons.Rounded.Code, contentDescription = null, modifier = Modifier.size(15.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("description.xml")
                                            }
                                        },
                                        trailingIcon = {
                                            TextButton(onClick = onResetRawXml) {
                                                Icon(Icons.Rounded.Refresh, contentDescription = tr("Reset XML", "Reset XML"), modifier = Modifier.size(16.dp))
                                            }
                                        },
                                        textStyle = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                        minLines = 5,
                                        maxLines = 10,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    val inspection = state.currentInspection
                                    if (inspection != null) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                Icons.Rounded.FolderZip,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                text = tr(
                                                    "${inspection.entries.size} file • ${HwtArchiveEngine.formatBytes(inspection.totalUncompressedBytes)}",
                                                    "${inspection.entries.size} files • ${HwtArchiveEngine.formatBytes(inspection.totalUncompressedBytes)}"
                                                ),
                                                style = MaterialTheme.typography.labelMedium
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(6.dp)) }
        }

        // Sticky Bottom Save Bar
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 4.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { onSaveHwt(false) },
                    enabled = !state.isSavingHwt,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    if (state.isSavingHwt) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(tr("Simpan", "Save"))
                }
                Button(
                    onClick = { onSaveHwt(true) },
                    enabled = !state.isSavingHwt,
                    modifier = Modifier.weight(1.25f),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Rounded.SystemUpdateAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(tr("Simpan & Pasang", "Save & Install"))
                }
            }
        }
    }

    // Dialog color picker bebas (HSV)
    colorPickerTarget?.let { target ->
        val (pickerTitle, pickerInitial) = when (target) {
            "accent" -> tr("Warna Aksen", "Accent Color") to draft.design.accentColorHex
            "complication" -> tr("Warna Komplikasi", "Complication Color") to draft.design.complicationColorHex
            else -> tr("Warna Angka", "Digit Color") to draft.design.textColorHex
        }
        HsvColorPickerDialog(
            title = pickerTitle,
            initialHex = pickerInitial,
            onDismiss = { colorPickerTarget = null },
            onPick = { hex ->
                applyDesign { current ->
                    when (target) {
                        "accent" -> current.copy(accentColorHex = hex)
                        "complication" -> current.copy(complicationColorHex = hex)
                        else -> current.copy(textColorHex = hex)
                    }
                }
                colorPickerTarget = null
            }
        )
    }

    // Watch Model Target Sheet
    if (showTargetSheet) {
        ModalBottomSheet(onDismissRequest = { showTargetSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    tr("Pilih Model Jam / Band Target", "Choose Target Watch / Band"),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                )
                Text(
                    tr(
                        "Desain otomatis disesuaikan ke bentuk & resolusi layar perangkat yang dipilih.",
                        "Your design automatically adapts to the selected screen shape & resolution."
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    WatchModel.entries.forEach { m ->
                        FilterChip(
                            selected = draft.targetModel == m,
                            onClick = {
                                onSetDraftModel(m)
                                showTargetSheet = false
                            },
                            label = { Text("${m.shortLabel} • ${m.resolutionLabel}") }
                        )
                    }
                }
            }
        }
    }

    // Saved Designs Sheet
    if (showSavedSheet) {
        ModalBottomSheet(onDismissRequest = { showSavedSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        tr("Desain Tersimpan (${savedDesigns.size})", "Saved Designs (${savedDesigns.size})"),
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                    )
                    TextButton(onClick = {
                        showSavedSheet = false
                        historySession++
                        onCreateNew()
                    }) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(tr("Baru", "New"))
                    }
                }
                if (savedDesigns.isEmpty()) {
                    Text(
                        tr("Belum ada desain tersimpan.", "No saved designs yet."),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        savedDesigns.forEach { item ->
                            val isCurrent = draft.sourceWatchfaceId == item.id
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = if (isCurrent) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                                else MaterialTheme.colorScheme.surfaceContainer,
                                border = BorderStroke(
                                    if (isCurrent) 2.dp else 1.dp,
                                    if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                ),
                                modifier = Modifier
                                    .width(102.dp)
                                    .clickable {
                                        historySession++
                                        onOpenSavedDesign(item)
                                        showSavedSheet = false
                                    }
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    WatchfacePreviewCanvas(
                                        design = item.design,
                                        title = item.metadata.title,
                                        model = item.targetModel,
                                        modifier = Modifier.size(56.dp)
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = item.metadata.title,
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                        textAlign = TextAlign.Center,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Text(
                                        text = screenShapeLabel(item.targetModel.screenShape),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EditorToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/** Baris palet cepat + tombol warna kustom (membuka dialog HSV). */
@Composable
private fun ColorPaletteRow(
    label: String,
    palette: List<Long>,
    selectedHex: Long,
    onPick: (Long) -> Unit,
    onCustom: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
        )
        Text(
            text = "#%06X".format(selectedHex and 0xFFFFFF),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        palette.forEach { hex ->
            ColorDot(
                color = Color(hex),
                selected = selectedHex == hex,
                modifier = Modifier.clickable { onPick(hex) }
            )
        }
        // Warna kustom di luar palet tetap terlihat sebagai titik terpilih.
        if (selectedHex !in palette) {
            ColorDot(color = Color(selectedHex), selected = true)
        }
        Surface(
            shape = RoundedCornerShape(999.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.clickable { onCustom() }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(
                            Brush.sweepGradient(
                                listOf(
                                    Color.Red, Color.Yellow, Color.Green,
                                    Color.Cyan, Color.Blue, Color.Magenta, Color.Red
                                )
                            )
                        )
                )
                Text(tr("Kustom", "Custom"), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

/**
 * Dialog color picker bebas orisinal: slider Hue/Saturasi/Value + pratinjau + hex.
 * Alpha selalu penuh (0xFF) agar konsisten dengan sprite .hwt.
 */
@Composable
private fun HsvColorPickerDialog(
    title: String,
    initialHex: Long,
    onDismiss: () -> Unit,
    onPick: (Long) -> Unit
) {
    val initialHsv = remember(initialHex) {
        FloatArray(3).also { android.graphics.Color.colorToHSV(initialHex.toInt(), it) }
    }
    var hue by remember(initialHex) { mutableFloatStateOf(initialHsv[0]) }
    var saturation by remember(initialHex) { mutableFloatStateOf(initialHsv[1]) }
    var value by remember(initialHex) { mutableFloatStateOf(initialHsv[2]) }
    var hexText by remember(initialHex) {
        mutableStateOf("#%06X".format(initialHex and 0xFFFFFF))
    }

    val pickedArgb = android.graphics.Color.HSVToColor(floatArrayOf(hue, saturation, value))
    val pickedHex = 0xFF000000L or (pickedArgb.toLong() and 0xFFFFFFL)

    fun syncHexFromHsv() {
        val argb = android.graphics.Color.HSVToColor(floatArrayOf(hue, saturation, value))
        hexText = "#%06X".format(argb and 0xFFFFFF)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(pickedHex))
                    )
                    Column {
                        Text(
                            text = "#%06X".format(pickedHex and 0xFFFFFF),
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            )
                        )
                        Text(
                            text = "12:08",
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontWeight = FontWeight.Bold
                            ),
                            color = Color(pickedHex)
                        )
                    }
                }
                Column {
                    Text(
                        tr("Hue: ${hue.toInt()}°", "Hue: ${hue.toInt()}°"),
                        style = MaterialTheme.typography.labelLarge
                    )
                    Slider(
                        value = hue,
                        onValueChange = { hue = it; syncHexFromHsv() },
                        valueRange = 0f..360f
                    )
                }
                Column {
                    Text(
                        tr(
                            "Saturasi: ${(saturation * 100).toInt()}%",
                            "Saturation: ${(saturation * 100).toInt()}%"
                        ),
                        style = MaterialTheme.typography.labelLarge
                    )
                    Slider(
                        value = saturation,
                        onValueChange = { saturation = it; syncHexFromHsv() },
                        valueRange = 0f..1f
                    )
                }
                Column {
                    Text(
                        tr(
                            "Kecerahan: ${(value * 100).toInt()}%",
                            "Brightness: ${(value * 100).toInt()}%"
                        ),
                        style = MaterialTheme.typography.labelLarge
                    )
                    Slider(
                        value = value,
                        onValueChange = { value = it; syncHexFromHsv() },
                        valueRange = 0f..1f
                    )
                }
                OutlinedTextField(
                    value = hexText,
                    onValueChange = { input ->
                        hexText = input
                        val cleaned = input.trim().removePrefix("#")
                        if (cleaned.length == 6) {
                            cleaned.toLongOrNull(16)?.let { rgb ->
                                val hsv = FloatArray(3)
                                android.graphics.Color.colorToHSV(
                                    (0xFF000000L or rgb).toInt(), hsv
                                )
                                hue = hsv[0]
                                saturation = hsv[1]
                                value = hsv[2]
                            }
                        }
                    },
                    label = { Text(tr("Kode Hex (#RRGGBB)", "Hex (#RRGGBB)")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = { onPick(pickedHex) }) {
                Text(tr("Pakai Warna Ini", "Use This Color"))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(tr("Batal", "Cancel"))
            }
        }
    )
}

/** Baris chip tema/template satu ketuk (template Indonesia & tema warna cepat). */
@Composable
private fun ThemeChipsRow(
    themes: List<QuickColorTheme>,
    design: WatchfaceDesign,
    onApply: (QuickColorTheme) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        themes.forEach { theme ->
            val isCurrent = design.accentColorHex == theme.accentHex &&
                design.backgroundPreset == theme.bg &&
                design.customBackgroundPath == null &&
                (theme.dialStyle == null || design.dialStyle == theme.dialStyle)
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.background,
                border = BorderStroke(
                    if (isCurrent) 2.dp else 1.dp,
                    if (isCurrent) Color(theme.accentHex)
                    else MaterialTheme.colorScheme.outlineVariant
                ),
                modifier = Modifier.clickable { onApply(theme) }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color(theme.accentHex))
                    )
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color(theme.secondaryHex))
                    )
                    Text(theme.name, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

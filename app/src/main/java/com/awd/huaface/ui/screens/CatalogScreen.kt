package com.awd.huaface.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.awd.huaface.data.catalog.CatalogRepository
import com.awd.huaface.data.catalog.DialSwapFace
import com.awd.huaface.data.hwt.HwtArchiveEngine
import com.awd.huaface.data.model.CatalogEntry
import com.awd.huaface.data.model.ScreenShape
import com.awd.huaface.data.model.SupportLevel
import com.awd.huaface.data.model.WatchCompatibility
import com.awd.huaface.data.model.WatchModel
import com.awd.huaface.data.model.WatchfaceItem
import com.awd.huaface.data.model.WatchfaceSourceType
import com.awd.huaface.ui.MainUiState
import com.awd.huaface.ui.StoreSource
import com.awd.huaface.ui.components.StatusBadge
import com.awd.huaface.ui.components.WatchfacePreviewCanvas
import com.awd.huaface.ui.i18n.LocalAppLanguage
import com.awd.huaface.ui.i18n.tr
import com.awd.huaface.ui.theme.AmberSecondary
import com.awd.huaface.ui.theme.ErrorRed
import com.awd.huaface.ui.theme.SuccessGreen
import java.io.File
import java.util.Locale
import kotlinx.coroutines.delay

/** Label status dukungan model sesuai bahasa aktif (labelId/labelEn dari model). */
@Composable
private fun supportLevelLabel(model: WatchModel): String =
    tr(model.supportLevel.labelId, model.supportLevel.labelEn)

/** Bentuk layar dari model (label ID mentah) dipetakan ke bahasa aktif. */
@Composable
private fun screenShapeLabel(shape: ScreenShape): String = tr(shape.label, shape.labelEn)

@Composable
private fun supportLevelColor(model: WatchModel): Color = when (model.supportLevel) {
    SupportLevel.TESTED -> SuccessGreen
    SupportLevel.LIKELY -> MaterialTheme.colorScheme.primary
    SupportLevel.UNTESTED -> AmberSecondary
}

/** Unduhan katalog wajib SHA-256 valid; aturan sama persis dengan gate di repository. */
private fun CatalogEntry.hasValidSha256(): Boolean = CatalogRepository.hasValidSha256(this)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CatalogScreen(
    state: MainUiState,
    catalogCacheDir: File,
    onPickHwtFile: () -> Unit,
    onCreateNew: () -> Unit,
    onTapCollectionItem: (WatchfaceItem) -> Unit,
    onSaveCatalogUrlAndFetch: (String) -> Unit,
    onRefreshCatalog: () -> Unit,
    onDownloadCatalogEntry: (CatalogEntry) -> Unit,
    /**
     * Toggles [WatchfaceItem.isFavorite] for a collection item.
     * Default no-op so existing call sites keep compiling; the coordinator
     * wires this to the ViewModel (persist via AppStorage.saveWatchfaces).
     */
    onToggleFavorite: (WatchfaceItem) -> Unit = {},
    // DialSwap store (sumber eksternal teratribusi); default no-op agar
    // call site lama tetap compile, di-wire MainActivity ke ViewModel.
    onSetStoreSource: (StoreSource) -> Unit = {},
    onEnsureDialSwapLoaded: () -> Unit = {},
    onRefreshDialSwap: () -> Unit = {},
    onLoadMoreDialSwap: () -> Unit = {},
    onSetDialSwapQuery: (String) -> Unit = {},
    onSetDialSwapSort: (String) -> Unit = {},
    onSetDialSwapCategory: (String?) -> Unit = {},
    onSetDialSwapFitWatch: (Boolean) -> Unit = {},
    onSetDialSwapFavoritesOnly: (Boolean) -> Unit = {},
    onToggleDialSwapFavorite: (DialSwapFace) -> Unit = {},
    onDownloadDialSwapFace: (DialSwapFace) -> Unit = {}
) {
    var modeIndex by remember { mutableIntStateOf(0) } // 0 = Koleksi Saya, 1 = Online Store
    var query by remember { mutableStateOf("") }
    var onlyCompatibleCollection by remember { mutableStateOf(false) }
    var onlyCompatible by remember { mutableStateOf(true) }
    var favoritesOnly by remember { mutableStateOf(false) }
    var collectionResolution by remember { mutableStateOf<String?>(null) }
    var storeResolution by remember { mutableStateOf<String?>(null) }
    var storeCategory by remember { mutableStateOf<String?>(null) }
    var showUrlDialog by remember { mutableStateOf(false) }
    var showSampleJsonDialog by remember { mutableStateOf(false) }
    var detailCollectionId by remember { mutableStateOf<String?>(null) }
    var detailStoreEntryId by remember { mutableStateOf<String?>(null) }
    var detailDialSwapId by remember { mutableStateOf<String?>(null) }
    // Label filter Fits mengikuti perangkat terhubung (termasuk resolusi
    // tak dikenal: nama perangkat + resolusi terbaca, tanpa menebak model).
    val fitDeviceLabel = if (state.isDeviceConnected && state.detectedModel == null &&
        state.detectedWidthPx != null && state.detectedHeightPx != null
    ) {
        "${state.detectedDeviceName ?: tr("Perangkat terhubung", "Connected device")} ${state.detectedWidthPx}×${state.detectedHeightPx}"
    } else {
        "${state.selectedModel.shortLabel} ${state.selectedModel.resolutionLabel}"
    }
    val fitDeviceShortLabel = if (state.isDeviceConnected && state.detectedModel == null &&
        state.detectedWidthPx != null
    ) {
        state.detectedDeviceName ?: tr("Perangkat terhubung", "Connected device")
    } else {
        state.selectedModel.shortLabel
    }

    val collectionResolutions = remember(state.watchfaces) {
        state.watchfaces.map { it.targetModel }
            .distinctBy { it.resolutionLabel }
            .sortedBy { it.widthPx * it.heightPx }
            .map { it.resolutionLabel }
    }
    val storeItems = state.catalogFeed?.items.orEmpty()
    val storeResolutions = remember(storeItems) {
        storeItems.mapNotNull { WatchModel.fromScreenCodeOrNull(it.screen) }
            .distinctBy { it.resolutionLabel }
            .sortedBy { it.widthPx * it.heightPx }
            .map { it.resolutionLabel }
    }
    val storeCategories = remember(storeItems) {
        storeItems.map { it.category.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase() }
            .sortedBy { it.lowercase() }
    }

    val filteredCollection = remember(
        state.watchfaces, query, onlyCompatibleCollection, favoritesOnly,
        collectionResolution, state.selectedModel
    ) {
        val q = query.trim()
        state.watchfaces.filter { item ->
            val matchQuery = q.isBlank() ||
                item.metadata.title.contains(q, ignoreCase = true) ||
                item.metadata.author.contains(q, ignoreCase = true) ||
                item.metadata.designer.contains(q, ignoreCase = true) ||
                item.metadata.briefInfo.contains(q, ignoreCase = true) ||
                item.targetModel.label.contains(q, ignoreCase = true) ||
                item.targetModel.resolutionLabel.contains(q, ignoreCase = true) ||
                item.sourceType.label.contains(q, ignoreCase = true) ||
                item.sourceType.labelEn.contains(q, ignoreCase = true) ||
                item.design.dialStyle.label.contains(q, ignoreCase = true) ||
                item.design.dialStyle.labelEn.contains(q, ignoreCase = true) ||
                item.targetModel.screenShape.label.contains(q, ignoreCase = true) ||
                item.targetModel.screenShape.labelEn.contains(q, ignoreCase = true)
            val matchResolution = collectionResolution == null ||
                item.targetModel.resolutionLabel == collectionResolution
            val matchFavorite = !favoritesOnly || item.isFavorite
            val matchCompat = !onlyCompatibleCollection || WatchCompatibility.checkAgainstModel(
                screenCode = item.metadata.screen,
                fallbackModel = item.targetModel,
                targetModel = state.selectedModel
            ).isCompatible
            matchQuery && matchResolution && matchFavorite && matchCompat
        }
    }

    val filteredStore = remember(
        state.catalogFeed, query, onlyCompatible, storeResolution, storeCategory, state.selectedModel
    ) {
        val q = query.trim()
        storeItems.filter { entry ->
            // Kode layar tak dikenal = null, ditampilkan sebagai
            // "model belum dikenal", bukan diam-diam dianggap GT 4.
            val entryModel = WatchModel.fromScreenCodeOrNull(entry.screen)
            val matchQuery = q.isBlank() ||
                entry.title.contains(q, ignoreCase = true) ||
                entry.author.contains(q, ignoreCase = true) ||
                entry.category.contains(q, ignoreCase = true) ||
                entry.description.contains(q, ignoreCase = true) ||
                entry.tags.any { it.contains(q, ignoreCase = true) } ||
                entry.models.any { it.contains(q, ignoreCase = true) } ||
                entry.screen.contains(q, ignoreCase = true) ||
                (entryModel == null && ("model belum dikenal".contains(q, ignoreCase = true) ||
                    "unknown model".contains(q, ignoreCase = true))) ||
                entryModel?.resolutionLabel?.contains(q, ignoreCase = true) == true
            val matchResolution = storeResolution == null ||
                entryModel?.resolutionLabel == storeResolution
            val matchCategory = storeCategory == null ||
                entry.category.equals(storeCategory, ignoreCase = true)
            val matchModel = !onlyCompatible || (entryModel != null &&
                WatchCompatibility.checkAgainstModel(
                    screenCode = entry.screen,
                    fallbackModel = entryModel,
                    targetModel = state.selectedModel
                ).isCompatible)
            matchQuery && matchResolution && matchCategory && matchModel
        }
    }

    val isDialSwapStore = modeIndex == 1 && state.storeSource == StoreSource.DIALSWAP
    val dialSwapFavoriteIds = remember(state.dialSwapFavoriteFaces) {
        state.dialSwapFavoriteFaces.map { it.id }.toSet()
    }
    val dialSwapDisplayItems = remember(
        state.dialSwapFavoritesOnly, state.dialSwapFavoriteFaces, state.dialSwapItems, query
    ) {
        if (!state.dialSwapFavoritesOnly) {
            state.dialSwapItems
        } else {
            // Favorit dari snapshot lokal; saring query lokal sederhana saja.
            val q = query.trim()
            state.dialSwapFavoriteFaces.filter { face ->
                q.isBlank() ||
                    face.name.contains(q, ignoreCase = true) ||
                    face.author.contains(q, ignoreCase = true) ||
                    face.categories.any { it.contains(q, ignoreCase = true) } ||
                    face.tags.any { it.contains(q, ignoreCase = true) }
            }
        }
    }

    LaunchedEffect(modeIndex, state.storeSource) {
        if (modeIndex == 1 && state.storeSource == StoreSource.DIALSWAP) {
            onEnsureDialSwapLoaded()
        }
    }
    // Debounce pencarian DialSwap; jangan picu bila query sama dengan state
    // (termasuk komposisi pertama dengan query kosong).
    LaunchedEffect(query, isDialSwapStore) {
        if (isDialSwapStore) {
            val q = query.trim()
            if (q != state.dialSwapQuery) {
                delay(600)
                onSetDialSwapQuery(q)
            }
        }
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Segmented toggle: Koleksi Saya | Online Store
        item(span = { GridItemSpan(2) }) {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = modeIndex == 0,
                    onClick = { modeIndex = 0 },
                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                    label = { Text(tr("Koleksi (${state.watchfaces.size})", "Collection (${state.watchfaces.size})")) }
                )
                SegmentedButton(
                    selected = modeIndex == 1,
                    onClick = { modeIndex = 1 },
                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                    label = { Text(tr("Store Online", "Online Store")) }
                )
            }
        }

        // Search input
        item(span = { GridItemSpan(2) }) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = {
                    Text(
                        when {
                            modeIndex == 0 -> tr("Cari judul, penulis, model...", "Search title, author, model...")
                            isDialSwapStore -> tr("Cari watchface online...", "Search online catalog...")
                            else -> tr("Cari judul, penulis, kategori, tag...", "Search title, author, category, tag...")
                        }
                    )
                },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (modeIndex == 0) {
            // Upload / Create actions + filters
            item(span = { GridItemSpan(2) }) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Button(
                            onClick = onPickHwtFile,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(tr("Impor .hwt", "Import .hwt"))
                        }
                        FilledTonalButton(
                            onClick = onCreateNew,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(tr("Buat Baru", "Create New"))
                        }
                    }
                    ResolutionFilterRow(
                        resolutions = collectionResolutions,
                        selected = collectionResolution,
                        onSelect = { collectionResolution = it }
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = favoritesOnly,
                            onClick = { favoritesOnly = !favoritesOnly },
                            leadingIcon = {
                                Icon(
                                    if (favoritesOnly) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = { Text(tr("Favorit saja", "Favorites only")) }
                        )
                        FilterChip(
                            selected = onlyCompatibleCollection,
                            onClick = { onlyCompatibleCollection = !onlyCompatibleCollection },
                            label = { Text(tr("Hanya cocok ${state.selectedModel.shortLabel} (${screenShapeLabel(state.selectedModel.screenShape)} ${state.selectedModel.resolutionLabel}) • ${supportLevelLabel(state.selectedModel)}", "Only fits ${state.selectedModel.shortLabel} (${screenShapeLabel(state.selectedModel.screenShape)} ${state.selectedModel.resolutionLabel}) • ${supportLevelLabel(state.selectedModel)}")) }
                        )
                    }
                }
            }

            if (filteredCollection.isEmpty()) {
                item(span = { GridItemSpan(2) }) {
                    val hasActiveFilter = query.isNotBlank() || favoritesOnly ||
                        onlyCompatibleCollection || collectionResolution != null
                    EmptyStateCard(
                        title = when {
                            state.watchfaces.isEmpty() -> tr("Belum ada watchface", "No watch faces yet")
                            favoritesOnly -> tr("Belum ada favorit yang cocok", "No matching favorites")
                            else -> tr("Tidak ada watchface yang cocok", "No matching watch faces")
                        },
                        body = when {
                            state.watchfaces.isEmpty() ->
                                tr("Tekan 'Impor .hwt' atau unduh dari Store Online.", "Tap 'Import .hwt' or download from the Online Store.")
                            favoritesOnly ->
                                tr("Tandai watchface dengan ikon hati pada kartu, atau matikan filter Favorit saja.", "Mark a watch face with the heart icon on its card, or turn off the Favorites only filter.")
                            else ->
                                tr("Coba longgarkan pencarian/filter, atau impor .hwt khusus ${screenShapeLabel(state.selectedModel.screenShape)} ${state.selectedModel.resolutionLabel}.", "Try loosening the search/filters, or import an .hwt made for ${screenShapeLabel(state.selectedModel.screenShape)} ${state.selectedModel.resolutionLabel}.")
                        },
                        actionLabel = if (hasActiveFilter && state.watchfaces.isNotEmpty()) tr("Reset Filter", "Reset Filters") else null,
                        onAction = {
                            query = ""
                            favoritesOnly = false
                            onlyCompatibleCollection = false
                            collectionResolution = null
                        }
                    )
                }
            } else {
                items(filteredCollection, key = { it.id }) { item ->
                    val compat = WatchCompatibility.checkAgainstModel(
                        screenCode = item.metadata.screen,
                        fallbackModel = item.targetModel,
                        targetModel = state.selectedModel
                    )
                    CollectionCard(
                        item = item,
                        isCompatible = compat.isCompatible,
                        isUnknownScreen = compat.isUnknownScreen,
                        onTap = { onTapCollectionItem(item) },
                        onToggleFavorite = { onToggleFavorite(item) },
                        onOpenDetail = { detailCollectionId = item.id }
                    )
                }
            }
        } else {
            // Pilihan sumber Store Online: DialSwap | Store kustom
            item(span = { GridItemSpan(2) }) {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = state.storeSource == StoreSource.DIALSWAP,
                        onClick = { onSetStoreSource(StoreSource.DIALSWAP) },
                        shape = SegmentedButtonDefaults.itemShape(0, 2),
                        label = { Text(tr("Katalog Online", "Online Catalog")) }
                    )
                    SegmentedButton(
                        selected = state.storeSource == StoreSource.CUSTOM,
                        onClick = { onSetStoreSource(StoreSource.CUSTOM) },
                        shape = SegmentedButtonDefaults.itemShape(1, 2),
                        label = { Text(tr("Store kustom", "Custom store")) }
                    )
                }
            }

            if (state.storeSource == StoreSource.DIALSWAP) {
                // Header + filter katalog online
                item(span = { GridItemSpan(2) }) {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.Storefront, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = tr("Katalog Online", "Online Catalog"),
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = onRefreshDialSwap,
                                    enabled = !state.dialSwapLoading && !state.dialSwapLoadingMore
                                ) {
                                    if (state.dialSwapLoading) {
                                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                    } else {
                                        Icon(
                                            Icons.Rounded.Refresh,
                                            contentDescription = tr("Muat ulang katalog", "Reload catalog")
                                        )
                                    }
                                }
                            }
                            Text(
                                text = tr(
                                    "Hanya watchface gratis yang ditampilkan; semuanya bisa diunduh & dipasang langsung dari HuaFace.",
                                    "Only free watch faces are shown; all of them can be downloaded & installed directly from HuaFace."
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilterChip(
                                    selected = state.dialSwapFitWatch,
                                    onClick = { onSetDialSwapFitWatch(!state.dialSwapFitWatch) },
                                    label = {
                                        Text(
                                            tr(
                                                "Sesuai $fitDeviceLabel",
                                                "Fits $fitDeviceLabel"
                                            )
                                        )
                                    }
                                )
                                FilterChip(
                                    selected = state.dialSwapFavoritesOnly,
                                    onClick = { onSetDialSwapFavoritesOnly(!state.dialSwapFavoritesOnly) },
                                    leadingIcon = {
                                        Icon(
                                            if (state.dialSwapFavoritesOnly) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    },
                                    label = { Text(tr("Favorit saja", "Favorites only")) }
                                )
                            }
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf(
                                    "popular" to tr("Populer", "Popular"),
                                    "best" to tr("Terbaik", "Best"),
                                    "new" to tr("Terbaru", "Newest"),
                                    "name" to tr("Nama", "Name")
                                ).forEach { (sort, label) ->
                                    FilterChip(
                                        selected = state.dialSwapSort == sort,
                                        onClick = { onSetDialSwapSort(sort) },
                                        label = { Text(label) }
                                    )
                                }
                            }
                            if (state.dialSwapCategories.isNotEmpty()) {
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    FilterChip(
                                        selected = state.dialSwapCategory == null,
                                        onClick = { onSetDialSwapCategory(null) },
                                        label = { Text(tr("Semua", "All")) }
                                    )
                                    state.dialSwapCategories.forEach { category ->
                                        FilterChip(
                                            selected = state.dialSwapCategory == category.slug,
                                            onClick = {
                                                onSetDialSwapCategory(
                                                    if (state.dialSwapCategory == category.slug) null else category.slug
                                                )
                                            },
                                            label = { Text("${category.name} (${category.count})") }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                when {
                    state.dialSwapFavoritesOnly && dialSwapDisplayItems.isEmpty() -> {
                        item(span = { GridItemSpan(2) }) {
                            EmptyStateCard(
                                title = tr("Belum ada favorit katalog online", "No online catalog favorites yet"),
                                body = if (query.isBlank()) {
                                    tr(
                                        "Tandai watchface dengan ikon hati pada kartu; favorit tersimpan lokal di HP ini.",
                                        "Mark a watch face with the heart icon on its card; favorites are stored locally on this phone."
                                    )
                                } else {
                                    tr(
                                        "Tidak ada favorit yang cocok dengan pencarian. Kosongkan pencarian untuk melihat semua favorit.",
                                        "No favorites match your search. Clear the search to see all favorites."
                                    )
                                },
                                actionLabel = if (query.isBlank()) {
                                    tr("Lihat semua watchface", "Browse all watch faces")
                                } else {
                                    tr("Kosongkan pencarian", "Clear search")
                                },
                                onAction = {
                                    if (query.isBlank()) onSetDialSwapFavoritesOnly(false) else query = ""
                                }
                            )
                        }
                    }
                    !state.dialSwapFavoritesOnly && state.dialSwapLoading && dialSwapDisplayItems.isEmpty() -> {
                        item(span = { GridItemSpan(2) }) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 32.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CircularProgressIndicator()
                                Text(
                                    tr("Memuat katalog online...", "Loading online catalog..."),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    !state.dialSwapFavoritesOnly && !state.dialSwapError.isNullOrBlank() &&
                        dialSwapDisplayItems.isEmpty() -> {
                        item(span = { GridItemSpan(2) }) {
                            EmptyStateCard(
                                title = tr("Gagal memuat katalog online", "Could not load online catalog"),
                                body = state.dialSwapError.orEmpty(),
                                actionLabel = tr("Coba lagi", "Try again"),
                                onAction = onRefreshDialSwap
                            )
                        }
                    }
                    dialSwapDisplayItems.isEmpty() -> {
                        item(span = { GridItemSpan(2) }) {
                            EmptyStateCard(
                                title = tr("Tidak ada hasil ditemukan", "No results found"),
                                body = tr(
                                    "Coba longgarkan pencarian, kategori, atau filter kesesuaian jam.",
                                    "Try loosening the search, category, or watch-fit filter."
                                ),
                                actionLabel = tr("Reset filter", "Reset filters"),
                                onAction = {
                                    query = ""
                                    onSetDialSwapQuery("")
                                    onSetDialSwapCategory(null)
                                    onSetDialSwapSort("popular")
                                    onSetDialSwapFavoritesOnly(false)
                                }
                            )
                        }
                    }
                    else -> {
                        if (!state.dialSwapFavoritesOnly && !state.dialSwapError.isNullOrBlank()) {
                            item(span = { GridItemSpan(2) }) {
                                Text(
                                    text = state.dialSwapError.orEmpty(),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                        items(dialSwapDisplayItems, key = { "dialswap_" + it.id }) { face ->
                            DialSwapFaceCard(
                                face = face,
                                catalogCacheDir = catalogCacheDir,
                                isFavorite = face.id in dialSwapFavoriteIds,
                                isAlreadySaved = state.watchfaces.any {
                                    it.metadata.title.equals(face.name, ignoreCase = true) &&
                                        it.sourceType == WatchfaceSourceType.STORE
                                },
                                isDownloading = state.downloadingDialSwapId == face.id,
                                onTap = { detailDialSwapId = face.id },
                                onToggleFavorite = { onToggleDialSwapFavorite(face) }
                            )
                        }
                        if (!state.dialSwapFavoritesOnly &&
                            state.dialSwapItems.size < state.dialSwapTotal
                        ) {
                            item(span = { GridItemSpan(2) }) {
                                OutlinedButton(
                                    onClick = onLoadMoreDialSwap,
                                    enabled = !state.dialSwapLoadingMore,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    if (state.dialSwapLoadingMore) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                        Spacer(Modifier.width(8.dp))
                                        Text(tr("Memuat...", "Loading..."))
                                    } else {
                                        Text(
                                            tr(
                                                "Muat lagi (${state.dialSwapItems.size} dari ${state.dialSwapTotal})",
                                                "Load more (${state.dialSwapItems.size} of ${state.dialSwapTotal})"
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
            // ONLINE DYNAMIC STORE (GitHub catalog.json / Cloudflare R2)
            item(span = { GridItemSpan(2) }) {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Storefront, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = state.catalogFeed?.name ?: tr("Store Dinamis (GitHub / JSON)", "Dynamic Store (GitHub / JSON)"),
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (state.catalogUrl.isBlank()) {
                                        tr("Masukkan URL catalog.json Anda agar update tanpa build ulang APK", "Enter your catalog.json URL to get updates without rebuilding the APK")
                                    } else {
                                        state.catalogUrl
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { showUrlDialog = true },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(if (state.catalogUrl.isBlank()) tr("Atur URL Store", "Set Store URL") else tr("Ganti URL", "Change URL"))
                            }
                            if (state.catalogUrl.isNotBlank()) {
                                FilledTonalButton(
                                    onClick = onRefreshCatalog,
                                    enabled = !state.isLoadingCatalog,
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    if (state.isLoadingCatalog) {
                                        CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp)
                                    } else {
                                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(17.dp))
                                    }
                                    Spacer(Modifier.width(4.dp))
                                    Text(tr("Muat", "Load"))
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = onlyCompatible,
                                onClick = { onlyCompatible = !onlyCompatible },
                                label = { Text(tr("Sesuai $fitDeviceShortLabel • ${supportLevelLabel(state.selectedModel)}", "Fits $fitDeviceShortLabel • ${supportLevelLabel(state.selectedModel)}")) }
                            )
                            TextButton(
                                onClick = { showSampleJsonDialog = true },
                                contentPadding = PaddingValues(horizontal = 8.dp)
                            ) {
                                Icon(Icons.Rounded.Code, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(tr("Contoh catalog.json", "Sample catalog.json"))
                            }
                        }

                        if (storeResolutions.isNotEmpty()) {
                            ResolutionFilterRow(
                                resolutions = storeResolutions,
                                selected = storeResolution,
                                onSelect = { storeResolution = it }
                            )
                        }
                        if (storeCategories.isNotEmpty()) {
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilterChip(
                                    selected = storeCategory == null,
                                    onClick = { storeCategory = null },
                                    label = { Text(tr("Semua kategori", "All categories")) }
                                )
                                storeCategories.forEach { category ->
                                    FilterChip(
                                        selected = storeCategory.equals(category, ignoreCase = true),
                                        onClick = {
                                            storeCategory =
                                                if (storeCategory.equals(category, ignoreCase = true)) null else category
                                        },
                                        label = { Text(category) }
                                    )
                                }
                            }
                        }

                        if (!state.catalogError.isNullOrBlank()) {
                            Text(if (state.catalogError == "Gagal memuat katalog online.") tr("Gagal memuat katalog online.", "Failed to load the online catalog.") else state.catalogError, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }

            if (filteredStore.isEmpty() && !state.isLoadingCatalog) {
                item(span = { GridItemSpan(2) }) {
                    when {
                        storeItems.isNotEmpty() -> EmptyStateCard(
                            title = tr("Tidak ada yang cocok di Store", "Nothing matches in the Store"),
                            body = tr("Coba longgarkan pencarian, filter resolusi/kategori, atau matikan filter \"Sesuai $fitDeviceShortLabel\".", "Try loosening the search or resolution/category filters, or turn off the \"Fits $fitDeviceShortLabel\" filter."),
                            actionLabel = tr("Reset Filter", "Reset Filters"),
                            onAction = {
                                query = ""
                                onlyCompatible = false
                                storeResolution = null
                                storeCategory = null
                            }
                        )
                        state.catalogUrl.isBlank() -> EmptyStateCard(
                            title = tr("Store Online Belum Diatur", "Online Store Not Set Up"),
                            body = tr("Hubungkan link catalog.json (wajib https://) dari GitHub atau server Anda untuk mengunduh watchface baru kapan saja tanpa update APK.", "Connect a catalog.json link (https:// required) from GitHub or your server to download new watch faces anytime without an APK update."),
                            actionLabel = tr("Atur URL Store", "Set Store URL"),
                            onAction = { showUrlDialog = true }
                        )
                        else -> EmptyStateCard(
                            title = tr("Store Kosong / Belum Termuat", "Store Empty / Not Loaded"),
                            body = tr("Katalog belum berisi watchface atau gagal dimuat. Periksa URL catalog.json lalu muat ulang.", "The catalog has no watch faces yet or failed to load. Check the catalog.json URL and reload."),
                            actionLabel = tr("Muat Ulang", "Reload"),
                            onAction = onRefreshCatalog
                        )
                    }
                }
            } else {
                items(filteredStore, key = { it.id }) { entry ->
                    val isDownloading = state.downloadingCatalogId == entry.id
                    val isAlreadySaved = state.watchfaces.any {
                        it.metadata.title.equals(entry.title, ignoreCase = true) && it.sourceType == WatchfaceSourceType.STORE
                    }
                    val entryModel = WatchModel.fromScreenCodeOrNull(entry.screen)
                    val entryCompat = entryModel?.let {
                        WatchCompatibility.checkAgainstModel(
                            screenCode = entry.screen,
                            fallbackModel = it,
                            targetModel = state.selectedModel
                        )
                    }
                    CatalogEntryCard(
                        entry = entry,
                        isCompatible = entryCompat?.isCompatible == true,
                        isUnknownModel = entryModel == null,
                        catalogCacheDir = catalogCacheDir,
                        isDownloading = isDownloading,
                        isAlreadySaved = isAlreadySaved,
                        onDownload = { onDownloadCatalogEntry(entry) },
                        onOpenDetail = { detailStoreEntryId = entry.id }
                    )
                }
            }
            }
        }

        item(span = { GridItemSpan(2) }) { Spacer(Modifier.height(16.dp)) }
    }

    // Collection detail (enriched, local to this screen; tapping the card still
    // opens the existing install/preview dialog via onTapCollectionItem).
    detailCollectionId
        ?.let { id -> state.watchfaces.firstOrNull { it.id == id } }
        ?.let { item ->
            val compat = WatchCompatibility.checkAgainstModel(
                screenCode = item.metadata.screen,
                fallbackModel = item.targetModel,
                targetModel = state.selectedModel
            )
            CollectionDetailDialog(
                item = item,
                isCompatible = compat.isCompatible,
                isUnknownScreen = compat.isUnknownScreen,
                compatReason = tr(compat.reason, compat.reasonEn),
                onDismiss = { detailCollectionId = null },
                onToggleFavorite = { onToggleFavorite(item) },
                onOpen = {
                    detailCollectionId = null
                    onTapCollectionItem(item)
                }
            )
        }

    // Store entry detail.
    detailStoreEntryId
        ?.let { id -> storeItems.firstOrNull { it.id == id } }
        ?.let { entry ->
            val entryModel = WatchModel.fromScreenCodeOrNull(entry.screen)
            val entryCompat = entryModel?.let {
                WatchCompatibility.checkAgainstModel(
                    screenCode = entry.screen,
                    fallbackModel = it,
                    targetModel = state.selectedModel
                )
            }
            StoreDetailDialog(
                entry = entry,
                catalogCacheDir = catalogCacheDir,
                isCompatible = entryCompat?.isCompatible == true,
                isUnknownModel = entryModel == null,
                compatReason = entryCompat?.let { tr(it.reason, it.reasonEn) }
                    ?: tr("Kode layar '${entry.screen}' tidak dikenali — model belum dikenal, kecocokan dengan ${state.selectedModel.shortLabel} tidak bisa dipastikan.", "Screen code '${entry.screen}' is not recognized — unknown model, compatibility with ${state.selectedModel.shortLabel} cannot be confirmed."),
                isDownloading = state.downloadingCatalogId == entry.id,
                isAlreadySaved = state.watchfaces.any {
                    it.metadata.title.equals(entry.title, ignoreCase = true) &&
                        it.sourceType == WatchfaceSourceType.STORE
                },
                onDismiss = { detailStoreEntryId = null },
                onDownload = { onDownloadCatalogEntry(entry) }
            )
        }

    // DialSwap face detail (cari di item termuat maupun snapshot favorit).
    detailDialSwapId
        ?.let { id ->
            state.dialSwapItems.firstOrNull { it.id == id }
                ?: state.dialSwapFavoriteFaces.firstOrNull { it.id == id }
        }
        ?.let { face ->
            DialSwapDetailDialog(
                face = face,
                catalogCacheDir = catalogCacheDir,
                isFavorite = face.id in dialSwapFavoriteIds,
                isAlreadySaved = state.watchfaces.any {
                    it.metadata.title.equals(face.name, ignoreCase = true) &&
                        it.sourceType == WatchfaceSourceType.STORE
                },
                isDownloading = state.downloadingDialSwapId == face.id,
                onDismiss = { detailDialSwapId = null },
                onToggleFavorite = { onToggleDialSwapFavorite(face) },
                onDownload = { onDownloadDialSwapFace(face) }
            )
        }

    if (showUrlDialog) {
        CatalogUrlDialog(
            initialUrl = state.catalogUrl,
            onDismiss = { showUrlDialog = false },
            onSave = { url ->
                showUrlDialog = false
                onSaveCatalogUrlAndFetch(url)
            }
        )
    }

    if (showSampleJsonDialog) {
        SampleCatalogJsonDialog(onDismiss = { showSampleJsonDialog = false })
    }
}

@Composable
private fun ResolutionFilterRow(
    resolutions: List<String>,
    selected: String?,
    onSelect: (String?) -> Unit
) {
    if (resolutions.isEmpty()) return
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        FilterChip(
            selected = selected == null,
            onClick = { onSelect(null) },
            label = { Text(tr("Semua", "All")) }
        )
        resolutions.forEach { resolution ->
            FilterChip(
                selected = selected == resolution,
                onClick = { onSelect(if (selected == resolution) null else resolution) },
                label = { Text(resolution) }
            )
        }
    }
}

@Composable
private fun EmptyStateCard(
    title: String,
    body: String,
    actionLabel: String?,
    onAction: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                Icons.Rounded.Watch,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(36.dp)
            )
            Text(
                title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                textAlign = TextAlign.Center
            )
            Text(
                body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            if (actionLabel != null) {
                Button(onClick = onAction, shape = RoundedCornerShape(12.dp)) {
                    Text(actionLabel)
                }
            }
        }
    }
}

private fun collectionPreviewPath(item: WatchfaceItem): String? =
    if (item.sourceType == WatchfaceSourceType.LOCAL_UPLOAD ||
        item.sourceType == WatchfaceSourceType.SHARED ||
        item.sourceType == WatchfaceSourceType.STORE
    ) item.previewImagePath else null

@Composable
private fun CollectionCard(
    item: WatchfaceItem,
    isCompatible: Boolean,
    isUnknownScreen: Boolean = false,
    onTap: () -> Unit,
    onToggleFavorite: () -> Unit,
    onOpenDetail: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, if (isCompatible) MaterialTheme.colorScheme.outlineVariant else ErrorRed.copy(alpha = 0.4f)),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onTap() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                WatchfacePreviewCanvas(
                    design = item.design,
                    title = item.metadata.title,
                    model = item.targetModel,
                    overridePreviewImagePath = collectionPreviewPath(item),
                    modifier = Modifier.size(104.dp)
                )
                IconButton(
                    onClick = onToggleFavorite,
                    modifier = Modifier.align(Alignment.TopEnd)
                ) {
                    Icon(
                        imageVector = if (item.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = if (item.isFavorite) tr("Hapus dari favorit", "Remove from favorites") else tr("Tandai favorit", "Mark as favorite"),
                        tint = if (item.isFavorite) ErrorRed else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = item.metadata.title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                text = if (isUnknownScreen) {
                    tr("Model belum dikenal", "Unknown model") + " (${item.metadata.screen})"
                } else {
                    tr("${screenShapeLabel(item.targetModel.screenShape)} • ${item.targetModel.resolutionLabel}", "${screenShapeLabel(item.targetModel.screenShape)} • ${item.targetModel.resolutionLabel}")
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(6.dp))
            StatusBadge(
                text = when {
                    isUnknownScreen -> tr("Model belum dikenal", "Unknown model")
                    isCompatible -> tr("Cocok • ${tr(item.sourceType.label, item.sourceType.labelEn)}", "Fits • ${tr(item.sourceType.label, item.sourceType.labelEn)}")
                    else -> tr("Beda layar", "Different screen")
                },
                color = if (isCompatible && !isUnknownScreen) SuccessGreen else ErrorRed
            )
            TextButton(
                onClick = onOpenDetail,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Icon(Icons.Rounded.Info, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text(tr("Detail", "Details"), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun StorePreviewImage(
    entry: CatalogEntry,
    catalogCacheDir: File,
    modifier: Modifier = Modifier,
    fallbackSizeDp: Int = 92
) {
    val entryModel = remember(entry.screen) { WatchModel.fromScreenCodeOrNull(entry.screen) }
    var previewBitmap by remember(entry.previewUrl) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(entry.previewUrl) {
        val url = entry.previewUrl
        if (!url.isNullOrBlank()) {
            previewBitmap = CatalogRepository.loadPreviewBitmap(url, catalogCacheDir)
        }
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center
    ) {
        if (previewBitmap != null) {
            Image(
                bitmap = previewBitmap!!.asImageBitmap(),
                contentDescription = entry.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else if (entryModel != null) {
            WatchfacePreviewCanvas(
                design = com.awd.huaface.data.model.WatchfaceDesign(),
                title = entry.title,
                model = entryModel,
                modifier = Modifier.size(fallbackSizeDp.dp)
            )
        } else {
            // Tanpa preview dan kode layar tak dikenal: jangan pura-pura GT 4.
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(8.dp)
            ) {
                Icon(
                    Icons.Rounded.Watch,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(28.dp)
                )
                Text(
                    text = tr("Model belum dikenal", "Unknown model"),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = entry.screen,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun CatalogEntryCard(
    entry: CatalogEntry,
    isCompatible: Boolean,
    isUnknownModel: Boolean = false,
    catalogCacheDir: File,
    isDownloading: Boolean,
    isAlreadySaved: Boolean,
    onDownload: () -> Unit,
    onOpenDetail: () -> Unit
) {
    val entryModel = remember(entry.screen) { WatchModel.fromScreenCodeOrNull(entry.screen) }
    val canDownload = entry.hasValidSha256()

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, if (isCompatible) MaterialTheme.colorScheme.outlineVariant else ErrorRed.copy(alpha = 0.4f)),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpenDetail() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            StorePreviewImage(
                entry = entry,
                catalogCacheDir = catalogCacheDir,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = entry.title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                text = "${entry.author} • ${entry.category}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                text = entryModel?.let { "${screenShapeLabel(it.screenShape)} • ${it.resolutionLabel}" }
                    ?: (tr("Model belum dikenal", "Unknown model") + " (${entry.screen})"),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StatusBadge(
                    text = when {
                        isUnknownModel -> tr("Model belum dikenal", "Unknown model")
                        isCompatible -> tr("Cocok", "Fits")
                        else -> tr("Beda layar", "Different screen")
                    },
                    color = if (isCompatible && !isUnknownModel) SuccessGreen else ErrorRed
                )
                if (entry.hasAod) {
                    StatusBadge(text = "AOD", color = MaterialTheme.colorScheme.primary)
                }
            }
            if (entry.sizeBytes > 0L) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = HwtArchiveEngine.formatBytes(entry.sizeBytes),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            TextButton(
                onClick = onOpenDetail,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Icon(Icons.Rounded.Info, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text(tr("Detail", "Details"), style = MaterialTheme.typography.labelLarge)
            }
            if (!canDownload) {
                Text(
                    text = tr(
                        "Tanpa SHA-256 valid — tidak bisa diunduh",
                        "No valid SHA-256 — cannot be downloaded"
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(4.dp))
            }
            Button(
                onClick = onDownload,
                enabled = !isDownloading && canDownload,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp)
            ) {
                if (isDownloading) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                } else {
                    Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(15.dp))
                }
                Spacer(Modifier.width(5.dp))
                Text(
                    when {
                        !canDownload -> tr("Tidak bisa diunduh", "Cannot download")
                        isAlreadySaved -> tr("Unduh Lagi", "Download Again")
                        else -> tr("Ambil", "Get")
                    },
                    style = MaterialTheme.typography.labelLarge
                )
            }
            if (isAlreadySaved) {
                Spacer(Modifier.height(4.dp))
                StatusBadge(tr("Tersimpan", "Saved"), SuccessGreen)
            }
        }
    }
}

@Composable
private fun DetailInfoRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(118.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun CollectionDetailDialog(
    item: WatchfaceItem,
    isCompatible: Boolean,
    isUnknownScreen: Boolean = false,
    compatReason: String,
    onDismiss: () -> Unit,
    onToggleFavorite: () -> Unit,
    onOpen: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(item.metadata.title) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                WatchfacePreviewCanvas(
                    design = item.design,
                    title = item.metadata.title,
                    model = item.targetModel,
                    overridePreviewImagePath = collectionPreviewPath(item),
                    modifier = Modifier.size(160.dp)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusBadge(
                        text = when {
                            isUnknownScreen -> tr("Model belum dikenal", "Unknown model")
                            isCompatible -> tr("Cocok dengan jam terpilih", "Fits the selected watch")
                            else -> tr("Beda layar", "Different screen")
                        },
                        color = if (isCompatible && !isUnknownScreen) SuccessGreen else ErrorRed
                    )
                    if (!isUnknownScreen) {
                        StatusBadge(
                            text = "${item.targetModel.shortLabel} • ${supportLevelLabel(item.targetModel)}",
                            color = supportLevelColor(item.targetModel)
                        )
                    }
                }
                Text(
                    text = compatReason,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                if (item.metadata.briefInfo.isNotBlank()) {
                    Text(
                        text = item.metadata.briefInfo,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                DetailInfoRow(tr("Penulis", "Author"), item.metadata.author)
                DetailInfoRow(tr("Versi", "Version"), item.metadata.version)
                DetailInfoRow(
                    tr("Model", "Model"),
                    if (isUnknownScreen) {
                        tr("Model belum dikenal", "Unknown model") + " (${item.metadata.screen})"
                    } else {
                        item.targetModel.label
                    }
                )
                DetailInfoRow(
                    tr("Status dukungan", "Support status"),
                    if (isUnknownScreen) {
                        tr("Model belum dikenal", "Unknown model")
                    } else {
                        "${item.targetModel.shortLabel}: ${supportLevelLabel(item.targetModel)}"
                    }
                )
                DetailInfoRow(
                    tr("Layar", "Screen"),
                    if (isUnknownScreen) {
                        tr("Kode layar ${item.metadata.screen} tidak dikenali", "Screen code ${item.metadata.screen} is not recognized")
                    } else {
                        "${screenShapeLabel(item.targetModel.screenShape)} ${item.targetModel.resolutionLabel} (${item.metadata.screen})"
                    }
                )
                DetailInfoRow(tr("Ukuran file", "File size"), HwtArchiveEngine.formatBytes(item.fileSizeBytes))
                DetailInfoRow(
                    tr("Sumber", "Source"),
                    "${tr(item.sourceType.label, item.sourceType.labelEn)} • " + when (item.sourceLabel) {
                        "Katalog Bawaan HuaFace" -> tr("Katalog Bawaan HuaFace", "HuaFace Built-in Catalog")
                        "Lokal" -> tr("Lokal", "Local")
                        "Store Online" -> tr("Store Online", "Online Store")
                        else -> item.sourceLabel
                    }
                )
                DetailInfoRow(tr("Gaya dial", "Dial style"), tr(item.design.dialStyle.label, item.design.dialStyle.labelEn))
                DetailInfoRow(tr("Latar", "Background"), item.design.backgroundPreset.label)
                DetailInfoRow(tr("Font digit", "Digit font"), item.design.digitFontStyle.label)
                DetailInfoRow(tr("Gaya jarum", "Hand style"), tr(item.design.handStyle.label, item.design.handStyle.labelEn))
                DetailInfoRow(
                    tr("Komplikasi", "Complications"),
                    item.design.enabledComplications
                        .sortedBy { it.label }
                        .map { tr(it.label, it.labelEn) }
                        .joinToString(", ")
                        .ifBlank { tr("Tidak ada", "None") }
                )
                OutlinedButton(onClick = onToggleFavorite, modifier = Modifier.fillMaxWidth()) {
                    Icon(
                        imageVector = if (item.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp),
                        tint = if (item.isFavorite) ErrorRed else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (item.isFavorite) tr("Hapus dari Favorit", "Remove from Favorites") else tr("Tandai Favorit", "Mark as Favorite"))
                }
            }
        },
        confirmButton = {
            Button(onClick = onOpen) { Text(tr("Buka / Pasang", "Open / Install")) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(tr("Tutup", "Close")) }
        }
    )
}

@Composable
private fun StoreDetailDialog(
    entry: CatalogEntry,
    catalogCacheDir: File,
    isCompatible: Boolean,
    isUnknownModel: Boolean = false,
    compatReason: String,
    isDownloading: Boolean,
    isAlreadySaved: Boolean,
    onDismiss: () -> Unit,
    onDownload: () -> Unit
) {
    val entryModel = remember(entry.screen) { WatchModel.fromScreenCodeOrNull(entry.screen) }
    val canDownload = entry.hasValidSha256()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(entry.title) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                StorePreviewImage(
                    entry = entry,
                    catalogCacheDir = catalogCacheDir,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp),
                    fallbackSizeDp = 160
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusBadge(
                        text = when {
                            isUnknownModel -> tr("Model belum dikenal", "Unknown model")
                            isCompatible -> tr("Cocok dengan jam terpilih", "Fits the selected watch")
                            else -> tr("Beda layar", "Different screen")
                        },
                        color = if (isCompatible && !isUnknownModel) SuccessGreen else ErrorRed
                    )
                    entryModel?.let { model ->
                        StatusBadge(
                            text = "${model.shortLabel} • ${supportLevelLabel(model)}",
                            color = supportLevelColor(model)
                        )
                    }
                    if (entry.hasAod) {
                        StatusBadge(text = tr("Ada AOD", "Has AOD"), color = MaterialTheme.colorScheme.primary)
                    }
                    if (isAlreadySaved) {
                        StatusBadge(text = tr("Tersimpan", "Saved"), color = SuccessGreen)
                    }
                }
                Text(
                    text = compatReason,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                if (entry.description.isNotBlank()) {
                    Text(
                        text = entry.description,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                DetailInfoRow(tr("Penulis", "Author"), entry.author)
                DetailInfoRow(tr("Versi", "Version"), entry.version)
                DetailInfoRow(tr("Kategori", "Category"), entry.category)
                DetailInfoRow(
                    tr("Model", "Model"),
                    entry.models.joinToString(", ").ifBlank {
                        entryModel?.label
                            ?: (tr("Model belum dikenal", "Unknown model") + " (${entry.screen})")
                    }
                )
                DetailInfoRow(
                    tr("Status dukungan", "Support status"),
                    entryModel?.let { "${it.shortLabel}: ${supportLevelLabel(it)}" }
                        ?: tr("Model belum dikenal", "Unknown model")
                )
                DetailInfoRow(
                    tr("Layar", "Screen"),
                    entryModel?.let { "${screenShapeLabel(it.screenShape)} ${it.resolutionLabel} (${entry.screen})" }
                        ?: tr("Kode layar ${entry.screen} tidak dikenali", "Screen code ${entry.screen} is not recognized")
                )
                DetailInfoRow(
                    tr("Ukuran", "Size"),
                    if (entry.sizeBytes > 0L) HwtArchiveEngine.formatBytes(entry.sizeBytes)
                    else tr("Tidak tercantum", "Not listed")
                )
                DetailInfoRow(
                    "AOD",
                    if (entry.hasAod) tr("Mendukung Always-On Display", "Supports Always-On Display") else tr("Tidak tercantum di katalog", "Not listed in the catalog")
                )
                if (canDownload) {
                    DetailInfoRow(
                        "SHA-256",
                        tr("${entry.sha256.orEmpty().trim().removePrefix("sha256:").take(16)}… (diverifikasi saat unduh)", "${entry.sha256.orEmpty().trim().removePrefix("sha256:").take(16)}… (verified on download)")
                    )
                } else {
                    DetailInfoRow(
                        "SHA-256",
                        tr(
                            "Tidak ada / tidak valid — entri ini tidak bisa diunduh",
                            "Missing / invalid — this entry cannot be downloaded"
                        )
                    )
                    Text(
                        text = tr(
                            "Demi keamanan, unduhan katalog wajib mencantumkan sha256 yang valid (64 karakter heksadesimal). " +
                                "Minta pengelola katalog menambahkannya, lalu muat ulang katalog.",
                            "For safety, catalog downloads must carry a valid sha256 (64 hex characters). " +
                                "Ask the catalog maintainer to add it, then reload the catalog."
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (entry.tags.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        entry.tags.forEach { tag ->
                            StatusBadge(text = "#$tag", color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDownload, enabled = !isDownloading && canDownload) {
                if (isDownloading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(15.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                } else {
                    Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                }
                Spacer(Modifier.width(5.dp))
                Text(
                    when {
                        !canDownload -> tr("Tidak bisa diunduh", "Cannot download")
                        isDownloading -> tr("Mengunduh...", "Downloading...")
                        isAlreadySaved -> tr("Unduh Lagi", "Download Again")
                        else -> tr("Unduh", "Download")
                    }
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(tr("Tutup", "Close")) }
        }
    )
}

@Composable
private fun CatalogUrlDialog(
    initialUrl: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var url by remember { mutableStateOf(initialUrl) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("URL Katalog Watchface", "Watchface Catalog URL")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    tr(
                        "Tempel link raw catalog.json dari GitHub, GitHub Pages, atau Cloudflare R2 Anda. " +
                            "URL wajib https:// — alamat http:// ditolak demi keamanan.",
                        "Paste the raw catalog.json link from your GitHub, GitHub Pages, or Cloudflare R2. " +
                            "The URL must be https:// — http:// addresses are rejected for safety."
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text(tr("URL catalog.json", "catalog.json URL")) },
                    placeholder = { Text("https://raw.githubusercontent.com/.../catalog.json") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = { onSave(url) }, enabled = url.isNotBlank()) { Text(tr("Simpan & Muat", "Save & Load")) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(tr("Batal", "Cancel")) }
        }
    )
}

@Composable
private fun SampleCatalogJsonDialog(onDismiss: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Contoh Format catalog.json", "Sample catalog.json Format")) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = tr(
                        "Field sha256 wajib diisi checksum SHA-256 file .hwt (64 karakter heksadesimal). " +
                            "Entri tanpa sha256 valid tidak bisa diunduh.",
                        "The sha256 field must contain the .hwt file's SHA-256 checksum (64 hex characters). " +
                            "Entries without a valid sha256 cannot be downloaded."
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val sampleJson = CatalogRepository.sampleCatalogJson(LocalAppLanguage.current.code)
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.background,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = sampleJson,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        modifier = Modifier.padding(10.dp)
                    )
                }
                OutlinedButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(sampleJson))
                        copied = true
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (copied) tr("Disalin!", "Copied!") else tr("Salin Contoh JSON", "Copy Sample JSON"))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(tr("Tutup", "Close")) }
        }
    )
}

/** Jumlah ringkas: 950, 1.2k, 3.4M. */
private fun formatCompactCount(count: Long): String = when {
    count < 1_000L -> count.toString()
    count < 1_000_000L -> trimCompact(count / 1_000.0) + "k"
    else -> trimCompact(count / 1_000_000.0) + "M"
}

private fun trimCompact(value: Double): String =
    String.format(Locale.US, "%.1f", value).removeSuffix(".0")

@Composable
private fun DialSwapPreviewImage(
    url: String?,
    catalogCacheDir: File,
    contentDescription: String,
    modifier: Modifier = Modifier
) {
    var bitmap by remember(url) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(url) {
        bitmap = if (!url.isNullOrBlank()) {
            CatalogRepository.loadPreviewBitmap(url, catalogCacheDir)
        } else {
            null
        }
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center
    ) {
        val loaded = bitmap
        if (loaded != null) {
            Image(
                bitmap = loaded.asImageBitmap(),
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                Icons.Rounded.Watch,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(36.dp)
            )
        }
    }
}

/**
 * Every DialSwap face shown in HuaFace is free (paid faces are filtered
 * out in the client), so the badge is always "Gratis"/"Free".
 */
@Composable
private fun DialSwapFreeBadge() {
    StatusBadge(text = tr("Gratis", "Free"), color = SuccessGreen)
}

@Composable
private fun DialSwapFaceCard(
    face: DialSwapFace,
    catalogCacheDir: File,
    isFavorite: Boolean,
    isAlreadySaved: Boolean,
    isDownloading: Boolean,
    onTap: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onTap() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                DialSwapPreviewImage(
                    url = face.coverUrl ?: face.iconUrl,
                    catalogCacheDir = catalogCacheDir,
                    contentDescription = face.name,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                )
                IconButton(
                    onClick = onToggleFavorite,
                    modifier = Modifier.align(Alignment.TopEnd)
                ) {
                    Icon(
                        imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = if (isFavorite) {
                            tr("Hapus dari favorit", "Remove from favorites")
                        } else {
                            tr("Tandai favorit", "Mark as favorite")
                        },
                        tint = if (isFavorite) ErrorRed else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (isDownloading) {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(28.dp),
                        strokeWidth = 3.dp
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = face.name,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                text = face.author.ifBlank { tr("Penulis tidak diketahui", "Unknown author") },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                text = if (face.width > 0 && face.height > 0) {
                    "${face.width}×${face.height}"
                } else {
                    face.screen
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DialSwapFreeBadge()
                if (face.hasAod) {
                    StatusBadge(text = "AOD", color = MaterialTheme.colorScheme.primary)
                }
                if (isAlreadySaved) {
                    StatusBadge(text = tr("Tersimpan", "Saved"), color = SuccessGreen)
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = tr(
                    "${formatCompactCount(face.downloadCount)} unduhan • ${formatCompactCount(face.likeCount)} suka",
                    "${formatCompactCount(face.downloadCount)} downloads • ${formatCompactCount(face.likeCount)} likes"
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun DialSwapDetailDialog(
    face: DialSwapFace,
    catalogCacheDir: File,
    isFavorite: Boolean,
    isAlreadySaved: Boolean,
    isDownloading: Boolean,
    onDismiss: () -> Unit,
    onToggleFavorite: () -> Unit,
    onDownload: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(face.name) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                DialSwapPreviewImage(
                    url = face.coverUrl ?: face.iconUrl,
                    catalogCacheDir = catalogCacheDir,
                    contentDescription = face.name,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                )
                if (!face.aodUrl.isNullOrBlank()) {
                    Text(
                        text = tr("Pratinjau AOD", "AOD preview"),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    DialSwapPreviewImage(
                        url = face.aodUrl,
                        catalogCacheDir = catalogCacheDir,
                        contentDescription = tr("Pratinjau AOD", "AOD preview"),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(160.dp)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DialSwapFreeBadge()
                    if (face.hasAod) {
                        StatusBadge(text = "AOD", color = MaterialTheme.colorScheme.primary)
                    }
                    if (isAlreadySaved) {
                        StatusBadge(text = tr("Tersimpan", "Saved"), color = SuccessGreen)
                    }
                }
                if (face.description.isNotBlank()) {
                    Text(
                        text = face.description,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                DetailInfoRow(
                    tr("Penulis", "Author"),
                    face.author.ifBlank { tr("Penulis tidak diketahui", "Unknown author") }
                )
                if (face.categories.isNotEmpty()) {
                    DetailInfoRow(tr("Kategori", "Categories"), face.categories.joinToString(", "))
                }
                if (face.tags.isNotEmpty()) {
                    DetailInfoRow(tr("Tag", "Tags"), face.tags.joinToString(", ") { "#$it" })
                }
                DetailInfoRow(
                    tr("Layar", "Screen"),
                    buildString {
                        if (face.width > 0 && face.height > 0) append("${face.width}×${face.height}")
                        if (face.screen.isNotBlank()) {
                            if (isNotEmpty()) append(" • ")
                            append(face.screen)
                        }
                        if (face.shape.isNotBlank()) {
                            if (isNotEmpty()) append(" • ")
                            append(face.shape)
                        }
                    }.ifBlank { tr("Tidak tercantum", "Not listed") }
                )
                if (face.language.isNotBlank()) {
                    DetailInfoRow(tr("Bahasa", "Language"), face.language)
                }
                DetailInfoRow(
                    tr("Ukuran", "Size"),
                    if (face.sizeBytes > 0L) HwtArchiveEngine.formatBytes(face.sizeBytes)
                    else tr("Tidak tercantum", "Not listed")
                )
                DetailInfoRow(
                    tr("Unduhan", "Downloads"),
                    formatCompactCount(face.downloadCount)
                )
                DetailInfoRow(tr("Suka", "Likes"), formatCompactCount(face.likeCount))
                if (face.worksOn.isNotEmpty()) {
                    DetailInfoRow(tr("Cocok untuk", "Works on"), face.worksOn.joinToString(", "))
                }
                Text(
                    text = tr(
                        "Watchface gratis ini diunduh dari katalog online lalu dipasang lewat HuaFace.",
                        "This free watch face is downloaded from the online catalog and installed via HuaFace."
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(onClick = onToggleFavorite, modifier = Modifier.fillMaxWidth()) {
                    Icon(
                        imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp),
                        tint = if (isFavorite) ErrorRed else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (isFavorite) tr("Hapus dari Favorit", "Remove from Favorites")
                        else tr("Tandai Favorit", "Mark as Favorite")
                    )
                }
            }
        },
        confirmButton = {
            // Gratis saja: detail hanya menawarkan unduh & pasang
            // (favorit ada di isi dialog di atas).
            Button(onClick = onDownload, enabled = !isDownloading) {
                if (isDownloading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(15.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                } else {
                    Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                }
                Spacer(Modifier.width(5.dp))
                Text(
                    if (isDownloading) tr("Mengunduh...", "Downloading...")
                    else tr("Unduh & pasang", "Download & install")
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(tr("Tutup", "Close")) }
        }
    )
}

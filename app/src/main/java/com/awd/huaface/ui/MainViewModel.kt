package com.awd.huaface.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.awd.huaface.data.ble.BleManagerState
import com.awd.huaface.data.ble.BleWatchDevice
import com.awd.huaface.data.ble.HuaweiBleClient
import com.awd.huaface.data.ble.WatchFaceProtocol
import com.awd.huaface.data.ble.WatchFaceUploadMode
import com.awd.huaface.data.catalog.CatalogRepository
import com.awd.huaface.data.catalog.DialSwapCategory
import com.awd.huaface.data.catalog.DialSwapClient
import com.awd.huaface.data.catalog.DialSwapFace
import com.awd.huaface.data.catalog.toCatalogEntry
import com.awd.huaface.data.hwt.HwtArchiveEngine
import com.awd.huaface.data.hwt.WatchfaceBitmapRenderer
import com.awd.huaface.data.model.CatalogEntry
import com.awd.huaface.data.model.CatalogFeed
import com.awd.huaface.data.model.HwtInspectionResult
import com.awd.huaface.data.model.HwtMetadata
import com.awd.huaface.data.model.InstallRecord
import com.awd.huaface.data.model.DeviceDetection
import com.awd.huaface.data.model.WatchModel
import com.awd.huaface.data.model.reasonFor
import com.awd.huaface.data.model.WatchfaceDesign
import com.awd.huaface.data.model.WatchfaceItem
import com.awd.huaface.data.model.WatchfaceSourceType
import com.awd.huaface.data.storage.AppStorage
import com.awd.huaface.data.storage.CompanionAppStatus
import com.awd.huaface.data.storage.ReplaceHistoryRecord
import com.awd.huaface.data.storage.ReplaceHistoryStore
import com.awd.huaface.ui.i18n.AppLanguage
import com.awd.huaface.ui.i18n.LanguageMode
import com.awd.huaface.ui.i18n.ThemeMode
import com.awd.huaface.ui.i18n.tr
import android.content.Context
import com.awd.huaface.ui.screens.PendingHwtImport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import java.util.UUID

enum class AppTab(val label: String) {
    HOME("Beranda"),
    CATALOG("Katalog"),
    EDITOR("Desain"),
    HELP("Bantuan")
}

/** Which store the Catalog tab shows: the public DialSwap catalog or the user's own catalog.json. */
enum class StoreSource {
    DIALSWAP,
    CUSTOM
}

data class EditorDraft(
    val sourceWatchfaceId: String? = null,
    val sourceFilePath: String? = null,
    val metadata: HwtMetadata = HwtMetadata(),
    val design: WatchfaceDesign = WatchfaceDesign(),
    val targetModel: WatchModel = WatchModel.GT_5_PRO,
    val rawXmlOverride: String = "",
    val useRawXmlOverride: Boolean = false,
    val isAodPreview: Boolean = false,
    val preserveOriginalBinary: Boolean = true,
    val isDirty: Boolean = false
)

data class MainUiState(
    val activeTab: AppTab = AppTab.HOME,
    val showDevicePicker: Boolean = false,
    val selectedModel: WatchModel = WatchModel.GT_5_PRO,
    /** Model terdeteksi dari perangkat terhubung; null bila belum terhubung / tidak dikenal. */
    val detectedModel: WatchModel? = null,
    val detectedDeviceName: String? = null,
    val detectedWidthPx: Int? = null,
    val detectedHeightPx: Int? = null,
    val isDeviceConnected: Boolean = false,
    val isDarkTheme: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val language: AppLanguage = AppLanguage.ID,
    val languageMode: LanguageMode = LanguageMode.SYSTEM,
    val watchfaces: List<WatchfaceItem> = emptyList(),
    val selectedInstallId: String? = null,
    val pendingImport: PendingHwtImport? = null,
    val previewingItem: WatchfaceItem? = null,
    val editorDraft: EditorDraft = EditorDraft(),
    val currentInspection: HwtInspectionResult? = null,
    val catalogUrl: String = "",
    val catalogFeed: CatalogFeed? = null,
    val isLoadingCatalog: Boolean = false,
    val catalogError: String? = null,
    val downloadingCatalogId: String? = null,
    // DialSwap store (favorite ids are derived from dialSwapFavoriteFaces in the UI).
    val storeSource: StoreSource = StoreSource.DIALSWAP,
    val dialSwapItems: List<DialSwapFace> = emptyList(),
    val dialSwapTotal: Int = 0,
    val dialSwapPage: Int = 0,
    val dialSwapLoading: Boolean = false,
    val dialSwapLoadingMore: Boolean = false,
    val dialSwapError: String? = null,
    val dialSwapQuery: String = "",
    val dialSwapSort: String = "popular",
    val dialSwapCategory: String? = null,
    val dialSwapCategories: List<DialSwapCategory> = emptyList(),
    val dialSwapFitWatch: Boolean = true,
    val dialSwapFavoritesOnly: Boolean = false,
    val dialSwapFavoriteFaces: List<DialSwapFace> = emptyList(),
    val downloadingDialSwapId: String? = null,
    val isSavingHwt: Boolean = false,
    val installHistory: List<InstallRecord> = emptyList(),
    val companionApps: List<CompanionAppStatus> = emptyList(),
    val showSettings: Boolean = false,
    val cacheSizeBytes: Long = 0L,
    val messageBanner: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    val storage = AppStorage(application)
    private val uiPrefs = application.getSharedPreferences("huaface_ui_prefs", Context.MODE_PRIVATE)
    private val bleClient = HuaweiBleClient(application)

    /** Bumped on every DialSwap filter change so stale responses are discarded. */
    private var dialSwapRequestSeq = 0
    private var dialSwapCategoriesLoadStarted = false

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()
    val bleState: StateFlow<BleManagerState> = bleClient.state

    init {
        loadInitialData()
        observeConnectedDevice()
    }

    /** Bahasa efektif: pengaturan eksplisit menang, selain itu bahasa sistem. */
    fun effectiveLanguage(): AppLanguage = when (_uiState.value.languageMode) {
        LanguageMode.ID -> AppLanguage.ID
        LanguageMode.EN -> AppLanguage.EN
        LanguageMode.SYSTEM -> systemLanguage()
    }

    private fun systemLanguage(): AppLanguage =
        if (Locale.getDefault().language.equals("id", ignoreCase = true) ||
            Locale.getDefault().language.equals("in", ignoreCase = true)
        ) AppLanguage.ID else AppLanguage.EN

    private fun msg(id: String, en: String): String = tr(effectiveLanguage(), id, en)

    /**
     * Deteksi otomatis perangkat terhubung: begitu pairing selesai dan
     * DeviceParams terbaca, model efektif (header, filter Fits DialSwap,
     * penanda beda layar) mengikuti perangkat itu — urutan Band 10 ->
     * GT 5 maupun sebaliknya berubah sendiri tanpa tombol Ganti dan
     * tanpa restart. Face terpilih tidak diubah; ia hanya ditandai beda
     * layar terhadap perangkat baru. Resolusi tak dikenal: model null,
     * UI menampilkan nama perangkat + resolusi terbaca.
     */
    private fun observeConnectedDevice() {
        viewModelScope.launch {
            bleClient.state.collect { ble ->
                val paired = ble.stage == com.awd.huaface.data.ble.BlePairingStage.PAIRED
                val params = ble.watchParams
                val state = _uiState.value
                if (!paired) {
                    if (state.isDeviceConnected || state.detectedModel != null ||
                        state.detectedWidthPx != null
                    ) {
                        _uiState.update {
                            it.copy(
                                isDeviceConnected = false,
                                detectedModel = null,
                                detectedDeviceName = null,
                                detectedWidthPx = null,
                                detectedHeightPx = null
                            )
                        }
                    }
                    return@collect
                }
                val effective = DeviceDetection.resolve(
                    isConnected = true,
                    deviceName = ble.deviceModelName ?: ble.connectedName,
                    deviceWidthPx = params?.width,
                    deviceHeightPx = params?.height,
                    manualModel = state.selectedModel
                )
                val detectedW = if (params != null) effective.widthPx else null
                val detectedH = if (params != null) effective.heightPx else null
                if (state.isDeviceConnected &&
                    state.detectedModel == effective.model &&
                    state.detectedDeviceName == effective.deviceName &&
                    state.detectedWidthPx == detectedW &&
                    state.detectedHeightPx == detectedH
                ) {
                    return@collect
                }
                val previous = _uiState.value
                _uiState.update {
                    it.copy(
                        isDeviceConnected = true,
                        detectedModel = effective.model,
                        detectedDeviceName = effective.deviceName,
                        detectedWidthPx = detectedW,
                        detectedHeightPx = detectedH,
                        selectedModel = effective.model ?: it.selectedModel,
                        editorDraft = if (effective.model != null) {
                            it.editorDraft.copy(targetModel = effective.model)
                        } else {
                            it.editorDraft
                        }
                    )
                }
                if (effective.model != null && effective.model != previous.selectedModel) {
                    storage.setSelectedModel(effective.model)
                    val resolutionChanged =
                        previous.selectedModel.widthPx != effective.widthPx ||
                            previous.selectedModel.heightPx != effective.heightPx
                    if (resolutionChanged && previous.dialSwapFitWatch &&
                        (previous.dialSwapItems.isNotEmpty() || previous.dialSwapPage > 0)
                    ) {
                        resetDialSwapPaginationAndLoad()
                    }
                } else if (effective.model == null && params != null &&
                    previous.dialSwapFitWatch &&
                    (previous.dialSwapItems.isNotEmpty() || previous.dialSwapPage > 0) &&
                    (previous.detectedWidthPx != detectedW || previous.detectedHeightPx != detectedH)
                ) {
                    // Resolusi tak dikenal tetap jadi filter Fits apa adanya.
                    resetDialSwapPaginationAndLoad()
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        bleClient.disconnect()
    }

    private fun loadInitialData() {
        viewModelScope.launch(Dispatchers.IO) {
            val selectedModel = storage.getSelectedModel()
            val themeMode = ThemeMode.fromCode(uiPrefs.getString("theme_mode", null))
            val darkTheme = when (themeMode) {
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
                ThemeMode.SYSTEM -> storage.isDarkTheme()
            }
            val languageMode = LanguageMode.fromCode(uiPrefs.getString("language_mode", null))
            val language = when (languageMode) {
                LanguageMode.ID -> AppLanguage.ID
                LanguageMode.EN -> AppLanguage.EN
                LanguageMode.SYSTEM -> systemLanguage()
            }
            val showPicker = !storage.hasCompletedOnboarding()
            val catalogUrl = storage.getCatalogUrl()
            val storeSource = StoreSource.entries
                .firstOrNull { it.name == uiPrefs.getString("store_source", null) }
                ?: StoreSource.DIALSWAP
            // Free faces only: parseFaces already drops paid snapshot
            // entries; filter again so state can never hold a paid face.
            val dialSwapFavorites = DialSwapClient.parseFaces(storage.getDialSwapFavoritesJson())
                .filter { face -> !face.paid && (face.priceVnd ?: 0L) <= 0L }
            val items = storage.ensureDefaultWatchfaces()
            val history = storage.loadInstallHistory()
            val companions = storage.detectCompanionApps()
            val first = items.firstOrNull()
            val draft = if (first != null) {
                EditorDraft(
                    sourceWatchfaceId = first.id,
                    sourceFilePath = first.filePath,
                    metadata = first.metadata,
                    design = first.design,
                    targetModel = first.targetModel,
                    rawXmlOverride = HwtArchiveEngine.buildDescriptionXml(first.metadata),
                    preserveOriginalBinary = first.sourceType != WatchfaceSourceType.BUILT_IN
                )
            } else EditorDraft(targetModel = selectedModel)

            val inspection = first?.let { HwtArchiveEngine.inspectArchive(File(it.filePath), effectiveLanguage().code) }

            _uiState.update {
                it.copy(
                    showDevicePicker = showPicker,
                    selectedModel = selectedModel,
                    isDarkTheme = darkTheme,
                    themeMode = themeMode,
                    language = language,
                    languageMode = languageMode,
                    catalogUrl = catalogUrl,
                    storeSource = storeSource,
                    dialSwapFavoriteFaces = dialSwapFavorites,
                    watchfaces = items,
                    selectedInstallId = first?.id,
                    editorDraft = draft.copy(
                        rawXmlOverride = inspection?.rawDescriptionXml ?: draft.rawXmlOverride
                    ),
                    currentInspection = inspection,
                    installHistory = history,
                    companionApps = companions,
                    cacheSizeBytes = storage.cacheSizeBytes()
                )
            }

            bleClient.uiLanguageCode = effectiveLanguage().code
            if (catalogUrl.isNotBlank()) {
                refreshCatalog()
            }
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        uiPrefs.edit().putString("theme_mode", mode.code).apply()
        _uiState.update {
            it.copy(
                themeMode = mode,
                isDarkTheme = when (mode) {
                    ThemeMode.DARK -> true
                    ThemeMode.LIGHT -> false
                    ThemeMode.SYSTEM -> it.isDarkTheme
                }
            )
        }
    }

    fun setLanguageMode(mode: LanguageMode) {
        uiPrefs.edit().putString("language_mode", mode.code).apply()
        _uiState.update {
            it.copy(
                languageMode = mode,
                language = when (mode) {
                    LanguageMode.ID -> AppLanguage.ID
                    LanguageMode.EN -> AppLanguage.EN
                    LanguageMode.SYSTEM -> systemLanguage()
                }
            )
        }
    }

    fun setLanguage(language: AppLanguage) {
        bleClient.uiLanguageCode = language.code
        storage.setLanguageCode(language.code)
        uiPrefs.edit().putString(
            "language_mode",
            if (language == AppLanguage.EN) LanguageMode.EN.code else LanguageMode.ID.code
        ).apply()
        _uiState.update {
            it.copy(
                language = language,
                languageMode = if (language == AppLanguage.EN) LanguageMode.EN else LanguageMode.ID
            )
        }
        postMessage(
            if (language == AppLanguage.EN) "Language switched to English."
            else "Bahasa diubah ke Bahasa Indonesia."
        )
    }

    fun openDevicePicker() {
        _uiState.update { it.copy(showDevicePicker = true) }
    }

    fun confirmOnboardingModel(model: WatchModel) {
        if (_uiState.value.isDeviceConnected && _uiState.value.detectedWidthPx != null) {
            // Perangkat terhubung menang; pilihan manual tidak menimpanya.
            _uiState.update { it.copy(showDevicePicker = false) }
            postMessage(msg(
                "Model mengikuti perangkat yang terhubung secara otomatis.",
                "The model follows the connected device automatically."
            ))
            return
        }
        storage.setSelectedModel(model)
        storage.setOnboardingCompleted(true)
        _uiState.update { state ->
            state.copy(
                showDevicePicker = false,
                selectedModel = model,
                editorDraft = state.editorDraft.copy(
                    targetModel = model,
                    metadata = state.editorDraft.metadata.copy(screen = model.screenCode),
                    isDirty = true
                )
            )
        }
        postMessage(msg("Perangkat diset ke ${model.label}.", "Device set to ${model.label}."))
    }

    fun selectTab(tab: AppTab) {
        _uiState.update {
            it.copy(
                activeTab = tab,
                companionApps = if (tab == AppTab.HOME) storage.detectCompanionApps() else it.companionApps
            )
        }
    }

    fun toggleSettings(show: Boolean) {
        _uiState.update {
            it.copy(
                showSettings = show,
                cacheSizeBytes = if (show) storage.cacheSizeBytes() else it.cacheSizeBytes
            )
        }
    }

    fun clearMessage() {
        _uiState.update { it.copy(messageBanner = null) }
    }

    private fun postMessage(text: String) {
        _uiState.update { it.copy(messageBanner = text) }
    }

    fun setSelectedModel(model: WatchModel) {
        if (_uiState.value.isDeviceConnected && _uiState.value.detectedWidthPx != null) {
            postMessage(msg(
                "Model mengikuti perangkat yang terhubung secara otomatis.",
                "The model follows the connected device automatically."
            ))
            return
        }
        storage.setSelectedModel(model)
        val previous = _uiState.value
        _uiState.update { state ->
            state.copy(
                selectedModel = model,
                editorDraft = state.editorDraft.copy(
                    targetModel = model,
                    metadata = state.editorDraft.metadata.copy(screen = model.screenCode),
                    isDirty = true
                )
            )
        }
        // The "fit my watch" DialSwap filter follows the selected model:
        // reload page 1 when the resolution actually changes and the
        // DialSwap list was already loaded.
        val resolutionChanged =
            previous.selectedModel.widthPx != model.widthPx ||
                previous.selectedModel.heightPx != model.heightPx
        if (resolutionChanged && previous.dialSwapFitWatch &&
            (previous.dialSwapItems.isNotEmpty() || previous.dialSwapPage > 0)
        ) {
            resetDialSwapPaginationAndLoad()
        }
    }

    fun setDarkTheme(enabled: Boolean) {
        storage.setDarkTheme(enabled)
        uiPrefs.edit().putString(
            "theme_mode",
            if (enabled) ThemeMode.DARK.code else ThemeMode.LIGHT.code
        ).apply()
        _uiState.update {
            it.copy(
                isDarkTheme = enabled,
                themeMode = if (enabled) ThemeMode.DARK else ThemeMode.LIGHT
            )
        }
    }

    fun toggleFavorite(id: String) {
        val updated = _uiState.value.watchfaces.map {
            if (it.id == id) it.copy(isFavorite = !it.isFavorite) else it
        }
        storage.saveWatchfaces(updated)
        _uiState.update { state ->
            state.copy(
                watchfaces = updated,
                previewingItem = state.previewingItem?.let { p -> updated.firstOrNull { it.id == p.id } ?: p }
            )
        }
    }

    fun clearExportCache() {
        viewModelScope.launch(Dispatchers.IO) {
            storage.clearExportCache()
            storage.catalogCacheDir.listFiles()?.forEach { it.delete() }
            File(getApplication<Application>().cacheDir, "dialswap_cache").deleteRecursively()
            _uiState.update { it.copy(cacheSizeBytes = storage.cacheSizeBytes()) }
            postMessage(msg("Cache gambar & sementara dibersihkan.", "Image & temporary cache cleared."))
        }
    }

    // ---- Import .hwt with MANDATORY preview before saving / installing ----

    fun importWatchfaceUri(
        uri: Uri,
        sourceType: WatchfaceSourceType = WatchfaceSourceType.LOCAL_UPLOAD,
        sourceLabel: String = ""
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val imported = storage.importUriToDirectory(uri, storage.watchfacesDir, ".hwt")
            if (imported == null) {
                postMessage(msg("Gagal membaca file yang dipilih.", "Could not read the selected file."))
                return@launch
            }
            val (file, displayName) = imported
            stagePendingImport(
                file, displayName, sourceType,
                sourceLabel.ifBlank {
                    when (sourceType) {
                        WatchfaceSourceType.SHARED -> msg("Dibagikan", "Shared")
                        else -> msg("Upload File Lokal", "Local file upload")
                    }
                }
            )
        }
    }

    private fun stagePendingImport(
        file: File,
        displayName: String,
        sourceType: WatchfaceSourceType,
        sourceLabel: String
    ) {
        val inspection = HwtArchiveEngine.inspectArchive(file, effectiveLanguage().code)
        if (!inspection.isValidZip) {
            file.delete()
            postMessage(msg("File '$displayName' bukan arsip .hwt / ZIP yang valid.", "File '$displayName' is not a valid .hwt / ZIP archive."))
            return
        }
        val previewFile = File(storage.previewsDir, "${file.nameWithoutExtension}.jpg")
        val extracted = HwtArchiveEngine.extractPreviewCover(file, previewFile)
        val pending = PendingHwtImport(
            tempFilePath = file.absolutePath,
            displayName = displayName,
            fileSizeBytes = file.length(),
            previewImagePath = if (extracted) previewFile.absolutePath else null,
            inspection = inspection,
            sourceType = sourceType,
            sourceLabel = sourceLabel
        )
        _uiState.update { it.copy(pendingImport = pending) }
    }

    fun cancelPendingImport() {
        val pending = _uiState.value.pendingImport ?: return
        viewModelScope.launch(Dispatchers.IO) {
            File(pending.tempFilePath).delete()
            pending.previewImagePath?.let { File(it).delete() }
        }
        _uiState.update { it.copy(pendingImport = null) }
    }

    fun confirmPendingImport(installNow: Boolean) {
        val pending = _uiState.value.pendingImport ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val newItem = WatchfaceItem(
                id = UUID.randomUUID().toString(),
                fileName = pending.displayName,
                filePath = pending.tempFilePath,
                fileSizeBytes = pending.fileSizeBytes,
                metadata = pending.inspection.metadata,
                targetModel = pending.inspection.detectedModel,
                sourceType = pending.sourceType,
                sourceLabel = pending.sourceLabel,
                design = WatchfaceDesign(),
                addedAtMillis = System.currentTimeMillis(),
                previewImagePath = pending.previewImagePath
            )
            val updatedList = listOf(newItem) + _uiState.value.watchfaces
            storage.saveWatchfaces(updatedList)

            val bleParams = bleClient.state.value.watchParams
            val compat = com.awd.huaface.data.model.WatchCompatibility.checkAgainstDevice(
                screenCode = newItem.metadata.screen,
                fallbackModel = newItem.targetModel,
                targetModel = _uiState.value.selectedModel,
                deviceWidthPx = bleParams?.width,
                deviceHeightPx = bleParams?.height
            )
            if (installNow && !compat.isCompatible) {
                _uiState.update { state ->
                    state.copy(
                        pendingImport = null,
                        watchfaces = updatedList,
                        selectedInstallId = newItem.id,
                        currentInspection = pending.inspection,
                        activeTab = AppTab.CATALOG
                    )
                }
                postMessage(msg("Disimpan ke Koleksi saja: ", "Saved to Collection only: ") + compat.reasonFor(effectiveLanguage().code))
                return@launch
            }

            _uiState.update { state ->
                state.copy(
                    pendingImport = null,
                    watchfaces = updatedList,
                    selectedInstallId = newItem.id,
                    currentInspection = pending.inspection,
                    activeTab = if (installNow) AppTab.HOME else AppTab.CATALOG
                )
            }
            if (installNow) {
                if (bleClient.state.value.stage == com.awd.huaface.data.ble.BlePairingStage.PAIRED) {
                    installHwtDirectlyToWatch(newItem, null)
                } else {
                    postMessage(msg("'${newItem.metadata.title}' disimpan! Hubungkan jam di Langkah 1 lalu tekan Pasang.", "'${newItem.metadata.title}' saved! Connect your watch in Step 1, then tap Install."))
                }
            } else {
                postMessage(msg("'${newItem.metadata.title}' ditambahkan ke Koleksi Anda.", "'${newItem.metadata.title}' added to your Collection."))
            }
        }
    }

    fun openPreviewDialog(item: WatchfaceItem) {
        _uiState.update { it.copy(previewingItem = item) }
    }

    fun dismissPreviewDialog() {
        _uiState.update { it.copy(previewingItem = null) }
    }

    // ---- Dynamic Online Catalog Store (GitHub catalog.json / Cloudflare R2) ----

    fun saveCatalogUrlAndFetch(url: String) {
        val clean = url.trim()
        storage.setCatalogUrl(clean)
        _uiState.update { it.copy(catalogUrl = clean, catalogError = null) }
        refreshCatalog()
    }

    fun refreshCatalog() {
        val url = _uiState.value.catalogUrl.trim()
        if (url.isBlank()) return
        _uiState.update { it.copy(isLoadingCatalog = true, catalogError = null) }
        viewModelScope.launch {
            val result = CatalogRepository.fetchCatalog(url, effectiveLanguage().code)
            result.onSuccess { feed ->
                _uiState.update {
                    it.copy(
                        isLoadingCatalog = false,
                        catalogFeed = feed,
                        catalogError = null
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoadingCatalog = false,
                        catalogError = err.message ?: msg("Gagal memuat katalog online.", "Could not load the online catalog.")
                    )
                }
            }
        }
    }

    fun downloadCatalogEntry(entry: CatalogEntry) {
        _uiState.update { it.copy(downloadingCatalogId = entry.id) }
        viewModelScope.launch {
            val res = CatalogRepository.downloadHwtFile(entry, storage.watchfacesDir, effectiveLanguage().code)
            _uiState.update { it.copy(downloadingCatalogId = null) }
            res.onSuccess { file ->
                stagePendingImport(
                    file = file,
                    displayName = file.name,
                    sourceType = WatchfaceSourceType.STORE,
                    sourceLabel = _uiState.value.catalogFeed?.name ?: "Store Online"
                )
            }.onFailure { err ->
                postMessage(err.message ?: msg("Gagal mengunduh watchface.", "Could not download the watchface."))
            }
        }
    }

    // ---- DialSwap Store (public catalog at dialswap.shop) ----

    fun setStoreSource(source: StoreSource) {
        uiPrefs.edit().putString("store_source", source.name).apply()
        _uiState.update { it.copy(storeSource = source) }
        if (source == StoreSource.DIALSWAP) {
            ensureDialSwapLoaded()
        }
    }

    /** Loads DialSwap page 1 (and the category list once) if not loaded yet. */
    fun ensureDialSwapLoaded() {
        loadDialSwapCategoriesIfNeeded()
        val state = _uiState.value
        if (state.dialSwapItems.isEmpty() && state.dialSwapPage == 0 && !state.dialSwapLoading) {
            loadDialSwapFirstPage(forceRefresh = false)
        }
    }

    /** Force-reloads DialSwap page 1, bypassing the 30-minute cache. */
    fun refreshDialSwap() {
        loadDialSwapCategoriesIfNeeded()
        loadDialSwapFirstPage(forceRefresh = true)
    }

    fun loadMoreDialSwap() {
        val state = _uiState.value
        if (state.dialSwapLoading || state.dialSwapLoadingMore) return
        if (state.dialSwapPage < 1 || state.dialSwapItems.size >= state.dialSwapTotal) return
        val seq = dialSwapRequestSeq
        val requestedPage = state.dialSwapPage + 1
        _uiState.update { it.copy(dialSwapLoadingMore = true, dialSwapError = null) }
        viewModelScope.launch {
            val result = DialSwapClient.fetchFaces(
                cacheDir = dialSwapCacheDir(),
                query = state.dialSwapQuery,
                res = dialSwapRes(state),
                category = state.dialSwapCategory,
                sort = state.dialSwapSort,
                page = requestedPage,
                lang = effectiveLanguage().code
            )
            if (seq != dialSwapRequestSeq) return@launch
            result.onSuccess { page ->
                _uiState.update { current ->
                    val knownIds = current.dialSwapItems.mapTo(mutableSetOf()) { it.id }
                    current.copy(
                        dialSwapLoadingMore = false,
                        dialSwapError = null,
                        dialSwapItems = current.dialSwapItems +
                            page.items.filter { knownIds.add(it.id) },
                        dialSwapTotal = page.total,
                        dialSwapPage = maxOf(page.page, requestedPage)
                    )
                }
            }.onFailure { err ->
                // Keep the items already shown; only report the error.
                _uiState.update {
                    it.copy(
                        dialSwapLoadingMore = false,
                        dialSwapError = err.message
                            ?: msg(
                                "Gagal memuat halaman berikutnya. Periksa koneksi internet.",
                                "Could not load the next page. Check your internet connection."
                            )
                    )
                }
            }
        }
    }

    fun setDialSwapQuery(query: String) {
        val clean = query.trim()
        val state = _uiState.value
        if (clean == state.dialSwapQuery && state.dialSwapItems.isNotEmpty()) return
        _uiState.update { it.copy(dialSwapQuery = clean) }
        resetDialSwapPaginationAndLoad()
    }

    fun setDialSwapSort(sort: String) {
        val clean = sort.trim().lowercase()
            .takeIf { it in setOf("popular", "best", "new", "name") } ?: "popular"
        val state = _uiState.value
        if (clean == state.dialSwapSort && state.dialSwapItems.isNotEmpty()) return
        _uiState.update { it.copy(dialSwapSort = clean) }
        resetDialSwapPaginationAndLoad()
    }

    fun setDialSwapCategory(category: String?) {
        val clean = category?.trim()?.takeIf { it.isNotEmpty() }
        val state = _uiState.value
        if (clean == state.dialSwapCategory && state.dialSwapItems.isNotEmpty()) return
        _uiState.update { it.copy(dialSwapCategory = clean) }
        resetDialSwapPaginationAndLoad()
    }

    fun setDialSwapFitWatch(fitWatch: Boolean) {
        val state = _uiState.value
        if (fitWatch == state.dialSwapFitWatch && state.dialSwapItems.isNotEmpty()) return
        _uiState.update { it.copy(dialSwapFitWatch = fitWatch) }
        resetDialSwapPaginationAndLoad()
    }

    /** Favorites-only is a local filter in the UI; no reload needed. */
    fun setDialSwapFavoritesOnly(favoritesOnly: Boolean) {
        _uiState.update { it.copy(dialSwapFavoritesOnly = favoritesOnly) }
    }

    fun toggleDialSwapFavorite(face: DialSwapFace) {
        val current = _uiState.value.dialSwapFavoriteFaces
        val updated = if (current.any { it.id == face.id }) {
            current.filterNot { it.id == face.id }
        } else if (face.paid || (face.priceVnd ?: 0L) > 0L) {
            // Free faces only; a paid face is never favorited/shown.
            current
        } else {
            listOf(face) + current
        }
        storage.setDialSwapFavoritesJson(DialSwapClient.serializeFaces(updated))
        _uiState.update { it.copy(dialSwapFavoriteFaces = updated) }
    }

    /**
     * Downloads a free DialSwap face through the verified catalog path
     * (mandatory SHA-256 in [CatalogRepository.downloadHwtFile]) and stages
     * it for the mandatory import preview. Paid faces are never listed;
     * as a last safeguard they are also refused here without any file
     * request.
     */
    fun downloadDialSwapFace(face: DialSwapFace) {
        if (face.paid || (face.priceVnd ?: 0L) > 0L) {
            val priceText = face.priceVnd?.takeIf { it > 0L }?.let { price ->
                " (${formatVnd(price)})"
            }.orEmpty()
            postMessage(
                msg(
                    "\"${face.name.ifBlank { "Watchface ini" }}\" adalah watchface berbayar$priceText. " +
                        "HuaFace hanya mendukung watchface gratis.",
                    "\"${face.name.ifBlank { "This watchface" }}\" is a paid watchface$priceText. " +
                        "HuaFace only supports free watchfaces."
                )
            )
            return
        }
        if (_uiState.value.downloadingDialSwapId != null) {
            postMessage(msg("Unduhan katalog lain masih berjalan, tunggu sampai selesai.", "Another catalog download is still running; please wait."))
            return
        }
        _uiState.update { it.copy(downloadingDialSwapId = face.id) }
        viewModelScope.launch(Dispatchers.IO) {
            val result = CatalogRepository.downloadHwtFile(
                face.toCatalogEntry(),
                storage.watchfacesDir
            )
            _uiState.update { it.copy(downloadingDialSwapId = null) }
            result.onSuccess { file ->
                val displayName = HwtArchiveEngine.copyAndSanitizeFileName(
                    rawName = "${face.name.ifBlank { "watchface_${face.id}" }}.hwt",
                    fallbackTitle = "watchface_${face.id}"
                )
                stagePendingImport(
                    file = file,
                    displayName = displayName,
                    sourceType = WatchfaceSourceType.STORE,
                    sourceLabel = msg("Katalog Online — ", "Online Catalog — ") +
                        face.author.ifBlank { msg("penulis tidak diketahui", "unknown author") }
                )
            }.onFailure { err ->
                postMessage(err.message ?: msg("Gagal mengunduh watchface dari katalog online.", "Could not download the watchface from the online catalog."))
            }
        }
    }

    private fun dialSwapCacheDir(): File = getApplication<Application>().cacheDir

    /** Resolution filter for the selected watch, or null for all resolutions. */
    private fun dialSwapRes(state: MainUiState): String? =
        if (!state.dialSwapFitWatch) {
            null
        } else if (state.isDeviceConnected &&
            state.detectedWidthPx != null && state.detectedHeightPx != null
        ) {
            "${state.detectedWidthPx}x${state.detectedHeightPx}"
        } else {
            "${state.selectedModel.widthPx}x${state.selectedModel.heightPx}"
        }

    /**
     * Resets pagination for a filter change and loads page 1. The items
     * currently shown stay visible until the new page arrives (and are
     * kept if loading fails, alongside an honest error message).
     */
    private fun resetDialSwapPaginationAndLoad() {
        _uiState.update { it.copy(dialSwapPage = 0) }
        loadDialSwapFirstPage(forceRefresh = false)
    }

    private fun loadDialSwapFirstPage(forceRefresh: Boolean) {
        val seq = ++dialSwapRequestSeq
        val state = _uiState.value
        _uiState.update {
            it.copy(dialSwapLoading = true, dialSwapLoadingMore = false, dialSwapError = null)
        }
        viewModelScope.launch {
            val result = DialSwapClient.fetchFaces(
                cacheDir = dialSwapCacheDir(),
                query = state.dialSwapQuery,
                res = dialSwapRes(state),
                category = state.dialSwapCategory,
                sort = state.dialSwapSort,
                page = 1,
                lang = effectiveLanguage().code,
                forceRefresh = forceRefresh
            )
            if (seq != dialSwapRequestSeq) return@launch
            result.onSuccess { page ->
                _uiState.update {
                    it.copy(
                        dialSwapLoading = false,
                        dialSwapError = null,
                        dialSwapItems = page.items,
                        dialSwapTotal = page.total,
                        dialSwapPage = maxOf(page.page, 1)
                    )
                }
            }.onFailure { err ->
                // Keep whatever items were already shown.
                _uiState.update {
                    it.copy(
                        dialSwapLoading = false,
                        dialSwapError = err.message
                            ?: msg(
                                "Gagal memuat watchface dari katalog online. Periksa koneksi internet.",
                                "Could not load watchfaces from the online catalog. Check your internet connection."
                            )
                    )
                }
            }
        }
    }

    private fun loadDialSwapCategoriesIfNeeded() {
        if (dialSwapCategoriesLoadStarted) return
        if (_uiState.value.dialSwapCategories.isNotEmpty()) return
        dialSwapCategoriesLoadStarted = true
        viewModelScope.launch {
            DialSwapClient.fetchCategories(dialSwapCacheDir(), effectiveLanguage().code)
                .onSuccess { categories ->
                    _uiState.update { it.copy(dialSwapCategories = categories) }
                }
                .onFailure {
                    // Categories are optional chips; allow a retry on the
                    // next ensure/refresh instead of blocking the list.
                    dialSwapCategoriesLoadStarted = false
                }
        }
    }

    /** Indonesian thousand separators, e.g. 30000 -> "30.000 VND". */
    private fun formatVnd(priceVnd: Long): String {
        val digits = priceVnd.toString()
        val grouped = StringBuilder()
        digits.forEachIndexed { index, c ->
            if (index > 0 && (digits.length - index) % 3 == 0) grouped.append('.')
            grouped.append(c)
        }
        return "$grouped VND"
    }

    // ---- Collection Management ----

    fun deleteWatchface(id: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val target = _uiState.value.watchfaces.firstOrNull { it.id == id } ?: return@launch
            File(target.filePath).delete()
            target.previewImagePath?.let { File(it).delete() }
            val updated = _uiState.value.watchfaces.filterNot { it.id == id }
            storage.saveWatchfaces(updated)
            _uiState.update { state ->
                state.copy(
                    watchfaces = updated,
                    previewingItem = if (state.previewingItem?.id == id) null else state.previewingItem,
                    selectedInstallId = if (state.selectedInstallId == id) updated.firstOrNull()?.id else state.selectedInstallId
                )
            }
            postMessage(msg("'${target.metadata.title}' dihapus dari koleksi.", "'${target.metadata.title}' removed from the collection."))
        }
    }

    fun openInEditor(item: WatchfaceItem) {
        viewModelScope.launch(Dispatchers.IO) {
            val inspection = HwtArchiveEngine.inspectArchive(File(item.filePath), effectiveLanguage().code)
            _uiState.update {
                it.copy(
                    activeTab = AppTab.EDITOR,
                    previewingItem = null,
                    selectedInstallId = item.id,
                    currentInspection = inspection,
                    editorDraft = EditorDraft(
                        sourceWatchfaceId = item.id,
                        sourceFilePath = item.filePath,
                        metadata = item.metadata,
                        design = item.design,
                        targetModel = item.targetModel,
                        rawXmlOverride = inspection.rawDescriptionXml,
                        preserveOriginalBinary = item.sourceType != WatchfaceSourceType.BUILT_IN &&
                            item.sourceType != WatchfaceSourceType.EDITED,
                        isDirty = false
                    )
                )
            }
        }
    }

    fun createNewBlankWatchface() {
        val model = _uiState.value.selectedModel
        val uniqueTitle = HwtArchiveEngine.generateUniqueTitle(
            existingTitles = _uiState.value.watchfaces.map { it.metadata.title },
            baseName = msg("Desain Baru", "New Design")
        )
        val meta = HwtMetadata(
            title = uniqueTitle,
            titleCn = uniqueTitle,
            author = "Saya",
            designer = "HuaFace Studio",
            version = "2.1.1",
            screen = model.screenCode,
            briefInfo = "Dibuat dari HuaFace Studio"
        )
        _uiState.update {
            it.copy(
                activeTab = AppTab.EDITOR,
                currentInspection = null,
                editorDraft = EditorDraft(
                    sourceWatchfaceId = null,
                    sourceFilePath = null,
                    metadata = meta,
                    design = WatchfaceDesign(),
                    targetModel = model,
                    rawXmlOverride = HwtArchiveEngine.buildDescriptionXml(meta),
                    preserveOriginalBinary = false,
                    useRawXmlOverride = false,
                    isDirty = true
                )
            )
        }
        postMessage(msg("Membuat desain baru: '$uniqueTitle'", "Creating a new design: '$uniqueTitle'"))
    }

    fun selectForInstall(item: WatchfaceItem) {
        viewModelScope.launch(Dispatchers.IO) {
            val inspection = HwtArchiveEngine.inspectArchive(File(item.filePath), effectiveLanguage().code)
            _uiState.update {
                it.copy(
                    activeTab = AppTab.HOME,
                    previewingItem = null,
                    selectedInstallId = item.id,
                    currentInspection = inspection
                )
            }
        }
    }

    // ---- Editor mutations ----

    fun updateDraftMetadata(transform: (HwtMetadata) -> HwtMetadata) {
        _uiState.update { state ->
            val newMeta = transform(state.editorDraft.metadata)
            state.copy(
                editorDraft = state.editorDraft.copy(
                    metadata = newMeta,
                    rawXmlOverride = if (state.editorDraft.useRawXmlOverride) state.editorDraft.rawXmlOverride
                    else HwtArchiveEngine.buildDescriptionXml(newMeta),
                    isDirty = true
                )
            )
        }
    }

    fun updateDraftDesign(transform: (WatchfaceDesign) -> WatchfaceDesign) {
        _uiState.update { state ->
            state.copy(editorDraft = state.editorDraft.copy(design = transform(state.editorDraft.design), isDirty = true))
        }
    }

    fun setDraftModel(model: WatchModel) {
        _uiState.update { state ->
            val screenChanged = model.screenCode != state.editorDraft.targetModel.screenCode
            val newMeta = state.editorDraft.metadata.copy(
                screen = model.screenCode,
                version = if (screenChanged && !state.editorDraft.metadata.version.startsWith("2.")) "2.1.1" else state.editorDraft.metadata.version
            )
            state.copy(
                editorDraft = state.editorDraft.copy(
                    targetModel = model,
                    metadata = newMeta,
                    preserveOriginalBinary = if (screenChanged) false else state.editorDraft.preserveOriginalBinary,
                    useRawXmlOverride = if (screenChanged) false else state.editorDraft.useRawXmlOverride,
                    rawXmlOverride = HwtArchiveEngine.buildDescriptionXml(newMeta),
                    isDirty = true
                )
            )
        }
    }

    fun toggleAodPreview() {
        _uiState.update { it.copy(editorDraft = it.editorDraft.copy(isAodPreview = !it.editorDraft.isAodPreview)) }
    }

    fun setPreserveOriginalBinary(preserve: Boolean) {
        _uiState.update { it.copy(editorDraft = it.editorDraft.copy(preserveOriginalBinary = preserve, isDirty = true)) }
    }

    fun updateRawXml(xml: String) {
        _uiState.update { it.copy(editorDraft = it.editorDraft.copy(rawXmlOverride = xml, useRawXmlOverride = true, isDirty = true)) }
    }

    fun resetRawXmlToForm() {
        _uiState.update { state ->
            state.copy(editorDraft = state.editorDraft.copy(rawXmlOverride = HwtArchiveEngine.buildDescriptionXml(state.editorDraft.metadata), useRawXmlOverride = false))
        }
    }

    fun importBackgroundImageUri(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val imported = storage.importUriToDirectory(uri, storage.backgroundsDir, ".jpg")
            if (imported == null) {
                postMessage(msg("Gagal memuat gambar background.", "Could not load the background image."))
                return@launch
            }
            val (file, _) = imported
            _uiState.update { state ->
                state.copy(
                    editorDraft = state.editorDraft.copy(
                        design = state.editorDraft.design.copy(customBackgroundPath = file.absolutePath),
                        preserveOriginalBinary = false,
                        isDirty = true
                    )
                )
            }
            postMessage(msg("Background foto diterapkan.", "Photo background applied."))
        }
    }

    fun clearCustomBackground() {
        updateDraftDesign { it.copy(customBackgroundPath = null) }
    }

    fun saveRepackedHwt(goToInstall: Boolean = false) {
        val draft = _uiState.value.editorDraft
        _uiState.update { it.copy(isSavingHwt = true) }

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val existingTitles = _uiState.value.watchfaces.map { it.metadata.title }
                val rawTitle = draft.metadata.title.trim().ifBlank { "Desain Baru" }
                val finalTitle = if (existingTitles.any { it.equals(rawTitle, ignoreCase = true) }) {
                    HwtArchiveEngine.generateUniqueTitle(existingTitles, rawTitle)
                } else rawTitle

                val safeName = HwtArchiveEngine.copyAndSanitizeFileName(finalTitle, "custom_watchface")
                val outFile = File(storage.watchfacesDir, "${System.currentTimeMillis()}_$safeName")
                val sourceFile = draft.sourceFilePath?.let { File(it) }

                val shouldCompileNew = sourceFile == null || !sourceFile.exists() || !draft.preserveOriginalBinary
                val effectiveMeta = draft.metadata.copy(
                    title = finalTitle,
                    titleCn = finalTitle,
                    screen = draft.targetModel.screenCode,
                    version = if (shouldCompileNew && !draft.metadata.version.startsWith("2.")) "2.1.1" else draft.metadata.version
                )
                val coverBytes = WatchfaceBitmapRenderer.renderPreviewJpeg(draft.design, effectiveMeta, draft.targetModel, draft.targetModel.resolutionPx)
                val iconBytes = WatchfaceBitmapRenderer.renderPreviewJpeg(draft.design, effectiveMeta, draft.targetModel, 240)
                val xmlOverride = if (draft.useRawXmlOverride && finalTitle == rawTitle) draft.rawXmlOverride else null
                val compiledBin = if (shouldCompileNew) {
                    WatchfaceBitmapRenderer.compileWatchfaceBinary(draft.design, effectiveMeta, draft.targetModel)
                } else null

                if (sourceFile != null && sourceFile.exists() && draft.preserveOriginalBinary) {
                    HwtArchiveEngine.repackArchive(sourceFile, outFile, effectiveMeta, draft.design, draft.targetModel, coverBytes, iconBytes, xmlOverride, true, null)
                } else {
                    HwtArchiveEngine.createWatchfaceArchive(outFile, effectiveMeta, draft.design, draft.targetModel, coverBytes, iconBytes, xmlOverride, compiledBin)
                }

                val previewFile = File(storage.previewsDir, "${outFile.nameWithoutExtension}.jpg")
                previewFile.writeBytes(coverBytes)
                val inspection = HwtArchiveEngine.inspectArchive(outFile, effectiveLanguage().code)
                val newItem = WatchfaceItem(
                    id = UUID.randomUUID().toString(),
                    fileName = safeName,
                    filePath = outFile.absolutePath,
                    fileSizeBytes = outFile.length(),
                    metadata = inspection.metadata,
                    targetModel = draft.targetModel,
                    sourceType = WatchfaceSourceType.EDITED,
                    sourceLabel = "HuaFace Studio",
                    design = draft.design,
                    addedAtMillis = System.currentTimeMillis(),
                    previewImagePath = previewFile.absolutePath
                )

                val updatedList = listOf(newItem) + _uiState.value.watchfaces
                storage.saveWatchfaces(updatedList)

                _uiState.update { state ->
                    state.copy(
                        isSavingHwt = false,
                        watchfaces = updatedList,
                        selectedInstallId = newItem.id,
                        currentInspection = inspection,
                        activeTab = if (goToInstall) AppTab.HOME else state.activeTab,
                        editorDraft = draft.copy(
                            sourceWatchfaceId = newItem.id,
                            sourceFilePath = outFile.absolutePath,
                            metadata = inspection.metadata,
                            rawXmlOverride = inspection.rawDescriptionXml,
                            useRawXmlOverride = false,
                            preserveOriginalBinary = false,
                            isDirty = false
                        )
                    )
                }
                postMessage(msg("'$finalTitle' berhasil disimpan!", "'$finalTitle' saved successfully!"))
            } catch (e: Exception) {
                _uiState.update { it.copy(isSavingHwt = false) }
                postMessage(msg("Gagal menyimpan .hwt: ${e.message}", "Could not save the .hwt: ${e.message}"))
            }
        }
    }

    // ---- Direct BLE Installation (Dual Transport RFCOMM + BLE GATT) ----

    fun refreshBleEnvironment() = bleClient.refreshEnvironment()
    fun startBleScan() = bleClient.startScan()
    fun stopBleScan() = bleClient.stopScan()
    fun connectBleDevice(device: BleWatchDevice) = bleClient.connect(device)
    fun disconnectBle() = bleClient.disconnect()
    fun pairBleWatch() = bleClient.startPairing()
    fun confirmBleRebind() = bleClient.confirmRebindAndPair()
    fun cancelBleRebind() = bleClient.cancelRebind()
    fun forgetBlePairing() {
        val ble = bleClient.state.value
        val addr = ble.connectedAddress ?: ble.lastDeviceAddress ?: return
        val name = ble.connectedName ?: ble.lastDeviceName ?: addr
        // Reset saat terhubung: putuskan sesi dengan bersih dulu.
        if (ble.connectedAddress != null) bleClient.disconnect()
        bleClient.forgetPairingKey(addr)
        postMessage(
            msg(
                "Kunci pairing $name dihapus. Ketuk Hubungkan untuk pairing ulang (PIN).",
                "Pairing key for $name removed. Tap Connect to pair again (PIN)."
            )
        )
    }
    fun refreshWatchInstalledFaces() = bleClient.refreshWatchInfo()
    fun setBleUploadMode(mode: WatchFaceUploadMode) = bleClient.setUploadMode(mode)
    fun setBleSendSetup(enabled: Boolean) = bleClient.setSendSetupAfterPairing(enabled)
    fun setBleHuaweiAccountId(id: String) = bleClient.setHuaweiAccountId(id)
    fun clearBleLogs() = bleClient.clearLogs()
    fun activateOnWatch(face: WatchFaceProtocol.InstalledWatchFace) = bleClient.activateWatchFaceOnWatch(face)
    fun deleteOnWatch(face: WatchFaceProtocol.InstalledWatchFace) = bleClient.deleteWatchFaceOnWatch(face)


    /** Pulihkan face lama dari file lokal (bukan backup dari jam; protokol tidak bisa mengunduh face). */
    fun restorePreviousFace(record: ReplaceHistoryRecord) {
        val path = record.restoreSourcePath ?: return
        val file = File(path)
        if (!file.isFile) { postMessage(msg("File lokal face lama sudah tidak ada; pulihkan lewat Huawei Health.", "The previous face local file is gone; restore it via Huawei Health.")); return }
        val slot = bleClient.state.value.installedFaces
            .firstOrNull { it.name == record.oldFaceId && it.isReplaceable }
        val item = _uiState.value.watchfaces.firstOrNull { it.filePath == path }
        if (slot != null) {
            ReplaceHistoryStore(getApplication<Application>().filesDir).recordBeforeReplace(
                oldFace = slot,
                newFaceName = item?.metadata?.title ?: record.oldFaceName,
                newSourcePath = path,
                collection = _uiState.value.watchfaces
            )
        }
        if (item != null) installHwtDirectlyToWatch(item, slot) else bleClient.installHwtDirectly(file, slot)
    }

    fun installHwtDirectlyToWatch(item: WatchfaceItem, replaceTarget: WatchFaceProtocol.InstalledWatchFace? = null) {
        val bleParams = bleClient.state.value.watchParams
        val compat = com.awd.huaface.data.model.WatchCompatibility.checkAgainstDevice(
            screenCode = item.metadata.screen,
            fallbackModel = item.targetModel,
            targetModel = _uiState.value.selectedModel,
            deviceWidthPx = bleParams?.width,
            deviceHeightPx = bleParams?.height
        )
        if (!compat.isCompatible) {
            postMessage(compat.reasonFor(effectiveLanguage().code))
            return
        }
        bleClient.installHwtDirectly(File(item.filePath), replaceTarget)
        val entry = InstallRecord(
            id = UUID.randomUUID().toString(),
            watchfaceId = item.id,
            title = item.metadata.title,
            fileName = item.fileName,
            modelLabel = item.targetModel.shortLabel,
            method = if (replaceTarget != null) "Timpa (Replace)" else "Pasang Langsung",
            timestampMillis = System.currentTimeMillis(),
            status = if (replaceTarget != null) "Timpa ${replaceTarget.displayTitle ?: replaceTarget.name}" else "Dikirim ke jam"
        )
        val updated = listOf(entry) + _uiState.value.installHistory
        storage.saveInstallHistory(updated)
        _uiState.update { it.copy(installHistory = updated) }
    }
}

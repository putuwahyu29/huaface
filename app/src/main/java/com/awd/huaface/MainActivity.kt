package com.awd.huaface

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.awd.huaface.data.model.WatchfaceSourceType
import com.awd.huaface.data.update.AppUpdateChecker
import com.awd.huaface.data.update.UpdateCheckResult
import com.awd.huaface.ui.AppTab
import com.awd.huaface.ui.MainViewModel
import com.awd.huaface.ui.i18n.AppLanguage
import com.awd.huaface.ui.i18n.LanguageMode
import com.awd.huaface.ui.i18n.LocalAppLanguage
import com.awd.huaface.ui.i18n.ThemeMode
import java.io.File
import java.util.Locale
import com.awd.huaface.ui.i18n.tr
import com.awd.huaface.ui.screens.CatalogScreen
import com.awd.huaface.ui.screens.DevicePickerScreen
import com.awd.huaface.ui.screens.EditorScreen
import com.awd.huaface.ui.screens.HelpFaqScreen
import com.awd.huaface.ui.screens.HomeWizardScreen
import com.awd.huaface.ui.screens.PendingImportPreviewDialog
import com.awd.huaface.ui.screens.SettingsBottomSheet
import com.awd.huaface.ui.screens.WatchfaceDetailPreviewDialog
import com.awd.huaface.ui.theme.HuaFaceStudioTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        installCrashLogger()
        enableEdgeToEdge()
        handleIncomingIntent(intent)

        setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            val systemDark = isSystemInDarkTheme()
            val effectiveDark = when (state.themeMode) {
                ThemeMode.SYSTEM -> systemDark
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
            }
            val effectiveLanguage = when (state.languageMode) {
                LanguageMode.SYSTEM ->
                    if (Locale.getDefault().language.equals("id", ignoreCase = true) ||
                        Locale.getDefault().language.equals("in", ignoreCase = true)
                    ) AppLanguage.ID else AppLanguage.EN
                LanguageMode.ID -> AppLanguage.ID
                LanguageMode.EN -> AppLanguage.EN
            }
            HuaFaceStudioTheme(darkTheme = effectiveDark) {
                androidx.compose.runtime.CompositionLocalProvider(LocalAppLanguage provides effectiveLanguage) {
                    HuaFaceStudioApp(viewModel = viewModel)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val incomingUri: Uri? = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
            }
            else -> null
        }
        if (incomingUri != null) {
            viewModel.importWatchfaceUri(
                uri = incomingUri,
                sourceType = WatchfaceSourceType.SHARED,
                sourceLabel = ""
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HuaFaceStudioApp(viewModel: MainViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val bleState by viewModel.bleState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = androidx.compose.ui.platform.LocalContext.current
    var availableUpdate by remember { mutableStateOf<com.awd.huaface.data.update.AppReleaseInfo?>(null) }

    LaunchedEffect(Unit) {
        val prefs = context.getSharedPreferences("huaface_update_prefs", android.content.Context.MODE_PRIVATE)
        val lastCheck = prefs.getLong("last_auto_check_ms", 0L)
        val now = System.currentTimeMillis()
        if (now - lastCheck >= AppUpdateChecker.AUTO_CHECK_INTERVAL_MS) {
            prefs.edit().putLong("last_auto_check_ms", now).apply()
            val langCode = if (state.language == com.awd.huaface.ui.i18n.AppLanguage.EN) "en" else "id"
            val result = AppUpdateChecker.checkForUpdates(BuildConfig.VERSION_NAME, langCode)
            if (result is UpdateCheckResult.UpdateAvailable) {
                availableUpdate = result.release
            }
        }
    }

    val updateRelease = availableUpdate
    if (updateRelease != null) {
        val rel = updateRelease
        AlertDialog(
            onDismissRequest = { availableUpdate = null },
            title = { Text(tr("Pembaruan Tersedia (${rel.tagName})", "Update Available (${rel.tagName})")) },
            text = {
                Text(
                    buildString {
                        append(
                            tr(
                                "Versi baru HuaFace Studio (${rel.tagName}) tersedia. Saat ini Anda memakai v${BuildConfig.VERSION_NAME}.",
                                "A new version of HuaFace Studio (${rel.tagName}) is available. You are on v${BuildConfig.VERSION_NAME}."
                            )
                        )
                        if (rel.notes.isNotBlank()) {
                            append("\n\n")
                            append(rel.notes.take(400))
                        }
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(rel.preferredDownloadUrl))
                            )
                        }
                        availableUpdate = null
                    }
                ) {
                    Text(tr("Unduh APK Terbaru", "Download Latest APK"))
                }
            },
            dismissButton = {
                TextButton(onClick = { availableUpdate = null }) {
                    Text(tr("Nanti", "Later"))
                }
            }
        )
    }

    if (state.showDevicePicker) {
        DevicePickerScreen(
            selectedModel = state.selectedModel,
            onConfirmModel = viewModel::confirmOnboardingModel
        )
        return
    }

    val blePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.refreshBleEnvironment()
        viewModel.startBleScan()
    }

    val hwtPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importWatchfaceUri(
                uri = uri,
                sourceType = WatchfaceSourceType.LOCAL_UPLOAD,
                sourceLabel = ""
            )
        }
    }

    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.importBackgroundImageUri(uri)
        }
    }

    LaunchedEffect(state.messageBanner) {
        val msg = state.messageBanner
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearMessage()
        }
    }

    // Rebind eksplisit: pairing segar ditolak jam/band (mis. sesudah ganti
    // package aplikasi, jam masih mengikat identitas lama). Pengguna harus
    // menyetujui rotasi identitas perangkat ini sebelum pairing diulang.
    if (bleState.rebindConfirmationRequired) {
        AlertDialog(
            onDismissRequest = { viewModel.cancelBleRebind() },
            title = {
                Text(tr("Pairing ulang diperlukan", "Re-pairing required"))
            },
            text = {
                Text(
                    bleState.rebindReason ?: tr(
                        "Jam/band menolak pairing ini, kemungkinan karena masih mengikat identitas aplikasi lama. " +
                            "Lanjutkan untuk membuat identitas baru khusus perangkat ini dan pairing ulang. " +
                            "Ini dapat mengubah cara jam/band terhubung ke aplikasi lain. " +
                            "Pastikan Huawei Health di-Paksa Berhenti (jangan unpair) dan setujui prompt di jam/band bila muncul.",
                        "The watch/band rejected this pairing, possibly because it still binds the old app identity. " +
                            "Continue to create a new identity for this device only and pair again. " +
                            "This may change how the watch/band connects to other apps. " +
                            "Force-stop Huawei Health (do not unpair) and approve any prompt on the watch/band."
                    )
                )
            },
            confirmButton = {
                Button(onClick = { viewModel.confirmBleRebind() }) {
                    Text(tr("Lanjutkan pairing ulang", "Continue re-pairing"))
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.cancelBleRebind() }) {
                    Text(tr("Batal", "Cancel"))
                }
            }
        )
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            CenterAlignedTopAppBar(
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                navigationIcon = {
                    IconButton(onClick = { viewModel.openDevicePicker() }) {
                        Icon(
                            Icons.Rounded.Watch,
                            contentDescription = tr("Ganti Perangkat", "Switch Device"),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                },
                title = {
                    Text(
                        text = when (state.activeTab) {
                            AppTab.HOME -> "HuaFace Studio"
                            AppTab.CATALOG -> tr("Katalog", "Catalog")
                            AppTab.EDITOR -> tr("Desain", "Design")
                            AppTab.HELP -> tr("Bantuan", "Help")
                        },
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                    )
                },
                actions = {
                    IconButton(onClick = { viewModel.toggleSettings(true) }) {
                        Icon(Icons.Rounded.Settings, contentDescription = tr("Pengaturan", "Settings"))
                    }
                }
            )
        },
        bottomBar = {
            androidx.compose.foundation.layout.Column {
                androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    AppTab.entries.forEach { tab ->
                        val icon = when (tab) {
                            AppTab.HOME -> Icons.Rounded.Home
                            AppTab.CATALOG -> Icons.Rounded.Storefront
                            AppTab.EDITOR -> Icons.Rounded.Edit
                            AppTab.HELP -> Icons.AutoMirrored.Rounded.HelpOutline
                        }
                        val tabLabel = when (tab) {
                            AppTab.HOME -> tr("Beranda", "Home")
                            AppTab.CATALOG -> tr("Katalog", "Catalog")
                            AppTab.EDITOR -> tr("Desain", "Design")
                            AppTab.HELP -> tr("Bantuan", "Help")
                        }
                        NavigationBarItem(
                            selected = state.activeTab == tab,
                            onClick = { viewModel.selectTab(tab) },
                            icon = { Icon(icon, contentDescription = tabLabel) },
                            label = { Text(tabLabel) },
                            colors = androidx.compose.material3.NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (state.activeTab) {
                AppTab.HOME -> HomeWizardScreen(
                    state = state,
                    bleState = bleState,
                    onChangeDeviceModel = viewModel::openDevicePicker,
                    onPickHwtFile = { hwtPickerLauncher.launch(arrayOf("*/*")) },
                    onOpenCatalog = { viewModel.selectTab(AppTab.CATALOG) },
                    onSelectItem = { item -> viewModel.selectForInstall(item) },
                    onRestorePreviousFace = viewModel::restorePreviousFace,
                    onEditItem = viewModel::openInEditor,
                    onPreviewItem = viewModel::openPreviewDialog,
                    onRequestBleScan = {
                        if (bleState.hasPermissions) {
                            viewModel.startBleScan()
                        } else {
                            val perms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                arrayOf(
                                    android.Manifest.permission.BLUETOOTH_SCAN,
                                    android.Manifest.permission.BLUETOOTH_CONNECT
                                )
                            } else {
                                arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION)
                            }
                            blePermissionLauncher.launch(perms)
                        }
                    },
                    onStopBleScan = viewModel::stopBleScan,
                    onConnectDevice = viewModel::connectBleDevice,
                    onDisconnectBle = viewModel::disconnectBle,
                    onPairWatch = viewModel::pairBleWatch,
                    onForgetPairing = viewModel::forgetBlePairing,
                    onRefreshWatch = viewModel::refreshWatchInstalledFaces,
                    onSetUploadMode = viewModel::setBleUploadMode,
                    onSetSendSetup = viewModel::setBleSendSetup,
                    onSetAccountId = viewModel::setBleHuaweiAccountId,
                    onInstallDirectly = viewModel::installHwtDirectlyToWatch,
                    onActivateOnWatch = viewModel::activateOnWatch,
                    onDeleteOnWatch = viewModel::deleteOnWatch,
                    onClearBleLogs = viewModel::clearBleLogs
                )

                AppTab.CATALOG -> CatalogScreen(
                    state = state,
                    catalogCacheDir = viewModel.storage.catalogCacheDir,
                    onPickHwtFile = { hwtPickerLauncher.launch(arrayOf("*/*")) },
                    onCreateNew = viewModel::createNewBlankWatchface,
                    onTapCollectionItem = viewModel::openPreviewDialog,
                    onSaveCatalogUrlAndFetch = viewModel::saveCatalogUrlAndFetch,
                    onRefreshCatalog = viewModel::refreshCatalog,
                    onDownloadCatalogEntry = viewModel::downloadCatalogEntry,
                    onToggleFavorite = { item -> viewModel.toggleFavorite(item.id) },
                    onSetStoreSource = viewModel::setStoreSource,
                    onEnsureDialSwapLoaded = viewModel::ensureDialSwapLoaded,
                    onRefreshDialSwap = viewModel::refreshDialSwap,
                    onLoadMoreDialSwap = viewModel::loadMoreDialSwap,
                    onSetDialSwapQuery = viewModel::setDialSwapQuery,
                    onSetDialSwapSort = viewModel::setDialSwapSort,
                    onSetDialSwapCategory = viewModel::setDialSwapCategory,
                    onSetDialSwapFitWatch = viewModel::setDialSwapFitWatch,
                    onSetDialSwapFavoritesOnly = viewModel::setDialSwapFavoritesOnly,
                    onToggleDialSwapFavorite = viewModel::toggleDialSwapFavorite,
                    onDownloadDialSwapFace = viewModel::downloadDialSwapFace
                )

                AppTab.EDITOR -> EditorScreen(
                    state = state,
                    onCreateNew = viewModel::createNewBlankWatchface,
                    onOpenSavedDesign = viewModel::openInEditor,
                    onPickBackgroundImage = {
                        imagePickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    onClearBackgroundImage = viewModel::clearCustomBackground,
                    onUpdateDesign = viewModel::updateDraftDesign,
                    onUpdateMetadata = viewModel::updateDraftMetadata,
                    onSetDraftModel = viewModel::setDraftModel,
                    onToggleAod = viewModel::toggleAodPreview,
                    onSetPreserveBinary = viewModel::setPreserveOriginalBinary,
                    onUpdateRawXml = viewModel::updateRawXml,
                    onResetRawXml = viewModel::resetRawXmlToForm,
                    onSaveHwt = viewModel::saveRepackedHwt
                )

                AppTab.HELP -> HelpFaqScreen(state = state)
            }
        }
    }

    // Preview modal right after importing a .hwt or downloading from Online Store
    state.pendingImport?.let { pending ->
        PendingImportPreviewDialog(
            pending = pending,
            selectedModel = state.selectedModel,
            connectedWidthPx = bleState.watchParams?.width,
            connectedHeightPx = bleState.watchParams?.height,
            onCancel = viewModel::cancelPendingImport,
            onSaveOnly = { viewModel.confirmPendingImport(installNow = false) },
            onSaveAndInstall = { viewModel.confirmPendingImport(installNow = true) }
        )
    }

    // Preview modal when tapping an item in Collection / Home
    state.previewingItem?.let { item ->
        WatchfaceDetailPreviewDialog(
            item = item,
            selectedModel = state.selectedModel,
            connectedWidthPx = bleState.watchParams?.width,
            connectedHeightPx = bleState.watchParams?.height,
            onDismiss = viewModel::dismissPreviewDialog,
            onEdit = { viewModel.openInEditor(item) },
            onSelectForInstall = { viewModel.selectForInstall(item) },
            onDelete = { viewModel.deleteWatchface(item.id) }
        )
    }

    if (state.showSettings) {
        SettingsBottomSheet(
            state = state,
            huaweiAccountId = bleState.huaweiAccountId,
            onDismiss = { viewModel.toggleSettings(false) },
            onSelectModel = viewModel::setSelectedModel,
            onSelectLanguage = viewModel::setLanguage,
            onSetAccountId = viewModel::setBleHuaweiAccountId,
            onToggleDarkTheme = viewModel::setDarkTheme,
            onClearCache = viewModel::clearExportCache,
            bleLogs = bleState.logs,
            onClearBleLogs = viewModel::clearBleLogs,
            onRestorePreviousFace = { viewModel.selectTab(AppTab.HOME); viewModel.restorePreviousFace(it) }
        )
    }
}

/** Menyimpan laporan crash terakhir ke file internal; ditampilkan hanya di Pengaturan/Bantuan. */
private fun ComponentActivity.installCrashLogger() {
    val previous = Thread.getDefaultUncaughtExceptionHandler()
    Thread.setDefaultUncaughtExceptionHandler { thread, error ->
        try {
            val dir = File(filesDir, "diagnostics").apply { mkdirs() }
            File(dir, "last_crash.log").writeText(
                "Waktu: ${java.util.Date()}\nThread: ${thread.name}\n" +
                    android.util.Log.getStackTraceString(error)
            )
        } catch (_: Exception) {
        }
        previous?.uncaughtException(thread, error)
    }
}

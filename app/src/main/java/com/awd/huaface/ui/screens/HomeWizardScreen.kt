package com.awd.huaface.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.awd.huaface.BuildConfig
import com.awd.huaface.data.ble.BleManagerState
import com.awd.huaface.data.ble.BlePairingStage
import com.awd.huaface.data.ble.UploadStage
import com.awd.huaface.data.ble.BleWatchDevice
import com.awd.huaface.data.ble.WatchFaceProtocol
import com.awd.huaface.data.ble.WatchFaceUploadMode
import com.awd.huaface.data.hwt.HwtArchiveEngine
import com.awd.huaface.data.model.DeviceDetection
import com.awd.huaface.data.model.ScreenShape
import com.awd.huaface.data.model.WatchfaceItem
import com.awd.huaface.data.model.reasonFor
import com.awd.huaface.data.model.WatchfaceSourceType
import com.awd.huaface.data.storage.ReplaceHistoryRecord
import com.awd.huaface.data.storage.ReplaceHistoryStore
import com.awd.huaface.data.storage.ReplaceOutcome
import com.awd.huaface.ui.MainUiState
import com.awd.huaface.ui.components.StatusBadge
import com.awd.huaface.ui.components.screenShapeLabel
import com.awd.huaface.ui.components.WatchfacePreviewCanvas
import com.awd.huaface.ui.i18n.LocalAppLanguage
import com.awd.huaface.ui.i18n.tr
import com.awd.huaface.ui.theme.AmberSecondary
import com.awd.huaface.ui.theme.ErrorRed
import com.awd.huaface.ui.theme.SuccessGreen
import java.io.File

/**
 * Clean 3-step Home wizard focused purely on direct watchface installation:
 * 1) Hubungkan Jam / Band
 * 2) Pilih Watchface (Impor .hwt / Katalog Store)
 * 3) Pasang ke Jam
 * No unnecessary Huawei Health / Gadgetbridge backup buttons.
 */
@Composable
fun HomeWizardScreen(
    state: MainUiState,
    bleState: BleManagerState,
    onChangeDeviceModel: () -> Unit,
    onPickHwtFile: () -> Unit,
    onOpenCatalog: () -> Unit,
    onSelectItem: (WatchfaceItem) -> Unit,
    onEditItem: (WatchfaceItem) -> Unit,
    onPreviewItem: (WatchfaceItem) -> Unit,
    onRequestBleScan: () -> Unit,
    onStopBleScan: () -> Unit,
    onConnectDevice: (BleWatchDevice) -> Unit,
    onDisconnectBle: () -> Unit,
    onPairWatch: () -> Unit,
    onForgetPairing: () -> Unit,
    onRefreshWatch: () -> Unit,
    onSetUploadMode: (WatchFaceUploadMode) -> Unit,
    onSetSendSetup: (Boolean) -> Unit,
    onSetAccountId: (String) -> Unit,
    onInstallDirectly: (WatchfaceItem, WatchFaceProtocol.InstalledWatchFace?) -> Unit,
    onActivateOnWatch: (WatchFaceProtocol.InstalledWatchFace) -> Unit,
    onDeleteOnWatch: (WatchFaceProtocol.InstalledWatchFace) -> Unit,
    onClearBleLogs: () -> Unit,
    /**
     * Pulihkan face lama dari file lokal pada [ReplaceHistoryRecord] bila
     * file itu tidak lagi ada sebagai item koleksi (jalur koleksi memakai
     * [onInstallDirectly] yang sudah ada). Default no-op: koordinator perlu
     * mewiring callback ini di MainActivity/MainViewModel agar jalur
     * file-saja benar-benar memasang ulang.
     */
    onRestorePreviousFace: (ReplaceHistoryRecord) -> Unit = {}
) {
    val context = LocalContext.current
    val activeItem = state.watchfaces.firstOrNull { it.id == state.selectedInstallId }
        ?: state.watchfaces.firstOrNull()
    val isPaired = bleState.stage == BlePairingStage.PAIRED
    val huaweiHealthInstalled = state.companionApps.any { it.packageName == "com.huawei.health" && it.isInstalled }

    var showAccountIdCard by remember { mutableStateOf(false) }
    var showAllWatchFaces by remember { mutableStateOf(false) }
    var showAdvanced by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val wizardScope = rememberCoroutineScope()
    var overrideInstallNew by remember { mutableStateOf(false) }
    var showResetPairingConfirm by remember { mutableStateOf(false) }
    var pendingActivateFace by remember { mutableStateOf<WatchFaceProtocol.InstalledWatchFace?>(null) }
    var pendingReplaceFace by remember { mutableStateOf<WatchFaceProtocol.InstalledWatchFace?>(null) }
    var pendingDeleteFace by remember { mutableStateOf<WatchFaceProtocol.InstalledWatchFace?>(null) }
    // Pasang/Timpa yang menunggu keputusan peringatan Account ID.
    var pendingInstallItem by remember { mutableStateOf<WatchfaceItem?>(null) }
    var pendingInstallTarget by remember { mutableStateOf<WatchFaceProtocol.InstalledWatchFace?>(null) }
    var showAccountIdWarning by remember { mutableStateOf(false) }
    var pendingRestoreRecord by remember { mutableStateOf<ReplaceHistoryRecord?>(null) }
    var showReplaceBackupError by remember { mutableStateOf(false) }
    // Riwayat Timpa dibaca ulang tiap tahap/hasil upload berubah, agar
    // tawaran Pulihkan mengikuti hasil konfirmasi jam terbaru.
    val replaceHistory = remember(
        bleState.uploadStage,
        bleState.uploadStageLabel,
        bleState.lastUploadError,
        bleState.isUploading
    ) {
        try {
            ReplaceHistoryStore(context.filesDir).load()
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * Jalankan Pasang/Timpa yang sudah lolos gerbang Account ID. Untuk Timpa,
     * riwayat + metadata backup dicatat SEBELUM apa pun dikirim ke jam:
     * waktu, nama+ID face lama, nama face baru, path file .hwt sumber baru,
     * dan path file lokal face lama bila cocok dengan koleksi (untuk
     * Pulihkan). Bila pencatatan gagal, Timpa dibatalkan — aplikasi tidak
     * menimpa tanpa catatan backup metadata.
     */
    fun proceedInstall(item: WatchfaceItem, target: WatchFaceProtocol.InstalledWatchFace?) {
        if (target != null) {
            try {
                ReplaceHistoryStore(context.filesDir).recordBeforeReplace(
                    oldFace = target,
                    newFaceName = item.metadata.title,
                    newSourcePath = item.filePath,
                    collection = state.watchfaces
                )
            } catch (_: Exception) {
                showReplaceBackupError = true
                return
            }
        }
        onInstallDirectly(item, target)
    }

    /**
     * Gerbang sebelum Pasang/Timpa: bila model butuh Account ID dan ID
     * kosong/terlihat salah (bukan 17 digit / mengandung bukan digit),
     * tampilkan peringatan dulu. Tidak memblokir total — pengguna bisa
     * mengisi ID atau memilih Lanjut tetap.
     */
    fun requestInstall(item: WatchfaceItem, target: WatchFaceProtocol.InstalledWatchFace?) {
        val issue = accountIdIssue(bleState.huaweiAccountId)
        if (state.selectedModel.needsAccountIdHint && issue != null) {
            pendingInstallItem = item
            pendingInstallTarget = target
            showAccountIdWarning = true
        } else {
            proceedInstall(item, target)
        }
    }

    /**
     * Pulihkan = memasang ulang file lokal face lama, bukan rollback isi jam
     * (protokol tidak bisa mengunduh face dari jam). Bila file itu masih ada
     * sebagai item koleksi, pakai jalur Pasang/Timpa yang sudah ada — menimpa
     * slot yang sama bila slot itu masih bisa ditimpa. Bila hanya file-nya
     * yang tersisa, serahkan ke [onRestorePreviousFace].
     */
    fun requestRestore(record: ReplaceHistoryRecord) {
        val restoreItem = state.watchfaces.firstOrNull { item ->
            item.filePath == record.restoreSourcePath && File(item.filePath).isFile
        }
        if (restoreItem != null) {
            val slot = bleState.installedFaces.firstOrNull { face ->
                face.name == record.oldFaceId && face.isReplaceable
            }
            requestInstall(restoreItem, slot)
        } else {
            onRestorePreviousFace(record)
        }
    }

    fun openHuaweiHealthAppInfo() {
        try {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:com.huawei.health")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Active Watch / Band hero selector card with live watch shape & active watchface preview
        item {
            val currentWatchFaceTitle = bleState.installedFaces.firstOrNull { it.isCurrent }?.let {
                it.displayTitle ?: it.name
            }
            // Header mengikuti perangkat yang benar-benar terhubung
            // (Band 10 -> GT 5 berubah sendiri), bukan pilihan manual /
            // face terpilih. Belum terhubung: pilihan manual terakhir.
            val effectiveDevice = DeviceDetection.resolve(
                isConnected = isPaired,
                deviceName = bleState.deviceModelName ?: bleState.connectedName,
                deviceWidthPx = bleState.watchParams?.width,
                deviceHeightPx = bleState.watchParams?.height,
                manualModel = state.selectedModel
            )
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(
                    1.dp,
                    if (isPaired) SuccessGreen.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !isPaired) { onChangeDeviceModel() }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Gambar dummy tetap sesuai bentuk perangkat terdeteksi;
                    // tidak mengikuti watchface terpilih/aktif.
                    DeviceDummyPreview(
                        shape = effectiveDevice.shape,
                        modifier = Modifier.size(68.dp)
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = if (isPaired) {
                                effectiveDevice.deviceName
                                    ?: effectiveDevice.model?.label
                                    ?: tr("Perangkat terhubung", "Connected device")
                            } else {
                                state.selectedModel.label
                            },
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = when {
                                isPaired && bleState.watchParams == null -> tr(
                                    "Terdeteksi otomatis • membaca resolusi…",
                                    "Auto-detected • reading resolution…"
                                )
                                isPaired ->
                                    "${screenShapeLabel(effectiveDevice.shape)} • ${effectiveDevice.resolutionLabel} px"
                                else -> tr(
                                    "Pilihan manual • ${screenShapeLabel(effectiveDevice.shape)} • ${effectiveDevice.resolutionLabel} px",
                                    "Manual choice • ${screenShapeLabel(effectiveDevice.shape)} • ${effectiveDevice.resolutionLabel} px"
                                )
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                        if (isPaired) {
                            val heroBattery = bleState.batteryLevel
                            val badgeText = if (heroBattery != null) {
                                tr("Terhubung • $heroBattery%", "Connected • $heroBattery%")
                            } else {
                                tr("Terhubung", "Connected")
                            }
                            StatusBadge(badgeText, SuccessGreen)
                            if (!currentWatchFaceTitle.isNullOrBlank()) {
                                Text(
                                    text = tr("Aktif di jam: $currentWatchFaceTitle", "Active on watch: $currentWatchFaceTitle"),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    if (!isPaired) {
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Text(
                                tr("Ganti", "Change"),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        }

        // STEP 1: HUBUNGKAN JAM / BAND
        item {
            WizardStepCard(stepNumber = "1", title = tr("Hubungkan Jam / Band", "Connect Watch / Band"), isDone = isPaired) {
                // BlePairingStage.label mentah berbahasa Indonesia, jadi
                // status dipetakan per enum ke tr() di sini. Khusus FAILED,
                // statusNote adalah pesan diagnostik dari lapisan BLE dan
                // ditampilkan apa adanya (perlu i18n di lapisan data).
                val pairingWatchName = bleState.connectedName ?: tr("jam", "watch")
                val pairedWatchName = bleState.deviceModelName ?: bleState.connectedName ?: tr("jam", "watch")
                val pairedBattery = bleState.batteryLevel
                val pairedBatteryLabel = if (pairedBattery != null) {
                    tr("Baterai $pairedBattery%", "Battery $pairedBattery%")
                } else {
                    null
                }
                val hasErrorLog = bleState.logs.any { it.isError }
                val statusText = when (bleState.stage) {
                    BlePairingStage.IDLE -> if (hasErrorLog && bleState.statusNote.isNotBlank()) {
                        bleState.statusNote
                    } else {
                        tr(
                            "Pastikan jam dekat HP agar langsung terdeteksi.",
                            "Keep your watch near your phone so it is detected right away."
                        )
                    }
                    BlePairingStage.SCANNING -> tr(
                        "Mencari perangkat Huawei di sekitar...",
                        "Searching for nearby Huawei devices..."
                    )
                    BlePairingStage.CONNECTING -> tr(
                        "Menghubungkan ke $pairingWatchName...",
                        "Connecting to $pairingWatchName..."
                    )
                    BlePairingStage.CHANNEL_READY -> tr(
                        "Menyambung otomatis — cek layar jam Anda bila diminta konfirmasi.",
                        "Connecting automatically — check your watch screen if confirmation is requested."
                    )
                    BlePairingStage.NEGOTIATING -> tr(
                        "Menyiapkan koneksi aman...",
                        "Preparing a secure connection..."
                    )
                    BlePairingStage.PIN_PROCESSING -> tr(
                        "Konfirmasi tanda centang di layar jam Anda!",
                        "Confirm the checkmark on your watch screen!"
                    )
                    BlePairingStage.HICHAIN -> tr(
                        "Memverifikasi keamanan dengan jam...",
                        "Verifying security with your watch..."
                    )
                    BlePairingStage.FINISHING_SETUP -> tr(
                        "Menyinkronkan waktu & Account ID...",
                        "Syncing time & Account ID..."
                    )
                    BlePairingStage.PAIRED -> {
                        val extra = listOfNotNull(
                            pairedBatteryLabel,
                            bleState.firmwareVersion?.let { "FW $it" }
                        ).joinToString(" • ")
                        val suffix = if (extra.isNotBlank()) " ($extra)" else ""
                        tr(
                            "Terhubung ke $pairedWatchName$suffix",
                            "Connected to $pairedWatchName$suffix"
                        )
                    }
                    BlePairingStage.FAILED -> bleState.statusNote
                }

                val isBusyPairing = bleState.stage == BlePairingStage.CONNECTING ||
                    bleState.stage == BlePairingStage.NEGOTIATING ||
                    bleState.stage == BlePairingStage.PIN_PROCESSING ||
                    bleState.stage == BlePairingStage.HICHAIN ||
                    bleState.stage == BlePairingStage.FINISHING_SETUP
                val canTapPair = bleState.stage == BlePairingStage.CHANNEL_READY ||
                    bleState.stage == BlePairingStage.FAILED

                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = when {
                        isPaired -> SuccessGreen
                        bleState.stage == BlePairingStage.FAILED -> ErrorRed
                        bleState.stage == BlePairingStage.IDLE && hasErrorLog -> ErrorRed
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
                if ((bleState.stage == BlePairingStage.FAILED || hasErrorLog) && bleState.logs.isNotEmpty()) {
                    val shareChooserTitle = tr("Bagikan log diagnostik", "Share diagnostic log")
                    TextButton(
                        onClick = {
                            val header = buildString {
                                appendLine("HuaFace Diagnostic Log")
                                appendLine("App: v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                                appendLine("Phone: ${Build.MANUFACTURER} ${Build.MODEL} / Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                                appendLine("Model: ${state.selectedModel.label} (${bleState.deviceModelName ?: "unknown"})")
                                appendLine("Firmware: ${bleState.firmwareVersion ?: "unknown"}")
                                appendLine("MTU: ${bleState.mtuNegotiated}")
                                appendLine("Stage: ${bleState.stage}")
                                appendLine("---")
                                bleState.logs.takeLast(150).forEach { entry ->
                                    appendLine("[${entry.timeLabel}] ${entry.message}")
                                }
                            }
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "HuaFace BLE Diagnostic Log")
                                putExtra(Intent.EXTRA_TEXT, header)
                            }
                            runCatching {
                                context.startActivity(
                                    Intent.createChooser(shareIntent, shareChooserTitle)
                                )
                            }
                        },
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Text(
                            text = tr("Bagikan Log Diagnostik", "Share Diagnostic Log"),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }

                if (isBusyPairing) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                if (!isPaired) {
                    val hasId = bleState.huaweiAccountId.isNotBlank()
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.background,
                        border = BorderStroke(
                            1.dp,
                            when {
                                hasId -> SuccessGreen.copy(alpha = 0.45f)
                                state.selectedModel.needsAccountIdHint -> MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                                else -> MaterialTheme.colorScheme.outlineVariant
                            }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showAccountIdCard = true }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Icon(
                                Icons.Rounded.Key,
                                contentDescription = null,
                                tint = if (hasId) SuccessGreen else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (hasId) {
                                        com.awd.huaface.ui.i18n.tr(
                                            "Account ID Tersimpan",
                                            "Account ID Saved"
                                        )
                                    } else {
                                        com.awd.huaface.ui.i18n.tr(
                                            "Tambahkan Huawei Account ID",
                                            "Add Huawei Account ID"
                                        )
                                    },
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (hasId) SuccessGreen else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (hasId) {
                                        tr(
                                            "${bleState.huaweiAccountId.take(4)}••••• (${bleState.huaweiAccountId.length} digit)",
                                            "${bleState.huaweiAccountId.take(4)}••••• (${bleState.huaweiAccountId.length} digits)"
                                        )
                                    } else if (state.selectedModel.needsAccountIdHint) {
                                        com.awd.huaface.ui.i18n.tr(
                                            "Disarankan untuk ${state.selectedModel.shortLabel} • Ketuk untuk panduan (15–20 digit)",
                                            "Recommended for ${state.selectedModel.shortLabel} • Tap for guide (15–20 digits)"
                                        )
                                    } else {
                                        com.awd.huaface.ui.i18n.tr(
                                            "Opsional • Ketuk untuk panduan",
                                            "Optional • Tap for guide"
                                        )
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (hasId) {
                                    com.awd.huaface.ui.i18n.tr("Ubah", "Edit")
                                } else {
                                    com.awd.huaface.ui.i18n.tr("Atur", "Set up")
                                },
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                if (bleState.connectedAddress == null && bleState.lastDeviceAddress != null) {
                    Button(
                        onClick = {
                            onConnectDevice(
                                BleWatchDevice(
                                    address = bleState.lastDeviceAddress,
                                    name = bleState.lastDeviceName ?: bleState.lastDeviceAddress,
                                    rssi = null,
                                    isBonded = true,
                                    advertisesHuaweiService = true
                                )
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Rounded.Watch, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(tr("Hubungkan ke ${bleState.lastDeviceName ?: bleState.lastDeviceAddress}", "Connect to ${bleState.lastDeviceName ?: bleState.lastDeviceAddress}"))
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (bleState.connectedAddress == null) {
                        Button(
                            onClick = { if (bleState.isScanning) onStopBleScan() else onRequestBleScan() },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            if (bleState.isScanning) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                            } else {
                                Icon(Icons.AutoMirrored.Rounded.BluetoothSearching, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (bleState.isScanning) {
                                    tr("Stop Mencari", "Stop Searching")
                                } else {
                                    tr("Cari Jam / Band", "Find Watch / Band")
                                }
                            )
                        }
                    } else if (!isPaired) {
                        val pairLabel = when (bleState.stage) {
                            BlePairingStage.CONNECTING -> tr("Menghubungkan...", "Connecting...")
                            BlePairingStage.NEGOTIATING -> tr("Menyiapkan keamanan...", "Preparing security...")
                            BlePairingStage.PIN_PROCESSING -> tr("Cek Layar Jam...", "Check Watch Screen...")
                            BlePairingStage.HICHAIN -> tr("Memverifikasi...", "Verifying...")
                            BlePairingStage.FINISHING_SETUP -> tr("Menyinkronkan...", "Syncing...")
                            BlePairingStage.FAILED -> tr("Coba Pair Lagi", "Try Pairing Again")
                            else -> tr("Pair Sekarang", "Pair Now")
                        }
                        Button(
                            onClick = onPairWatch,
                            enabled = canTapPair,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            if (isBusyPairing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(pairLabel)
                        }
                        OutlinedButton(onClick = onDisconnectBle, shape = RoundedCornerShape(14.dp)) {
                            Icon(Icons.Rounded.LinkOff, contentDescription = tr("Putuskan", "Disconnect"), modifier = Modifier.size(18.dp))
                        }
                    } else {
                        FilledTonalButton(onClick = onRefreshWatch, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(tr("Cek Jam", "Check Watch"))
                        }
                        OutlinedButton(onClick = onDisconnectBle, shape = RoundedCornerShape(14.dp)) {
                            Text(tr("Putus", "Disconnect"))
                        }
                    }
                }

                if (bleState.connectedAddress != null || bleState.lastDeviceAddress != null) {
                    OutlinedButton(
                        onClick = { showResetPairingConfirm = true },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(tr("Reset Kunci Pairing", "Reset Pairing Key"))
                    }
                }

                if (!isPaired && huaweiHealthInstalled) {
                    TextButton(
                        onClick = ::openHuaweiHealthAppInfo,
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                    ) {
                        Icon(Icons.Rounded.StopCircle, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.secondary)
                        Spacer(Modifier.width(6.dp))
                        Text(
                                tr(
                                    "Tip: Paksa Berhenti Huawei Health agar koneksi tidak bentrok",
                                    "Tip: Force-stop Huawei Health so the connection does not conflict"
                                ),
                                style = MaterialTheme.typography.labelMedium
                            )
                    }
                }

                if (bleState.connectedAddress == null && bleState.devices.isNotEmpty()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        bleState.devices.take(6).forEach { device ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.background,
                                border = BorderStroke(
                                    1.dp,
                                    if (device.advertisesHuaweiService) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                                    else MaterialTheme.colorScheme.outlineVariant
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onConnectDevice(device) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Rounded.Watch, contentDescription = null, tint = if (device.advertisesHuaweiService) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(device.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            if (device.isBonded) {
                                                tr("Pernah dipasangkan", "Previously paired")
                                            } else {
                                                tr("Di sekitar", "Nearby")
                                            },
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text(tr("Pilih", "Select"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                }
            }
        }

        // STEP 2: PILIH WATCHFACE
        item {
            WizardStepCard(stepNumber = "2", title = tr("Pilih Watchface (.hwt)", "Choose a Watchface (.hwt)"), isDone = activeItem != null) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = onPickHwtFile, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) {
                        Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(tr("Impor .hwt", "Import .hwt"))
                    }
                    FilledTonalButton(onClick = onOpenCatalog, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) {
                        Icon(Icons.Rounded.Storefront, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(tr("Katalog", "Catalog"))
                    }
                }

                if (state.watchfaces.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        state.watchfaces.take(8).forEach { item ->
                            val selected = item.id == activeItem?.id
                            val itemCompat = com.awd.huaface.data.model.WatchCompatibility.checkAgainstDevice(
                                screenCode = item.metadata.screen,
                                fallbackModel = item.targetModel,
                                targetModel = state.selectedModel,
                                deviceWidthPx = bleState.watchParams?.width,
                                deviceHeightPx = bleState.watchParams?.height
                            )
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f) else MaterialTheme.colorScheme.background,
                                border = BorderStroke(
                                    if (selected) 2.dp else 1.dp,
                                    when {
                                        selected && !itemCompat.isCompatible -> ErrorRed
                                        selected -> MaterialTheme.colorScheme.primary
                                        else -> MaterialTheme.colorScheme.outlineVariant
                                    }
                                ),
                                modifier = Modifier
                                    .width(118.dp)
                                    .clickable { onSelectItem(item) }
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    WatchfacePreviewCanvas(
                                        design = item.design,
                                        title = item.metadata.title,
                                        model = item.targetModel,
                                        modifier = Modifier.size(72.dp),
                                        overridePreviewImagePath = if (item.sourceType == WatchfaceSourceType.LOCAL_UPLOAD ||
                                            item.sourceType == WatchfaceSourceType.SHARED ||
                                            item.sourceType == WatchfaceSourceType.STORE
                                        ) item.previewImagePath else null
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = item.metadata.title,
                                        style = MaterialTheme.typography.labelLarge,
                                        textAlign = TextAlign.Center,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Text(
                                        text = if (itemCompat.isCompatible) {
                                            screenShapeLabel(item.targetModel.screenShape)
                                        } else {
                                            tr("Beda layar", "Different screen")
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (itemCompat.isCompatible) SuccessGreen else ErrorRed,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        val activeCompat = activeItem?.let {
            com.awd.huaface.data.model.WatchCompatibility.checkAgainstDevice(
                screenCode = it.metadata.screen,
                fallbackModel = it.targetModel,
                targetModel = state.selectedModel,
                deviceWidthPx = bleState.watchParams?.width,
                deviceHeightPx = bleState.watchParams?.height
            )
        }

        // STEP 3: PASANG KE JAM
        item {
            WizardStepCard(stepNumber = "3", title = tr("Pasang ke Jam", "Install to Watch"), isDone = bleState.uploadStage == UploadStage.DONE_LISTED) {
                if (activeItem == null) {
                    Text(
                            tr(
                                "Impor file .hwt atau pilih dari Katalog pada Langkah 2.",
                                "Import a .hwt file or choose from the Catalog in Step 2."
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        WatchfacePreviewCanvas(
                            design = activeItem.design,
                            title = activeItem.metadata.title,
                            model = activeItem.targetModel,
                            modifier = Modifier
                                .size(58.dp)
                                .clickable { onPreviewItem(activeItem) },
                            overridePreviewImagePath = if (activeItem.sourceType == WatchfaceSourceType.LOCAL_UPLOAD ||
                                activeItem.sourceType == WatchfaceSourceType.SHARED ||
                                activeItem.sourceType == WatchfaceSourceType.STORE
                            ) activeItem.previewImagePath else null
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(activeItem.metadata.title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${screenShapeLabel(activeItem.targetModel.screenShape)} • ${activeItem.targetModel.resolutionLabel} • ${HwtArchiveEngine.formatBytes(activeItem.fileSizeBytes)}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { onEditItem(activeItem) }) {
                            Icon(Icons.Rounded.Edit, contentDescription = tr("Edit Desain", "Edit Design"), tint = MaterialTheme.colorScheme.primary)
                        }
                    }

                    if (activeCompat != null && !activeCompat.isCompatible) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = ErrorRed.copy(alpha = 0.12f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = activeCompat.reasonFor(LocalAppLanguage.current.code),
                                style = MaterialTheme.typography.bodyMedium,
                                color = ErrorRed,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    if (bleState.isUploading ||
                        bleState.uploadStage == UploadStage.DONE_LISTED ||
                        bleState.uploadStage == UploadStage.DONE_CONFIRMED_ONLY ||
                        bleState.uploadStage == UploadStage.DONE_UNVERIFIED
                    ) {
                        UploadStageIndicator(
                            stage = bleState.uploadStage,
                            progress = bleState.uploadProgress
                        )
                    }
                    if (bleState.isUploading) {
                        LinearProgressIndicator(progress = { bleState.uploadProgress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                        if (bleState.uploadStageLabel.isNotBlank()) {
                            Text(bleState.uploadStageLabel, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }
                    } else if (bleState.uploadStage == UploadStage.DONE_LISTED ||
                        bleState.uploadStage == UploadStage.DONE_CONFIRMED_ONLY ||
                        bleState.uploadStage == UploadStage.DONE_UNVERIFIED ||
                        bleState.uploadStage == UploadStage.FAILED
                    ) {
                        // Hasil akhir jujur: hijau/berhasil HANYA untuk
                        // DONE_LISTED. Terkonfirmasi-saja = kuning, belum
                        // terkonfirmasi = merah, gagal = merah.
                        // Bila apply gagal/belum terkonfirmasi dan backup file
                        // lokal face lama tersedia untuk operasi terakhir ini,
                        // tawarkan Pulihkan langsung di kartu hasil.
                        val expectedOutcome = when (bleState.uploadStage) {
                            UploadStage.DONE_CONFIRMED_ONLY -> ReplaceOutcome.CONFIRMED_ONLY
                            UploadStage.DONE_UNVERIFIED -> ReplaceOutcome.UNVERIFIED
                            UploadStage.FAILED -> ReplaceOutcome.FAILED
                            else -> null
                        }
                        val restoreRecord = expectedOutcome?.let { outcome ->
                            replaceHistory.firstOrNull { record ->
                                record.outcome == outcome &&
                                    record.hasRestorableFile &&
                                    (record.outcomeAtMillis?.let { at ->
                                        System.currentTimeMillis() - at in 0..(30 * 60 * 1000L)
                                    } ?: false)
                            }
                        }
                        UploadResultCard(
                            stage = bleState.uploadStage,
                            errorMessage = bleState.lastUploadError,
                            restoreRecord = restoreRecord,
                            onRestore = { record -> pendingRestoreRecord = record }
                        )
                    } else if (bleState.lastUploadError != null) {
                        Text(bleState.lastUploadError, style = MaterialTheme.typography.bodyMedium, color = ErrorRed)
                    }

                    val needsReplaceGuide = isPaired && bleState.prefersReplaceMode
                    if (needsReplaceGuide) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = tr(
                                        "FW 6.x / HOS 6: Disarankan Mode Timpa (Replace)",
                                        "FW 6.x / HOS 6: Replace Mode Recommended"
                                    ),
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                                Text(
                                    text = tr(
                                        "1) Unduh 1 watchface gratis dari aplikasi resmi jam terlebih dahulu.\n" +
                                            "2) Pilih face tersebut di daftar jam di bawah lalu ketuk Timpa.\n" +
                                            "3) Sambungkan ulang bila perlu setelah selesai.\n" +
                                            "Peringatan: face yang ditimpa tidak bisa dipulihkan langsung dari HuaFace.",
                                        "1) Download a free watch face in your watch's official app first.\n" +
                                            "2) Select it in the watch list below and tap Overwrite.\n" +
                                            "3) Reconnect afterward if needed.\n" +
                                            "Warning: overwritten faces cannot be restored directly from HuaFace."
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                                TextButton(
                                    onClick = { overrideInstallNew = !overrideInstallNew },
                                    contentPadding = PaddingValues(0.dp)
                                ) {
                                    Text(
                                        text = if (overrideInstallNew) {
                                            tr("Sembunyikan opsi Install Baru (lanjutan)", "Hide Install as New override (advanced)")
                                        } else {
                                            tr("Tetap coba Install Baru (lanjutan)", "Try Install as New anyway (advanced)")
                                        },
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                            }
                        }
                    }

                    val installNewBlockedByFw = needsReplaceGuide && !overrideInstallNew
                    val canInstall = if (!isPaired) {
                        true
                    } else {
                        !bleState.isUploading && !installNewBlockedByFw && (activeCompat?.isCompatible == true)
                    }
                    Button(
                        onClick = {
                            if (!isPaired) {
                                wizardScope.launch { listState.animateScrollToItem(0) }
                            } else {
                                requestInstall(activeItem, null)
                            }
                        },
                        enabled = canInstall,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Rounded.SystemUpdateAlt, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = when {
                                !isPaired -> tr("Pair Dulu di Langkah 1 ↑", "Pair First in Step 1 ↑")
                                installNewBlockedByFw -> tr("Gunakan Mode Timpa di Bawah", "Use Replace Mode Below")
                                activeCompat?.isCompatible == false -> tr(
                                    "Watchface Tidak Cocok dengan Jam",
                                    "Watchface Not Compatible with Watch"
                                )
                                else -> tr("Pasang ke Jam Sekarang", "Install to Watch Now")
                            },
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        )
                    }
                }
            }
        }

        // Watchface list on connected watch (collapsible so 30+ faces never overwhelm Home)
        if (isPaired && bleState.installedFaces.isNotEmpty() && activeItem != null) {
            item {
                val orderedFaces = remember(bleState.installedFaces) {
                    bleState.installedFaces.sortedWith(
                        compareByDescending<WatchFaceProtocol.InstalledWatchFace> { it.isCurrent }
                            .thenByDescending { it.isReplaceable }
                    )
                }
                val visibleFaces = if (showAllWatchFaces) orderedFaces else orderedFaces.take(3)
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                tr(
                                    "Watchface di Jam (${bleState.installedFaces.size})",
                                    "Watchfaces on Watch (${bleState.installedFaces.size})"
                                ),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                            )
                            if (orderedFaces.size > 3) {
                                TextButton(
                                    onClick = { showAllWatchFaces = !showAllWatchFaces },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                ) {
                                    Text(
                                        if (showAllWatchFaces) {
                                            tr("Ringkas", "Collapse")
                                        } else {
                                            tr("Lihat semua (${orderedFaces.size})", "Show all (${orderedFaces.size})")
                                        }
                                    )
                                }
                            }
                        }
                        Text(
                            tr(
                                "Jika firmware baru menolak upload baru, ketuk 'Timpa' pada watchface gratis.",
                                "If new firmware rejects new uploads, tap 'Overwrite' on a free watchface."
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        visibleFaces.forEach { face ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.background,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(face.displayTitle ?: face.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            if (face.isCurrent) StatusBadge(tr("Aktif", "Active"), SuccessGreen)
                                        }
                                        Text(
                                                if (face.isFactory) {
                                                    tr("v${face.version} • Bawaan", "v${face.version} • Built-in")
                                                } else {
                                                    "v${face.version}"
                                                },
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                    }
                                    if (!face.isCurrent) {
                                        IconButton(onClick = { pendingActivateFace = face }, modifier = Modifier.size(34.dp)) {
                                            Icon(Icons.Rounded.PlayArrow, contentDescription = tr("Aktifkan", "Activate"), tint = MaterialTheme.colorScheme.primary)
                                        }
                                    }
                                    if (face.isReplaceable) {
                                        FilledTonalButton(
                                            onClick = { pendingReplaceFace = face },
                                            enabled = !bleState.isUploading && (activeCompat?.isCompatible == true),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                            modifier = Modifier.height(32.dp)
                                        ) {
                                            Icon(Icons.Rounded.SwapHoriz, contentDescription = null, modifier = Modifier.size(14.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(tr("Timpa", "Overwrite"), style = MaterialTheme.typography.labelMedium)
                                        }
                                        IconButton(onClick = { pendingDeleteFace = face }, modifier = Modifier.size(34.dp)) {
                                            Icon(Icons.Rounded.DeleteOutline, contentDescription = tr("Hapus", "Delete"), modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Collapsible Advanced BLE diagnostics only (no backup clutter)
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showAdvanced = !showAdvanced },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(tr("Pengaturan Koneksi Lanjutan", "Advanced Connection Settings"), style = MaterialTheme.typography.titleMedium)
                        Icon(if (showAdvanced) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null)
                    }
                    if (showAdvanced) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                tr("Kirim Setup & Account ID saat Pair", "Send Setup & Account ID when Pairing"),
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Switch(checked = bleState.sendSetupAfterPairing, onCheckedChange = onSetSendSetup)
                        }
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            WatchFaceUploadMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = bleState.uploadMode == mode,
                                    onClick = { onSetUploadMode(mode) },
                                    label = {
                                        // WatchFaceUploadMode.label mentah berbahasa
                                        // Indonesia, jadi dipetakan per enum ke tr().
                                        Text(
                                            when (mode) {
                                                WatchFaceUploadMode.AUTO -> tr(
                                                    "Otomatis (Disarankan)",
                                                    "Automatic (Recommended)"
                                                )
                                                WatchFaceUploadMode.WATCHFACE_BIN -> tr(
                                                    "watchface.bin (GT / LiteOS)",
                                                    "watchface.bin (GT / LiteOS)"
                                                )
                                                WatchFaceUploadMode.FULL_PACKAGE -> tr(
                                                    "com.huawei.watchface utuh (HarmonyOS)",
                                                    "Full com.huawei.watchface (HarmonyOS)"
                                                )
                                            }
                                        )
                                    }
                                )
                            }
                        }
                        Text(
                            tr(
                                "Log diagnostik tersembunyi di Pengaturan \u2192 Diagnostik, tidak ditampilkan di alur utama.",
                                "Diagnostic logs are hidden under Settings \u2192 Diagnostics, not shown in the main flow."
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }

    if (showResetPairingConfirm) {
        val resetDeviceName = bleState.connectedName
            ?: bleState.lastDeviceName
            ?: tr("perangkat ini", "this device")
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showResetPairingConfirm = false },
            icon = {
                Icon(Icons.Rounded.Key, contentDescription = null, tint = AmberSecondary)
            },
            title = {
                Text(tr("Reset Kunci Pairing?", "Reset Pairing Key?"))
            },
            text = {
                Text(
                    tr(
                        "Kunci pairing untuk $resetDeviceName akan dihapus dari HuaFace. Pairing berikutnya akan meminta konfirmasi PIN di perangkat itu lagi." +
                            if (bleState.connectedAddress != null) " Sesi yang sedang terhubung akan diputus." else "",
                        "The pairing key for $resetDeviceName will be removed from HuaFace. The next pairing will ask for PIN confirmation on that device again." +
                            if (bleState.connectedAddress != null) " The current session will be disconnected." else ""
                    )
                )
            },
            confirmButton = {
                Button(onClick = {
                    showResetPairingConfirm = false
                    onForgetPairing()
                }) {
                    Text(tr("Reset Kunci", "Reset Key"))
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetPairingConfirm = false }) {
                    Text(tr("Batal", "Cancel"))
                }
            }
        )
    }

    if (showAccountIdCard) {
        AccountIdGuideDialog(
            currentAccountId = bleState.huaweiAccountId,
            selectedModel = state.selectedModel,
            onSave = { savedId ->
                onSetAccountId(savedId)
                // Bila dialog dibuka dari peringatan sebelum Pasang/Timpa dan
                // ID sekarang terlihat benar, lanjutkan pemasangan tertunda.
                val item = pendingInstallItem
                if (item != null && accountIdIssue(savedId) == null) {
                    val target = pendingInstallTarget
                    pendingInstallItem = null
                    pendingInstallTarget = null
                    proceedInstall(item, target)
                }
            },
            onDismiss = { showAccountIdCard = false }
        )
    }

    if (showAccountIdWarning) {
        val issue = accountIdIssue(bleState.huaweiAccountId)
        val targetName = pendingInstallTarget?.let { it.displayTitle ?: it.name }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showAccountIdWarning = false },
            icon = {
                Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = AmberSecondary)
            },
            title = {
                Text(
                    tr(
                        "Account ID Belum Terisi / Terlihat Salah",
                        "Account ID Missing or Looks Wrong"
                    )
                )
            },
            text = {
                val reasonId = when (issue) {
                    AccountIdIssue.EMPTY ->
                        "Huawei Account ID belum terisi, padahal disarankan untuk ${state.selectedModel.shortLabel}."
                    AccountIdIssue.NON_DIGIT ->
                        "Huawei Account ID tersimpan mengandung karakter bukan digit."
                    AccountIdIssue.INVALID_LENGTH ->
                        "Huawei Account ID tersimpan ${bleState.huaweiAccountId.length} digit, di luar rentang normal 15–20 digit."
                    null -> ""
                }
                val reasonEn = when (issue) {
                    AccountIdIssue.EMPTY ->
                        "No Huawei Account ID is saved, although it is recommended for ${state.selectedModel.shortLabel}."
                    AccountIdIssue.NON_DIGIT ->
                        "The saved Huawei Account ID contains non-digit characters."
                    AccountIdIssue.INVALID_LENGTH ->
                        "The saved Huawei Account ID has ${bleState.huaweiAccountId.length} digits, outside the typical 15–20 digit range."
                    null -> ""
                }
                val actionId = if (targetName != null) {
                    "Tanpa ID yang benar, mode Timpa '$targetName' bisa ditolak jam (mis. error 100004)."
                } else {
                    "Tanpa ID yang benar, pemasangan bisa ditolak jam (mis. error 100004)."
                }
                val actionEn = if (targetName != null) {
                    "Without a correct ID, overwriting '$targetName' may be rejected by the watch (e.g., error 100004)."
                } else {
                    "Without a correct ID, the install may be rejected by the watch (e.g., error 100004)."
                }
                Text(tr("$reasonId $actionId", "$reasonEn $actionEn"))
            },
            confirmButton = {
                Button(onClick = {
                    showAccountIdWarning = false
                    showAccountIdCard = true
                }) {
                    Text(tr("Isi Account ID", "Enter Account ID"))
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        showAccountIdWarning = false
                        pendingInstallItem = null
                        pendingInstallTarget = null
                    }) {
                        Text(tr("Batal", "Cancel"))
                    }
                    TextButton(onClick = {
                        showAccountIdWarning = false
                        val item = pendingInstallItem
                        val target = pendingInstallTarget
                        pendingInstallItem = null
                        pendingInstallTarget = null
                        if (item != null) proceedInstall(item, target)
                    }) {
                        Text(tr("Lanjut Tetap", "Continue Anyway"))
                    }
                }
            }
        )
    }

    pendingActivateFace?.let { face ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { pendingActivateFace = null },
            title = { Text(com.awd.huaface.ui.i18n.tr("Gunakan Watchface Ini?", "Use This Watchface?")) },
            text = {
                Text(
                    com.awd.huaface.ui.i18n.tr(
                        "Tampilan layar jam akan langsung diganti ke \"${face.displayTitle ?: face.name}\".",
                        "Your watch screen will switch to \"${face.displayTitle ?: face.name}\"."
                    )
                )
            },
            confirmButton = {
                Button(onClick = {
                    val target = face
                    pendingActivateFace = null
                    onActivateOnWatch(target)
                }) {
                    Text(com.awd.huaface.ui.i18n.tr("Gunakan", "Apply"))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingActivateFace = null }) {
                    Text(com.awd.huaface.ui.i18n.tr("Batal", "Cancel"))
                }
            }
        )
    }

    pendingReplaceFace?.let { face ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { pendingReplaceFace = null },
            title = { Text(com.awd.huaface.ui.i18n.tr("Timpa Watchface di Jam?", "Overwrite Watchface?")) },
            text = {
                val newName = activeItem?.metadata?.title ?: tr("watchface baru", "new watchface")
                val oldName = face.displayTitle ?: face.name
                // Backup sejauh protokol: aplikasi tidak bisa mengunduh face
                // dari jam. Yang bisa disimpan hanya metadata riwayat dan,
                // bila face lama cocok dengan file lokal koleksi, path file
                // itu untuk dipasang ulang lewat Pulihkan.
                val restoreCandidate = ReplaceHistoryStore.findLocalRestoreCandidate(
                    oldFace = face,
                    collection = state.watchfaces,
                    excludePath = activeItem?.filePath
                )
                Text(
                    if (restoreCandidate != null) {
                        com.awd.huaface.ui.i18n.tr(
                            "Watchface lama \"$oldName\" di slot ini akan tertimpa oleh \"$newName\". " +
                                "Sebelum menimpa, aplikasi mencatat riwayat (waktu, face lama \u2192 baru) dan path file lokal lama " +
                                "\"${restoreCandidate.metadata.title}\" di koleksi, sehingga nanti ada tombol Pulihkan untuk memasang ulang file lokal itu. " +
                                "Ini bukan backup dari jam dan bukan rollback penuh: Pulihkan adalah pemasangan ulang yang tetap butuh konfirmasi jam.",
                            "The old watchface \"$oldName\" in this slot will be overwritten by \"$newName\". " +
                                "Before overwriting, the app records the history (time, old \u2192 new face) and the local file path of " +
                                "\"${restoreCandidate.metadata.title}\" from your collection, so a Restore button can reinstall that local file later. " +
                                "This is not a backup from the watch and not a full rollback: restoring is a reinstall that still needs watch confirmation."
                        )
                    } else {
                        com.awd.huaface.ui.i18n.tr(
                            "Watchface lama \"$oldName\" di slot ini akan tertimpa oleh \"$newName\". " +
                                (if (face.isFactory) "Face bawaan jam ini " else "Face lama ini ") +
                                "tidak bisa dibackup dari aplikasi, hanya bisa kembali lewat Huawei Health, " +
                                "karena protokol tidak bisa mengunduh watchface dari jam dan tidak ditemukan file lokal yang cocok di koleksi. " +
                                "Aplikasi tetap mencatat metadata riwayat Timpa, tetapi tanpa file lokal tidak ada Pulihkan untuk face lama ini.",
                            "The old watchface \"$oldName\" in this slot will be overwritten by \"$newName\". " +
                                (if (face.isFactory) "This factory watchface " else "This old watchface ") +
                                "cannot be backed up from this app and can only come back via Huawei Health, " +
                                "because the protocol cannot download a watchface from the watch and no matching local file was found in your collection. " +
                                "The app still records the overwrite history metadata, but without a local file there is no Restore for this old face."
                        )
                    }
                )
            },
            confirmButton = {
                Button(onClick = {
                    val target = face
                    pendingReplaceFace = null
                    if (activeItem != null) requestInstall(activeItem, target)
                }) {
                    Text(com.awd.huaface.ui.i18n.tr("Timpa Sekarang", "Overwrite Now"))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingReplaceFace = null }) {
                    Text(com.awd.huaface.ui.i18n.tr("Batal", "Cancel"))
                }
            }
        )
    }

    pendingDeleteFace?.let { face ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { pendingDeleteFace = null },
            title = { Text(com.awd.huaface.ui.i18n.tr("Hapus Watchface dari Jam?", "Delete from Watch?")) },
            text = {
                Text(
                    com.awd.huaface.ui.i18n.tr(
                        "Watchface \"${face.displayTitle ?: face.name}\" akan dihapus permanen dari memori jam.",
                        "\"${face.displayTitle ?: face.name}\" will be permanently deleted from your watch."
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val target = face
                        pendingDeleteFace = null
                        onDeleteOnWatch(target)
                    },
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = ErrorRed)
                ) {
                    Text(com.awd.huaface.ui.i18n.tr("Hapus", "Delete"))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteFace = null }) {
                    Text(com.awd.huaface.ui.i18n.tr("Batal", "Cancel"))
                }
            }
        )
    }

    pendingRestoreRecord?.let { record ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { pendingRestoreRecord = null },
            icon = {
                Icon(Icons.Rounded.Restore, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            },
            title = { Text(tr("Pulihkan Face Lama?", "Restore Previous Face?")) },
            text = {
                Text(
                    tr(
                        "File lokal \"${record.oldFaceName}\" akan dipasang ulang ke jam" +
                            (if (bleState.installedFaces.any { it.name == record.oldFaceId && it.isReplaceable }) {
                                ", menimpa slot yang sama (\u201c${record.newFaceName}\u201d)."
                            } else {
                                " sebagai pemasangan baru."
                            }) +
                            " Ini bukan rollback penuh dan tidak dijamin diterima firmware: hasilnya hanya disebut berhasil bila jam mengonfirmasi dan face lama terlihat lagi di daftar jam.",
                        "The local file \"${record.oldFaceName}\" will be reinstalled on the watch" +
                            (if (bleState.installedFaces.any { it.name == record.oldFaceId && it.isReplaceable }) {
                                ", overwriting the same slot (\u201c${record.newFaceName}\u201d)."
                            } else {
                                " as a new install."
                            }) +
                            " This is not a full rollback and firmware acceptance is not guaranteed: it only counts as successful if the watch confirms and the old face appears in the watch list again."
                    )
                )
            },
            confirmButton = {
                Button(onClick = {
                    pendingRestoreRecord = null
                    requestRestore(record)
                }) {
                    Text(tr("Pulihkan Sekarang", "Restore Now"))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRestoreRecord = null }) {
                    Text(tr("Batal", "Cancel"))
                }
            }
        )
    }

    if (showReplaceBackupError) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showReplaceBackupError = false },
            icon = {
                Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = AmberSecondary)
            },
            title = { Text(tr("Timpa Dibatalkan", "Overwrite Cancelled")) },
            text = {
                Text(
                    tr(
                        "Riwayat dan metadata backup sebelum Timpa gagal dicatat ke penyimpanan lokal, jadi watchface lama tidak ditimpa. Periksa ruang penyimpanan HP, lalu coba lagi.",
                        "The pre-overwrite history and backup metadata could not be saved to local storage, so the old watchface was not overwritten. Check phone storage, then try again."
                    )
                )
            },
            confirmButton = {
                Button(onClick = { showReplaceBackupError = false }) {
                    Text(tr("Mengerti", "Got It"))
                }
            }
        )
    }
}

/**
 * Indikator 3 langkah pemasangan: Menyiapkan -> Mengirim (persen) ->
 * Menerapkan & memverifikasi.
 *
 * Warna jujur: hijau HANYA bila hasil akhir DONE_LISTED (face baru terlihat
 * pada baca-ulang daftar jam). Langkah yang sekadar selesai terkirim memakai
 * warna primer, bukan hijau. DONE_CONFIRMED_ONLY berakhir kuning dan
 * DONE_UNVERIFIED berakhir merah — keduanya bukan sukses.
 */
@Composable
private fun UploadStageIndicator(stage: UploadStage, progress: Float) {
    val activeStep = when (stage) {
        UploadStage.PREPARING -> 0
        UploadStage.SENDING -> 1
        UploadStage.APPLYING, UploadStage.VERIFYING -> 2
        UploadStage.DONE_LISTED, UploadStage.DONE_CONFIRMED_ONLY,
        UploadStage.DONE_UNVERIFIED -> 3
        UploadStage.IDLE, UploadStage.FAILED -> -1
    }
    val percent = (progress.coerceIn(0f, 1f) * 100).toInt()
    val finalColor = when (stage) {
        UploadStage.DONE_LISTED -> SuccessGreen
        UploadStage.DONE_CONFIRMED_ONLY -> AmberSecondary
        UploadStage.DONE_UNVERIFIED -> ErrorRed
        else -> null
    }
    val labels = listOf(
        tr("Menyiapkan", "Preparing"),
        if (stage == UploadStage.SENDING) {
            tr("Mengirim $percent%", "Sending $percent%")
        } else {
            tr("Mengirim", "Sending")
        },
        when (stage) {
            UploadStage.DONE_LISTED -> tr("Terdaftar di jam", "Listed on watch")
            UploadStage.DONE_CONFIRMED_ONLY -> tr("Belum terlihat di daftar", "Not listed yet")
            UploadStage.DONE_UNVERIFIED -> tr("Belum terkonfirmasi", "Not confirmed")
            else -> tr("Menerapkan & verifikasi", "Applying & verifying")
        }
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
    ) {
        labels.forEachIndexed { index, label ->
            val isFinalStep = index == labels.lastIndex
            val isWarningFinal = isFinalStep &&
                (stage == UploadStage.DONE_CONFIRMED_ONLY || stage == UploadStage.DONE_UNVERIFIED)
            val isDone = activeStep > index && !isWarningFinal
            val isActive = activeStep == index
            val circleColor = when {
                isFinalStep && finalColor != null -> finalColor
                isDone && stage == UploadStage.DONE_LISTED -> SuccessGreen
                isDone -> MaterialTheme.colorScheme.primary
                isActive -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.surfaceContainerHigh
            }
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = circleColor,
                    border = BorderStroke(
                        1.dp,
                        if (isDone || isActive || (isFinalStep && finalColor != null)) {
                            circleColor
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        }
                    ),
                    modifier = Modifier.size(26.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        when {
                            isWarningFinal -> Icon(
                                Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = androidx.compose.ui.graphics.Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                            isDone -> Icon(
                                Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                            else -> Text(
                                "${index + 1}",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = if (isActive) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }
                }
                Text(
                    label,
                    style = MaterialTheme.typography.labelSmall,
                    color = when {
                        isFinalStep && finalColor != null -> finalColor
                        isDone && stage == UploadStage.DONE_LISTED -> SuccessGreen
                        isDone || isActive -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    textAlign = TextAlign.Center,
                    maxLines = 2
                )
            }
            if (index < labels.lastIndex) {
                Box(
                    modifier = Modifier
                        .weight(0.6f)
                        .padding(top = 12.dp)
                        .height(2.dp)
                ) {
                    HorizontalDivider(
                        color = if (activeStep > index) {
                            if (stage == UploadStage.DONE_LISTED) SuccessGreen
                            else MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        },
                        thickness = 2.dp
                    )
                }
            }
        }
    }
}

/**
 * Kartu hasil akhir pemasangan yang jujur.
 *
 * "Berhasil" dan warna hijau hanya untuk [UploadStage.DONE_LISTED] — jam
 * mengonfirmasi lewat baca-ulang daftar yang menunjukkan face baru ada.
 * [UploadStage.DONE_CONFIRMED_ONLY] (kuning) dan
 * [UploadStage.DONE_UNVERIFIED] (merah) secara eksplisit dinyatakan belum
 * berhasil, lengkap dengan langkah berikutnya. Bila [restoreRecord] ada
 * (apply gagal/belum terkonfirmasi + file lokal face lama tersedia),
 * tombol Pulihkan ditawarkan di sini.
 */
@Composable
private fun UploadResultCard(
    stage: UploadStage,
    errorMessage: String?,
    restoreRecord: ReplaceHistoryRecord?,
    onRestore: (ReplaceHistoryRecord) -> Unit
) {
    val accent = when (stage) {
        UploadStage.DONE_LISTED -> SuccessGreen
        UploadStage.DONE_CONFIRMED_ONLY -> AmberSecondary
        else -> ErrorRed
    }
    val headline = when (stage) {
        UploadStage.DONE_LISTED -> tr(
            "Berhasil \u2014 terkonfirmasi di jam",
            "Success \u2014 confirmed on the watch"
        )
        UploadStage.DONE_CONFIRMED_ONLY -> tr(
            "Belum bisa disebut berhasil",
            "Not a success yet"
        )
        UploadStage.DONE_UNVERIFIED -> tr(
            "Belum terkonfirmasi jam",
            "Not confirmed by the watch"
        )
        else -> tr("Pemasangan gagal", "Install failed")
    }
    val body = when (stage) {
        UploadStage.DONE_LISTED -> tr(
            "Baca-ulang daftar watchface di jam menunjukkan face baru terdaftar. Cek visual di layar jam; bila belum aktif, aktifkan dari daftar watchface di jam.",
            "Reading back the watchface list on the watch shows the new face is listed. Check the watch screen visually; if it is not active yet, activate it from the watchface list on the watch."
        )
        UploadStage.DONE_CONFIRMED_ONLY -> tr(
            "Jam mengonfirmasi transfer, tetapi baca-ulang daftar jam belum menunjukkan watchface baru. Langkah berikutnya: cek daftar watchface di jam, periksa Account ID (15–20 digit), lalu coba lagi atau gunakan mode Timpa pada watchface gratis dari Huawei Health.",
            "The watch confirmed the transfer, but reading back the watch list does not show the new watchface yet. Next steps: check the watchface list on the watch, verify your Account ID (15–20 digits), then try again or use Overwrite on a free Huawei Health watchface."
        )
        UploadStage.DONE_UNVERIFIED -> tr(
            "Terkirim, tapi jam belum mengonfirmasi \u2014 kemungkinan ditolak firmware. Langkah berikutnya: cek layar dan daftar watchface di jam, periksa Account ID (15–20 digit), lalu coba lagi atau gunakan mode Timpa.",
            "Sent, but the watch has not confirmed it \u2014 the firmware may have rejected it. Next steps: check the watch screen and watchface list, verify your Account ID (15–20 digits), then try again or use Overwrite mode."
        )
        else -> errorMessage ?: tr(
            "Pemasangan berhenti sebelum ada konfirmasi keberhasilan dari jam. Cek koneksi dan Account ID, lalu coba lagi.",
            "The install stopped before any success confirmation from the watch. Check the connection and Account ID, then try again."
        )
    }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = accent.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (stage == UploadStage.DONE_LISTED) {
                        Icons.Rounded.CheckCircle
                    } else {
                        Icons.Rounded.WarningAmber
                    },
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    headline,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = accent
                )
            }
            Text(
                body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (restoreRecord != null) {
                HorizontalDivider(color = accent.copy(alpha = 0.35f))
                Text(
                    tr(
                        "Face lama \"${restoreRecord.oldFaceName}\" mungkin sudah tertimpa, dan file lokalnya tersedia di koleksi. Pulihkan akan memasang ulang file lokal itu (bukan rollback penuh, tetap butuh konfirmasi jam).",
                        "The previous face \"${restoreRecord.oldFaceName}\" may already be overwritten, and its local file is available in your collection. Restore reinstalls that local file (not a full rollback; watch confirmation is still required)."
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(
                    onClick = { onRestore(restoreRecord) },
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(tr("Pulihkan Face Lama", "Restore Previous Face"))
                }
            }
        }
    }
}

@Composable
private fun WizardStepCard(
    stepNumber: String,
    title: String,
    isDone: Boolean,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit
) {
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, if (isDone) SuccessGreen.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isDone) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = SuccessGreen, modifier = Modifier.size(26.dp))
                } else {
                    Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(999.dp), modifier = Modifier.size(26.dp)) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(stepNumber, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                    }
                }
                Spacer(Modifier.width(10.dp))
                Text(title, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
            }
            content()
        }
    }
}

/**
 * Gambar dummy/default tetap untuk kartu header perangkat: mockup jam/band
 * sederhana sesuai bentuk layar terdeteksi. Sengaja tidak menampilkan
 * watchface terpilih/aktif — preview watchface ada di langkah bawah.
 */
@Composable
private fun DeviceDummyPreview(shape: ScreenShape, modifier: Modifier = Modifier) {
    val accent = MaterialTheme.colorScheme.primary
    val body = MaterialTheme.colorScheme.surfaceContainerHigh
    val outline = MaterialTheme.colorScheme.outline
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        // Tali atas/bawah
        val strapW = w * 0.34f
        drawRoundRect(
            color = outline.copy(alpha = 0.55f),
            topLeft = androidx.compose.ui.geometry.Offset((w - strapW) / 2f, 0f),
            size = androidx.compose.ui.geometry.Size(strapW, h),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(strapW * 0.35f, strapW * 0.35f)
        )
        // Badan perangkat sesuai bentuk layar
        val (bw, bh) = when (shape) {
            ScreenShape.ROUND -> w * 0.92f to h * 0.92f
            ScreenShape.ROUNDED_SQUARE -> w * 0.82f to h * 0.92f
            ScreenShape.BAND_CAPSULE -> w * 0.52f to h * 0.96f
        }
        val left = (w - bw) / 2f
        val top = (h - bh) / 2f
        if (shape == ScreenShape.ROUND) {
            drawCircle(color = body, radius = bw / 2f, center = center)
            drawCircle(
                color = accent,
                radius = bw / 2f,
                center = center,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = w * 0.045f)
            )
        } else {
            val radius = if (shape == ScreenShape.BAND_CAPSULE) bw * 0.42f else bw * 0.28f
            drawRoundRect(
                color = body,
                topLeft = androidx.compose.ui.geometry.Offset(left, top),
                size = androidx.compose.ui.geometry.Size(bw, bh),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius, radius)
            )
            drawRoundRect(
                color = accent,
                topLeft = androidx.compose.ui.geometry.Offset(left, top),
                size = androidx.compose.ui.geometry.Size(bw, bh),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius, radius),
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = w * 0.045f)
            )
        }
        // Jarum dummy tetap (10:10) + titik tengah
        val handLen = minOf(bw, bh) * 0.30f
        drawLine(
            color = accent,
            start = center,
            end = androidx.compose.ui.geometry.Offset(center.x - handLen * 0.72f, center.y - handLen * 0.72f),
            strokeWidth = w * 0.055f,
            cap = androidx.compose.ui.graphics.StrokeCap.Round
        )
        drawLine(
            color = accent,
            start = center,
            end = androidx.compose.ui.geometry.Offset(center.x + handLen * 0.72f, center.y - handLen * 0.72f),
            strokeWidth = w * 0.04f,
            cap = androidx.compose.ui.graphics.StrokeCap.Round
        )
        drawCircle(color = accent, radius = w * 0.045f, center = center)
    }
}

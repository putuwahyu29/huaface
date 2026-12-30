package com.awd.huaface.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.awd.huaface.BuildConfig
import com.awd.huaface.data.ble.BleLogEntry
import com.awd.huaface.data.hwt.HwtArchiveEngine
import com.awd.huaface.data.storage.ReplaceHistoryRecord
import com.awd.huaface.data.storage.ReplaceHistoryStore
import com.awd.huaface.data.storage.ReplaceOutcome
import com.awd.huaface.data.storage.SecureStore
import com.awd.huaface.data.model.WatchModel
import com.awd.huaface.data.update.AppUpdateChecker
import com.awd.huaface.data.update.UpdateCheckResult
import com.awd.huaface.ui.MainUiState
import com.awd.huaface.ui.i18n.AppLanguage
import com.awd.huaface.ui.i18n.LocalAppLanguage
import com.awd.huaface.ui.i18n.tr
import com.awd.huaface.ui.theme.AmberSecondary
import com.awd.huaface.ui.theme.ErrorRed
import com.awd.huaface.ui.theme.SuccessGreen
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsBottomSheet(
    state: MainUiState,
    huaweiAccountId: String,
    onDismiss: () -> Unit,
    onSelectModel: (WatchModel) -> Unit,
    onSelectLanguage: (AppLanguage) -> Unit,
    onSetAccountId: (String) -> Unit,
    onToggleDarkTheme: (Boolean) -> Unit,
    onClearCache: () -> Unit,
    // Log diagnostik hanya tampil di sini (tersembunyi), bukan di alur utama.
    bleLogs: List<BleLogEntry> = emptyList(),
    onClearBleLogs: () -> Unit = {},
    /**
     * Pulihkan face lama dari file lokal pada [ReplaceHistoryRecord]
     * (memasang ulang file itu ke jam). Default no-op: koordinator perlu
     * mewiring callback ini di MainActivity/MainViewModel.
     */
    onRestorePreviousFace: (ReplaceHistoryRecord) -> Unit = {}
) {
    var showAccountDialog by remember { mutableStateOf(false) }
    var showDiagnostics by remember { mutableStateOf(false) }
    var pendingRestoreRecord by remember { mutableStateOf<ReplaceHistoryRecord?>(null) }
    var isCheckingUpdate by remember { mutableStateOf(false) }
    var updateResult by remember { mutableStateOf<UpdateCheckResult?>(null) }
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current
    val appVersion = BuildConfig.VERSION_NAME
    val appVersionCode = BuildConfig.VERSION_CODE
    // Status keamanan dibaca apa adanya dari penyimpanan terenkripsi.
    val secureStore = remember { SecureStore(context.applicationContext) }
    val encryptionAvailable = remember { secureStore.isEncryptionAvailable() }
    val accountIdEncrypted = remember(huaweiAccountId) {
        huaweiAccountId.isNotBlank() && secureStore.hasEncryptedValue(SecureStore.KEY_ACCOUNT_ID)
    }
    val lastCrashLog = remember(showDiagnostics) {
        if (!showDiagnostics) {
            null
        } else {
            try {
                File(context.filesDir, "diagnostics/last_crash.log")
                    .takeIf { it.isFile && it.length() in 1..262_144L }
                    ?.readText()
                    ?.takeLast(4000)
                    ?.takeIf { it.isNotBlank() }
            } catch (_: Exception) {
                null
            }
        }
    }
    // Riwayat Timpa lokal (replace_history.json), dibaca saat sheet dibuka.
    val replaceHistory = remember {
        try {
            ReplaceHistoryStore(context.filesDir).load()
        } catch (_: Exception) {
            emptyList()
        }
    }
    val lang = LocalAppLanguage.current
    val replaceTimeFmt = remember(lang) {
        SimpleDateFormat("dd MMM yyyy HH:mm", if (lang == AppLanguage.EN) Locale.ENGLISH else Locale("id"))
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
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
                tr("Pengaturan HuaFace Studio", "HuaFace Studio Settings"),
                style = MaterialTheme.typography.headlineSmall
            )

            // Language Switcher (Bahasa Indonesia / English)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.Language,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        tr("Bahasa Aplikasi", "App Language"),
                        style = MaterialTheme.typography.titleMedium
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppLanguage.entries.forEach { lang ->
                        FilterChip(
                            selected = state.language == lang,
                            onClick = { onSelectLanguage(lang) },
                            label = { Text(lang.label) }
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Clear Huawei Account ID entry
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(
                    1.dp,
                    if (huaweiAccountId.isNotBlank()) SuccessGreen.copy(alpha = 0.45f)
                    else MaterialTheme.colorScheme.outlineVariant
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Rounded.Key,
                                contentDescription = null,
                                tint = if (huaweiAccountId.isNotBlank()) SuccessGreen else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "Huawei Account ID",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                            )
                        }
                        Text(
                            text = if (accountIdEncrypted) {
                                tr(
                                    "Tersimpan terenkripsi: ${huaweiAccountId.take(4)}\u2022\u2022\u2022\u2022\u2022 (${huaweiAccountId.length} digit)",
                                    "Saved encrypted: ${huaweiAccountId.take(4)}\u2022\u2022\u2022\u2022\u2022 (${huaweiAccountId.length} digits)"
                                )
                            } else if (huaweiAccountId.isNotBlank()) {
                                tr(
                                    "Terisi sesi ini (${huaweiAccountId.take(4)}\u2022\u2022\u2022\u2022\u2022), belum tersimpan terenkripsi",
                                    "Filled for this session (${huaweiAccountId.take(4)}\u2022\u2022\u2022\u2022\u2022), not yet saved encrypted"
                                )
                            } else if (state.selectedModel.needsAccountIdHint) {
                                tr(
                                    "Belum diatur • Disarankan untuk ${state.selectedModel.shortLabel}",
                                    "Not set • Recommended for ${state.selectedModel.shortLabel}"
                                )
                            } else {
                                tr("Belum diatur (opsional)", "Not set (optional)")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (huaweiAccountId.isNotBlank()) SuccessGreen else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(
                        onClick = { showAccountDialog = true },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            if (huaweiAccountId.isNotBlank()) tr("Ubah", "Edit")
                            else tr("Atur", "Set up")
                        )
                    }
                }
            }

            // Status keamanan penyimpanan kredensial
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (encryptionAvailable) Icons.Rounded.Lock else Icons.Rounded.WarningAmber,
                    contentDescription = null,
                    tint = if (encryptionAvailable) SuccessGreen else AmberSecondary,
                    modifier = Modifier.size(17.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (encryptionAvailable) {
                        tr(
                            "Keamanan: Account ID & kunci pairing jam terenkripsi di HP ini (AES-256-GCM, Android Keystore), tidak dikirim ke server HuaFace.",
                            "Security: Account ID & watch pairing keys are encrypted on this phone (AES-256-GCM, Android Keystore), never sent to a HuaFace server."
                        )
                    } else {
                        tr(
                            "Keamanan: Android Keystore tidak tersedia, kredensial baru tidak disimpan sebagai teks biasa. Restart HP lalu coba simpan lagi; pairing mungkin perlu diulang.",
                            "Security: Android Keystore is unavailable, so new credentials are not stored as plain text. Restart the phone and save again; pairing may need to be repeated."
                        )
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (encryptionAvailable) MaterialTheme.colorScheme.onSurfaceVariant else AmberSecondary,
                    modifier = Modifier.weight(1f)
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(tr("Mode Gelap (Studio Dark)", "Dark Mode (Studio Dark)"), style = MaterialTheme.typography.titleMedium)
                    Text(
                        tr(
                            "Tampilan kontras tinggi yang nyaman saat mengedit dial AMOLED",
                            "High-contrast look for comfortable AMOLED watchface editing"
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = state.isDarkTheme, onCheckedChange = onToggleDarkTheme)
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(tr("Perangkat Huawei Default", "Default Huawei Device"), style = MaterialTheme.typography.titleMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    WatchModel.entries.forEach { model ->
                        FilterChip(
                            selected = state.selectedModel == model,
                            onClick = { onSelectModel(model) },
                            label = { Text("${model.shortLabel} (${model.resolutionLabel})") }
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(tr("Cache Preview & Unduhan", "Preview & Download Cache"), style = MaterialTheme.typography.titleMedium)
                    Text(
                        tr(
                            "Ukuran file sementara: ${HwtArchiveEngine.formatBytes(state.cacheSizeBytes)}",
                            "Temporary files: ${HwtArchiveEngine.formatBytes(state.cacheSizeBytes)}"
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedButton(onClick = onClearCache) {
                    Text(tr("Bersihkan", "Clear"))
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Riwayat Timpa (Replace): lama -> baru, waktu, hasil konfirmasi
            // jam, dan Pulihkan bila file lokal face lama tersedia. Ini
            // metadata + path file lokal saja — protokol tidak bisa
            // mengunduh face dari jam, jadi tidak ada backup isi face dan
            // tidak ada rollback penuh.
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.History,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        tr("Riwayat Timpa (Replace)", "Overwrite (Replace) History"),
                        style = MaterialTheme.typography.titleMedium
                    )
                }
                Text(
                    tr(
                        "Dicatat sebelum menimpa: waktu, face lama \u2192 baru, dan hasil konfirmasi jam. Pulihkan hanya tersedia bila file lokal face lama ada di koleksi; face bawaan/tanpa file lokal tidak bisa dibackup dari aplikasi dan hanya bisa kembali lewat Huawei Health.",
                        "Recorded before overwriting: time, old \u2192 new face, and the watch confirmation result. Restore is only available when the old face's local file is in your collection; factory faces or faces without a local file cannot be backed up from this app and can only come back via Huawei Health."
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (replaceHistory.isEmpty()) {
                    Text(
                        tr("Belum ada riwayat Timpa.", "No overwrite history yet."),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    replaceHistory.take(10).forEach { record ->
                        val outcomeColor = when (record.outcome) {
                            ReplaceOutcome.CONFIRMED_LISTED -> SuccessGreen
                            ReplaceOutcome.CONFIRMED_ONLY,
                            ReplaceOutcome.PENDING -> AmberSecondary
                            ReplaceOutcome.UNVERIFIED,
                            ReplaceOutcome.FAILED -> ErrorRed
                        }
                        val outcomeLabel = when (record.outcome) {
                            ReplaceOutcome.CONFIRMED_LISTED -> tr(
                                "Berhasil \u2014 terkonfirmasi terdaftar di jam",
                                "Success \u2014 confirmed listed on the watch"
                            )
                            ReplaceOutcome.CONFIRMED_ONLY -> tr(
                                "Transfer terkonfirmasi, belum terlihat di daftar jam \u2014 belum berhasil",
                                "Transfer confirmed, not listed on the watch yet \u2014 not a success"
                            )
                            ReplaceOutcome.UNVERIFIED -> tr(
                                "Terkirim, tapi jam belum mengonfirmasi \u2014 kemungkinan ditolak firmware",
                                "Sent, but the watch has not confirmed it \u2014 the firmware may have rejected it"
                            )
                            ReplaceOutcome.FAILED -> tr(
                                "Gagal sebelum ada konfirmasi keberhasilan dari jam",
                                "Failed before any success confirmation from the watch"
                            )
                            ReplaceOutcome.PENDING -> tr(
                                "Menunggu hasil konfirmasi jam / hasil belum tercatat",
                                "Waiting for the watch confirmation result / result not recorded yet"
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    "${record.oldFaceName} \u2192 ${record.newFaceName}",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                                )
                                Text(
                                    replaceTimeFmt.format(Date(record.timestampMillis)) +
                                        if (record.oldWasFactory) {
                                            tr(" \u2022 face lama bawaan jam", " \u2022 old face was a factory face")
                                        } else {
                                            ""
                                        },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    outcomeLabel,
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = outcomeColor
                                )
                                when {
                                    record.hasRestorableFile -> {
                                        Text(
                                            tr(
                                                "File lokal face lama tersedia: ${File(record.restoreSourcePath!!).name}",
                                                "Old face local file available: ${File(record.restoreSourcePath!!).name}"
                                            ),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        OutlinedButton(
                                            onClick = { pendingRestoreRecord = record },
                                            shape = RoundedCornerShape(12.dp)
                                        ) {
                                            Icon(
                                                Icons.Rounded.Restore,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text(tr("Pulihkan Face Lama", "Restore Previous Face"))
                                        }
                                    }
                                    !record.restoreSourcePath.isNullOrBlank() -> Text(
                                        tr(
                                            "File lokal face lama sudah tidak ada di HP, jadi tidak bisa dipulihkan dari aplikasi. Kembalikan lewat Huawei Health atau impor ulang file .hwt aslinya.",
                                            "The old face local file is no longer on this phone, so it cannot be restored from this app. Bring it back via Huawei Health or re-import its original .hwt file."
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    else -> Text(
                                        tr(
                                            "Tidak ada file lokal face lama \u2014 tidak bisa dibackup/dipulihkan dari aplikasi, hanya bisa kembali lewat Huawei Health.",
                                            "No local file for the old face \u2014 it cannot be backed up or restored from this app, and can only come back via Huawei Health."
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Diagnostik tersembunyi: log koneksi + crash terakhir, hanya di
            // Pengaturan dan hanya setelah dibuka manual.
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showDiagnostics = !showDiagnostics },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Rounded.BugReport,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            tr("Diagnostik (tersembunyi)", "Diagnostics (hidden)"),
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                    Icon(
                        if (showDiagnostics) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null
                    )
                }
                if (showDiagnostics) {
                    Text(
                        tr(
                            "Untuk bantuan teknis saja. Jangan bagikan Account ID atau kunci pairing Anda.",
                            "For technical support only. Never share your Account ID or pairing keys."
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            if (bleLogs.isEmpty()) {
                                Text(
                                    tr("Belum ada log koneksi.", "No connection logs yet."),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                bleLogs.takeLast(80).forEach { entry ->
                                    Text(
                                        "[${entry.timeLabel}] ${entry.message}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                        color = if (entry.isError) ErrorRed else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                val shareChooserTitle = tr("Bagikan log diagnostik", "Share diagnostic log")
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    TextButton(
                                        onClick = {
                                            val payload = buildString {
                                                appendLine("HuaFace Diagnostic Log")
                                                appendLine("App: v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                                                appendLine("Phone: ${Build.MANUFACTURER} ${Build.MODEL} / Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                                                appendLine("Model: ${state.selectedModel.label}")
                                                appendLine("---")
                                                bleLogs.takeLast(150).forEach { entry ->
                                                    appendLine("[${entry.timeLabel}] ${entry.message}")
                                                }
                                            }
                                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                                type = "text/plain"
                                                putExtra(Intent.EXTRA_SUBJECT, "HuaFace BLE Diagnostic Log")
                                                putExtra(Intent.EXTRA_TEXT, payload)
                                            }
                                            runCatching {
                                                context.startActivity(
                                                    Intent.createChooser(shareIntent, shareChooserTitle)
                                                )
                                            }
                                        },
                                        contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)
                                    ) {
                                        Text(tr("Bagikan Log", "Share Log"))
                                    }
                                    TextButton(
                                        onClick = onClearBleLogs,
                                        contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)
                                    ) {
                                        Text(tr("Bersihkan Log", "Clear Logs"))
                                    }
                                }
                            }
                        }
                    }
                    if (lastCrashLog != null) {
                        Text(
                            tr("Crash terakhir:", "Last crash:"),
                            style = MaterialTheme.typography.labelLarge
                        )
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                lastCrashLog,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
            }

            HorizontalDivider()

            // Tentang Aplikasi & Cek Pembaruan dari GitHub
            val lang = LocalAppLanguage.current
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            tr("Tentang Aplikasi", "About"),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Text(
                        tr(
                            "HuaFace Studio v$appVersion (build $appVersionCode)",
                            "HuaFace Studio v$appVersion (build $appVersionCode)"
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        tr(
                            "Dibuat oleh Agus Wahyu Dupayana (@putuwahyu29). Aplikasi open-source berlisensi MIT untuk mengelola, mengedit, dan memasang watchface .hwt ke jam Huawei & Honor.",
                            "Created by Agus Wahyu Dupayana (@putuwahyu29). Open-source MIT-licensed app for managing, editing, and installing .hwt watchfaces on Huawei & Honor watches."
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Button(
                            onClick = {
                                if (!isCheckingUpdate) {
                                    isCheckingUpdate = true
                                    updateResult = null
                                    coroutineScope.launch {
                                        updateResult = AppUpdateChecker.checkForUpdates(
                                            currentVersion = appVersion,
                                            lang = if (lang == AppLanguage.EN) "en" else "id"
                                        )
                                        isCheckingUpdate = false
                                    }
                                }
                            },
                            enabled = !isCheckingUpdate,
                            modifier = Modifier.weight(1f)
                        ) {
                            if (isCheckingUpdate) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(tr("Mengecek…", "Checking…"))
                            } else {
                                Icon(
                                    Icons.Rounded.SystemUpdate,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(tr("Cek Pembaruan", "Check Updates"))
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(AppUpdateChecker.REPO_URL))
                                    )
                                }
                            }
                        ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("GitHub")
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(AppUpdateChecker.HOMEPAGE_URL))
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(tr("Website (huawrist.biz.id)", "Website (huawrist.biz.id)"))
                    }

                    when (val result = updateResult) {
                        is UpdateCheckResult.UpdateAvailable -> {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        tr(
                                            "Pembaruan tersedia: ${result.release.tagName}",
                                            "Update available: ${result.release.tagName}"
                                        ),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    if (result.release.notes.isNotBlank()) {
                                        Text(
                                            result.release.notes.take(400),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Button(
                                        onClick = {
                                            runCatching {
                                                context.startActivity(
                                                    Intent(
                                                        Intent.ACTION_VIEW,
                                                        Uri.parse(result.release.preferredDownloadUrl)
                                                    )
                                                )
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            tr(
                                                "Unduh dari GitHub",
                                                "Download from GitHub"
                                            )
                                        )
                                    }
                                }
                            }
                        }
                        is UpdateCheckResult.UpToDate -> {
                            Text(
                                tr(
                                    "Anda sudah memakai versi terbaru (v${result.currentVersion}).",
                                    "You are on the latest version (v${result.currentVersion})."
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = SuccessGreen
                            )
                        }
                        is UpdateCheckResult.NoReleaseYet -> {
                            Text(
                                tr(
                                    "Belum ada rilis publik di GitHub Releases. Anda memakai v${result.currentVersion}.",
                                    "No public release on GitHub Releases yet. You are running v${result.currentVersion}."
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        is UpdateCheckResult.Error -> {
                            Text(
                                result.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = ErrorRed
                            )
                        }
                        null -> Unit
                    }
                }
            }

            Text(
                text = tr(
                    "HuaFace Studio v$appVersion • Mendukung Watch GT, Watch, Fit, & Huawei Band.",
                    "HuaFace Studio v$appVersion • Supports Watch GT, Watch, Fit, & Huawei Band."
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    pendingRestoreRecord?.let { record ->
        AlertDialog(
            onDismissRequest = { pendingRestoreRecord = null },
            icon = {
                Icon(Icons.Rounded.Restore, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            },
            title = { Text(tr("Pulihkan Face Lama?", "Restore Previous Face?")) },
            text = {
                Text(
                    tr(
                        "File lokal \"${record.oldFaceName}\" akan dipasang ulang ke jam dan dapat menimpa slot yang sama (\u201c${record.newFaceName}\u201d). Ini bukan rollback penuh dan tidak dijamin diterima firmware: hasilnya hanya disebut berhasil bila jam mengonfirmasi dan face lama terlihat lagi di daftar jam. Pastikan jam terhubung dan ter-pair.",
                        "The local file \"${record.oldFaceName}\" will be reinstalled on the watch and may overwrite the same slot (\u201c${record.newFaceName}\u201d). This is not a full rollback and firmware acceptance is not guaranteed: it only counts as successful if the watch confirms and the old face appears in the watch list again. Make sure the watch is connected and paired."
                    )
                )
            },
            confirmButton = {
                Button(onClick = {
                    pendingRestoreRecord = null
                    onRestorePreviousFace(record)
                    onDismiss()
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

    if (showAccountDialog) {
        AccountIdGuideDialog(
            currentAccountId = huaweiAccountId,
            selectedModel = state.selectedModel,
            onSave = onSetAccountId,
            onDismiss = { showAccountDialog = false }
        )
    }
}

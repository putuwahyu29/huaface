package com.awd.huaface.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.awd.huaface.data.hwt.HwtArchiveEngine
import com.awd.huaface.data.model.HwtInspectionResult
import com.awd.huaface.data.model.WatchCompatibility
import com.awd.huaface.data.model.WatchModel
import com.awd.huaface.data.model.WatchfaceDesign
import com.awd.huaface.data.model.WatchfaceItem
import com.awd.huaface.data.model.WatchfaceSourceType
import com.awd.huaface.data.model.reasonFor
import com.awd.huaface.ui.components.StatusBadge
import com.awd.huaface.ui.components.screenShapeLabel
import com.awd.huaface.ui.components.watchfaceSourceTypeLabel
import com.awd.huaface.ui.i18n.LocalAppLanguage
import com.awd.huaface.ui.i18n.tr
import com.awd.huaface.ui.components.WatchfacePreviewCanvas
import com.awd.huaface.ui.theme.ErrorRed
import com.awd.huaface.ui.theme.SuccessGreen

data class PendingHwtImport(
    val tempFilePath: String,
    val displayName: String,
    val fileSizeBytes: Long,
    val previewImagePath: String?,
    val inspection: HwtInspectionResult,
    val sourceType: WatchfaceSourceType,
    val sourceLabel: String
)

/**
 * Shown right after importing a .hwt file so the user can visually inspect it
 * and verify shape & resolution compatibility BEFORE saving it to Collection or sending to the watch.
 */
@Composable
fun PendingImportPreviewDialog(
    pending: PendingHwtImport,
    selectedModel: WatchModel,
    connectedWidthPx: Int? = null,
    connectedHeightPx: Int? = null,
    onCancel: () -> Unit,
    onSaveOnly: () -> Unit,
    onSaveAndInstall: () -> Unit
) {
    val compat = WatchCompatibility.checkAgainstDevice(
        screenCode = pending.inspection.metadata.screen,
        fallbackModel = pending.inspection.detectedModel,
        targetModel = selectedModel,
        deviceWidthPx = connectedWidthPx,
        deviceHeightPx = connectedHeightPx
    )

    AlertDialog(
        onDismissRequest = onCancel,
        shape = RoundedCornerShape(24.dp),
        title = {
            Text(
                text = tr("Preview Watchface (.hwt)", "Watchface Preview (.hwt)"),
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                WatchfacePreviewCanvas(
                    design = WatchfaceDesign(),
                    title = pending.inspection.metadata.title,
                    model = pending.inspection.detectedModel,
                    overridePreviewImagePath = pending.previewImagePath,
                    modifier = Modifier.size(188.dp)
                )

                Text(
                    text = pending.inspection.metadata.title,
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "${pending.inspection.metadata.author} • v${pending.inspection.metadata.version} • ${HwtArchiveEngine.formatBytes(pending.fileSizeBytes)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                StatusBadge(
                    text = "${screenShapeLabel(pending.inspection.detectedModel.screenShape)} • ${pending.inspection.detectedModel.resolutionLabel}",
                    color = MaterialTheme.colorScheme.secondary
                )

                StatusBadge(
                    text = if (compat.isCompatible) {
                        compat.reasonFor(LocalAppLanguage.current.code)
                    } else {
                        tr("Tidak kompatibel", "Not compatible")
                    },
                    color = if (compat.isCompatible) SuccessGreen else ErrorRed,
                    icon = if (compat.isCompatible) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber
                )

                if (!compat.isCompatible) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = ErrorRed.copy(alpha = 0.12f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = tr(
                                "${compat.reasonFor("id")}\nAnda tetap bisa menyimpannya ke Koleksi untuk perangkat lain.",
                                "${compat.reasonFor("en")}\nYou can still save it to your Collection for another device."
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = ErrorRed,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                if (pending.inspection.issues.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.background,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            pending.inspection.issues.take(3).forEach { issue ->
                                Text("• $issue", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary)
                            }
                        }
                    }
                }

                Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onSaveAndInstall,
                        enabled = compat.isCompatible,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Rounded.SystemUpdateAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (compat.isCompatible) {
                                tr("Simpan & Pasang ke Jam", "Save & Install to Watch")
                            } else {
                                tr("Tidak Cocok untuk Jam Ini", "Not Suitable for This Watch")
                            }
                        )
                    }
                    FilledTonalButton(
                        onClick = onSaveOnly,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(tr("Simpan ke Koleksi Dulu", "Save to Collection First"))
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onCancel) { Text(tr("Batal", "Cancel")) }
        }
    )
}

/** Preview modal for an item already saved in the user's Collection. */
@Composable
fun WatchfaceDetailPreviewDialog(
    item: WatchfaceItem,
    selectedModel: WatchModel,
    connectedWidthPx: Int? = null,
    connectedHeightPx: Int? = null,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onSelectForInstall: () -> Unit,
    onDelete: () -> Unit
) {
    var confirmDelete by remember { mutableStateOf(false) }
    val compat = WatchCompatibility.checkAgainstDevice(
        screenCode = item.metadata.screen,
        fallbackModel = item.targetModel,
        targetModel = selectedModel,
        deviceWidthPx = connectedWidthPx,
        deviceHeightPx = connectedHeightPx
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        title = {
            Text(
                text = item.metadata.title,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                WatchfacePreviewCanvas(
                    design = item.design,
                    title = item.metadata.title,
                    model = item.targetModel,
                    overridePreviewImagePath = if (item.sourceType == WatchfaceSourceType.LOCAL_UPLOAD ||
                        item.sourceType == WatchfaceSourceType.SHARED ||
                        item.sourceType == WatchfaceSourceType.STORE
                    ) item.previewImagePath else null,
                    modifier = Modifier.size(188.dp)
                )
                Text(
                    text = "${item.metadata.author} • v${item.metadata.version} • ${HwtArchiveEngine.formatBytes(item.fileSizeBytes)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusBadge(watchfaceSourceTypeLabel(item.sourceType), MaterialTheme.colorScheme.primary)
                    StatusBadge("${screenShapeLabel(item.targetModel.screenShape)} • ${item.targetModel.resolutionLabel}", MaterialTheme.colorScheme.secondary)
                }
                StatusBadge(
                    text = if (compat.isCompatible) {
                        compat.reasonFor(LocalAppLanguage.current.code)
                    } else {
                        tr("Beda layar", "Different screen")
                    },
                    color = if (compat.isCompatible) SuccessGreen else ErrorRed,
                    icon = if (compat.isCompatible) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber
                )
                if (!compat.isCompatible) {
                    Text(
                        text = compat.reasonFor(LocalAppLanguage.current.code),
                        style = MaterialTheme.typography.labelMedium,
                        color = ErrorRed,
                        textAlign = TextAlign.Center
                    )
                }
                Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onSelectForInstall,
                        enabled = compat.isCompatible,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Rounded.SystemUpdateAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (compat.isCompatible) {
                                tr("Pasang ke ${selectedModel.shortLabel}", "Install to ${selectedModel.shortLabel}")
                            } else {
                                tr("Tidak Cocok untuk ${selectedModel.shortLabel}", "Not suitable for ${selectedModel.shortLabel}")
                            }
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onEdit,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(tr("Edit", "Edit"))
                        }
                        OutlinedButton(
                            onClick = { confirmDelete = true },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp), tint = ErrorRed)
                            Spacer(Modifier.width(4.dp))
                            Text(com.awd.huaface.ui.i18n.tr("Hapus", "Delete"), color = ErrorRed)
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(com.awd.huaface.ui.i18n.tr("Tutup", "Close")) }
        }
    )

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(com.awd.huaface.ui.i18n.tr("Hapus Watchface?", "Delete Watchface?")) },
            text = {
                Text(
                    com.awd.huaface.ui.i18n.tr(
                        "Watchface \"${item.metadata.title}\" akan dihapus dari koleksi HP Anda. Tindakan ini tidak bisa dibatalkan.",
                        "\"${item.metadata.title}\" will be removed from your phone collection. This cannot be undone."
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDelete = false
                        onDelete()
                    },
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = ErrorRed)
                ) {
                    Text(com.awd.huaface.ui.i18n.tr("Hapus", "Delete"))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text(com.awd.huaface.ui.i18n.tr("Batal", "Cancel"))
                }
            }
        )
    }
}

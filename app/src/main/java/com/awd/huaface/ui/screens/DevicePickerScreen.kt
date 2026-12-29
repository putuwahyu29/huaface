package com.awd.huaface.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.awd.huaface.data.model.WatchFamily
import com.awd.huaface.data.model.WatchModel
import com.awd.huaface.data.model.WatchfaceDesign
import com.awd.huaface.ui.components.StatusBadge
import com.awd.huaface.ui.components.WatchfacePreviewCanvas
import com.awd.huaface.ui.i18n.tr

@Composable
fun DevicePickerScreen(
    selectedModel: WatchModel,
    onConfirmModel: (WatchModel) -> Unit
) {
    var chosenFamily by remember { mutableStateOf<WatchFamily?>(null) }
    var tempSelected by remember(selectedModel) { mutableStateOf(selectedModel) }

    val models = remember(chosenFamily) {
        if (chosenFamily == null) WatchModel.entries else WatchModel.entries.filter { it.family == chosenFamily }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Button(
                    onClick = { onConfirmModel(tempSelected) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp)
                        .height(52.dp),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text(
                        text = tr("Lanjut dengan ${tempSelected.shortLabel}", "Continue with ${tempSelected.shortLabel}"),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                }
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusBadge(
                        text = tr("Langkah Awal", "First Step"),
                        color = MaterialTheme.colorScheme.primary,
                        icon = Icons.Rounded.Watch
                    )
                    Text(
                        text = tr("Jam atau Band Huawei apa yang Anda pakai?", "Which Huawei watch or band do you use?"),
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = tr(
                            "Pilih perangkat Anda agar ukuran layar, bentuk pratinjau, dan panduan koneksi otomatis menyesuaikan.",
                            "Choose your device so the screen size, preview shape, and connection guidance adjust automatically."
                        ),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = chosenFamily == null,
                        onClick = { chosenFamily = null },
                        label = { Text(tr("Semua", "All")) }
                    )
                    WatchFamily.entries.forEach { family ->
                        FilterChip(
                            selected = chosenFamily == family,
                            onClick = { chosenFamily = family },
                            label = { Text(family.label) }
                        )
                    }
                }
            }

            items(models, key = { it.name }) { model ->
                val isSelected = model == tempSelected
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainer
                        }
                    ),
                    border = BorderStroke(
                        if (isSelected) 2.dp else 1.dp,
                        if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { tempSelected = model }
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        WatchfacePreviewCanvas(
                            design = WatchfaceDesign(),
                            title = model.shortLabel,
                            model = model,
                            modifier = Modifier.size(64.dp)
                        )
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = model.label,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                            )
                            Text(
                                text = tr(
                                    "Layar ${model.resolutionLabel} px • ${model.family.label}",
                                    "Screen ${model.resolutionLabel} px • ${model.family.label}"
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (model.needsAccountIdHint) {
                                Spacer(Modifier.height(4.dp))
                                StatusBadge(
                                    text = tr("Disarankan siapkan Account ID", "Account ID recommended"),
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                        }
                        if (isSelected) {
                            Icon(
                                Icons.Rounded.CheckCircle,
                                contentDescription = tr("Dipilih", "Selected"),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(12.dp)) }
        }
    }
}

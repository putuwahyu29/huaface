package com.awd.huaface.ui.screens

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.awd.huaface.data.model.WatchModel
import com.awd.huaface.ui.i18n.tr
import com.awd.huaface.ui.theme.AmberSecondary
import com.awd.huaface.ui.theme.SuccessGreen

/** Masalah format Huawei Account ID yang terlihat salah (untuk peringatan sebelum Pasang/Timpa). */
enum class AccountIdIssue { EMPTY, NON_DIGIT, NOT_17_DIGITS }

/**
 * Null bila Account ID terlihat benar (tepat 17 digit angka).
 * Selain itu kembalikan jenis masalahnya; pemanggil menampilkan peringatan
 * tetapi tidak memblokir total (pengguna boleh lanjut tetap).
 */
fun accountIdIssue(accountId: String): AccountIdIssue? = when {
    accountId.isBlank() -> AccountIdIssue.EMPTY
    accountId.any { !it.isDigit() } -> AccountIdIssue.NON_DIGIT
    accountId.length != 17 -> AccountIdIssue.NOT_17_DIGITS
    else -> null
}

@Composable
fun AccountIdGuideDialog(
    currentAccountId: String,
    selectedModel: WatchModel,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var draft by remember(currentAccountId) { mutableStateOf(currentAccountId) }
    val digitsOnly = draft.filter { it.isDigit() }
    val isExactly17 = digitsOnly.length == 17
    // Tetap boleh disimpan pada 15-20 digit (tidak memblokir), tetapi diberi
    // peringatan karena Account ID Huawei yang benar adalah 17 digit.
    val isValidLength = digitsOnly.length in 15..20
    val isSaved = currentAccountId.isNotBlank()
    // ID yang terlihat salah sumber menunggu konfirmasi eksplisit pengguna.
    var pendingSuspiciousId by remember { mutableStateOf<String?>(null) }
    var webLoginFailed by remember { mutableStateOf(false) }

    fun saveAndDismiss(id: String) {
        // Jalur simpan yang sama untuk otomatis & manual; penyimpanan
        // terenkripsi ditangani SecureStore di HuaweiBleClient.
        onSave(id)
        onDismiss()
    }

    fun requestSave(id: String) {
        when {
            id.isEmpty() -> saveAndDismiss(id)
            accountIdIssue(id) == null -> saveAndDismiss(id)
            else -> pendingSuspiciousId = id
        }
    }

    // Pilihan 1: Login Huawei (otomatis) di HuaweiIdWebActivity terisolasi.
    // Password hanya dimasukkan di halaman resmi Huawei; yang kembali ke
    // aplikasi hanya Account ID-nya, sesi WebView dihapus di activity itu.
    val webLoginLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val id = if (result.resultCode == Activity.RESULT_OK) {
            result.data?.getStringExtra(HuaweiIdWebActivity.EXTRA_ACCOUNT_ID)
                ?.filter { it.isDigit() }.orEmpty()
        } else {
            ""
        }
        if (id.isNotEmpty()) {
            webLoginFailed = false
            draft = id
            requestSave(id)
        } else if (result.resultCode == Activity.RESULT_OK) {
            webLoginFailed = true
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                Icons.Rounded.Key,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(
                tr("Huawei Account ID", "Huawei Account ID"),
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = if (selectedModel.needsAccountIdHint) {
                        tr(
                            "Disarankan untuk ${selectedModel.shortLabel} agar pairing & pemasangan watchface tidak ditolak jam (mis. error 100004).",
                            "Recommended for ${selectedModel.shortLabel} so pairing & watchface installs are not rejected (e.g., error 100004)."
                        )
                    } else {
                        tr(
                            "Opsional untuk ${selectedModel.shortLabel}. Isi jika jam menolak pemasangan watchface atau meminta verifikasi akun.",
                            "Optional for ${selectedModel.shortLabel}. Add it if your watch rejects watchface installs or asks for account verification."
                        )
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (isSaved) {
                    Text(
                        tr(
                            "Tersimpan terenkripsi: ${currentAccountId.take(4)}\u2022\u2022\u2022\u2022\u2022 (${currentAccountId.length} digit). Anda bisa mengganti atau menghapusnya kapan pun.",
                            "Saved encrypted: ${currentAccountId.take(4)}\u2022\u2022\u2022\u2022\u2022 (${currentAccountId.length} digits). You can replace or remove it anytime."
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = SuccessGreen
                    )
                }

                // Pilihan 1 — otomatis
                Button(
                    onClick = {
                        webLoginFailed = false
                        webLoginLauncher.launch(HuaweiIdWebActivity.createIntent(context))
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Login, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(7.dp))
                    Text(tr("Login Huawei (otomatis)", "Sign in with Huawei (automatic)"))
                }
                Text(
                    tr(
                        "Membuka halaman resmi cloud.huawei.com di jendela terisolasi. Password hanya dimasukkan di halaman Huawei, sesi login dihapus setelah ID didapat, dan ID tersimpan terenkripsi di HP ini.",
                        "Opens the official cloud.huawei.com page in an isolated window. Your password is entered only on Huawei's page, the session is erased after the ID is retrieved, and the ID is stored encrypted on this phone."
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (webLoginFailed) {
                    Text(
                        tr(
                            "ID tidak terdeteksi dari login Huawei. Coba lagi, atau isi manual di bawah.",
                            "No ID was detected from the Huawei sign-in. Try again, or enter it manually below."
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = AmberSecondary
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    HorizontalDivider(modifier = Modifier.weight(1f))
                    Text(
                        tr("  atau isi manual  ", "  or enter manually  "),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    HorizontalDivider(modifier = Modifier.weight(1f))
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            tr("Cara menemukan Account ID (17 digit):", "How to find your Account ID (17 digits):"),
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                        )
                        Text(
                            tr(
                                "1. Buka cloud.huawei.com di browser lalu login dengan akun Huawei yang terhubung ke jam.",
                                "1. Open cloud.huawei.com in a browser and sign in with the Huawei account linked to your watch."
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            tr(
                                "2. Buka info akun / Developer Tools dan salin nilai userId (angka 17 digit).",
                                "2. Open account info / Developer Tools and copy the userId value (17-digit number)."
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            tr(
                                "3. Tempel di kolom bawah lalu tekan Simpan.",
                                "3. Paste it below and tap Save."
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(2.dp))
                        TextButton(
                            onClick = {
                                try {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse("https://cloud.huawei.com"))
                                    )
                                } catch (_: Exception) {
                                }
                            },
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 0.dp, vertical = 2.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(tr("Buka cloud.huawei.com", "Open cloud.huawei.com"))
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = SuccessGreen,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        tr(
                            "Disimpan terenkripsi di HP ini (AES-256-GCM via Android Keystore), tidak dikirim ke server HuaFace.",
                            "Stored encrypted on this phone (AES-256-GCM via Android Keystore), never sent to a HuaFace server."
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                OutlinedTextField(
                    value = draft,
                    onValueChange = { input -> draft = input.filter { it.isDigit() }.take(20) },
                    label = { Text(tr("Account ID (angka)", "Account ID (digits)")) },
                    placeholder = { Text("12345678901234567") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    supportingText = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (isExactly17) {
                                Icon(
                                    Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = SuccessGreen,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    tr("Format benar (17 digit)", "Correct format (17 digits)"),
                                    color = SuccessGreen
                                )
                            } else if (isValidLength) {
                                Icon(
                                    Icons.Rounded.WarningAmber,
                                    contentDescription = null,
                                    tint = AmberSecondary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    tr(
                                        "${digitsOnly.length} digit \u2014 Account ID Huawei biasanya tepat 17 digit, periksa lagi",
                                        "${digitsOnly.length} digits \u2014 a Huawei Account ID is usually exactly 17 digits, please double-check"
                                    ),
                                    color = AmberSecondary
                                )
                            } else {
                                Text(
                                    tr(
                                        "${digitsOnly.length}/17 digit (biasanya 17 angka)",
                                        "${digitsOnly.length}/17 digits (usually 17 digits)"
                                    )
                                )
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                if (isSaved) {
                    OutlinedButton(
                        onClick = {
                            onSave("")
                            onDismiss()
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(tr("Hapus Account ID Tersimpan", "Remove Saved Account ID"))
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { requestSave(digitsOnly) },
                enabled = digitsOnly.isEmpty() || isValidLength,
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(tr("Simpan", "Save"))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(tr("Batal", "Cancel"))
            }
        }
    )

    // Peringatan ID salah sumber: tetap boleh simpan setelah konfirmasi eksplisit.
    pendingSuspiciousId?.let { suspiciousId ->
        AlertDialog(
            onDismissRequest = { pendingSuspiciousId = null },
            icon = {
                Icon(
                    Icons.Rounded.WarningAmber,
                    contentDescription = null,
                    tint = AmberSecondary
                )
            },
            title = {
                Text(tr("ID Ini Terlihat Bukan Huawei ID Akun", "This ID May Not Be Your Huawei Account ID"))
            },
            text = {
                Text(
                    tr(
                        "ID yang akan disimpan ${suspiciousId.length} digit, sedangkan Huawei ID akun biasanya tepat 17 digit. " +
                            "ID dari aplikasi Huawei Health berbeda dari Huawei ID akun dan tidak bisa dipakai di sini.\n\n" +
                            "Memakai ID yang salah bisa membuat jam meminta izin menghapus data. Bila permintaan itu muncul, " +
                            "JANGAN ketuk Ya \u2014 batalkan, hapus ID ini, dan periksa kembali ID akun Anda.\n\n" +
                            "Tetap simpan ID ini?",
                        "The ID to save has ${suspiciousId.length} digits, while a Huawei account ID is usually exactly 17 digits. " +
                            "An ID from the Huawei Health app is different from your Huawei account ID and cannot be used here.\n\n" +
                            "Using a wrong ID can make the watch ask for permission to erase data. If that prompt appears, " +
                            "do NOT tap Yes \u2014 cancel, remove this ID, and double-check your account ID.\n\n" +
                            "Save this ID anyway?"
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingSuspiciousId = null
                        saveAndDismiss(suspiciousId)
                    },
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(tr("Tetap Simpan", "Save Anyway"))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingSuspiciousId = null }) {
                    Text(tr("Batal", "Cancel"))
                }
            }
        )
    }
}

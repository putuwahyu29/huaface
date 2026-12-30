package com.awd.huaface.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.awd.huaface.ui.MainUiState
import com.awd.huaface.ui.i18n.AppLanguage
import com.awd.huaface.ui.i18n.LocalAppLanguage
import com.awd.huaface.ui.i18n.tr
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HelpFaqScreen(state: MainUiState) {
    val lang = LocalAppLanguage.current
    val timeFmt = remember(lang) {
        SimpleDateFormat("dd MMM HH:mm", if (lang == AppLanguage.EN) Locale.ENGLISH else Locale("id"))
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                text = tr("Panduan Singkat", "Quick Guide"),
                style = MaterialTheme.typography.headlineSmall
            )
        }

        item {
            FaqCard(
                icon = Icons.Rounded.Key,
                question = tr(
                    "Apakah Huawei Account ID (15–20 digit) wajib?",
                    "Is the Huawei Account ID (15–20 digits) required?"
                ),
                answer = tr(
                    "\u2022 Watch GT 4 / GT 5, Watch Fit 3 / 4, dan Huawei Band 9 / 10 / 11: SANGAT DISARANKAN (wajib bila muncul error 100004 atau supaya bisa bolak-balik ke Huawei Health tanpa reset jam).\n\u2022 Watch GT 2 / GT 3 & Band 6 / 7 lama: biasanya bisa langsung tanpa Account ID.",
                    "\u2022 Watch GT 4 / GT 5, Watch Fit 3 / 4, and Huawei Band 9 / 10 / 11: STRONGLY RECOMMENDED (required if error 100004 appears, or to switch back to Huawei Health without resetting the watch).\n\u2022 Older Watch GT 2 / GT 3 & Band 6 / 7: usually works without an Account ID."
                )
            )
        }

        item {
            FaqCard(
                icon = Icons.Rounded.Lock,
                question = tr(
                    "Cara mendapatkan Account ID: otomatis atau manual?",
                    "Getting your Account ID: automatic or manual?"
                ),
                answer = tr(
                    "Otomatis: ketuk kartu Account ID \u2192 'Login Huawei (otomatis)'. Halaman resmi cloud.huawei.com dibuka di jendela terisolasi; jika muncul menu Huawei Mobile Cloud, ketuk 'Find Device' untuk membuka login. Password hanya dimasukkan di halaman Huawei, sesi login dihapus setelah ID didapat, dan ID tersimpan terenkripsi di HP ini (AES-256-GCM, Android Keystore).\nManual: login ke cloud.huawei.com di browser, buka Developer Tools (F12) \u2192 Application/Storage \u2192 Cookies \u2192 salin nilai userId (15–20 digit), lalu tempel lewat 'isi manual'.\nID dari aplikasi Huawei Health berbeda dari Huawei ID akun. Bila jam meminta izin menghapus data setelah memakai ID yang salah, JANGAN ketuk Ya \u2014 batalkan dan periksa kembali ID Anda. ID bisa diganti/dihapus kapan pun di Pengaturan.",
                    "Automatic: tap the Account ID card \u2192 'Sign in with Huawei (automatic)'. The official cloud.huawei.com page opens in an isolated window; if the Huawei Mobile Cloud menu appears, tap 'Find Device' to open sign-in. Your password is entered only on Huawei's page, the session is erased after the ID is retrieved, and the ID is stored encrypted on this phone (AES-256-GCM, Android Keystore).\nManual: sign in to cloud.huawei.com in a browser, open Developer Tools (F12) \u2192 Application/Storage \u2192 Cookies \u2192 copy the userId value (15–20 digits), then paste it via manual entry.\nAn ID from the Huawei Health app is different from your Huawei account ID. If the watch asks for permission to erase data after using a wrong ID, do NOT tap Yes \u2014 cancel and double-check your ID. You can replace or remove the ID anytime in Settings."
                )
            )
        }

        item {
            FaqCard(
                icon = Icons.Rounded.Watch,
                question = tr(
                    "Kenapa gagal menghubungkan ke jam / error 133?",
                    "Why does connecting to the watch fail / error 133?"
                ),
                answer = tr(
                    "1. Pastikan aplikasi Huawei Health di-Paksa Berhenti (Force Stop) \u2014 JANGAN di-unpair agar kunci jam tetap utuh.\n2. Matikan & nyalakan ulang Bluetooth di HP.\n3. Dekatkan jam ke HP lalu ketuk 'Cari Jam / Band' lagi.\n4. Bila masih gagal setelah pindah dari Huawei Health, ketuk 'Reset Kunci Pairing' di kartu koneksi Beranda lalu Pair ulang. Log diagnostik ada di Pengaturan \u2192 Diagnostik (tersembunyi).",
                    "1. Force-stop the Huawei Health app \u2014 do NOT unpair, so the watch keys stay intact.\n2. Turn Bluetooth off and on again on your phone.\n3. Bring the watch close to the phone and tap 'Find Watch / Band' again.\n4. If it still fails after switching from Huawei Health, tap 'Reset Pairing Key' on the Home connect card and pair again. Diagnostic logs live in Settings \u2192 Diagnostics (hidden)."
                )
            )
        }

        item {
            FaqCard(
                icon = Icons.Rounded.Storefront,
                question = tr(
                    "Katalog bawaan itu apa? Perlu internet / URL?",
                    "What is the built-in catalog? Do I need internet / a URL?"
                ),
                answer = tr(
                    "Katalog bawaan berisi watchface yang sudah tersedia langsung di aplikasi pada tab Katalog, tanpa mengatur URL apa pun. Store online bersifat opsional: Anda bisa menambahkan URL catalog.json sendiri (mis. repo GitHub publik berisi folder faces/ dan catalog.json) bila ingin koleksi tambahan. Periksa selalu kecocokan kode layar/model sebelum memasang.",
                    "The built-in catalog contains watchfaces already available in the app under the Catalog tab, with no URL setup needed. The online store is optional: you can add your own catalog.json URL (e.g., a public GitHub repo with a faces/ folder and catalog.json) for extra collections. Always check screen-code/model compatibility before installing."
                )
            )
        }

        item {
            FaqCard(
                icon = Icons.Rounded.Edit,
                question = tr(
                    "Editor baru bisa apa saja?",
                    "What can the new editor do?"
                ),
                answer = tr(
                    "Di tab Desain Anda bisa membuat watchface baru atau mengedit salinan yang ada: latar/foto, warna aksen, gaya dial, dan komplikasi (cuaca, kalori, langkah, detak jantung, baterai, dst.), lalu menyimpannya sebagai .hwt untuk dipasang. Editor membuat file baru dari desain Anda; watchface resmi bertanda tangan Huawei tidak diubah isinya. Hasil akhir tetap perlu dicek visual di layar jam setelah terpasang.",
                    "In the Design tab you can create a new watchface or edit a copy: background/photo, accent colors, dial style, and complications (weather, calories, steps, heart rate, battery, etc.), then save it as an .hwt to install. The editor builds a new file from your design; signed official Huawei watchfaces are not modified. Always check the result visually on the watch screen after installing."
                )
            )
        }

        item {
            FaqCard(
                icon = Icons.Rounded.Cloud,
                question = tr(
                    "Komplikasi cuaca kosong / tidak berubah?",
                    "Weather complication empty / not updating?"
                ),
                answer = tr(
                    "Data cuaca bukan berasal dari file .hwt, melainkan dari jam yang menerimanya lewat HP. Pastikan izin lokasi aktif, Huawei Health pernah membuka/sinkron cuaca, dan jam terhubung berkala ke HP. Bila cuaca tetap kosong, watchface-nya sendiri tetap terpasang \u2014 yang belum jalan hanya data cuacanya.",
                    "Weather data does not come from the .hwt file; the watch receives it via your phone. Make sure location permission is on, Huawei Health has opened/synced weather at least once, and the watch connects to the phone regularly. If weather stays empty, the watchface itself is still installed \u2014 only its weather data is missing."
                )
            )
        }

        item {
            FaqCard(
                icon = Icons.AutoMirrored.Rounded.HelpOutline,
                question = tr(
                    "Upload sudah 100% tapi tidak muncul di jam?",
                    "Upload reached 100% but it does not appear on the watch?"
                ),
                answer = tr(
                    "100% terkirim BUKAN berarti berhasil. Aplikasi hanya menyebut berhasil (hijau) bila jam mengonfirmasi: baca-ulang daftar watchface di jam menunjukkan face baru ada/aktif \u2014 tetap cek visual di layar jam. Dua hasil lain bukan sukses: kuning = jam mengonfirmasi transfer tetapi face baru belum terlihat di daftar jam; merah = terkirim, tapi jam belum mengonfirmasi \u2014 kemungkinan ditolak firmware. Langkah berikutnya: cek layar dan daftar watchface di jam, periksa Account ID (15–20 digit), lalu coba lagi atau gunakan mode Timpa. Di firmware terbaru (HarmonyOS 6.1+), Huawei membatasi penambahan watchface baru: unduh 1 watchface gratis apa saja di Huawei Health, lalu di Beranda bagian 'Watchface di Jam', tekan 'Timpa' pada watchface tersebut.",
                    "100% sent does NOT mean success. The app only calls it a success (green) when the watch confirms: reading back the watchface list on the watch shows the new face present/active \u2014 still check the watch screen visually. Two other outcomes are not successes: amber = the watch confirmed the transfer but the new face is not listed yet; red = sent, but the watch has not confirmed it \u2014 the firmware may have rejected it. Next steps: check the watch screen and watchface list, verify your Account ID (15–20 digits), then try again or use Overwrite mode. On newer firmware (HarmonyOS 6.1+), Huawei limits adding new watchfaces: download any free watchface in Huawei Health, then on Home under 'Watchfaces on Watch', tap 'Overwrite' on that watchface."
                )
            )
        }

        item {
            FaqCard(
                icon = Icons.Rounded.Restore,
                question = tr(
                    "Apakah face lama dibackup sebelum Timpa? Apa itu Pulihkan?",
                    "Is the old face backed up before Overwrite? What is Restore?"
                ),
                answer = tr(
                    "Sejauh protokol memungkinkan: sebelum Timpa, aplikasi mencatat riwayat lokal (waktu, nama+ID face lama, nama face baru, path file .hwt sumber baru, dan hasil konfirmasi jam) yang bisa dilihat di Pengaturan \u2192 Riwayat Timpa. Protokol tidak bisa mengunduh/menyalin watchface dari jam ke HP, jadi isi face lama tidak pernah dibackup dari jam. Bila face lama cocok dengan file lokal di koleksi Anda, path file itu ikut dicatat dan tombol Pulihkan memasang ulang file lokal tersebut \u2014 itu pemasangan ulang, bukan rollback penuh, dan tetap butuh konfirmasi jam. Face bawaan jam atau face tanpa file lokal tidak bisa dibackup dari aplikasi, hanya bisa kembali lewat Huawei Health. Bila pemasangan gagal/belum terkonfirmasi dan file lokal face lama tersedia, tombol Pulihkan juga ditawarkan langsung di kartu hasil Beranda.",
                    "As far as the protocol allows: before Overwrite, the app records a local history (time, old face name+ID, new face name, the new .hwt source path, and the watch confirmation result), visible in Settings \u2192 Overwrite History. The protocol cannot download or copy a watchface from the watch to the phone, so the old face itself is never backed up from the watch. If the old face matches a local file in your collection, that file path is recorded too and the Restore button reinstalls that local file \u2014 a reinstall, not a full rollback, still requiring watch confirmation. Factory faces or faces without a local file cannot be backed up from this app and can only come back via Huawei Health. If an install fails or stays unconfirmed and the old face local file is available, a Restore button is also offered directly on the Home result card."
                )
            )
        }

        if (state.installHistory.isNotEmpty()) {
            item {
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.History, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text(tr("Riwayat Terakhir", "Recent History"), style = MaterialTheme.typography.headlineSmall)
                }
            }
            items(state.installHistory.take(10), key = { it.id }) { rec ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "${rec.title} (${rec.modelLabel})",
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                tr(
                                    "${when (rec.method) {
                                        "Timpa (Replace)" -> "Timpa (Replace)"
                                        "Pasang Langsung" -> "Pasang Langsung"
                                        else -> rec.method
                                    }} • ${when {
                                        rec.status == "Dikirim ke jam" -> "Dikirim ke jam"
                                        rec.status.startsWith("Timpa ") -> "Timpa " + rec.status.removePrefix("Timpa ")
                                        else -> rec.status
                                    }}",
                                    "${when (rec.method) {
                                        "Timpa (Replace)" -> "Overwrite (Replace)"
                                        "Pasang Langsung" -> "Direct Install"
                                        else -> rec.method
                                    }} • ${when {
                                        rec.status == "Dikirim ke jam" -> "Sent to watch"
                                        rec.status.startsWith("Timpa ") -> "Overwrite " + rec.status.removePrefix("Timpa ")
                                        else -> rec.status
                                    }}"
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            timeFmt.format(Date(rec.timestampMillis)),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun FaqCard(
    icon: ImageVector,
    question: String,
    answer: String
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(question, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
            }
            Text(answer, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

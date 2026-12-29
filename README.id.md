# HuaFace Studio

<p align="center">
  <img src="branding/huaface-logo.png" width="136" alt="Logo HuaFace Studio">
</p>

<p align="center">
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-MIT-yellow.svg?style=flat-square" alt="Lisensi MIT"></a>
  <img src="https://img.shields.io/badge/Platform-Android-green?style=flat-square&logo=android" alt="Platform">
  <img src="https://img.shields.io/badge/Language-Kotlin-purple?style=flat-square&logo=kotlin" alt="Kotlin">
  <img src="https://img.shields.io/badge/UI-Jetpack%20Compose-blue?style=flat-square&logo=jetpackcompose" alt="Jetpack Compose">
  <img src="https://img.shields.io/badge/Versi-v1.0.1-0ea5e9?style=flat-square" alt="Versi">
</p>

**HuaFace Studio** adalah aplikasi Android open-source untuk mengelola, mengedit, mem-preview, dan memasang watchface `.hwt` ke jam tangan & band **Huawei / Honor** secara langsung melalui Bluetooth.

---

## Language / Bahasa
* [English (Main)](README.md)
* [Bahasa Indonesia](README.id.md)

---

## Daftar Isi
- [Fitur Utama](#fitur-utama)
- [Perangkat yang Didukung](#perangkat-yang-didukung)
- [Cara Memasang (APK Signed)](#cara-memasang-apk-signed)
- [Cek Pembaruan Aplikasi](#cek-pembaruan-aplikasi)
- [Generator Katalog Store Online](#generator-katalog-store-online)
- [Struktur Proyek](#struktur-proyek)
- [Build & Uji Lokal](#build--uji-lokal)
- [Standar CI/CD & Rilis](#standar-cicd--rilis)
- [Keamanan & Privasi](#keamanan--privasi)
- [Kontribusi & Lisensi](#kontribusi--lisensi)

---

## Fitur Utama
- **Wizard 3 Langkah (Beranda)** — Hubungkan jam, pilih file `.hwt`, dan pasang langsung lewat Bluetooth (termasuk **Mode Timpa** untuk firmware HarmonyOS 6.1+).
- **Koleksi Lokal & Store Online (Katalog)** — Kelola watchface lokal atau jelajahi katalog HTTPS `catalog.json` dengan verifikasi checksum SHA-256 wajib.
- **Preview Wajib Sebelum Pasang** — Periksa cover, metadata, ukuran file, dan kecocokan resolusi layar sebelum menyimpan atau memasang.
- **Editor & Inspektor (Desain)** — Edit aset watchface dan periksa isi arsip XML/ZIP `.hwt`.
- **Dwi Bahasa** — Mendukung Bahasa Indonesia dan English.
- **Cek Pembaruan Bawaan** — Memeriksa GitHub Releases tanpa pemasangan diam-diam.

## Perangkat yang Didukung
| Model | Resolusi | Status |
| --- | --- | --- |
| Watch GT 5 / GT 5 Pro | 466×466 | **Teruji** |
| Watch GT 6 / GT 6 Pro (41/46mm) | 466×466 | Belum teruji |
| Watch GT 4, GT 3, Watch 3/4/5/Ultimate | 466×466 | Kemungkinan cocok |
| Watch GT 2 46mm / 42mm | 454×454 / 390×390 | Kemungkinan cocok |
| Watch Fit 3/4, Fit 2, Fit 1 | 408×480, 336×480, 280×456 | Kemungkinan cocok |
| Huawei Band 11, Band 6–10 | 286×482, 194×368 | Kemungkinan cocok |

## Cara Memasang (APK Signed)
1. Buka halaman **[GitHub Releases](https://github.com/putuwahyu29/huaface/releases)**.
2. Unduh **`huaface-v<versi>-universal-release.apk`**.
3. Izinkan instalasi dari browser/pengelola file jika diminta (`minSdk 26` / Android 8.0+).
4. Buka **HuaFace Studio** dan berikan izin Bluetooth. Jika koneksi berebut, **Paksa Berhenti** aplikasi pendamping resmi jam terlebih dahulu (jangan unpair jam).

> Hanya **APK release bertanda tangan (signed)** yang diterbitkan di GitHub Releases. Build debug tidak pernah dipublikasikan sebagai rilis GitHub.

## Cek Pembaruan Aplikasi
Buka **Pengaturan → Tentang Aplikasi → Cek Pembaruan**. Aplikasi memeriksa `https://api.github.com/repos/putuwahyu29/huaface/releases/latest`, membandingkan Semantic Versioning terhadap `BuildConfig.VERSION_NAME`, dan menautkan langsung ke aset resmi di GitHub Releases.

## Generator Katalog Store Online
Gunakan [`tools/generate_catalog.py`](tools/generate_catalog.py) dengan [`catalog.example.json`](catalog.example.json) sebagai acuan untuk membuat store `catalog.json` HTTPS ber-checksum SHA-256:

```bash
python3 tools/generate_catalog.py \
  --faces-dir faces \
  --previews-dir previews \
  --output catalog.json \
  --base-url https://raw.githubusercontent.com/USERNAME/REPO/main \
  --name "Koleksi Watchface Huawei Saya"
```

## Struktur Proyek
```text
huaface/
├── app/                     # Aplikasi Android (Kotlin + Compose + Material 3)
│   └── src/main/java/com/awd/huaface/
│       ├── data/ble/        # Protokol Bluetooth & kriptografi Huawei
│       ├── data/catalog/    # Repository katalog watchface online (HTTPS + SHA-256)
│       ├── data/hwt/        # Engine arsip .hwt, compiler biner & renderer
│       ├── data/storage/    # Penyimpanan JSON atomik & enkripsi Keystore AES-256-GCM
│       ├── data/update/     # AppUpdateChecker (GitHub Releases + SemVer)
│       └── ui/              # Layar Compose, ViewModel, tema & i18n
├── tools/                   # generate_catalog.py
├── branding/                # Aset logo (PNG)
├── catalog.example.json
├── CHANGELOG.md
├── LICENSE                  # Lisensi MIT
└── .github/workflows/       # Workflow CI Android & rilis APK signed
```

## Build & Uji Lokal
**Prasyarat:** JDK 17+, Android SDK 35 (`platforms;android-35`, `build-tools;35.0.0`).

```bash
./gradlew testDebugUnitTest assembleDebug --no-daemon
```

## Standar CI/CD & Rilis
- **Workflow:** [`.github/workflows/android-ci.yml`](.github/workflows/android-ci.yml)
  - Pada push/PR ke `main`: menjalankan unit test dan memverifikasi kompilasi debug.
  - Pada tag versi (`v*`): **wajib** mengisi keempat secret signing di bawah ini (`apksigner verify` dijalankan sebelum upload; tanpa fallback debug):
    - `ANDROID_KEYSTORE_BASE64`
    - `ANDROID_KEYSTORE_PASSWORD`
    - `ANDROID_KEY_ALIAS`
    - `ANDROID_KEY_PASSWORD`
  - **Judul Rilis:** `HuaFace Studio vX.Y.Z`
  - **Asset Rilis:** `huaface-vX.Y.Z-universal-release.apk`
- **Versi:** Semantic Versioning (`MAJOR.MINOR.PATCH`). Perbarui `versionCode` dan `versionName` di `app/build.gradle.kts` (`BuildConfig.VERSION_NAME` sebagai *single source of truth*).

## Keamanan & Privasi
- Data sensitif (Account ID & kunci pairing) dienkripsi menggunakan **Android Keystore (`AES-256-GCM`)** dengan backup dimatikan (`allowBackup="false"` dan `dataExtractionRules`).
- Unduhan katalog mewajibkan URL `https://` dan kecocokan checksum SHA-256 (64 karakter heksadesimal).

## Kontribusi & Lisensi
- **Pembuat & Pengelola:** Agus Wahyu Dupayana ([@putuwahyu29](https://github.com/putuwahyu29))
- **Lisensi:** [Lisensi MIT](LICENSE)
- Kontribusi, laporan bug, dan pull request sangat dipersilakan. Pastikan tidak pernah melakukan commit keystore, secret, atau APK hasil build ke Git.

# HuaFace Studio

<p align="center">
  <img src="branding/huaface-logo.png" width="136" alt="HuaFace Studio Logo">
</p>

<p align="center">
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-MIT-yellow.svg?style=flat-square" alt="MIT License"></a>
  <img src="https://img.shields.io/badge/Platform-Android-green?style=flat-square&logo=android" alt="Platform">
  <img src="https://img.shields.io/badge/Language-Kotlin-purple?style=flat-square&logo=kotlin" alt="Kotlin">
  <img src="https://img.shields.io/badge/UI-Jetpack%20Compose-blue?style=flat-square&logo=jetpackcompose" alt="Jetpack Compose">
  <img src="https://img.shields.io/badge/Version-v1.0.0-0ea5e9?style=flat-square" alt="Version">
</p>

**HuaFace Studio** is an open-source Android app for managing, editing, previewing, and installing `.hwt` watchfaces onto **Huawei & Honor** smartwatches and bands directly over Bluetooth.

---

## Language / Bahasa
* [English (Main)](README.md)
* [Bahasa Indonesia](README.id.md)

---

## Table of Contents
- [Features](#features)
- [Supported Devices](#supported-devices)
- [Installation (Signed APK)](#installation-signed-apk)
- [In-App Update Checker](#in-app-update-checker)
- [Online Catalog Generator](#online-catalog-generator)
- [Project Structure](#project-structure)
- [Build & Test Locally](#build--test-locally)
- [CI/CD & Release Standards](#cicd--release-standards)
- [Security & Privacy](#security--privacy)
- [Contributing & License](#contributing--license)

---

## Features
- **3-Step Wizard (Home)** — Connect your watch, pick a `.hwt` watchface, and install it directly over Bluetooth (including **Replace Mode** for HarmonyOS 6.1+ firmware).
- **Local Library & Online Store (Catalog)** — Manage local faces or browse HTTPS `catalog.json` stores with mandatory SHA-256 verification.
- **Mandatory Preview Before Install** — Inspect cover art, metadata, file size, and screen resolution compatibility before saving or flashing.
- **Editor & Inspector (Design)** — Edit watchface assets and inspect `.hwt` XML/ZIP contents.
- **Bilingual UI** — Full English and Indonesian localization.
- **Built-In Update Checker** — Checks GitHub Releases directly without silent installs.

## Supported Devices
| Model | Resolution | Status |
| --- | --- | --- |
| Watch GT 5 / GT 5 Pro | 466×466 | **Tested** |
| Watch GT 6 / GT 6 Pro (41/46mm) | 466×466 | Untested |
| Watch GT 4, GT 3, Watch 3/4/5/Ultimate | 466×466 | Likely compatible |
| Watch GT 2 46mm / 42mm | 454×454 / 390×390 | Likely compatible |
| Watch Fit 3/4, Fit 2, Fit 1 | 408×480, 336×480, 280×456 | Likely compatible |
| Huawei Band 11, Band 6–10 | 286×482, 194×368 | Likely compatible |

## Installation (Signed APK)
1. Open the **[GitHub Releases](https://github.com/putuwahyu29/huaface/releases)** page.
2. Download **`huaface-v<version>-universal-release.apk`**.
3. Allow installation from your browser/file manager if prompted (`minSdk 26` / Android 8.0+).
4. Open **HuaFace Studio** and grant Bluetooth permissions. If pairing conflicts occur, temporarily force-stop your watch's official companion app first (do not unpair your watch).

> Only **signed release APKs** are published on GitHub Releases. Debug builds are never published as releases.

## In-App Update Checker
Open **Settings → About App → Check for Updates**. The app queries `https://api.github.com/repos/putuwahyu29/huaface/releases/latest`, compares semantic versions against `BuildConfig.VERSION_NAME`, and links directly to the official GitHub Release asset.

## Online Catalog Generator
Use [`tools/generate_catalog.py`](tools/generate_catalog.py) with [`catalog.example.json`](catalog.example.json) as a reference to build a SHA-256 verified HTTPS `catalog.json` store:

```bash
python3 tools/generate_catalog.py \
  --faces-dir faces \
  --previews-dir previews \
  --output catalog.json \
  --base-url https://raw.githubusercontent.com/USERNAME/REPO/main \
  --name "My Huawei Watchface Collection"
```

## Project Structure
```text
huaface/
├── app/                     # Android app (Kotlin + Compose + Material 3)
│   └── src/main/java/com/awd/huaface/
│       ├── data/ble/        # Huawei Bluetooth protocol & crypto
│       ├── data/catalog/    # Online watchface catalog repository (HTTPS + SHA-256)
│       ├── data/hwt/        # .hwt archive engine, binary compiler & renderer
│       ├── data/storage/    # Atomic JSON storage & AES-256-GCM Keystore encryption
│       ├── data/update/     # AppUpdateChecker (GitHub Releases + SemVer)
│       └── ui/              # Compose screens, ViewModel, theme & i18n
├── tools/                   # generate_catalog.py
├── branding/                # Logo asset (PNG)
├── catalog.example.json
├── CHANGELOG.md
├── LICENSE                  # MIT License
└── .github/workflows/       # Android CI & signed release workflow
```

## Build & Test Locally
**Prerequisites:** JDK 17+, Android SDK 35 (`platforms;android-35`, `build-tools;35.0.0`).

```bash
./gradlew testDebugUnitTest assembleDebug --no-daemon
```

## CI/CD & Release Standards
- **Workflow:** [`.github/workflows/android-ci.yml`](.github/workflows/android-ci.yml)
  - On pushes/PRs to `main`: runs unit tests and verifies debug compilation.
  - On version tags (`v*`): **requires** all four signing secrets below (`apksigner verify` runs before upload; no debug fallback):
    - `ANDROID_KEYSTORE_BASE64`
    - `ANDROID_KEYSTORE_PASSWORD`
    - `ANDROID_KEY_ALIAS`
    - `ANDROID_KEY_PASSWORD`
  - **Release Title:** `HuaFace Studio vX.Y.Z`
  - **Release Asset:** `huaface-vX.Y.Z-universal-release.apk`
- **Versioning:** Semantic Versioning (`MAJOR.MINOR.PATCH`). Update `versionCode` and `versionName` in `app/build.gradle.kts` (`BuildConfig.VERSION_NAME` is the single source of truth).

## Security & Privacy
- Sensitive values (Account ID & pairing keys) are encrypted using **Android Keystore (`AES-256-GCM`)** with backups disabled (`allowBackup="false"` and `dataExtractionRules`).
- Remote catalog downloads strictly enforce `https://` URLs and matching 64-char SHA-256 checksums.

## Contributing & License
- **Author & Maintainer:** Agus Wahyu Dupayana ([@putuwahyu29](https://github.com/putuwahyu29))
- **License:** [MIT License](LICENSE)
- Contributions, bug reports, and pull requests are welcome. Please keep secrets, keystores, and compiled APKs out of Git commits.

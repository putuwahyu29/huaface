# Changelog

## 1.0.2 — BLE Stability, 0x5A Resync & Diagnostics
- Ignored stale `BluetoothGattCallback` events from replaced connections to avoid spurious `status=133` disconnects.
- Added a 10-second fallback after `requestMtu(517)` so service discovery still proceeds if `onMtuChanged` never arrives.
- Kept `TRANSPORT_LE` on retry for BLE-only Band series devices.
- Added `0x5A` packet resync and redacted hex/ASCII/size diagnostics on `BadMagic` errors so unexpected responses (e.g. `0x38` on Band 11 Pro) appear clearly in shared logs.
- Skipped sending empty `0x1A/0x05` (`0x00`) account setup when no Huawei Account ID is configured, reducing the risk of triggering a reset prompt on devices already bound to Huawei Health.

## 1.0.1 — BLE Attribute Fix, New Models, Replace Guide & Auto-Update
- Fixed Android 14+ BLE write limit (`"value should not be longer than max length of an attribute value"`) by capping frames at `min(mtu - 3, 512)` bytes, reserving 8 bytes for `0x5A` framing/CRC, validating `onMtuChanged` status, and catching `IllegalArgumentException`.
- Improved GATT status `147` recovery guidance, extended second `LinkParams` retry timeout to 10s, and added **Share Diagnostic Log** button on pairing failures.
- Added **Watch GT 7 / GT 7 Pro** and **Watch Fit 5 / Fit 5 Pro** profiles (marked `UNTESTED` until verified on physical hardware).
- Removed 17-digit restriction across auto-login (`HuaweiIdWebActivity`) and validation (`AccountIdDialog`) to accept `15–20` digits (including 19-digit IDs).
- Added guided 3-step Replace Mode banner for FW 6.x / HOS 6 (with irreversible overwrite warning and advanced Install as New override).
- Made locked Step 3 install button scroll directly back to Step 1 ("Pair First in Step 1 ↑").
- Added silent automatic update check on app launch (12-hour throttle) with direct APK download dialog and homepage link (`https://huawrist.biz.id`) in About.

## [Unreleased] — Public Open-Source Standardization
- Standardized repository name to `huaface` and updated in-app update checker URLs and tests.
- Standardized copyright holder in `LICENSE` and app UI to **Agus Wahyu Dupayana (`@putuwahyu29`)**.
- Updated CI/CD workflow to strictly publish **verified signed release APKs only** (`huaface-vX.Y.Z-universal-release.apk`); debug APKs are no longer published to GitHub Releases.
- Cleaned up legacy signing env fallbacks and removed non-public/hardcoded local files.
- Added English primary `README.md` alongside Indonesian `README.id.md`.

## 1.0.0 — Initial Public Release
- Initial release using Semantic Versioning (`versionCode = 1`, `versionName = "1.0.0"`).
- 3-step Bluetooth watchface wizard, Replace Mode for HarmonyOS 6.1+, local library, and SHA-256 verified HTTPS catalog support.
- Mandatory preview dialog with resolution compatibility check before installing `.hwt` watchfaces.
- Built-in GitHub Releases update checker, bilingual UI (ID/EN), and Android Keystore AES-256-GCM encryption for sensitive settings.

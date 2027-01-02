# Changelog

## [1.0.7] - 2027-01-02

### Security, Standards & Hygiene
- Added `SECURITY.md`, `CONTRIBUTING.md`, `CODE_OF_CONDUCT.md`, `.github/dependabot.yml`, `.github/pull_request_template.md`, and issue templates.
- Bumped version to `1.0.7` (`versionCode` 8).

## 1.0.6 — Gated Connection Fix for GT 6/GT 7 & Band 11/11 Pro
- Models that already work (including Watch GT 5 and Band 10) keep the exact v1.0.5 connection path. The new routing applies only to Watch GT 6/GT 6 Pro, Watch GT 7/GT 7 Pro, Band 11, and Band 11 Pro.
- Gated models connect via Bluetooth Classic RFCOMM (secure, 20s) first. First pairing no longer uses BLE, whose Android 14+ notification limit discards the head of the HiChain op=1 reply; BLE is only a saved-key reconnect from a visible advertisement (6s scan, 8s direct connect ×2, then one autoConnect, always `TRANSPORT_LE`).
- Removed the gated-model GATT saved-address fallback and `TRANSPORT_AUTO` retry that produced a dead MTU-23 channel. When the watch does not answer, guidance now explains unpairing/unbinding from Huawei Health (the watch binds to one app) and how to pair back afterwards.
- Stream packet parser with slice-sequence validation for gated models, MTU status validation, write payload capped by `min(mtuLinkParams, mtuGatt-3, 512)`, per-chunk TX/RX diagnostics, and a write queue that no longer locks up when the Bluetooth stack throws. Pairing keys are no longer discarded for transport failures.
- Verified on Watch GT 5 and Band 10 (both connect normally, unchanged path). GT 6/GT 7/Band 11/11 Pro fixes are based on diagnostic logs and competitor protocol analysis; on-device verification from affected users is still pending — please share the full Diagnostic log after trying.

## 1.0.5 — Consistent 15–20 Digit Labels & FAQ Guidance
- Updated remaining user-facing `17-digit` references to `15–20 digits` in post-upload failure guidance (`HuaweiBleClient`), `Error 100004` (`HuaweiProtocol`), and Help/FAQ entries (`HelpFaqScreen`).
- Added **"Find Device"** sign-in guidance to the automatic Huawei login FAQ entry.

## 1.0.4 — Connecting Hotfix & Account ID UX Improvements
- Fixed a `v1.0.3` regression in `connect()` where `disconnect()` reset `userWantConnected` and `lastConnectDevice` after they were set, causing `connectJob` to exit silently and leave the UI stuck on `Connecting...`.
- Added explicit `FAILED` handling for missing Bluetooth adapters, invalid MAC addresses, and unexpected exceptions inside `connectJob`.
- Made `AccountIdGuideDialog` vertically scrollable so the manual Account ID input field is never clipped on phone screens, and removed a redundant `supportingText` branch.
- Added clear **"Find Device"** sign-in guidance in `HuaweiIdWebActivity` (expanded to 4 lines), the manual **Get ID** message, and `AccountIdGuideDialog`.
- Moved the Huawei Account ID card above the **Connect / Find Watch** buttons in Step 1 and updated remaining `17-digit` labels to `15–20 digits`.

## 1.0.3 — GATT State Machine Hardening, 2-Phase Scan & Diagnostics UI
- Cancelled overlapping `connectJob` attempts during new `connect()`, `disconnect()`, and `startScan()` calls to prevent concurrent `connectGatt()` collisions.
- Fixed retry scan logic and upgraded BLE advertisement lookup to a 2-phase scan (2.5s filtered, then 3.5s unfiltered fallback) with RSSI, `fe86`, and packet-count diagnostics.
- Guarded `startServiceDiscovery()` with `AtomicBoolean` and ignored duplicate `onServicesDiscovered()` callbacks after the channel opens to prevent silent hangs on duplicate `onMtuChanged` events.
- Added Android BLE reliability safeguards: 350ms settle delay before `discoverServices()`, 1× retry and 12s timeout, best-effort GATT cache `refresh()` when `FE86` is missing, `setCharacteristicNotification()` return check, 200ms delay before `writeDescriptor(CCCD)` with 1× retry and 8s timeout, `mainHandler` on `connectGatt`, and 10s write-queue watchdog.
- Reconnected on a clean GATT channel during `confirmRebindAndPair()` and `FRESH_PAIRING` recovery, extended `SecurityNegotiation` timeout to 25s, and avoided double-closing `BluetoothGatt` on `133`/`147` retries.
- Fixed `HomeWizardScreen` so error status/guidance stays visible on `IDLE` after failures (explicitly noting no pairing-key reset is needed for `147`/`133`/`8`/`19`), exposed **Share Diagnostic Log** whenever errors occur, raised log retention to 150 lines, displayed 80 lines plus **Share Log** in Settings, and included phone model/OS/API/device type/bond state/`osGattConnected` in diagnostic logs (without Account ID or pairing keys).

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

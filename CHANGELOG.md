# Changelog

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

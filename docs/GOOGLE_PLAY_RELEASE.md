# Publishing Cadrin on Google Play

## 1. Generate Your Upload Keystore (One-Time)
Google Play requires an Android App Bundle (`.aab`) signed with a dedicated upload key (never the debug keystore). Run once in `D:\.AI-Lab\CMF-APP\cadrin`:

```powershell
keytool -genkeypair -v `
  -keystore cadrin-upload-key.jks `
  -alias cadrin-upload `
  -keyalg RSA -keysize 2048 -validity 10000
```

Then copy `keystore.properties.example` to `keystore.properties` (already in `.gitignore`) and fill in your passwords:
```properties
storeFile=cadrin-upload-key.jks
storePassword=YOUR_STORE_PASSWORD
keyAlias=cadrin-upload
keyPassword=YOUR_KEY_PASSWORD
```
> **Back up `cadrin-upload-key.jks` safely offline.** Never commit `.jks` or `keystore.properties` to Git.

## 2. Build the Signed Play Store App Bundle (`.aab`)
```powershell
.\gradlew.bat :app:bundleRelease --no-configuration-cache
```
Output bundle:
`app/build/outputs/bundle/release/app-release.aab`

## 3. Google Play Console App Content & Data Safety Declarations
- **Application ID**: `dev.cadrin.watch` (`minSdk 31`, `targetSdk 36`, `versionName 1.0.0`)
- **Privacy Policy URL**: `https://github.com/PranjayChauhan/cadrin/blob/main/docs/PRIVACY_POLICY.md`
- **Data Safety**:
  - Does your app collect or share required user data types? **No** (all Bluetooth, notification mirroring, and Keystore credentials stay on-device; optional user-supplied AI keys talk directly to the user's chosen provider).
  - Encrypted in transit? **Yes** (global HTTPS enforced via `network_security_config.xml`).
- **Sensitive Permissions Justification**:
  - `BLUETOOTH_SCAN` / `BLUETOOTH_CONNECT` (with `neverForLocation`): Core companion functionality for discovering and transferring `.wp2app` packages and live telemetry to the CMF Watch Pro 2.
  - `BIND_NOTIFICATION_LISTENER_SERVICE`: Strictly opt-in companion mirroring for Google Maps turn-by-turn navigation (Vector Nav) and WhatsApp/Telegram quick replies (`RemoteInput`), processed in RAM only.
  - `FOREGROUND_SERVICE_CONNECTED_DEVICE`: Maintains persistent BLE link with the paired smartwatch.

## 4. Store Listing Assets Ready to Use
- **512×512 App Icon**: `docs/assets/cadrin-logo.png` (upload directly to Play Console)
- **Feature Graphic (1024×500)**: Create a dark `#050505` banner featuring `docs/assets/cadrin-logo.png` + phone screenshots of Control Room, AI Hub, and Store.
- **Phone Screenshots**: Capture 4–6 screenshots from your connected phone (`adb exec-out screencap -p > shot.png`) covering Control Room, AI Hub (Watch AI Suite), Watch Store (Vector Nav preview), and Essentials.

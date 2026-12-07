<p align="center">
  <img src="docs/assets/cadrin-logo.png" alt="Cadrin App Logo" width="132" height="132" />
</p>

<h1 align="center">Cadrin</h1>

<p align="center">
  <strong>Android Companion & 12-App Native Rust/LVGL Ecosystem for the Nothing CMF Watch Pro 2</strong>
</p>

<p align="center">
  Built as the full companion & watch-app suite following <a href="https://github.com/PranjayChauhan/cmf-watch-opencode"><code>cmf-watch-opencode</code></a>.
</p>

<p align="center">
  <a href="https://github.com/PranjayChauhan/cadrin/releases/latest">
    <img src="https://img.shields.io/badge/Download-app--release.apk-FF2E1F?style=for-the-badge&logo=android&logoColor=white" alt="Download Release APK" />
  </a>
  <img src="https://img.shields.io/badge/Android-Jetpack%20Compose-111111?style=for-the-badge&logo=jetpackcompose&logoColor=white" alt="Jetpack Compose" />
  <img src="https://img.shields.io/badge/Watch%20Apps-Rust%20no__std%20LVGL-111111?style=for-the-badge&logo=rust&logoColor=white" alt="Rust LVGL" />
  <img src="https://img.shields.io/badge/Display-466%C3%97466%20AMOLED-111111?style=for-the-badge" alt="466x466 AMOLED" />
</p>

<p align="center">
  <a href="https://github.com/PranjayChauhan/cadrin/blob/main/docs/assets/cadrin-intro.mp4">
    <img src="docs/assets/cadrin-intro-poster.png" alt="Watch the Official Cadrin Intro Film" width="840" />
  </a>
</p>

<p align="center">
  <a href="https://github.com/PranjayChauhan/cadrin/blob/main/docs/assets/cadrin-intro.mp4"><strong>▶ Watch Official Intro Video (1080p MP4)</strong></a>
  &nbsp;·&nbsp;
  <a href="https://github.com/PranjayChauhan/cadrin/raw/main/docs/assets/cadrin-intro.mp4">Download MP4</a>
</p>

---

## Overview

**Cadrin** pairs a tactile Nothing OS–inspired Android companion app (Kotlin, Jetpack Compose, Hilt, BLE STUB/WP2A installer) with **12 native `.wp2app` watch applications** compiled from `no_std` Rust for the **CMF Watch Pro 2 (466×466 circular AMOLED, ABI 1.2 LVGL)**.

Every watch app uses a pure `#000000` OLED canvas, equal-channel neutral grays (preventing RGB565 panel tinting), an unobstructed `y = 0..76` top clock-safe zone, and compact `<= 128 B` ABI 1.1/1.2 BLE JSON messaging.

---

## 12 Bundled Watch Apps

All 12 `.wp2app` binaries are pre-bundled in [`app/src/main/assets/watch-apps/`](app/src/main/assets/watch-apps) and install over BLE with 1 tap from Cadrin's **Store** or **AI Hub**.

### Watch AI Suite

| Icon | App | Size | Highlights |
| :---: | :--- | :---: | :--- |
| <img src="docs/assets/icons/opencode.png" width="44" alt="OpenCode" /> | **OpenCode** | `57 KB` | Connects to [`cmf-watch-opencode`](https://github.com/PranjayChauhan/cmf-watch-opencode) desktop bridge over SSE & BLE for live agent runs, once-only tool approvals (`remember=false`), and streaming replies. |
| <img src="docs/assets/icons/gemini.png" width="44" alt="Gemini" /> | **Gemini** | `48 KB` | Official concave gradient sparkle mark, curated quick prompts, animated 3×3 `MatrixDotLoader`, 60 ms `StreamingText`, and optional Keystore-sealed Gemini API (`gemini-2.5-flash`). |
| <img src="docs/assets/icons/chatgpt.png" width="44" alt="ChatGPT" /> | **ChatGPT** | `48 KB` | Official emerald OpenAI knot mark, wrist quick prompts, `MatrixDotLoader` thinking state, `StreamingText` reveal, and optional Keystore-sealed OpenAI API (`gpt-4o-mini`). |
| <img src="docs/assets/icons/claude.png" width="44" alt="Claude" /> | **Claude** | `48 KB` | Official terracotta starburst mark, planning & critique quick prompts, `MatrixDotLoader`, `StreamingText`, and optional Keystore-sealed Anthropic API (`claude-3-5-haiku-latest`). |

### Daily Essentials

| Icon | App | Size | Highlights |
| :---: | :--- | :---: | :--- |
| <img src="docs/assets/icons/whatsapp.png" width="44" alt="WhatsApp" /> | **WhatsApp** | `108 KB` | Notification-based live inbox (up to 5 threads), RAM-only Android `RemoteInput` quick replies, 1-tap `Sync`, and toggleable Link QR view. |
| <img src="docs/assets/icons/telegram.png" width="44" alt="Telegram" /> | **Telegram** | `108 KB` | Dedicated Telegram notification inbox with `RemoteInput` quick replies, active notification scraping on sync, and toggleable Link QR view. |
| <img src="docs/assets/icons/vector-nav.png" width="44" alt="Vector Nav" /> | **Vector Nav** | `116 KB` | Nothing Watch OS turn-by-turn Google Maps maneuvers with `r=207` glowing orange-red arc, 17 perimeter dots, 2-column glowing arrow, 6×9 dot-matrix distance, hairpin route trail, and `■ STOP` pill. |
| <img src="docs/assets/icons/flash-vault.png" width="44" alt="Flash Vault" /> | **Flash Vault** | `43 KB` | Live Storage Service v1 App NAND inspector with exact MB used/free math, 2×8 slot occupancy grid, and hardware partition breakdown. |
| <img src="docs/assets/icons/atmos-dial.png" width="44" alt="SkyCast" /> | **SkyCast** | `65 KB` | Live Open-Meteo wrist weather with dot-matrix weather glyphs, hourly rain risk, and temperature range. |

### 60 Hz Wrist Arcade

| Icon | App | Size | Highlights |
| :---: | :--- | :---: | :--- |
| <img src="docs/assets/icons/raster-pong.png" width="44" alt="Raster Pong" /> | **Raster Pong** | `40 KB` | Flicker-free 60 Hz LVGL paddle physics with crown/touch control and haptic rallies. |
| <img src="docs/assets/icons/orbit-dodge.png" width="44" alt="Orbit Dodge" /> | **Orbit Dodge** | `38 KB` | Circular bezel reflex dodger engineered for the round 466×466 AMOLED dial. |
| <img src="docs/assets/icons/pulse-grid.png" width="44" alt="Pulse Grid" /> | **Pulse Grid** | `38 KB` | Dot-matrix memory & pattern pulse game with Nothing OS tactile feedback. |

---

## Android Companion Highlights

- **AI Hub** (`feature/ai`): 2×2 **Watch AI Suite** (**OpenCode**, **Gemini**, **ChatGPT**, **Claude**) with custom Compose Canvas brand marks, 1-tap BLE watch installation & live transfer progress, collapsible Android Keystore–sealed cloud API keys, voice input, and the **OpenCode Desktop Bridge** tab with live SSE streaming & tool approval cards.
- **Watch Store** (`feature/store`): Curated catalog enforcing the 250 KB/app and 60 Hz watch budgets, live canvas watch previews, slot ceiling checks, and in-place updates.
- **Control Room & Mirror** (`feature/mirror`, `core/ble`, `core/protocol`): Direct BLE discovery, STUB loader inspection, slot management, and real-time storage analytics.
- **Essentials Bridge** (`feature/essentials`): Opt-in `NotificationListenerService` for WhatsApp, Telegram (`RemoteInput`), Google Maps turn-by-turn cues, and Open-Meteo weather telemetry.

---

## Repository Layout

```text
cadrin/
├── app/                     # Android entry point, navigation, bundled watch-apps/*.wp2app
├── core/
│   ├── ble/                 # BLE GATT queue, WatchLinkManager, WP2A chunked installer
│   ├── data/                # DataStore settings + Android Keystore-backed KeyVault
│   ├── design/              # Nothing OS design tokens, DotMatrixCanvas, CadrinIcons, haptics
│   ├── model/               # CuratedStoreCatalog, bridge & telemetry domain models
│   └── protocol/            # ABI 1.1/1.2 BLE framing, CadrinBridgeCodec, RPC handler
├── feature/
│   ├── ai/                  # Watch AI Hub, WatchAiApiClient (Gemini/OpenAI/Anthropic), OpenCode Bridge
│   ├── essentials/          # Notification bridge (WhatsApp/Telegram/Maps) & Weather service
│   ├── mirror/              # Control Room & watch storage analyzer
│   ├── onboarding/          # First-run BLE watch linking flow
│   └── store/               # Curated watch app store & live circular OLED previews
├── watch-os/                # Standalone Cadrin Watch OS (cadrin-core, cadrin-loader, cadrin-stub + Dot Dial icon)
├── watch-sdk/               # Standalone no_std Rust SDK (cadrin-app + cadrin-ui, zero external SDK deps)
├── tools/
│   └── cadrin-pack/         # Standalone Python stdlib icon/bitmap/WP2A binary packager & inspector
├── watch-apps/              # Rust no_std workspace for all 11 Cadrin watch apps + icon/QR generators
├── benchmark/               # Android micro/macro benchmark module
└── docs/assets/             # Cadrin Dot Dial app logo & 12 watch app icons
```

---

## Quick Start

### 1. Install Pre-Built APK
Download [`app-release.apk`](https://github.com/PranjayChauhan/cadrin/releases/latest) from the latest GitHub Release or install via ADB:
```bash
adb install -r app-release.apk
```

### 2. Build Android App & Run Unit Tests
```powershell
.\gradlew.bat :core:protocol:test :feature:ai:testDebugUnitTest :feature:store:testDebugUnitTest :feature:essentials:testDebugUnitTest :feature:mirror:testDebugUnitTest :app:assembleRelease
```

### 3. Rebuild All Rust `.wp2app` Watch Binaries (100% Standalone)
Requires only `rustup target add thumbv7em-none-eabi`, `rustup component add llvm-tools`, and Python 3 + Pillow — **zero external FMC repos needed**:
```powershell
Set-Location watch-apps
.\build-watch-apps.ps1
```

---

## Privacy & Hardware Guardrails

- **Keystore-Sealed Credentials**: Optional Gemini, OpenAI, Anthropic, and OpenCode Bridge tokens are encrypted locally via Android Keystore (`KeyVault`) and never logged or synced externally.
- **Zero Cloud Relay for Messaging**: WhatsApp and Telegram `RemoteInput` reply tokens stay strictly in volatile phone RAM (`CadrinNotificationBridgeService`) and are never written to disk.
- **Once-Only OpenCode Approvals**: Watch approvals always enforce `remember=false` so an accidental tap never grants persistent tool permissions.
- **Hardware Compatibility**: Built for **CMF Watch Pro 2 (board JX402)** running the community loader stub (`fmctools/cmf-watch-sdk`).

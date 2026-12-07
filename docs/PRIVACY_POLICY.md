# Cadrin Privacy Policy

**Effective Date:** December 7, 2026  
**Developer:** Pranjay Chauhan (`dev.cadrin.watch`)

## 1. Overview
Cadrin is a privacy-first companion application for the Nothing CMF Watch Pro 2. Cadrin has **no analytics SDKs, no advertising trackers, no cloud accounts, and no Cadrin-operated backend servers**.

## 2. Data Accessed & How It Is Used
- **Bluetooth & Companion Device Access (`BLUETOOTH_SCAN`, `BLUETOOTH_CONNECT`, `REQUEST_OBSERVE_COMPANION_DEVICE_PRESENCE`)**: Used solely to discover, pair, communicate with, and install watch apps onto your CMF Watch Pro 2 over local Bluetooth Low Energy (BLE).
- **Notification Access (Optional, User Opt-In)**: Only active if you explicitly enable Cadrin in Android Notification Access settings. Used exclusively to:
  - Mirror active Google Maps turn-by-turn navigation cues to Vector Nav on your watch.
  - Display recent WhatsApp and Telegram message previews on your watch and send your chosen quick replies via Android's native `RemoteInput` API.
  - Notification contents and `RemoteInput` reply tokens live **strictly in volatile RAM** and are never written to disk or transmitted to any server.
- **Optional Cloud AI API Keys (Gemini, OpenAI, Anthropic, OpenCode Bridge)**: If you choose to paste an API key or desktop bridge token in AI Hub, it is encrypted locally using **Android Keystore** (`KeyVault`). Prompts are sent directly over HTTPS from your phone to the provider endpoint you configured (or your local OpenCode bridge).
- **Weather (Optional)**: SkyCast fetches public forecasts from Open-Meteo using the city preset you choose; Cadrin does not request GPS location permissions on Android.

## 3. Data Sharing & Retention
Cadrin never sells, shares, or transfers your personal data to third parties. Uninstalling Cadrin permanently removes all locally stored preferences, paired watch metadata, and Keystore-sealed credentials.

## 4. Contact
Questions or deletion requests: open an issue at https://github.com/PranjayChauhan/cadrin/issues.

# X Mic `v1.5.1`

**X Mic** is a free, open-source, zero-ads wireless & USB microphone app for Android and Windows. Turn your Android phone into a low-latency PC microphone with built-in **AI RNNoise Voice Isolation**, **Voice Sensitivity (Noise Gate)**, **Instant Mute**, **Auto-Reconnect**, and **1-Tap Auto-Discovery**.

![How X Mic Works](docs/images/how-it-works.jpg)

## Direct Downloads (`v1.5.0`)

- **Android (APK):** [Download XMic-v1.5.1.apk](https://github.com/xyous11/X-Mic/raw/main/releases/XMic-v1.5.1.apk)
- **Windows (Setup Installer):** [Download XMic-Setup-v1.5.0.exe](https://github.com/xyous11/X-Mic/raw/main/releases/XMic-Setup-v1.5.0.exe)

Licensed under the [MIT License](LICENSE).

---

## Changelog

- **v1.5.1:** Locked **60 FPS sliding animations** for low/mid-range GPUs (Oppo A16 / Helio G35 / PowerVR GE8320): GPU-only `graphicsLayer` transforms, removed expensive offscreen `shadow` blurs, and switched Android APK to a fast **Release (non-debuggable)** build.
- **v1.5.0:** Ultra-low latency (10 ms / 480-sample frames matching RNNoise natively, 25 ms WASAPI buffer, 70 ms auto-drift trim), tuned smoother AI voice isolation, and **real-time two-way `Mic Sensitivity` / mode / mute sync** between PC & Android (UDP port `5157`).
- **v1.4.0:** Real-time **AI RNNoise voice isolation** (`rnnoise.dll` + neural VAD gate in `Noisy mode`), automatic Wi-Fi/TCP/USB reconnection, and versioned release filenames (no stale cached downloads).
- **v1.3.0:** **Google Sans** font, gradient black background with dynamic bottom green/red glow, single combined `Turn Mic On / Off` button, `Reduce motion` & `Simple design` settings, and lag-free async connection + GPU-accelerated gradients.
- **v1.2.0:** 100% pure native **WPF (C#)** and **Jetpack Compose (Kotlin)** Liquid Glass UI, silent Inno Setup installer/uninstaller, and `WasapiOut` routing to `CABLE Input`.
- **v1.1.0:** Custom X Mic app icon, full-band 48 kHz `AudioSource.MIC` capture, 60 ms jitter pre-buffer, and smooth hysteresis noise gate.
- **v1.0.0:** Initial open-source release (MIT).

---

## Features

- **100% Free & Open Source** — No ads, no tracking, no paywalls.
- **AI Voice Isolation (RNNoise)** — `Studio mode` removes fans, keyboard clicks, and ambient hum; `Noisy mode` adds a neural VAD gate to mute background voices/TV between your sentences.
- **Voice Sensitivity (Noise Gate)** — Glossy Liquid Glass slider (`0%–100%`) with smooth attack/release.
- **Instant Mute Button** — One-tap Mute/Unmute in the app *and* in the Android notification bar.
- **Auto-Reconnect & Easy Connection** — **Wi-Fi Auto-Discovery**, **Wi-Fi TCP**, and **USB (ADB)**.

---

## Repository Structure

```text
X-Mic/
├── VERSION           # Single source of truth for app version (currently 1.5.1)
├── releases/         # Versioned downloadable APK & Windows Setup EXE
├── android/          # Native Android app (Kotlin + Jetpack Compose)
├── pc-receiver/      # Native Windows PC Receiver (.NET 10 WPF + NAudio + RNNoise)
├── docs/             # Wire protocol & README visuals
├── LICENSE           # MIT License
└── README.md
```

---

## Developer & License

- **Developer:** **Xyous** (Instagram: `@dwv4.life` • Discord: `@xyous`)
- **License:** MIT — see [LICENSE](LICENSE).

# X Mic

**X Mic** is a free, open-source, zero-ads wireless & USB microphone app for Android and Windows. Turn your Android phone into a low-latency PC microphone with built-in **Voice Sensitivity (Noise Gate)**, **Instant Mute**, **Mic Gain**, and **1-Tap Auto-Discovery**.

![How X Mic Works](docs/images/how-it-works.jpg)

## Direct Downloads

- **Android (APK):** [Download XMic-debug.apk](https://github.com/xyous11/X-Mic/raw/main/releases/XMic-debug.apk)
- **Windows (Setup Installer):** [Download XMic-Setup.exe](https://github.com/xyous11/X-Mic/raw/main/releases/XMic-Setup.exe)

Licensed under the [MIT License](LICENSE).

---

## Features

- **100% Free & Open Source** — No ads, no tracking, no paywalls.
- **Voice Sensitivity (Noise Gate)** — Set a dB threshold (`-60 dB` to `0 dB`) with smooth attack/release so background noise (fans, keyboards) is silenced automatically when you aren't speaking.
- **Instant Mute Button** — Large one-tap Mute/Unmute button in the app *and* in the Android notification bar.
- **Mic Gain Boost** — Adjustable software gain (`0.5x` to `4.0x`) with soft-clipping protection.
- **Easy Connection Options**:
  - **Wi-Fi Auto-Discovery** — Your PC automatically finds your phone on the local network (no typing IP addresses).
  - **Manual Wi-Fi (UDP / TCP)** — Connect directly by IP & port (`5155` by default).
  - **USB (ADB)** — Zero-Wi-Fi wired connection via `adb forward` for minimum latency.
- **Live Audio Meter** — Real-time dB meter with a visual sensitivity threshold marker on both phone and PC.

---

## Repository Structure

```text
X-Mic/
├── android/          # Android app (Kotlin + Jetpack Compose + Material 3)
├── pc-receiver/      # Windows PC Receiver (.NET 10 / C# + NAudio)
├── docs/             # Wire protocol & virtual mic setup guide
├── .github/workflows # GitHub Actions CI for Android & .NET builds/tests
├── LICENSE           # MIT License
└── README.md
```

---

## Quick Start

### 1. Windows PC Receiver
1. Install a virtual audio cable on Windows (e.g., [VB-Cable](https://vb-audio.com/Cable/) — free) if you want Discord, OBS, Zoom, or games to see **X Mic** as a microphone input.
2. Run the PC receiver:
   ```powershell
   cd pc-receiver
   dotnet run --project XMic.Receiver
   ```
3. The receiver listens for **X Mic** auto-discovery broadcasts and displays available phones or lets you connect by IP / USB.

### 2. Android App
1. Open `android/` in **Android Studio** (or build via GitHub Actions / Gradle).
2. Grant Microphone permission when prompted.
3. Choose **Wi-Fi Auto** (or **USB**), tap **Start Mic**, and adjust **Voice Sensitivity** and **Gain** to match your environment.

### 3. USB Connection (Optional, Lowest Latency)
With USB Debugging enabled on your phone and `adb` installed:
```powershell
adb forward tcp:5155 tcp:5155
```
Then connect the PC receiver to `127.0.0.1:5155` in TCP mode.

---

## Building & Testing

### PC Receiver (.NET)
```powershell
cd pc-receiver
dotnet test
```

### Android
```bash
cd android
./gradlew testDebugUnitTest assembleDebug
```

---

## Developer & License

- **Developer:** **Xyous** (Instagram: `@dwv4.life` • Discord: `@xyous`)
- **License:** MIT — see [LICENSE](LICENSE).

**English** | [繁體中文 (台灣)](README.zh-TW.md)

# Cohere Transcribe 2.0

[![Desktop Release](https://img.shields.io/badge/Desktop-v1.4.0-2563EB?style=flat-square)](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v1.4.0)
[![iOS & iPadOS Release](https://img.shields.io/badge/iOS_%2F_iPadOS-v1.3.0--ios-0EA5E9?style=flat-square)](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v1.3.0-ios)
[![Android Source](https://img.shields.io/badge/Android-1.10.0_(Build_from_Source)-16A34A?style=flat-square)](#android)
[![UI Languages](https://img.shields.io/badge/UI_Languages-5_+_Auto-7C3AED?style=flat-square)](#multi-language-ui--ux-highlights)

Cross-platform, **local-first real-time speech recognition and bilingual subtitle translation** powered by **Cohere Transcribe 2.0 (ONNX Runtime)**, **Silero VAD v5**, **MarianMT** offline neural machine translation, and optional **Qwen3.5** on-device LLMs.

Works across **Windows x64** (with **AMD / NVIDIA / Intel GPU acceleration**), **macOS (Apple Silicon arm64)**, **Android (arm64-v8a)**, and **iOS / iPadOS 18+** — capturing **system-wide audio**, **live microphone input**, or **local video/audio files**.

---

## Architecture Overview

```mermaid
flowchart LR
    A["Audio Source (System Audio / Mic / Video & Audio File)"] --> B["Silero VAD v5 (Low-Latency Speech Chunking)"]
    B --> C["Cohere Transcribe 2.0 (ONNX Runtime: Nano 450M / Full 2.1B)"]
    C --> D["Translation Engine (MarianMT Primary / Qwen3.5 / Hybrid / Apple Offline / API)"]
    D --> E["OpenCC Post-Processing (Traditional Chinese Conversion + Kanji Protection)"]
    E --> F["Outputs (Floating Overlay / PiP Captions / Live Feed / SRT & TXT Export)"]
```

- **Privacy-first**: Speech recognition, VAD chunking, MarianMT translation, and optional Qwen3.5 GGUF inference run completely on-device without uploading audio.
- **Shared core**: Kotlin Multiplatform-style shared logic in `cohere-asr-core/` drives Android and Desktop, while iOS/iPadOS runs a native Swift + Objective-C++ `OrtBridge` + `llama.cpp` (Metal GPU) stack.

---

## Downloads & Platform Matrix

| Platform | Version | Artifact / Distribution | Minimum Requirement |
| --- | --- | --- | --- |
| **Windows (x64)** | `v1.4.0` | [CohereTranscribe2-1.4.0.msi](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v1.4.0) · [Portable ZIP](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v1.4.0) | Windows 10/11 x64 (DX12 GPU optional) |
| **macOS (Apple Silicon)** | `v1.4.0` | [CohereTranscribe2-macOS-arm64.dmg](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v1.4.0) | macOS 13+ (`arm64` M1/M2/M3/M4) |
| **iOS / iPadOS** | `v1.3.0-ios` | [Full IPA (with Extension)](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v1.3.0-ios) · [SingleApp-NoExt IPA](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v1.3.0-ios) · [Xcode Source ZIP](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v1.3.0-ios) | iOS 18+ / iPadOS 18+ (`arm64`) |
| **Android** | `1.10.0` (`versionCode 12`) | **Build from source** (`./gradlew :app:assembleRelease`) — see [Android Build Guide](#android) | Android 9+ (`minSdk 28`, `arm64-v8a`, 16 KB page aligned) |

Each GitHub Release also includes `SHA256SUMS.txt` for integrity verification.

> **Note**: Prebuilt Android APKs are intentionally not published in this repository. Build a signed or unsigned release APK locally from source using the command below.

---

## PC GPU Acceleration (AMD / NVIDIA / Intel)

Desktop `v1.4.0` brings **ONNX Runtime 1.32.0 Plugin Execution Provider** GPU acceleration to Windows x64 — with automatic DXGI hardware detection, multi-GPU adapter selection, and automatic fallback to CPU if a driver or plugin is unavailable.

| Backend | Supported GPUs | Setup | Best Speech Model | Notes |
| --- | --- | --- | --- | --- |
| **WebGPU (DirectX 12)** *(Built-in)* | **AMD Radeon**, **NVIDIA GeForce / RTX**, **Intel Arc / Iris Xe / UHD** | **Zero setup** (bundled in MSI & Portable ZIP) | **Nano 450M FP32 (GPU)** (~1.84 GB) | Uses Dawn over DirectX 12; FP32 avoids INT8 CPU fallback. |
| **Intel OpenVINO™ GPU / NPU** | **Intel Arc / Iris Xe / UHD** & **Core Ultra NPU** | **1-click download** in Settings (~124 MB, self-contained) | **Nano 450M INT8** or **FP32** | Bundles OpenVINO runtime — no separate SDK install required. |
| **NVIDIA CUDA 13 / 12 Plugin EP** | **NVIDIA RTX / GTX** discrete GPUs | **1-click download** in Settings (~146 MB / ~292 MB) + system CUDA Toolkit & cuDNN 9 | **Nano 450M FP32 (GPU)** or **INT8** | Peak NVIDIA throughput; falls back to `enable_cudnn=0` or WebGPU/CPU if needed. |
| **Auto GPU (`gpu_auto`)** | All supported GPUs | Automatic | Matches detected GPU | Picks CUDA (if installed + NVIDIA), OpenVINO (if installed + Intel), or WebGPU. |
| **Apple CoreML** | Apple Silicon M-series (ANE / GPU) | Built-in on macOS | Nano 450M INT8 | macOS only. |

> **Multi-GPU systems**: Use **Preferred GPU** in **Models & Settings** to pick a specific discrete GPU (for example, choosing AMD Radeon or NVIDIA RTX over an integrated GPU), then click **Apply & Reload Model**.

---

## Multi-Language UI & UX Highlights

All four platforms ship with **instant live interface language switching** (no restart required):

- **System / Auto** (`system`) — detects OS locale automatically:
  - `zh-Hant`, `zh-TW`, `zh-HK`, `zh-MO` → **繁體中文 (台灣)**
  - Other `zh-*` → **简体中文**
  - `ja` → **日本語**
  - `ko` → **한국어**
  - All others → **English**
- **Manual overrides**: **繁體中文 (台灣)** (`zh-TW`), **English** (`en`), **日本語** (`ja`), **한국어** (`ko`), **简体中文** (`zh-CN`).

### UX Improvements in `v1.4.0` / `v1.3.0` / `1.10.0` / `v1.3.0-ios`
- **Quick-Start setup cards** on the main screen guide you straight to downloading/loading a speech model or MarianMT pack when missing.
- **Instant language switcher** in the top app bar / toolbar AND in Settings, immediately updating tabs, notices, and iOS PiP subtitle placeholders.
- **History & Export polish**: keyword search, input-mode filter chips, **Clear All** confirmation dialog, per-item copy confirmation (`✓`), and `.srt` / `.txt` bilingual export.
- **Live Feed polish**: one-tap **Clear Feed** button, copy-bilingual feedback badges, and auto-dismissing status banners.
- **Desktop Floating Overlay**: width presets (`Compact` / `Wide` / `Ultra Wide`), persisted drag position across sessions, and a one-click **Reset Position** button.
- **iOS/iPadOS Ergonomics**: interactive **Swap Languages** button, slim-wide PiP subtitle presets, and direct in-app downloads for both **MarianMT** and **Qwen3.5 GGUF** models.

> LLM translation system prompts remain untouched regardless of UI language to preserve translation accuracy.

---

## Translation Engines

| Engine | Speed | Offline | Compute / Battery | Notes |
| --- | --- | --- | --- | --- |
| **MarianMT / Bergamot (Primary Recommended)** | Ultra-fast | Yes | Very Low | 6-layer neural MT with direct pairs and English-pivot routing (`MUL→EN→ZH`, `JA→EN→ZH`, `KO→EN→ZH`) + OpenCC Traditional Chinese conversion. |
| **Qwen3.5 0.8B / 2B (On-Device LLM)** | Moderate–Slow | Yes | **Heavy compute, RAM & battery** | High translation accuracy and natural phrasing. Available via **direct in-app download** on iOS/iPadOS (`llama.cpp` + Metal GPU, `0.8B` ~508 MB / `2B` ~1.19 GB) and local GGUF / Ollama / llama.cpp backends on Desktop & Android. |
| **Hybrid (Google Direct + Offline Fallback)** | Fast | Fallback | Very Low | Low-latency online translation with automatic fallback to MarianMT / Apple Native Offline (iOS 18+) when offline. |
| **Apple Native Offline (`iOS 18+`)** | Fast | Yes | Low | Uses Apple's system `Translation` framework on-device. |
| **Custom OpenAI / Ollama / LM Studio API** | Depends on host | Optional | Host-dependent | Point to any OpenAI-compatible local or remote endpoint. |

> **Recommendation**: Use **MarianMT** for continuous live captions and battery efficiency. Switch to **Qwen3.5** when you prioritize natural, context-aware accuracy and have sufficient RAM/power headroom.

### Speech Recognition Models (Cohere Transcribe 2.0 ONNX)
| Variant | Size | Recommended Hardware |
| --- | --- | --- |
| **Nano 450M INT8 (Default)** | ~955 MB | Recommended for CPUs, phones, tablets (iPhone / iPad / Android), and laptops. Low latency & memory footprint. |
| **Nano 450M FP32 (GPU Recommended)** | ~1.84 GB | Recommended for **Windows AMD / NVIDIA / Intel GPUs** (WebGPU / CUDA) to avoid INT8 CPU fallback. |
| **Full 2.1B INT8** | ~2.91 GB | Desktop PCs, Apple Silicon Macs, or 12–16 GB RAM iPad Pro (M-series) devices. |

---

## Installation Guide

### Windows (`v1.4.0`)
1. Download `CohereTranscribe2-1.4.0.msi` (installer) or `CohereTranscribe2-Windows-x64-Portable.zip` (no install) from [Release v1.4.0](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v1.4.0).
2. Because binaries are unsigned, Windows SmartScreen may show *"Windows protected your PC"* — click **More info** → **Run anyway**.
3. System-wide audio capture uses **WASAPI Loopback** (no extra virtual audio cable required).
4. In **Models & Settings**:
   - **Zero-setup GPU acceleration (AMD / NVIDIA / Intel)**: select **Auto GPU** or **WebGPU Universal GPU**, and download **Cohere Transcribe 2.0 Nano (450M FP32 • GPU Recommended)**.
   - **Intel Arc / Iris Xe / UHD**: optionally download **Intel OpenVINO 1.9.0** directly inside Settings.
   - **NVIDIA RTX / GTX (CUDA Toolkit installed)**: optionally download **CUDA 13 / 12 Plugin EP** directly inside Settings.

### macOS (`v1.4.0`, Apple Silicon `arm64`)
1. Download `CohereTranscribe2-macOS-arm64.dmg` from [Release v1.4.0](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v1.4.0) and drag **CohereTranscribe2.app** into `/Applications`.
2. Remove the Gatekeeper quarantine flag (required for ad-hoc signed builds):
   ```bash
   xattr -cr /Applications/CohereTranscribe2.app
   ```
3. Launch the app and grant **Screen & System Audio Recording** (for system audio capture) and **Microphone** permissions in *System Settings → Privacy & Security*. Restart the app if prompted by macOS.

### Android (`1.10.0`, Build from Source)
1. Install JDK 17+ and Android SDK (API 36, `build-tools` matching Gradle config).
2. Build the `arm64-v8a` release APK (16 KB page-size aligned):
   ```bash
   ./gradlew :app:assembleRelease
   ```
   Output APK will be generated under `app/build/outputs/apk/release/`.
3. Install via `adb install -r app/build/outputs/apk/release/*.apk` (or transfer to device).
4. On first launch, grant:
   - **Display over other apps** (for the floating subtitle overlay)
   - **Screen capture / MediaProjection** (for system-wide audio)
   - **Microphone** & **Notifications** (for live mic mode and foreground service controls)
   - **Battery optimization: Unrestricted** recommended for uninterrupted live subtitles.

### iOS / iPadOS (`v1.3.0-ios`)
See [ios/README-iOS.md](ios/README-iOS.md) for the full iOS/iPadOS guide.

- **Which IPA should I pick?**
  - `CohereTranscribe2-iOS-iPadOS-arm64-unsigned.ipa` (**Full**): includes `CohereBroadcastExtension` for **cross-app ReplayKit audio + PiP subtitles**. Recommended for Sideloadly / AltStore / SideStore / Xcode.
  - `CohereTranscribe2-iOS-iPadOS-SingleApp-NoExt-unsigned.ipa` (**SingleApp-NoExt**): single app bundle without the extension (for sideloading environments that restrict app extensions or when only using Mic / Media File modes).
- **Sideloadly (Windows / macOS)**: Drag the unsigned IPA into Sideloadly, enter your Apple ID, and install.
- **AltStore / SideStore (`ios/repo.json`)**: Add this raw repo URL to SideStore/AltStore sources to track updates:
  ```text
  https://raw.githubusercontent.com/HLH2000/cohere-transcribe-2-desktop/main/ios/repo.json
  ```
- **iPadOS 27 / On-Device Sideloading Notes (`a-Shell mini` / `WireGuard` / `siboot`)**:
  - When pairing/installing or performing a 7-day refresh on iPadOS 27 with local loopback WireGuard tools (such as `siboot` / SideStore nightlies / `a-Shell mini` helpers), ensure no other app is holding `127.0.0.1:51820` (swipe competing apps away in the App Switcher before refreshing).
  - **After installation or refresh completes, turn OFF WireGuard VPN** before daily use so normal network connectivity and model downloads work properly.
- **Free Apple ID 7-day refresh**: Re-sign/refresh once every 7 days (unless using a paid Developer account or TrollStore-compatible device).
- **Xcode (macOS)**: Extract `CohereTranscribe2-iOS-iPadOS-Xcode-Source.zip`, run:
  ```bash
  cd ios
  ./scripts/setup_xcode.sh
  open CohereTranscribeIOS.xcodeproj
  ```
  Set the same signing **Team** on both `CohereTranscribeIOS` and `CohereBroadcastExtension` (Extension Bundle ID must use `<AppBundleID>.broadcast`), then press `Cmd+R`.

---

## Operation Guide (3 Capture Modes)

1. **System Audio / Cross-App Live Subtitles**
   - **Desktop**: Click **Start System Audio** — captures output audio directly via WASAPI (Windows) or ScreenCaptureKit (macOS) and displays captions in the floating overlay.
   - **Android**: Start **System Audio** and approve the MediaProjection prompt to capture non-DRM app audio into the floating window.
   - **iOS / iPadOS (`1 → 2 → 3` flow, Full IPA)**:
     1. Load a speech model (**Nano 450M INT8**) and optionally a **MarianMT** pack (or **Qwen3.5 GGUF**).
     2. Tap **Start PiP Captions** (choose your preferred slim-wide aspect preset: `1280×104` Ultra Slim, `1280×136` Slim Wide default, or `1080×168` Standard Wide).
     3. Tap the **Broadcast Picker** (or Control Center Screen Recording → *CohereBroadcastExtension*) to stream 16 kHz PCM over local loopback `127.0.0.1:45821` into the main app.
2. **Live Microphone Mode**
   - Best for face-to-face conversations, external speakers, or **DRM-protected apps** (Netflix, Disney+, Apple TV+) that mute system audio capture.
3. **Video / Audio File Transcription**
   - Import local videos or audio files (including `PhotosPicker` and **Files** app on iOS/iPadOS) to transcribe offline, inspect bilingual lines, and export `.srt` / `.txt` subtitles.

---

## Build from Source

```bash
# Shared core & Desktop unit tests
./gradlew :cohere-asr-core:test :desktop:test

# Desktop local run / packaging
./gradlew :desktop:run

# Android unit tests & release APK (arm64-v8a)
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleRelease
```

For iOS/iPadOS, see [ios/README-iOS.md](ios/README-iOS.md) or `.github/workflows/build-ios.yml`.

---

## FAQ

- **Why is there no audio in Cross-App / System Audio mode for Netflix / Disney+ / Apple TV+?**
  DRM-protected playback is intentionally muted by OS capture APIs (especially on iOS ReplayKit and Android MediaProjection). Switch to **Live Microphone Mode** while playing through speakers.
- **Why does Qwen3.5 run slower or warm up my device?**
  `Qwen3.5 0.8B / 2B` are full autoregressive LLMs — they offer higher semantic accuracy than MarianMT but consume significantly more CPU/GPU compute, RAM, and battery. Use **MarianMT** for everyday real-time captions.
- **Why did my iPadOS model download fail after sideloading?**
  Make sure **WireGuard VPN** used for SideStore / `siboot` install or refresh is turned **OFF** after finishing.
- **macOS says the app is "damaged" or cannot be opened?**
  Run `xattr -cr /Applications/CohereTranscribe2.app` in Terminal.
- **Which model should I pick on an iPhone or 6–8 GB RAM iPad?**
  Always choose **Nano 450M INT8** (~955 MB) and **MarianMT** (~110–114 MB per pack) to avoid iOS Jetsam memory kills.
- **PiP captions disappear when I open another video in PiP?**
  iOS/iPadOS allows only one active system PiP window at a time. On iPadOS, use **Split View**, **Slide Over**, or **Stage Manager** alongside the video app when needed.

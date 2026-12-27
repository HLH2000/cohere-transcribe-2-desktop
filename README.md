**English** | [繁體中文 (台灣)](README.zh-TW.md)

# Cohere Transcribe 2.0

[![Desktop Release](https://img.shields.io/badge/Desktop-v2.0.0-2563EB?style=flat-square)](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v2.0.0)
[![iOS & iPadOS Release](https://img.shields.io/badge/iOS_%2F_iPadOS-v1.3.0--ios-0EA5E9?style=flat-square)](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v1.3.0-ios)
[![Android Release](https://img.shields.io/badge/Android-v1.10.0--android-16A34A?style=flat-square)](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v1.10.0-android)
[![UI Languages](https://img.shields.io/badge/UI_Languages-5_+_Auto-7C3AED?style=flat-square)](#multi-language-ui--ux-highlights)

Cross-platform, **local-first real-time speech recognition and bilingual subtitle translation** powered by **Cohere Transcribe 2.0 (ONNX Runtime)**, **Silero VAD v5**, **zero-Ollama built-in GPU GGUF translation (`Hy-MT3 1.8B` / `TranslateGemma 4B`)**, and **zero-Python native C++ `CTranslate2` (`M2M100-418M` / `OPUS-MT-tc-big`)**.

Works across **Windows x64** (with **NVIDIA / AMD / Intel Vulkan & WebGPU acceleration**), **macOS (Apple Silicon arm64)** (**Metal & CoreML**), **Android (arm64-v8a)**, and **iOS / iPadOS 18+** — capturing **system-wide audio**, **live microphone input**, or **local video/audio files**.

---

## Architecture Overview

```mermaid
flowchart LR
    A["Audio Source (System Audio / Mic / Video & Audio File)"] --> B["Silero VAD v5 (Low-Latency Speech Chunking)"]
    B --> C["Cohere Transcribe 2.0 (ONNX Runtime: Nano 450M / Full 2.1B)"]
    C --> D["Translation Engine (Hy-MT3 1.8B / TranslateGemma 4B / Native CTranslate2 / Google Direct)"]
    D --> E["OpenCC Post-Processing (Traditional Chinese Conversion + Kanji Protection)"]
    E --> F["Outputs (Floating Overlay / PiP Captions / Live Feed / SRT & TXT Export)"]
```

- **Privacy-first & zero external tools**: Desktop `v2.0.0` embeds both **`llama-server` (`b13729`, Vulkan/Metal)** and **native C++ `cohere-ct2-worker` (`CTranslate2 v4.9.5` + `SentencePiece v0.2.0`)** — no Ollama, no Python, no CUDA Toolkit required.
- **Automatic RAM/VRAM lifecycle**: Never eagerly loads unused translators at startup, keeps only one translator resident at a time, automatically unloads idle models (default 3 min translator / 6 min ASR with transparent auto-reload), and provides a 1-click **Release Memory** button.
- **Shared core**: Kotlin shared logic in `cohere-asr-core/` drives Android and Desktop, while iOS/iPadOS runs a native Swift + Objective-C++ `OrtBridge` + `llama.cpp` (Metal GPU) stack.

---

## Downloads & Platform Matrix

| Platform | Version | Artifact / Distribution | Minimum Requirement |
| --- | --- | --- | --- |
| **Windows (x64)** | `v2.0.0` | [CohereTranscribe2-2.0.0.msi](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v2.0.0) · [Portable ZIP](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v2.0.0) | Windows 10/11 x64 (Vulkan / DX12 GPU optional) |
| **macOS (Apple Silicon)** | `v2.0.0` | [CohereTranscribe2-macOS-arm64.dmg](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v2.0.0) | macOS 13+ (`arm64` M1/M2/M3/M4) |
| **iOS / iPadOS** | `v1.3.0-ios` | [Full IPA (with Extension)](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v1.3.0-ios) · [SingleApp-NoExt IPA](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v1.3.0-ios) · [Xcode Source ZIP](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v1.3.0-ios) | iOS 18+ / iPadOS 18+ (`arm64`) |
| **Android** | `v1.10.0-android` (`versionCode 12`) | [CohereTranscribe2-v1.10.0-Android-arm64-v8a.apk](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v1.10.0-android) (Signed Release APK) | Android 9+ (`minSdk 28`, `arm64-v8a`, 16 KB page aligned) |

Each GitHub Release also includes `SHA256SUMS.txt` for integrity verification.

---

## Desktop `v2.0.0` Highlights (Zero-Ollama GPU MT & Simplified 3-Tab UI)

- **Zero-Ollama Built-in GPU Translation (`llama-server b13729`)**:
  - **Windows Vulkan** (`ggml-vulkan.dll`): runs natively on **NVIDIA RTX/GTX**, **AMD Radeon**, and **Intel Arc / Iris Xe / UHD** with **zero CUDA Toolkit or cuDNN install**.
  - **macOS Metal**: native Apple Silicon acceleration with automatic CPU fallback.
  - **`Hy-MT3 1.8B`** (`Q4_K_M` ~1.26 GiB default / `Q8_0` ~1.78 GiB, 102 languages) and **`TranslateGemma 4B`** (`Q4_K_M` ~2.32 GiB, 55 languages, exact Gemma 3 translation prompt format), plus custom local `.gguf` import.
- **Zero-Python Native C++ `CTranslate2` (`cohere-ct2-worker`)**:
  - Compiled directly with `CTranslate2 v4.9.5` + `SentencePiece v0.2.0` (**0 MB VRAM**).
  - **`M2M100-418M INT8`** (~473 MiB, 15 languages in one pack) + **16 curated `OPUS-MT-tc-big` / `OPUS-MT`** bilingual packs with automatic English-pivot routing and custom CT2 folder import.
- **Automatic Memory & VRAM Governor**:
  - Switching engines immediately unloads/kills all other translator subprocesses/sessions.
  - Idle watchdog frees translator RAM/VRAM after 3 min (configurable: 1 / 3 / 5 / 10 min / Off) and speech ASR after ~2× timeout, transparently reloading ASR on next Start Live / Media Transcribe.
  - 1-click **Release Memory** button in both the sidebar and Settings.
- **Streamlined 3-Tab Settings UI**:
  - Replaces the old long single-scroll wall with **`Core Models`**, **`Subtitles & Audio`**, and **`Advanced & Legacy`**.
  - Single **`Auto GPU` / `CPU Only`** toggle in `Core Models`; CUDA 12/13, OpenVINO 1.9.0, external Ollama/LM Studio, custom API, and legacy ONNX engines live cleanly in `Advanced & Legacy`.

---

## PC GPU Acceleration (AMD / NVIDIA / Intel)

Desktop `v2.0.0` combines **Vulkan / Metal (`llama-server`)** for translation and **ONNX Runtime 1.32.0 Plugin Execution Providers** for speech recognition — with automatic DXGI hardware detection, multi-GPU adapter selection, and automatic CPU fallback.

| Backend | Supported GPUs | Setup | Best Model | Notes |
| --- | --- | --- | --- | --- |
| **Vulkan / Metal (`llama-server`)** *(Built-in)* | **NVIDIA RTX/GTX**, **AMD Radeon**, **Intel Arc**, **Apple Silicon** | **Zero setup** (bundled) | **Hy-MT3 1.8B Q4_K_M** or **TranslateGemma 4B** | Translation GPU acceleration without Ollama or CUDA Toolkit. |
| **WebGPU (DirectX 12)** *(Built-in)* | **AMD Radeon**, **NVIDIA GeForce / RTX**, **Intel Arc / Iris Xe / UHD** | **Zero setup** (bundled in MSI & Portable ZIP) | **Nano 450M FP32 (GPU)** (~1.84 GB) | Uses Dawn over DirectX 12; FP32 avoids INT8 CPU fallback. |
| **Intel OpenVINO™ GPU / NPU** | **Intel Arc / Iris Xe / UHD** & **Core Ultra NPU** | **1-click download** in `Advanced & Legacy` (~124 MB) | **Nano 450M INT8** or **FP32** | Self-contained OpenVINO runtime. |
| **NVIDIA CUDA 13 / 12 Plugin EP** | **NVIDIA RTX / GTX** discrete GPUs | **1-click download** in `Advanced & Legacy` + system CUDA Toolkit & cuDNN 9 | **Nano 450M FP32 (GPU)** or **INT8** | Peak NVIDIA ASR throughput; safely falls back to WebGPU/CPU if unavailable. |
| **Apple CoreML** | Apple Silicon M-series (ANE / GPU) | Built-in on macOS | Nano 450M INT8 | macOS only. |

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

> LLM translation prompts remain untouched regardless of UI language to preserve translation accuracy.

---

## Translation Engines

| Engine | Speed | Offline | Compute / VRAM | Notes |
| --- | --- | --- | --- | --- |
| **Hy-MT3 1.8B (Built-in GGUF)** *(Default)* | Very Fast (GPU) | Yes | Low–Moderate (~1.3–1.9 GB) | Zero-Ollama built-in `llama-server` (Vulkan/Metal). 102 languages + OpenCC Taiwan Traditional Chinese conversion. |
| **TranslateGemma 4B (Built-in GGUF)** | Fast (GPU) | Yes | Moderate (~2.4–3.5 GB) | Google's 55-language translation specialist with exact Gemma 3 prompt format; great on 6–10 GB+ GPUs. |
| **CTranslate2 (`M2M100-418M` / `OPUS-MT-tc-big`)** | Ultra-fast (CPU) | Yes | **0 MB VRAM** | Native C++ `cohere-ct2-worker` (zero Python). Single 15-lang pack or 16 fast bilingual packs with English pivot. |
| **Google Direct (+ Offline Fallback)** | Fast | Fallback | **0 MB** | Online translation that seamlessly falls back to downloaded offline engines if unavailable. |
| **Legacy / External (`Advanced & Legacy`)** | Varies | Optional | Varies | External Ollama / LM Studio (with `think: false` & `max_tokens` guard), Custom OpenAI API, MarianMT ONNX, NLLB ONNX, Apple Offline (macOS). |

### Speech Recognition Models (Cohere Transcribe 2.0 ONNX)
| Variant | Size | Recommended Hardware |
| --- | --- | --- |
| **Nano 450M INT8 (Default)** | ~955 MB | Recommended for CPUs, phones, tablets (iPhone / iPad / Android), and laptops. Low latency & memory footprint. |
| **Nano 450M FP32 (GPU Recommended)** | ~1.84 GB | Recommended for **Windows AMD / NVIDIA / Intel GPUs** (WebGPU / CUDA) to avoid INT8 CPU fallback. |
| **Full 2.1B INT8** | ~2.91 GB | Desktop PCs, Apple Silicon Macs, or 12–16 GB RAM iPad Pro (M-series) devices. |

---

## Installation Guide

### Windows (`v2.0.0`)
1. Download `CohereTranscribe2-2.0.0.msi` (installer) or `CohereTranscribe2-Windows-x64-Portable.zip` (no install) from [Release v2.0.0](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v2.0.0).
2. Because binaries are unsigned, Windows SmartScreen may show *"Windows protected your PC"* — click **More info** → **Run anyway**.
3. System-wide audio capture uses **WASAPI Loopback** (no extra virtual audio cable required).
4. In **Models & Settings → Core Models**:
   - Leave **Auto GPU** enabled (works out-of-the-box on NVIDIA / AMD / Intel via Vulkan & WebGPU).
   - Pick **Hy-MT3 1.8B** (fast GPU recommended), **TranslateGemma 4B**, or **CTranslate2 (`M2M100-418M` / `OPUS-MT-tc-big`)** and click **Download**.
   - Optional: Open **Advanced & Legacy** only if you need OpenVINO 1.9.0, CUDA 12/13 Plugin EP, external Ollama/LM Studio, or custom APIs.

### macOS (`v2.0.0`, Apple Silicon `arm64`)
1. Download `CohereTranscribe2-macOS-arm64.dmg` from [Release v2.0.0](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v2.0.0) and drag **CohereTranscribe2.app** into `/Applications`.
2. Remove the Gatekeeper quarantine flag (required for ad-hoc signed builds):
   ```bash
   xattr -cr /Applications/CohereTranscribe2.app
   ```
3. Launch the app and grant **Screen & System Audio Recording** (for system audio capture) and **Microphone** permissions in *System Settings → Privacy & Security*. Restart the app if prompted by macOS.

### Android (`v1.10.0-android`, `arm64-v8a`)
1. **Direct APK Download & Install (Recommended)**: Download `CohereTranscribe2-v1.10.0-Android-arm64-v8a.apk` (signed, 16 KB page-size aligned) directly from [Release v1.10.0-android](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v1.10.0-android) and install it on your Android device (enable *Install unknown apps* if prompted).
2. On first launch, grant:
   - **Display over other apps** (for the floating subtitle overlay)
   - **Screen capture / MediaProjection** (for system-wide audio)
   - **Microphone** & **Notifications** (for live mic mode and foreground service controls)
   - **Battery optimization: Unrestricted** recommended for uninterrupted live subtitles.
3. **Optional — Build from Source**:
   ```bash
   ./gradlew :app:assembleRelease
   adb install -r app/build/outputs/apk/release/app-release.apk
   ```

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

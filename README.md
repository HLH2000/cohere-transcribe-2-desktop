**English** | [繁體中文 (台灣)](README.zh-TW.md)

# Cohere Transcribe 2.0

[![Desktop Release](https://img.shields.io/badge/Desktop-v3.0.0-2563EB?style=flat-square)](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.0.0)
[![iOS & iPadOS Release](https://img.shields.io/badge/iOS_%2F_iPadOS-v3.0.0--ios-0EA5E9?style=flat-square)](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.0.0-ios)
[![Android Release](https://img.shields.io/badge/Android-v3.0.0--android-16A34A?style=flat-square)](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.0.0-android)
[![UI Languages](https://img.shields.io/badge/UI_Languages-5_+_Auto-7C3AED?style=flat-square)](#multi-language-ui--ux-highlights)

Cross-platform, **local-first real-time speech recognition and bilingual subtitle translation** powered by **Cohere Transcribe 2.0 (ONNX Runtime)**, **Silero VAD v5**, **native C++ `CTranslate2` (`OPUS-MT-tc-big` default + `M2M100-418M`)**, **first-class `MarianMT` / `NLLB-200` / `M2M100` ONNX**, and **zero-Ollama built-in GPU GGUF translation (`Hy-MT3 1.8B` / `TranslateGemma 4B`)**.

Works across **Windows x64** (with **NVIDIA / AMD / Intel Vulkan & WebGPU acceleration**), **macOS (Apple Silicon arm64)** (**Metal & CoreML**), **Android (arm64-v8a)**, and **iOS / iPadOS 18+** — capturing **system-wide audio**, **live microphone input**, or **local video/audio files**.

---

## Architecture Overview

```mermaid
flowchart LR
    A["Audio Source (System Audio / Mic / Video & Audio File)"] --> B["Silero VAD v5 (650ms / 500ms Low-Latency Chunking)"]
    B --> C["Cohere Transcribe 2.0 (ONNX Runtime: Nano 450M / Full 2.1B)"]
    C --> D["Translation Engine (OPUS-MT Default / MarianMT / NLLB-200 / M2M100 / Hy-MT3 1.8B / TranslateGemma 4B / Google Direct)"]
    D --> E["OpenCC Post-Processing (Traditional Chinese Conversion + Kanji Protection)"]
    E --> F["Outputs (Frameless Floating Overlay / PiP Captions / Live Feed / SRT & TXT Export)"]
```

- **Privacy-first & zero external tools**: Desktop `v3.0.0` embeds both **native C++ `cohere-ct2-worker` v2.0.0 (`CTranslate2 v4.9.5` + `SentencePiece v0.2.0`)** and **`llama-server` (`b13729`, Vulkan/Metal)** — no Python, no Ollama, no CUDA Toolkit required.
- **Automatic RAM/VRAM lifecycle**: Never eagerly loads unused translators at startup, keeps only one translator resident at a time, automatically unloads idle models (default 3 min translator / 6 min ASR with transparent auto-reload), and provides a 1-click **Release Memory** button.
- **Shared core**: Kotlin shared logic in `cohere-asr-core/` drives Android and Desktop, while iOS/iPadOS runs a native Swift + Objective-C++ `OrtBridge` + `llama.cpp` (Metal GPU) stack.

---

## Downloads & Platform Matrix (Unified `v3.0.0`)

| Platform | Version | Artifact / Distribution | Minimum Requirement |
| --- | --- | --- | --- |
| **Windows (x64)** | `v3.0.0` | [CohereTranscribe2-3.0.0.msi](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.0.0) · [Portable ZIP](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.0.0) | Windows 10/11 x64 (Vulkan / DX12 GPU optional) |
| **macOS (Apple Silicon)** | `v3.0.0` | [CohereTranscribe2-macOS-arm64.dmg](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.0.0) | macOS 13+ (`arm64` M1/M2/M3/M4) |
| **Android** | `v3.0.0-android` (`versionCode 13`) | [CohereTranscribe2-v3.0.0-Android-arm64-v8a.apk](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.0.0-android) (Signed Release APK) | Android 9+ (`minSdk 28`, `arm64-v8a`, 16 KB page aligned) |
| **iOS / iPadOS** | `v3.0.0-ios` (`build 5`) | [Full IPA (with Extension)](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.0.0-ios) · [SingleApp-NoExt IPA](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.0.0-ios) · [Xcode Source ZIP](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.0.0-ios) | iOS 18+ / iPadOS 18+ (`arm64`) |

Each GitHub Release also includes `SHA256SUMS.txt` for integrity verification.

---

## What's New in Unified `v3.0.0`

All four platforms are synchronized to **`3.0.0`** with a major speed, UX, and engine upgrade:

- **`OPUS-MT` Default + 1-Click Full-Bundle Pack Install**:
  - Desktop now defaults to **Native C++ `CTranslate2` (`OPUS-MT-tc-big` / `OPUS-MT`)** for ultra-fast offline translation with **0 MB VRAM**.
  - **1-click Full Bundle Install** downloads all curated packs at once (**16 OPUS-MT packs** and **6 MarianMT packs** on Desktop; **28 Bergamot pairs** on Android; **6 MarianMT packs** on iOS/iPadOS), with individual packs neatly collapsed inside an expandable list.
- **First-Class `MarianMT`, `NLLB-200`, and `M2M100` Restored**:
  - `MarianMT ONNX`, `NLLB-200 ONNX`, and `M2M100` are promoted right back into the primary **Tab 1 (`Engines`)** selector alongside `OPUS-MT`, `Hy-MT3 1.8B GGUF`, `TranslateGemma 4B GGUF`, `Google Direct` (+ `Apple Offline` on macOS).
- **Model & Engine Info Cards (Mainstream Supported Languages)**:
  - Every speech recognition model and translation engine now includes an info card clearly listing its **mainstream supported languages**, speed profile, memory/VRAM footprint, and recommended use cases.
- **Built-in On-Device Translation Benchmark**:
  - Runs a real local benchmark across installed engines showing latency (`ms`), throughput (`chars/s`), sample output preview, and automatic unload of temporary models — plus a **1-click "Apply Recommended Engine"** button.
- **3-Step Beginner Onboarding Wizard & Workflow Layout**:
  - First-time users get a dismissible (and re-openable via `?`) **3-step onboarding guide** plus a linear workflow settings layout (`① Speech & Translation Engines`, `② Subtitles & Speech Chunking`, `③ Advanced & External`).
- **Clear Semantics & No-History Translation (`無紀錄翻譯`)**:
  - **History → Clear All**: clears **both** saved History and Live/Media/Floating Overlay screens.
  - **History → Clear by Category**: deletes only records for the selected input mode (`System Audio`, `Microphone`, or `Media File`).
  - **Live / Media → Clear Screen Only**: clears the on-screen view without touching saved History/Export records.
  - **No-History Mode (`noHistoryMode`)**: persistent toggle that skips writing transcript records to History while preserving live latency stats.
- **Frameless Floating Subtitle Overlay**:
  - Removed the distracting grey background/border/elevation shadow box across Desktop (`DWM`/`NSWindow` backing transparency fix) and Android (`elevation = 0f`, no outline clip).
  - Dynamically resizes with layout, width preset cycle pill, and screen orientation changes.
- **Subtitle Speed Optimizations**:
  - Native C++ `cohere_ct2_worker.cpp` **v2.0.0** adds a **2-slot OPUS-MT LRU cache** so switching pivot pairs stays instant.
  - **192-entry CTranslate2 LRU cache** + engine `warmUp()` eliminates cold first-line latency.
  - Tighter Silero VAD interim cadence (`650ms` interval / `500ms` min interim) and guards that skip stale interim translations whenever a final segment is already queued.

---

## PC GPU Acceleration (AMD / NVIDIA / Intel)

Desktop `v3.0.0` combines **Native C++ `CTranslate2` (0 MB VRAM CPU)** with **Vulkan / Metal (`llama-server`)** for LLM translation and **ONNX Runtime 1.32.0 Plugin Execution Providers** for speech recognition — with automatic DXGI hardware detection, multi-GPU adapter selection, and automatic CPU fallback.

| Backend | Supported GPUs | Setup | Best Model | Notes |
| --- | --- | --- | --- | --- |
| **Native `CTranslate2` CPU** *(Default)* | Any x64 / arm64 CPU | **Zero setup** (bundled) | **OPUS-MT-tc-big** / **M2M100-418M INT8** | Fastest real-time latency with **0 MB VRAM** and 2-slot LRU cache. |
| **Vulkan / Metal (`llama-server`)** *(Built-in)* | **NVIDIA RTX/GTX**, **AMD Radeon**, **Intel Arc**, **Apple Silicon** | **Zero setup** (bundled) | **Hy-MT3 1.8B Q4_K_M** or **TranslateGemma 4B** | Translation GPU acceleration without Ollama or CUDA Toolkit. |
| **WebGPU (DirectX 12)** *(Built-in)* | **AMD Radeon**, **NVIDIA GeForce / RTX**, **Intel Arc / Iris Xe / UHD** | **Zero setup** (bundled in MSI & Portable ZIP) | **Nano 450M FP32 (GPU)** (~1.84 GB) | Uses Dawn over DirectX 12; FP32 avoids INT8 CPU fallback. |
| **Intel OpenVINO™ GPU / NPU** | **Intel Arc / Iris Xe / UHD** & **Core Ultra NPU** | **1-click download** in `③ Advanced & External` (~124 MB) | **Nano 450M INT8** or **FP32** | Self-contained OpenVINO runtime. |
| **NVIDIA CUDA 13 / 12 Plugin EP** | **NVIDIA RTX / GTX** discrete GPUs | **1-click download** in `③ Advanced & External` + system CUDA Toolkit & cuDNN 9 | **Nano 450M FP32 (GPU)** or **INT8** | Peak NVIDIA ASR throughput; safely falls back to WebGPU/CPU if unavailable. |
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

| Engine | Speed | Offline | Compute / VRAM | Mainstream Languages / Notes |
| --- | --- | --- | --- | --- |
| **`OPUS-MT-tc-big` / `OPUS-MT` (CTranslate2)** *(Default)* | Ultra-fast (CPU) | Yes | **0 MB VRAM** | 16 curated bilingual packs (EN/ZH/JA/KO/FR/DE/ES/RU/IT/PT etc., English pivot) + **1-click full install**. |
| **`M2M100-418M INT8` (CTranslate2 / ONNX)** | Very Fast (CPU) | Yes | **0 MB VRAM** | Single multilingual pack covering 15 mainstream languages (EN/ZH/JA/KO/FR/DE/ES/RU/IT/PT/NL/PL/AR/VI/ID). |
| **`MarianMT` (ONNX / Bergamot)** | Ultra-fast (CPU) | Yes | **0 MB VRAM** | 6 packs on Desktop/iOS; 28 curated pairs on Android (**1-click full install**). |
| **`NLLB-200` (ONNX)** | Fast (CPU) | Yes | **0 MB VRAM** | Broad 200-language coverage (EN/ZH/JA/KO/EU/SEA/etc.) for less common language pairs. |
| **`Hy-MT3 1.8B` (Built-in GGUF)** | Very Fast (GPU) | Yes | Low–Moderate (~1.3–1.9 GB) | Zero-Ollama `llama-server` (Vulkan/Metal). 102 languages + OpenCC Taiwan Traditional Chinese. |
| **`TranslateGemma 4B` (Built-in GGUF)** | Fast (GPU) | Yes | Moderate (~2.4–3.5 GB) | Google's 55-language specialist with native Gemma 3 prompt format; best on 6–10 GB+ GPUs. |
| **`Google Direct` (+ Offline Fallback)** | Fast | Fallback | **0 MB** | Online direct translation; seamlessly falls back to downloaded offline engines if unavailable. |
| **External / Custom (`③ Advanced & External`)** | Varies | Optional | Varies | External Ollama / LM Studio, Custom OpenAI API, plus Apple Offline on macOS. |

### Speech Recognition Models (Cohere Transcribe 2.0 ONNX)
| Variant | Size | Recommended Hardware |
| --- | --- | --- |
| **Nano 450M INT8 (Default)** | ~955 MB | Recommended for CPUs, phones, tablets (iPhone / iPad / Android), and laptops. Low latency & memory footprint. |
| **Nano 450M FP32 (GPU Recommended)** | ~1.84 GB | Recommended for **Windows AMD / NVIDIA / Intel GPUs** (WebGPU / CUDA) to avoid INT8 CPU fallback. |
| **Full 2.1B INT8** | ~2.91 GB | Desktop PCs, Apple Silicon Macs, or 12–16 GB RAM iPad Pro (M-series) devices. |

---

## Installation Guide

### Windows (`v3.0.0`)
1. Download `CohereTranscribe2-3.0.0.msi` (installer) or `CohereTranscribe2-Windows-x64-Portable.zip` (no install) from [Release v3.0.0](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.0.0).
2. Because binaries are unsigned, Windows SmartScreen may show *"Windows protected your PC"* — click **More info** → **Run anyway**.
3. System-wide audio capture uses **WASAPI Loopback** (no extra virtual audio cable required).
4. Follow the **3-step onboarding wizard** or open **Models & Settings → ① Speech & Translation Engines**:
   - **OPUS-MT (CTranslate2)** is selected by default — click **Install All Packs** to grab all 16 curated packs in one click.
   - Or switch to **MarianMT**, **M2M100**, **NLLB-200**, **Hy-MT3 1.8B**, or **TranslateGemma 4B**, and run the **Built-in Benchmark** to pick the best engine for your PC.
   - Optional: Open **③ Advanced & External** only for OpenVINO 1.9.0, CUDA 12/13 Plugin EP, external Ollama/LM Studio, or custom APIs.

### macOS (`v3.0.0`, Apple Silicon `arm64`)
1. Download `CohereTranscribe2-macOS-arm64.dmg` from [Release v3.0.0](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.0.0) and drag **CohereTranscribe2.app** into `/Applications`.
2. Remove the Gatekeeper quarantine flag (required for ad-hoc signed builds):
   ```bash
   xattr -cr /Applications/CohereTranscribe2.app
   ```
3. Launch the app and grant **Screen & System Audio Recording** (for system audio capture) and **Microphone** permissions in *System Settings → Privacy & Security*. Restart the app if prompted by macOS.

### Android (`v3.0.0-android`, `arm64-v8a`)
1. **Direct APK Download & Install (Recommended)**: Download `CohereTranscribe2-v3.0.0-Android-arm64-v8a.apk` (signed, `versionCode 13`, 16 KB page-size aligned) directly from [Release v3.0.0-android](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.0.0-android) and install it on your Android device (enable *Install unknown apps* if prompted).
2. On first launch, grant:
   - **Display over other apps** (for the frameless floating subtitle overlay)
   - **Screen capture / MediaProjection** (for system-wide audio)
   - **Microphone** & **Notifications** (for live mic mode and foreground service controls)
   - **Battery optimization: Unrestricted** recommended for uninterrupted live subtitles.
3. Follow the 3-step onboarding card, tap **Install All Bergamot Packs** (28 pairs), or run the on-device **Translation Benchmark**.
4. **Optional — Build from Source**:
   ```bash
   ./gradlew :app:assembleRelease
   adb install -r app/build/outputs/apk/release/app-release.apk
   ```

### iOS / iPadOS (`v3.0.0-ios`, `build 5`)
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
   - **Desktop**: Click **Start System Audio** — captures output audio directly via WASAPI (Windows) or ScreenCaptureKit (macOS) and displays captions in the frameless floating overlay.
   - **Android**: Start **System Audio** and approve the MediaProjection prompt to capture non-DRM app audio into the frameless floating window.
   - **iOS / iPadOS (`1 → 2 → 3` flow, Full IPA)**:
     1. Load a speech model (**Nano 450M INT8**) and tap **Install All MarianMT Packs** (or optionally **Qwen3.5 GGUF**).
     2. Tap **Start PiP Captions** (choose your preferred slim-wide aspect preset: `1280×104` Ultra Slim, `1280×136` Slim Wide default, or `1080×168` Standard Wide).
     3. Tap the **Broadcast Picker** (or Control Center Screen Recording → *CohereBroadcastExtension*) to stream 16 kHz PCM over local loopback `127.0.0.1:45821` into the main app.
2. **Live Microphone Mode**
   - Best for face-to-face conversations, external speakers, or **DRM-protected apps** (Netflix, Disney+, Apple TV+) that mute system audio capture.
3. **Video / Audio File Transcription**
   - Import local videos or audio files (including `PhotosPicker` and **Files** app on iOS/iPadOS) to transcribe offline, inspect bilingual lines, and export `.srt` / `.txt` subtitles.
4. **History & Privacy Controls**
   - Toggle **No-History Mode** (`無紀錄翻譯`) to translate without saving records.
   - Use **Clear Screen Only** on Live/Media cards to tidy the screen without affecting saved history.
   - Use **Clear by Category** or **Clear All (incl. Live)** in the History tab when you want to remove saved records.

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
- **Which translation engine should I use?**
  Run the built-in **Translation Benchmark** inside Settings to measure speed on your device. For everyday low-latency live subtitles, **`OPUS-MT` (CTranslate2)** / **`MarianMT`** is the fastest choice; for higher semantic fluency on GPUs (6–10 GB+ VRAM), try **`Hy-MT3 1.8B`** or **`TranslateGemma 4B`**.
- **Why did my iPadOS model download fail after sideloading?**
  Make sure **WireGuard VPN** used for SideStore / `siboot` install or refresh is turned **OFF** after finishing.
- **macOS says the app is "damaged" or cannot be opened?**
  Run `xattr -cr /Applications/CohereTranscribe2.app` in Terminal.
- **Which model should I pick on an iPhone or 6–8 GB RAM iPad?**
  Always choose **Nano 450M INT8** (~955 MB) and **MarianMT** (~110–114 MB per pack) to avoid iOS Jetsam memory kills.
- **PiP captions disappear when I open another video in PiP?**
  iOS/iPadOS allows only one active system PiP window at a time. On iPadOS, use **Split View**, **Slide Over**, or **Stage Manager** alongside the video app when needed.

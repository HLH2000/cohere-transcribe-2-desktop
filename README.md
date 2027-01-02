**English** | [繁體中文 ](README.zh-TW.md)

# Cohere Transcribe 2.0

[![Desktop Release](https://img.shields.io/badge/Desktop-v3.9.0-2563EB?style=flat-square)](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.9.0)
[![iOS & iPadOS Release](https://img.shields.io/badge/iOS_%2F_iPadOS-v3.9.0--ios-0EA5E9?style=flat-square)](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.9.0-ios)
[![Android Release](https://img.shields.io/badge/Android-v3.9.0--android-16A34A?style=flat-square)](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.9.0-android)
[![UI Languages](https://img.shields.io/badge/UI_Languages-5_+_Auto-7C3AED?style=flat-square)](#multi-language-ui--ux-highlights)

Cross-platform, **local-first real-time speech recognition and bilingual subtitle translation** powered by **Hybrid Liturgy Dual-VAD (`Silero VAD v5` + adaptive spoken/chant `FireRedVAD` ONNX with 50 ms soft-knee DRC & applause gating)**, **Turbo Dual ASR Default (`SenseVoice-Small INT8` + `Cohere Transcribe 2.0`, European-speech & low-conf unlock guards)**, **monotonic `LocalAgreement-2` stabilization**, **Glossary / Hotwords Biasing (incl. Vatican Italian Catholic preset & source-conditioned `!` wrong-target correction)**, **~210-clause offline Latin & Italian Liturgical Aligner**, **native C++ `CTranslate2` (`OPUS-MT-tc-big` + direct `ja→zh` + Italian `tc-big` priority + `M2M100-418M`)**, **first-class `MarianMT` ONNX (incl. `opus-mt-it-en` & direct `zh→ja`)**, and **zero-Ollama built-in GPU GGUF translation (`Hy-MT3 1.8B` / `TranslateGemma 4B`)**.

Works across **Windows x64** (with **NVIDIA / AMD / Intel Vulkan & WebGPU acceleration**), **macOS (Apple Silicon arm64)** (**Metal & CoreML**), **Android (arm64-v8a)**, and **iOS / iPadOS 18+** — capturing **system-wide audio**, **live microphone input**, or **local video/audio files**, with **Light / Dark / System themes** and **7-format timed subtitle export (+ 1-click UTF-8 BOM `.TXT`)**.

---

## Architecture Overview

```mermaid
flowchart LR
    A["Audio Source (System Audio / Mic / File)"] --> B["Dual-VAD: Auto-VAD v4.0 + Silero v5 / Adaptive FireRedVAD (Spoken ↔ Chant)"]
    B --> C1["Fast Lane: SenseVoice-Small INT8 (280 ms interim + European guard)"]
    B --> C2["Precision Lane: Cohere Transcribe 2.0 (120 Hz HPF + Soft-Knee DRC + WSOLA)"]
    C1 --> G["288 ms Overlap Stitcher + Latin/Italian Liturgical Aligner + Glossary"]
    C2 --> G
    G --> D["Incremental Clause MT + Italian it-en + Latin Fallback"]
    D --> E["Source-Conditioned Wrong-Target Fix + OpenCC zh-TW + Overlay / .TXT Export"]
```

- **Privacy-first & zero external tools**: Desktop `v3.9.0` embeds both **native C++ `cohere-ct2-worker` v2.0.0 (`CTranslate2 v4.9.5` + `SentencePiece v0.2.0`)** and **`llama-server` (`b13729`, Vulkan/Metal)** — no Python, no Ollama, no CUDA Toolkit required.
- **Automatic RAM/VRAM lifecycle**: Never eagerly loads unused translators at startup, keeps only one translator resident at a time (or 2 hot OPUS-MT slots for zero-reload pivot), automatically unloads idle models (default 3 min translator / 6 min ASR with transparent auto-reload), and provides a 1-click **Release Memory** button.
- **Shared core**: Kotlin shared logic in `cohere-asr-core/` drives Android and Desktop, while iOS/iPadOS runs a native Swift + Objective-C++ `OrtBridge` + `llama.cpp` (Metal GPU) stack.

---

## Downloads & Platform Matrix (Unified `v3.9.0`)

| Platform | Version | Artifact / Distribution | Minimum Requirement |
| --- | --- | --- | --- |
| **Windows (x64)** | `v3.9.0` | [CohereTranscribe2-3.9.0.msi](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.9.0) · [Portable ZIP](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.9.0) | Windows 10/11 x64 (Vulkan / DX12 GPU optional) |
| **macOS (Apple Silicon)** | `v3.9.0` | [CohereTranscribe2-macOS-arm64.dmg](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.9.0) | macOS 13+ (`arm64` M1/M2/M3/M4) |
| **Android** | `v3.9.0-android` (`versionCode 22`) | [CohereTranscribe2-v3.9.0-Android-arm64-v8a.apk](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.9.0-android) (Signed Release APK) | Android 9+ (`minSdk 28`, `arm64-v8a`, 16 KB page aligned) |
| **iOS / iPadOS** | `v3.9.0-ios` (`build 14`) | [Full IPA (with Extension)](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.9.0-ios) · [SingleApp-NoExt IPA](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.9.0-ios) · [Xcode Source ZIP](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.9.0-ios) | iOS 18+ / iPadOS 18+ (`arm64`) |

Each GitHub Release also includes `SHA256SUMS.txt` for integrity verification.

---

## What's New in Unified `v3.9.0`

All four platforms are synchronized to **`3.9.0`** with **Plan A + B: Hybrid Liturgy Adaptive Architecture** built for mixed spoken homily, recited Rosary/Angelus, polyphonic choir, outdoor applause, and multilingual Mass broadcasts:

- **Adaptive Spoken ↔ Chant `FireRedVAD` Sub-Mode**: Automatically distinguishes spoken homilies (`440 ms` hangover / `2.8 s` soft / `5.2 s` hard + re-enabled IT/LA semantic endpointing) from sustained choirs (`850 ms` / `4.5 s` / `8.0 s`), while suppressing outdoor plaza applause/cheering (`spectralFlatness > 0.56 & highFreqRatio > 0.28` or `> 0.66`).
- **50 ms Soft-Knee Local DRC + 120 Hz HPF**: Upgrades `ChantAudioPreprocessor` to lift quiet distant congregation responses (+6–10 dB) inside mixed leader/crowd clips without clipping close-mic leaders or pumping silence.
- **Multilingual Mass Switching & European-Speech Guards**: Bypasses sticky single-language locking in `AUTO` + `CHANT` mode, adds SenseVoice low-confidence fallback (`avgLogProb < -0.68`), unlocks `StickyLanguageTracker` after 2 consecutive low-confidence results, prevents unrefined SV drafts from locking sticky state, and adds Italian/Latin dangling words, clerical abbreviations, and elisions to `SemanticEndpointEvaluator`.
- **~210-Clause Latin & Italian Liturgical Aligner + Vatican Glossary**: Adds Latin Angelus, Papal Blessing, Christmas Mass propers, Italian Rosary, Angelus, Loreto Litany, and Mass dialogues with authentic Taiwan Catholic translations, protects intentional liturgical refrains (*Prega per noi*, *Kyrie*) from repetition-loop filters, adds strict `IT`/`AUTO` alignment returning true `detectedLang`, and introduces source-conditioned `!` wrong-target corrections (`Papa Leone XIV → 教宗良十四世`, `Spirito Santo → 聖神`, `Angelus → 三鐘經`, etc.) applied before and after OpenCC.

---

## Previous Releases (`v3.7.0` / `v3.6.0` / `v3.5.0` / `v3.4.0`)

`v3.7.0` delivered the Windows overlay `SetWindowRgn` backing fix, Turbo Dual-Model (`DUAL_MODEL`) default, Auto-VAD v4.0 adaptive pace/semantic endpointing, 280 ms SenseVoice fast-lane previews, and 1-click UTF-8 BOM `.TXT` export.

`v3.6.0` delivered Light / Dark / System themes, Auto-VAD v3.6, Step 1 dedicated ASR Benchmarking, and 7-format timed subtitle export.

`v3.5.0` adopted the empirically verified **Steady Dual (`DUAL_PREVIEW_COHERE_FINAL`)** architecture, **Scheme A/B stability fixes**, **Glossary / Hotwords Biasing + official Tencent Hy-MT3 Terminology Intervention**, and **zero-dead-space floating overlays**:

- **Empirical 4-Model ASR Benchmark (CPU 4T, 11 Hard Multi-Language Clips)**:

| Model | Mode | Disk | Load | RSSΔ | Peak HWM | AllErr% (11) | JA% (4) | EN% (2) | ZH% (5) | AvgMs | AvgRTF |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| **SenseVoice-Small INT8** | auto | 228M | 6209ms | 418M | 527M | **6.11%** | 9.89% | 4.89% | **3.56%** | **484ms** | **0.062** |
| Cohere Transcribe 2.0 Nano INT8 | auto | 910M | 15046ms | 1241M | 1551M | 46.81% | **2.00%** | **4.69%** | 99.50% | 1615ms | 0.195 |
| Qwen3-ASR-0.6B INT8 | auto | 941M | 8886ms | 1103M | 2105M | 6.79% | 9.13% | 9.79% | 3.72% | 3249ms | 0.389 |
| Fun-ASR-Nano-2512 INT8 | auto | 963M | 12551ms | 1131M | 1741M | 288.87% | 563.22% | 80.84% | 152.59% | 6494ms | 0.886 |

- `v3.4.0` introduced Dual-Model SenseVoice + Cohere pipelining, direct `ja→zh` CT2 (17 packs) and `zh→ja` MarianMT ONNX (7 packs), non-canceling incremental clause pre-translation (33.8% speedup), and the true cache-bypassed E2E audio+VAD+ASR+MT benchmark.

*(Includes all `v3.3.0` / `v3.2.0` / `v3.1.0` capabilities: flicker-free Desktop overlay, Auto-VAD v3 acoustic fusion, anti-ghost filtering, and 100% consistent `zh-TW` OpenCC conversion.)*

---

## PC GPU Acceleration (AMD / NVIDIA / Intel)

Desktop `v3.9.0` combines **Native C++ `CTranslate2` (0 MB VRAM CPU)** with **Vulkan / Metal (`llama-server`)** for LLM translation and **ONNX Runtime 1.32.0 Plugin Execution Providers** for speech recognition — with automatic DXGI hardware detection, multi-GPU adapter selection, and automatic CPU fallback.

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
| **`MarianMT` (ONNX / Bergamot)** | Ultra-fast (CPU) | Yes | **0 MB VRAM** | 7 packs on Desktop/iOS; 28 curated pairs on Android (**1-click full install**). |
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

### Windows (`v3.9.0`)
1. Download `CohereTranscribe2-3.9.0.msi` (installer) or `CohereTranscribe2-Windows-x64-Portable.zip` (no install) from [Release v3.9.0](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.9.0).
2. Because binaries are unsigned, Windows SmartScreen may show *"Windows protected your PC"* — click **More info** → **Run anyway**.
3. System-wide audio capture uses **WASAPI Loopback** (no extra virtual audio cable required).
4. Click **Smart Auto-Configure** or follow **Models & Settings → `1 Speech (Cohere)` → `2 Translation` → `3 Subtitles & Auto-VAD` → `4 Advanced`**:
   - **Turbo Dual (`DUAL_MODEL`)** and **OPUS-MT (CTranslate2)** are selected by default — click **Install All Packs** to grab all curated packs in one click.
   - Run the dedicated **Step 1 ASR Benchmark** or switch via dropdown to **MarianMT**, **M2M100**, **NLLB-200**, **Hy-MT3 1.8B**, or **TranslateGemma 4B**, and expand **E2E Benchmark** in Step 2.
   - **Auto-VAD v4.0** is enabled by default with `Auto / Deliberate / Normal / Fast / Chant & Liturgy` profiles; export `.TXT` (UTF-8 BOM) in 1 click from Live, Media, or History views.

### macOS (`v3.9.0`, Apple Silicon `arm64`)
1. Download `CohereTranscribe2-macOS-arm64.dmg` from [Release v3.9.0](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.9.0) and drag **CohereTranscribe2.app** into `/Applications`.
2. Remove the Gatekeeper quarantine flag (required for ad-hoc signed builds):
   ```bash
   xattr -cr /Applications/CohereTranscribe2.app
   ```
3. Launch the app and grant **Screen & System Audio Recording** (for system audio capture) and **Microphone** permissions in *System Settings → Privacy & Security*. Restart the app if prompted by macOS.

### Android (`v3.9.0-android`, `arm64-v8a`)
1. **Direct APK Download & Install (Recommended)**: Download `CohereTranscribe2-v3.9.0-Android-arm64-v8a.apk` (signed, `versionCode 22`, 16 KB page-size aligned) directly from [Release v3.9.0-android](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.9.0-android) and install it on your Android device (enable *Install unknown apps* if prompted).
2. On first launch, grant:
   - **Display over other apps** (for the frameless floating subtitle overlay)
   - **Screen capture / MediaProjection** (for system-wide audio)
   - **Microphone** & **Notifications** (for live mic mode and foreground service controls)
   - **Battery optimization: Unrestricted** recommended for uninterrupted live subtitles.
3. Tap **Smart Auto-Configure**, download Cohere in Step 1 (with dedicated ASR Benchmark), tap **Install All MarianMT Packs** (28 pairs) in Step 2, and pick `1 / 2 / 3` subtitle lines + Auto-VAD v4.0 / Chant mode profile in Step 3.
4. **Optional — Build from Source**:
   ```bash
   ./gradlew :app:assembleRelease
   adb install -r app/build/outputs/apk/release/app-release.apk
   ```

### iOS / iPadOS (`v3.9.0-ios`, `build 14`)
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

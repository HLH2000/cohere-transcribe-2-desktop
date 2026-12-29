[English](README.md) | **中文**

# Cohere Transcribe 2.0

[![桌面版 Release](https://img.shields.io/badge/Desktop-v3.4.0-2563EB?style=flat-square)](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.4.0)
[![iOS 與 iPadOS Release](https://img.shields.io/badge/iOS_%2F_iPadOS-v3.4.0--ios-0EA5E9?style=flat-square)](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.4.0-ios)
[![Android Release](https://img.shields.io/badge/Android-v3.4.0--android-16A34A?style=flat-square)](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.4.0-android)
[![介面語系](https://img.shields.io/badge/介面語言-5_國語言_+_自動-7C3AED?style=flat-square)](#多國語言介面與體驗優化)

跨平台、**本機優先的即時語音辨識與雙語字幕翻譯工具**，統一版本 `v3.4.0` 核心採用 **雙模型 ASR（`SenseVoice-Small INT8` 快速草稿 + `Cohere Transcribe 2.0` 原地精修）**、**`LocalAgreement-2` 穩定出句**、**Auto-VAD v3 + Silero VAD v5**、**免裝 Python 原生 C++ `CTranslate2`（`OPUS-MT-tc-big` ＋ 直譯 `ja→zh` ＋ `M2M100-418M`）**、**一級整合 `MarianMT` ONNX（含直譯 `zh→ja`）**，以及 **免裝 Ollama 內建 GPU 翻譯引擎（`Hy-MT3 1.8B` / `TranslateGemma 4B`）**。

完整涵蓋 **Windows x64**（支援 **NVIDIA / AMD / Intel Vulkan 與 WebGPU 加速**）、**macOS (Apple Silicon arm64)**（**Metal 與 CoreML**）、**Android (arm64-v8a)** 與 **iOS / iPadOS 18+**，支援**全系統音訊擷取**、**麥克風即時收音**與**影片／音檔離線轉錄**。

---

## 系統架構總覽

```mermaid
flowchart LR
    A["音訊來源 (系統音訊 / 麥克風 / 音檔)"] --> B["Auto-VAD v3 + Silero VAD v5"]
    B --> C1["快速通道: SenseVoice-Small INT8 (LocalAgreement-2)"]
    B --> C2["精準通道: Cohere Transcribe 2.0 (背景原地精修)"]
    C1 --> D["非取消式分句預譯快取 (直譯 ja→zh / zh→ja / OPUS-MT)"]
    C2 --> D
    D --> E["強制 OpenCC zh-TW + 無閃爍懸浮字幕 / PiP"]
```

- **隱私優先、免裝外部工具**：桌面版 `v3.4.0` 直接內建 **原生 C++ `cohere-ct2-worker` v2.0.0（`CTranslate2 v4.9.5` + `SentencePiece v0.2.0`）** 與 **`llama-server`（`b13729`，Vulkan / Metal）**，免裝 Python、免裝 Ollama、免裝 CUDA Toolkit 即可運行。
- **自動記憶體／顯存卸載**：啟動時不預先載入閒置翻譯模型；切換引擎時立即卸載其他翻譯程序（`OPUS-MT` 保留雙槽位 LRU 熱快取免重載樞紐翻譯）；閒置逾時（預設翻譯 3 分鐘、語音 6 分鐘，下次開始自動重載）自動釋放 RAM / VRAM，並提供一鍵**立即釋放記憶體**按鈕。
- **跨平台核心共用**：Android 與 Desktop 共用 `cohere-asr-core/` 核心邏輯；iOS / iPadOS 則採用原生 Swift + Objective-C++ `OrtBridge` 與 `llama.cpp`（支援 Metal GPU）。

---

## 下載與支援平台總覽（統一版號 `v3.4.0`）

| 平台 | 版本 | 下載方式／檔案 | 最低系統需求 |
| --- | --- | --- | --- |
| **Windows (x64)** | `v3.4.0` | [CohereTranscribe2-3.4.0.msi](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.4.0) · [免安裝 Portable ZIP](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.4.0) | Windows 10/11 x64（支援 Vulkan / DX12 顯卡加速） |
| **macOS (Apple Silicon)** | `v3.4.0` | [CohereTranscribe2-macOS-arm64.dmg](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.4.0) | macOS 13+（`arm64` M1/M2/M3/M4） |
| **Android** | `v3.4.0-android`（`versionCode 17`） | [CohereTranscribe2-v3.4.0-Android-arm64-v8a.apk](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.4.0-android)（已簽章直接安裝版） | Android 9+（`minSdk 28`、`arm64-v8a`、16 KB 對齊） |
| **iOS / iPadOS** | `v3.4.0-ios`（`build 9`） | [完整版 IPA（含 Extension）](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.4.0-ios) · [單包相容版 SingleApp-NoExt IPA](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.4.0-ios) · [Xcode 原始碼包](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.4.0-ios) | iOS 18+ / iPadOS 18+（`arm64`） |

每個 GitHub Release 皆隨附 `SHA256SUMS.txt` 可供驗證檔案完整性。

---

## 統一更新 `v3.4.0` 重點功能

四大平台同步升級至 **`3.4.0`**，導入雙模型穩定出句、單跳直譯路線、非取消式分句預譯快取與端到端無快取實測 Benchmark：

- **雙模型穩定出句（`SenseVoice-Small INT8` + `Cohere Transcribe 2.0`）**：
  - 步驟 1 提供 **雙模型（預設推薦）**、**極速 SenseVoice (~228 MB)** 與 **僅 Cohere 精準** 三段模式切換。
  - 由 SenseVoice-Small 搭配 `LocalAgreement-2` 迅速輸出不回跳草稿，背景再由 Cohere Transcribe 2.0 原地更新同一筆 `itemId`（零重複跳格）。
- **單跳直譯路線與非取消式分句預譯**：
  - 桌面版 CT2 新增直譯 **`ja→zh`**（`guxiangzhuier/opus-mt-ja-zh-ct2-int8`，共 17 組）；全平台 MarianMT 新增直譯 **`zh→ja`**（`client-onnx-hub/opus-mt-tc-big-zh-ja`，共 7 組）。
  - 移除 `FinalSegment` 強制取消進行中翻譯的作法；已翻完的前段分句保留於 `IncrementalClauseTranslator` 快取（實測多子句 EN→ZH 結尾加速 **33.8%**）。
- **端到端無快取 Benchmark（徹底修復重複測試顯示 `1ms` 問題）**：
  - 四大平台內建 `en` (7.2s)、`ja` (7.2s)、`zh` (5.6s) 真實測試音檔，所有翻譯器支援 `bypassCache = true`，完整實測「音檔解碼 + Silero VAD + ASR（SenseVoice / Cohere / 雙模型）+ 無快取翻譯 + E2E 總延遲」，並標示「無快取實測 #N」。
- **前後句並行處理實測 A/B（8 句連續音流，總長 49.10s，4 vCPU）**：

| 組別 | 架構策略 | 額外記憶體 | 8 句總吞吐耗時 | 平均單句延遲 | 競爭下平均延遲 | P95 延遲 | 結論 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| `B1` | SenseVoice 單槽 (`4T`) | `+418.1 MB` | `2958.4 ms` | **`369.6 ms`** | **`369.6 ms`** | `542.5 ms` | 採用（快速通道） |
| `B2` | SenseVoice 雙槽 (`2T+2T`) | `~+820 MB` | `2197.2 ms` | `422.5 ms`（+14.3%） | `422.5 ms` | `487.0 ms` | **不採用**（單句變慢） |
| `A1` | Cohere Nano 單槽 (`4T`) | `+874.9 MB` | `5831.5 ms` | **`728.8 ms`** | **`728.8 ms`** | `1004.2 ms` | 採用（精修通道） |
| `A2` | Cohere Nano 雙槽 (`2T+2T`) | **`+2340.3 MB`** | `4405.6 ms` | `877.5 ms`（+20.4%） | `877.5 ms` | `1187.6 ms` | **不採用**（多佔 1.1 GB 且變慢） |
| `A3-4T` | Cohere 零額外 RAM (`Enc 4T \|\| Dec 4T`) | `+875 MB` | `5381.2 ms` | — | `1297.6 ms`（+78%） | `1873.6 ms` | **不採用**（嚴重爭搶） |
| `A3-2T` | Cohere 零額外 RAM (`Enc 2T \|\| Dec 2T`) | `+875 MB` | `5471.4 ms` | `887.2 ms` | `1324.2 ms`（+82%） | `1211.4 ms` | **不採用**（嚴重爭搶） |

因同模型雙開 (`A2`/`B2`) 與零額外 RAM 拆管線 (`A3`) 在 4 vCPU 下會使連續單句延遲惡化 **+14.3% ～ +82%**，故 `v3.4.0` 改採 **跨階段雙模型並行（`SV N+1 || Cohere N || MT N-1`）**。

*（完整保留 `v3.3.0` / `v3.2.0` / `v3.1.0` 所有功能：電腦版無閃爍固定高度懸浮字幕、Auto-VAD v3 多訊號聲學融合、防鬼句過濾與 100% 繁體中文 `zh-TW` OpenCC 轉換。）*

---

## PC 顯卡硬體加速（AMD / NVIDIA / Intel）

桌面版 `v3.4.0` 結合 **原生 C++ `CTranslate2`（0 MB 顯存 CPU）**、**Vulkan / Metal（`llama-server`）翻譯加速** 與 **ONNX Runtime 1.32.0 Plugin Execution Provider 語音辨識加速**，支援 DXGI 自動顯卡偵測、多顯卡指定切換，以及失敗自動回退 CPU：

| 加速後端 | 支援顯卡 | 安裝方式 | 推薦模型 | 說明 |
| --- | --- | --- | --- | --- |
| **原生 `CTranslate2` CPU**（預設） | 任意 x64 / arm64 CPU | **隨版內建免設定** | **OPUS-MT-tc-big** / **M2M100-418M INT8** | 最低延遲、**0 MB 顯存**，內建 2-slot LRU 快取。 |
| **Vulkan / Metal（`llama-server`）**（內建） | **NVIDIA RTX/GTX**、**AMD Radeon**、**Intel Arc**、**Apple Silicon** | **隨版內建免設定** | **Hy-MT3 1.8B Q4_K_M** 或 **TranslateGemma 4B** | 免裝 Ollama、免裝 CUDA Toolkit 即可用顯卡加速翻譯。 |
| **WebGPU (DirectX 12)**（內建） | **AMD Radeon**、**NVIDIA GeForce / RTX**、**Intel Arc / Iris Xe / UHD** | **隨版內建免設定**（MSI / Portable ZIP） | **Nano 450M FP32 (GPU)**（約 1.84 GB） | 透過 Dawn + DirectX 12 加速；FP32 可避免 INT8 部分算子回退 CPU。 |
| **Intel OpenVINO™ GPU / NPU** | **Intel Arc / Iris Xe / UHD** 與 **Core Ultra NPU** | 於 `③ 進階與外接` **一鍵下載**（約 124 MB） | **Nano 450M INT8** 或 **FP32** | 內含完整 OpenVINO 執行庫，同時支援 INT8 與 FP32。 |
| **NVIDIA CUDA 13 / 12 Plugin EP** | **NVIDIA RTX / GTX** 獨立顯卡 | 於 `③ 進階與外接` **一鍵下載** + 系統 CUDA Toolkit 與 cuDNN 9 | **Nano 450M FP32 (GPU)** 或 **INT8** | NVIDIA 語音辨識最高效能路徑；缺乏時自動回退 WebGPU / CPU。 |
| **Apple CoreML** | Apple Silicon M 系列（ANE / GPU） | macOS 內建 | Nano 450M INT8 | 僅限 macOS。 |

---

## 多國語言介面與體驗優化

四大平台全面支援**免重啟即時切換介面語言**：

- **跟隨系統（自動）**（`system`）：
  - `zh-Hant`、`zh-TW`、`zh-HK`、`zh-MO` → **繁體中文 (台灣)**
  - 其他 `zh-*` → **简体中文**
  - `ja` → **日本語**
  - `ko` → **한국어**
  - 其餘語系 → **English**
- **手動指定**：**繁體中文 (台灣)**（`zh-TW`）、**English**（`en`）、**日本語**（`ja`）、**한국어**（`ko`）、**简体中文**（`zh-CN`）。

> 為確保翻譯品質穩定，LLM 翻譯系統提示詞維持固定，不隨介面語系改變。

---

## 翻譯引擎比較

| 翻譯引擎 | 速度 | 離線運作 | 算力／顯存 | 主流支援語言與說明 |
| --- | --- | --- | --- | --- |
| **`OPUS-MT-tc-big` / `OPUS-MT`（CTranslate2）**（預設推薦） | 極快（CPU） | 是 | **0 MB 顯存** | 16 組精選雙語包（中/英/日/韓/法/德/西/俄/義/葡等，支援英文樞紐）＋**一鍵全裝**。 |
| **`M2M100-418M INT8`（CTranslate2 / ONNX）** | 極快（CPU） | 是 | **0 MB 顯存** | 單包涵蓋 15 種主流語言互譯（中/英/日/韓/法/德/西/俄/義/葡/荷/波/阿/越/印）。 |
| **`MarianMT`（ONNX / Bergamot）** | 極快（CPU） | 是 | **0 MB 顯存** | 桌面／iOS 內建 6 組、Android 內建 28 組精選語言對（支援**一鍵全裝**）。 |
| **`NLLB-200`（ONNX）** | 快（CPU） | 是 | **0 MB 顯存** | 涵蓋約 200 種語言，適合較冷門語言對互譯。 |
| **`Hy-MT3 1.8B`（內建 GGUF）** | 極快（GPU） | 是 | 低～中（約 1.3–1.9 GB） | 免裝 Ollama 內建 `llama-server`（Vulkan / Metal），支援 102 語與 OpenCC 台灣繁中。 |
| **`TranslateGemma 4B`（內建 GGUF）** | 快（GPU） | 是 | 中（約 2.4–3.5 GB） | Google 55 語專精翻譯模型，原生 Gemma 3 提示格式；適合 6–10 GB 以上顯存顯卡。 |
| **`Google 線上直譯`（＋離線備援）** | 快 | 斷線備援 | **0 MB** | 線上快速翻譯，斷線或受限時自動回退至已下載的離線引擎。 |
| **外接／自訂（`③ 進階與外接`）** | 視主機而定 | 選用 | 視主機而定 | 外部 Ollama / LM Studio、自訂 OpenAI API，以及 macOS 專屬 Apple 離線翻譯。 |

### 語音辨識模型（Cohere Transcribe 2.0 ONNX）
| 模型版本 | 檔案大小 | 建議裝置 |
| --- | --- | --- |
| **Nano 450M INT8（預設推薦）** | 約 955 MB | 適合 CPU、手機、平板（iPhone / iPad / Android）與一般筆電，低延遲且省記憶體。 |
| **Nano 450M FP32（GPU 加速推薦）** | 約 1.84 GB | 適合 **Windows AMD / NVIDIA / Intel 顯卡**（WebGPU / CUDA），避免 INT8 部分算子回退 CPU。 |
| **Full 2.1B INT8** | 約 2.91 GB | 建議桌面電腦、Apple Silicon Mac，或 12–16 GB RAM 的 iPad Pro（M 系列）。 |

---

## 四大平台安裝教學

### Windows（`v3.3.0`）
1. 前往 [Release v3.3.0](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.3.0) 下載 `CohereTranscribe2-3.3.0.msi`（安裝版）或 `CohereTranscribe2-Windows-x64-Portable.zip`（免安裝版）。
2. 因未購買商業程式碼簽章，若 Windows SmartScreen 跳出「Windows 已保護您的電腦」，請點選**其他資訊** → **仍要執行**。
3. 系統音訊擷取採用 **WASAPI Loopback**，免裝額外虛擬音效線材。
4. 可直接點擊**一鍵智慧最佳配置**，或依序進入「模型與設定 → **`1 語音 (Cohere)` → `2 翻譯引擎` → `3 字幕與自動 VAD` → `4 進階`**」：
   - 預設已選用 **OPUS-MT（CTranslate2）**，點擊**一鍵全裝**即可一次裝齊 16 組精選包。
   - 也可由下拉選單切換 **MarianMT**、**M2M100**、**NLLB-200**、**Hy-MT3 1.8B** 或 **TranslateGemma 4B**，並展開**效能 Benchmark** 實測延遲。
   - **Auto-VAD v3** 預設開啟；於步驟 3 可切換 `1 / 2 / 3` 句上下堆疊歷史字幕顯示。

### macOS（`v3.3.0`，Apple Silicon `arm64`）
1. 前往 [Release v3.3.0](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.3.0) 下載 `CohereTranscribe2-macOS-arm64.dmg`，開啟後將 **CohereTranscribe2.app** 拖入「應用程式」（`/Applications`）。
2. Ad-hoc 簽章版本請先於終端機解除 Gatekeeper 隔離屬性：
   ```bash
   xattr -cr /Applications/CohereTranscribe2.app
   ```
3. 開啟後至「系統設定 → 隱私權與安全性」允許**螢幕與系統音訊錄製**與**麥克風**權限，必要時依提示重開 App。

### Android（`v3.3.0-android`，`arm64-v8a`）
1. **直接下載 APK 安裝（推薦）**：前往 [Release v3.3.0-android](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.3.0-android) 下載已簽章的 `CohereTranscribe2-v3.3.0-Android-arm64-v8a.apk`（`versionCode 16`，16 KB 頁面大小對齊），於手機／平板直接點開安裝（若系統提示請允許「安裝不明應用程式」）。
2. 首次開啟請依序授權：
   - **顯示在其他應用程式上層**（無邊框多行動畫懸浮字幕視窗）
   - **螢幕擷取 / MediaProjection**（全系統音訊辨識）
   - **麥克風**與**通知權限**（即時收音與前景服務控制）
   - 建議將電池用量設為**不受限制**，避免背景服務被系統中止。
3. 可點擊**一鍵智慧最佳配置**，並依序在步驟 1 下載 Cohere、步驟 2 **一鍵全裝 28 組 MarianMT 語言包**、步驟 3 選擇 `1 / 2 / 3` 句字幕與 Auto-VAD v3。
4. **進階選項 — 由原始碼自行建置**：
   ```bash
   ./gradlew :app:assembleRelease
   adb install -r app/build/outputs/apk/release/app-release.apk
   ```

### iOS / iPadOS（`v3.3.0-ios`，`build 8`）
完整細節請參閱 [ios/README-iOS.md](ios/README-iOS.md)。

- **如何選擇 IPA 版本？**
  - `CohereTranscribe2-iOS-iPadOS-arm64-unsigned.ipa`（**完整版**）：內含 `CohereBroadcastExtension`，支援**跨 App ReplayKit 螢幕廣播 + PiP 子母畫面字幕**，建議優先安裝。
  - `CohereTranscribe2-iOS-iPadOS-SingleApp-NoExt-unsigned.ipa`（**單包相容版**）：不含 Extension，適合不允許延伸模組的側載工具，或僅需麥克風／影片檔案模式時使用。
- **Sideloadly（Windows / macOS）**：將未簽章 `.ipa` 拖入 Sideloadly，登入 Apple ID 即可安裝。
- **AltStore / SideStore 訂閱源（`ios/repo.json`）**：加入以下網址即可接收更新：
  ```text
  https://raw.githubusercontent.com/HLH2000/cohere-transcribe-2-desktop/main/ios/repo.json
  ```
- **iPadOS 27 本機側載注意事項（`a-Shell mini` / `WireGuard` / `siboot`）**：
  - 使用本機迴環 WireGuard 工具（如 `siboot`、SideStore nightly、`a-Shell mini` 輔助工具）安裝或 7 天續簽前，若出現 `127.0.0.1:51820` 連接埠被佔用，請先在多工切換器上滑關閉另一個佔用的側載 App。
  - **安裝或續簽完成後，請務必關閉 WireGuard VPN**，以免影響日常網路與 App 內模型下載。
- **免費 Apple ID 7 天續簽**：每 7 天需重新簽章／續簽一次（付費開發者帳號或支援 TrollStore 的環境除外）。
- **Xcode 自行編譯（macOS）**：解壓 `CohereTranscribe2-iOS-iPadOS-Xcode-Source.zip` 後執行：
  ```bash
  cd ios
  ./scripts/setup_xcode.sh
  open CohereTranscribeIOS.xcodeproj
  ```
  請將 `CohereTranscribeIOS` 與 `CohereBroadcastExtension` 設為同一個簽章 **Team**（Extension Bundle ID 須以主 App Bundle ID 為前綴，例如 `<AppBundleID>.broadcast`），接著按下 `Cmd+R`。

---

## 三大模式操作指引

1. **全系統音訊／跨 App 即時字幕**
   - **桌面版**：點選開始擷取系統音訊（Windows 使用 WASAPI、macOS 使用 ScreenCaptureKit），字幕會即時顯示於無邊框懸浮視窗。
   - **Android**：啟動跨 App 系統音訊並允許螢幕擷取，即可透過無邊框懸浮視窗即時顯示雙語字幕。
   - **iOS / iPadOS（`1 → 2 → 3` 步驟，完整版 IPA）**：
     1. 先於「模型與設定」下載並載入 **Nano 450M INT8**，並點擊**一鍵安裝全部 MarianMT 語言包**（或選用 **Qwen3.5 GGUF**）。
     2. 點擊啟動 **PiP 子母畫面字幕**（可切換扁長比例預設：`1280×104` 超扁長條、`1280×136` 推薦預設、`1080×168` 標準寬條）。
     3. 點擊 App 內**廣播選擇按鈕**（或從控制中心「螢幕錄製」選擇 *CohereBroadcastExtension*），音訊會透過本機 `127.0.0.1:45821` 傳入主 App 即時辨識。
2. **麥克風即時收音模式**
   - 適合面對面會議、外放聲音，或受 **DRM 保護**而無法擷取系統音訊的串流影片（如 Netflix、Disney+、Apple TV+）。
3. **影片／音檔離線轉錄**
   - 匯入本機影音檔（iOS / iPadOS 支援相簿 `PhotosPicker` 與「檔案」App）離線轉錄並產生雙語 `.srt` / `.txt` 字幕。
4. **紀錄與隱私控制**
   - 開啟**無紀錄翻譯**（`noHistoryMode`）時，字幕不會寫入紀錄，仍會保留即時延遲統計。
   - 即時與影音頁面可點**清空畫面（不影響紀錄）**；紀錄頁面則提供**依類別清除**與同步清除兩頁的**全部清除**。

---

## 從原始碼建置

```bash
# 共用核心與桌面版單元測試
./gradlew :cohere-asr-core:test :desktop:test

# 桌面版開發執行
./gradlew :desktop:run

# Android 單元測試與 Release APK（arm64-v8a）
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleRelease
```

iOS / iPadOS 建置流程請參考 [ios/README-iOS.md](ios/README-iOS.md) 與 `.github/workflows/build-ios.yml`。

---

## 常見問題（FAQ）

- **為什麼看 Netflix / Disney+ / Apple TV+ 時跨 App 音訊沒有聲音？**
  受 DRM 保護的內容會被系統音訊擷取介面自動靜音（iOS ReplayKit 與 Android MediaProjection 皆然），請改用外放搭配**麥克風即時收音模式**。
- **該選哪一個翻譯引擎？**
  可直接在設定頁執行**內建效能 Benchmark** 實測這台裝置的速度與範例譯文。一般即時字幕首推 **`OPUS-MT`（CTranslate2）** / **`MarianMT`**；若擁有 6–10 GB 以上顯存並追求更高語意流暢度，再改選 **`Hy-MT3 1.8B`** 或 **`TranslateGemma 4B`**。
- **側載安裝完後 iPadOS 下載模型一直失敗怎麼辦？**
  請確認安裝／續簽時使用的 **WireGuard VPN** 已於完成後**關閉**。
- **macOS 提示應用程式「已損毀」或無法開啟？**
  請在終端機執行 `xattr -cr /Applications/CohereTranscribe2.app`。
- **iPhone 或 6–8 GB RAM 的 iPad 建議選哪個模型？**
  請優先選擇 **Nano 450M INT8**（約 955 MB）與 **MarianMT**（每包約 110–114 MB），可避免 iOS Jetsam 記憶體不足閃退。
- **開啟 YouTube 的子母畫面會把字幕 PiP 擠掉嗎？**
  iOS / iPadOS 同時僅允許一個系統 PiP 視窗；在 iPadOS 上建議搭配 **Split View / Slide Over / Stage Manager** 並排觀看。

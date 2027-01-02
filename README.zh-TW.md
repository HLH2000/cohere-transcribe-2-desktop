[English](README.md) | **中文**

# Cohere Transcribe 2.0

[![桌面版 Release](https://img.shields.io/badge/Desktop-v3.9.0-2563EB?style=flat-square)](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.9.0)
[![iOS 與 iPadOS Release](https://img.shields.io/badge/iOS_%2F_iPadOS-v3.9.0--ios-0EA5E9?style=flat-square)](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.9.0-ios)
[![Android Release](https://img.shields.io/badge/Android-v3.9.0--android-16A34A?style=flat-square)](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.9.0-android)
[![介面語系](https://img.shields.io/badge/介面語言-5_國語言_+_自動-7C3AED?style=flat-square)](#多國語言介面與體驗優化)

跨平台、**本機優先的即時語音辨識與雙語字幕翻譯工具**，統一版本 `v3.9.0` 導入 **混合禮儀雙態自適應架構（一般語音維持 `Silero VAD v5` + `Auto-VAD v4.0`；`FireRedVAD` 聖歌／禮儀模式自動切換講道速切與聖歌長句，內建 50 ms 軟壓縮 DRC 與廣場掌聲抑制）**、**極速雙模型 ASR（`SenseVoice-Small INT8` 快速先行 + 歐洲語低信心防護與 `Cohere Transcribe 2.0` 精修）**、**單調 `LocalAgreement-2` 防回跳**、**約 210 句離線拉丁文／義大利文天主教禮儀對齊器**、**自訂熱詞／專名詞表（含梵蒂岡教宗／義文禮儀詞表與原文條件式 `!` 錯譯糾錯）**、**免裝 Python 原生 C++ `CTranslate2`（`OPUS-MT-tc-big` ＋ 義大利文 `tc-big` 優先 ＋ 直譯 `ja→zh` ＋ `M2M100-418M`）**、**一級整合 `MarianMT` ONNX（含 `opus-mt-it-en` 與直譯 `zh→ja`）**，以及 **免裝 Ollama 內建 GPU 翻譯引擎（`Hy-MT3 1.8B` / `TranslateGemma 4B`）**。

完整涵蓋 **Windows x64**（支援 **NVIDIA / AMD / Intel Vulkan 與 WebGPU 加速**）、**macOS (Apple Silicon arm64)**（**Metal 與 CoreML**）、**Android (arm64-v8a)** 與 **iOS / iPadOS 18+**，支援**全系統音訊擷取**、**麥克風即時收音**與**影片／音檔離線轉錄**，並提供**深色／淺色／跟隨系統主題**與 **7 格式時間軸字幕匯出（＋一鍵 UTF-8 BOM `.TXT`）**。

---

## 系統架構總覽

```mermaid
flowchart LR
    A["音訊來源 (系統音訊 / 麥克風 / 音檔)"] --> B["雙 VAD: Auto-VAD v4.0 + Silero v5 / 自適應 FireRedVAD (講道 ⇄ 聖歌)"]
    B --> C1["快速通道: SenseVoice-Small INT8 (280ms 預覽 + 歐洲語防護)"]
    B --> C2["精準通道: Cohere Transcribe 2.0 (120Hz HPF + 軟壓縮 DRC + WSOLA)"]
    C1 --> G["288ms 重疊縫合器 + 拉／義禮儀經文對齊器 + Glossary"]
    C2 --> G
    G --> D["分句預譯快取 + 義大利文 it-en + 拉丁文備援鏈"]
    D --> E["原文條件式錯譯糾錯 + OpenCC zh-TW + 懸浮字幕 / .TXT 與 7 格式匯出"]
```

- **隱私優先、免裝外部工具**：桌面版 `v3.9.0` 直接內建 **原生 C++ `cohere-ct2-worker` v2.0.0（`CTranslate2 v4.9.5` + `SentencePiece v0.2.0`）** 與 **`llama-server`（`b13729`，Vulkan / Metal）**，免裝 Python、免裝 Ollama、免裝 CUDA Toolkit 即可運行。
- **自動記憶體／顯存卸載**：啟動時不預先載入閒置翻譯模型；切換引擎時立即卸載其他翻譯程序（`OPUS-MT` 保留雙槽位 LRU 熱快取免重載樞紐翻譯）；閒置逾時（預設翻譯 3 分鐘、語音 6 分鐘，下次開始自動重載）自動釋放 RAM / VRAM，並提供一鍵**立即釋放記憶體**按鈕。
- **跨平台核心共用**：Android 與 Desktop 共用 `cohere-asr-core/` 核心邏輯；iOS / iPadOS 則採用原生 Swift + Objective-C++ `OrtBridge` 與 `llama.cpp`（支援 Metal GPU）。

---

## 下載與支援平台總覽（統一版號 `v3.9.0`）

| 平台 | 版本 | 下載方式／檔案 | 最低系統需求 |
| --- | --- | --- | --- |
| **Windows (x64)** | `v3.9.0` | [CohereTranscribe2-3.9.0.msi](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.9.0) · [免安裝 Portable ZIP](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.9.0) | Windows 10/11 x64（支援 Vulkan / DX12 顯卡加速） |
| **macOS (Apple Silicon)** | `v3.9.0` | [CohereTranscribe2-macOS-arm64.dmg](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.9.0) | macOS 13+（`arm64` M1/M2/M3/M4） |
| **Android** | `v3.9.0-android`（`versionCode 22`） | [CohereTranscribe2-v3.9.0-Android-arm64-v8a.apk](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.9.0-android)（已簽章直接安裝版） | Android 9+（`minSdk 28`、`arm64-v8a`、16 KB 對齊） |
| **iOS / iPadOS** | `v3.9.0-ios`（`build 14`） | [完整版 IPA（含 Extension）](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.9.0-ios) · [單包相容版 SingleApp-NoExt IPA](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.9.0-ios) · [Xcode 原始碼包](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.9.0-ios) | iOS 18+ / iPadOS 18+（`arm64`） |

每個 GitHub Release 皆隨附 `SHA256SUMS.txt` 可供驗證檔案完整性。

---

## 統一更新 `v3.9.0` 重點功能

四大平台同步升級至 **`3.9.0`**，導入 **方案 A + B「混合禮儀自適應架構」**，專為教宗演說、三鐘經、洛雷托玫瑰經與多語聖誕大禮彌撒等混合直播場景打造：

- **雙態 `FireRedVAD` 聖歌／禮儀自適應＋掌聲抑制**：透過 `syllabicModStd` / `tonalPeakRatio` 即時區分**講道速切**（`440ms` / `2.8s` / `5.2s`＋重新啟用義／拉語義斷句）與**聖歌長句**（`850ms` / `4.5s` / `8.0s`），並補上寬頻掌聲／歡呼衰減（`spectralFlatness > 0.56 & highFreqRatio > 0.28` 或 `> 0.66`），保留一般對話 `Silero VAD v5` 零回歸。
- **50 ms 軟壓縮 DRC ＋ 120 Hz 高通濾波**：升級 `ChantAudioPreprocessor`，在不拉高靜音底噪的前提下自動抬升會眾遠場小聲回應（+6–10 dB），避免主領近麥爆音與漏句。
- **多語彌撒無感切換與歐洲語防護**：`AUTO`＋`CHANT` 模式下停用單語硬鎖；`SenseVoice` 低信心（`avgLogProb < -0.68`）自動讓位給 Cohere；`StickyLanguageTracker` 連續 2 句低信心自動解鎖且不被未精修草稿反鎖；`SemanticEndpointEvaluator` 補齊義大利文／拉丁文未完句尾詞、神職縮寫與省音詞。
- **約 210 句拉／義禮儀對齊器＋梵蒂岡詞表錯譯糾錯**：擴充拉丁文《三鐘經》、教宗降福、聖誕彌撒專詠，以及義大利文《玫瑰經》、《洛雷托聖母禱文》與彌撒對答，對齊結果回傳真實 `detectedLang`（`it` / `la`），重複經文白名單免遭誤刪；`GlossaryBiasing` 新增 `!` 原文條件式錯譯糾錯（於 OpenCC 前後自動修正 `Papa Leone XIV → 教宗良十四世`、`Spirito Santo → 聖神`、`Angelus → 三鐘經` 等台灣天主教譯名）。

---

## 前版回顧（`v3.7.0` / `v3.6.0` / `v3.5.0` / `v3.4.0`）

`v3.7.0` 修正 Windows 懸浮字幕 `SetWindowRgn` 黑框底、扶正極速雙模型（`DUAL_MODEL`）為推薦預設、導入 Auto-VAD v4.0 語速與語義尾音守護、壓低 SenseVoice 預覽至 280ms，並新增一鍵 UTF-8 BOM `.TXT` 匯出。

`v3.6.0` 導入深色／淺色／跟隨系統外觀主題、Auto-VAD v3.6、步驟 1 獨立 ASR Benchmark 與 7 格式字幕匯出。

`v3.5.0` 完成 4 款 ASR 模型實測選型、導入 **Scheme A/B 穩準雙模型預設**、**Glossary / 官方 Hy-MT3 術語干預**，並修正懸浮字幕多餘空白：

- **4 款 ASR 模型實測比較（CPU 4T，11 段多語困難音檔）**：

| 模型 | 模式 | 磁碟 | 載入 | RSSΔ | 峰值 HWM | 全體錯誤% (11) | 日文% (4) | 英文% (2) | 中文% (5) | 平均耗時 | AvgRTF |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| **SenseVoice-Small INT8** | auto | 228M | 6209ms | 418M | 527M | **6.11%** | 9.89% | 4.89% | **3.56%** | **484ms** | **0.062** |
| Cohere Transcribe 2.0 Nano INT8 | auto | 910M | 15046ms | 1241M | 1551M | 46.81% | **2.00%** | **4.69%** | 99.50% | 1615ms | 0.195 |
| Qwen3-ASR-0.6B INT8 | auto | 941M | 8886ms | 1103M | 2105M | 6.79% | 9.13% | 9.79% | 3.72% | 3249ms | 0.389 |
| Fun-ASR-Nano-2512 INT8 | auto | 963M | 12551ms | 1131M | 1741M | 288.87% | 563.22% | 80.84% | 152.59% | 6494ms | 0.886 |

- `v3.4.0` 導入雙模型 SenseVoice + Cohere 並行管線、直譯 `ja→zh` CT2（17 組）與 `zh→ja` MarianMT ONNX（7 組）、非取消式分句預譯快取（加速 33.8%）與端到端無快取實測 Benchmark。

*（完整保留 `v3.3.0` / `v3.2.0` / `v3.1.0` 所有功能：無閃爍懸浮字幕、Auto-VAD v3 多訊號聲學融合、防鬼句過濾與 100% 繁體中文 `zh-TW` OpenCC 轉換。）*

---

## PC 顯卡硬體加速（AMD / NVIDIA / Intel）

桌面版 `v3.9.0` 結合 **原生 C++ `CTranslate2`（0 MB 顯存 CPU）**、**Vulkan / Metal（`llama-server`）翻譯加速** 與 **ONNX Runtime 1.32.0 Plugin Execution Provider 語音辨識加速**，支援 DXGI 自動顯卡偵測、多顯卡指定切換，以及失敗自動回退 CPU：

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
| **`MarianMT`（ONNX / Bergamot）** | 極快（CPU） | 是 | **0 MB 顯存** | 桌面／iOS 內建 7 組、Android 內建 28 組精選語言對（支援**一鍵全裝**）。 |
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

### Windows（`v3.9.0`）
1. 前往 [Release v3.9.0](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.9.0) 下載 `CohereTranscribe2-3.9.0.msi`（安裝版）或 `CohereTranscribe2-Windows-x64-Portable.zip`（免安裝版）。
2. 因未購買商業程式碼簽章，若 Windows SmartScreen 跳出「Windows 已保護您的電腦」，請點選**其他資訊** → **仍要執行**。
3. 系統音訊擷取採用 **WASAPI Loopback**，免裝額外虛擬音效線材。
4. 可直接點擊**一鍵智慧最佳配置**，或依序進入「模型與設定 → **`1 語音 (Cohere)` → `2 翻譯引擎` → `3 字幕與自動 VAD` → `4 進階`**」：
   - 預設已選用 **極速雙模型（`DUAL_MODEL`）** 與 **OPUS-MT（CTranslate2）**，點擊**一鍵全裝**即可一次裝齊精選包。
   - 步驟 1 提供獨立 **ASR Benchmark**；步驟 2 可由下拉選單切換 **MarianMT**、**M2M100**、**NLLB-200**、**Hy-MT3 1.8B** 或 **TranslateGemma 4B**，並展開**端到端 Benchmark** 實測延遲。
   - **Auto-VAD v4.0** 預設開啟，可選擇 `自動偵測 / 長輩慢速 / 標準對話 / 快速直播 / 聖歌／禮儀` 設定檔；即時、影音與紀錄頁面皆支援一鍵匯出 UTF-8 BOM `.TXT`。

### macOS（`v3.9.0`，Apple Silicon `arm64`）
1. 前往 [Release v3.9.0](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.9.0) 下載 `CohereTranscribe2-macOS-arm64.dmg`，開啟後將 **CohereTranscribe2.app** 拖入「應用程式」（`/Applications`）。
2. Ad-hoc 簽章版本請先於終端機解除 Gatekeeper 隔離屬性：
   ```bash
   xattr -cr /Applications/CohereTranscribe2.app
   ```
3. 開啟後至「系統設定 → 隱私權與安全性」允許**螢幕與系統音訊錄製**與**麥克風**權限，必要時依提示重開 App。

### Android（`v3.9.0-android`，`arm64-v8a`）
1. **直接下載 APK 安裝（推薦）**：前往 [Release v3.9.0-android](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v3.9.0-android) 下載已簽章的 `CohereTranscribe2-v3.9.0-Android-arm64-v8a.apk`（`versionCode 22`，16 KB 頁面大小對齊），於手機／平板直接點開安裝（若系統提示請允許「安裝不明應用程式」）。
2. 首次開啟請依序授權：
   - **顯示在其他應用程式上層**（無邊框多行動畫懸浮字幕視窗）
   - **螢幕擷取 / MediaProjection**（全系統音訊辨識）
   - **麥克風**與**通知權限**（即時收音與前景服務控制）
   - 建議將電池用量設為**不受限制**，避免背景服務被系統中止。
3. 可點擊**一鍵智慧最佳配置**，並依序在步驟 1 下載 Cohere（附獨立 ASR Benchmark）、步驟 2 **一鍵全裝 28 組 MarianMT 語言包**、步驟 3 選擇 `1 / 2 / 3` 句字幕與 Auto-VAD v4.0／聖歌禮儀模式設定檔。
4. **進階選項 — 由原始碼自行建置**：
   ```bash
   ./gradlew :app:assembleRelease
   adb install -r app/build/outputs/apk/release/app-release.apk
   ```

### iOS / iPadOS（`v3.9.0-ios`，`build 14`）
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

[English](README.md) | **繁體中文 (台灣)**

# Cohere Transcribe 2.0

[![桌面版 Release](https://img.shields.io/badge/Desktop-v1.4.0-2563EB?style=flat-square)](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v1.4.0)
[![iOS 與 iPadOS Release](https://img.shields.io/badge/iOS_%2F_iPadOS-v1.3.0--ios-0EA5E9?style=flat-square)](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v1.3.0-ios)
[![Android 原始碼建置](https://img.shields.io/badge/Android-1.10.0_(原始碼建置)-16A34A?style=flat-square)](#android)
[![介面語系](https://img.shields.io/badge/介面語言-5_國語言_+_自動-7C3AED?style=flat-square)](#多國語言介面與體驗優化)

跨平台、**本機優先的即時語音辨識與雙語字幕翻譯工具**，核心採用 **Cohere Transcribe 2.0 (ONNX Runtime)**、**Silero VAD v5**、**MarianMT** 離線神經翻譯（主力推薦），並支援選用 **Qwen3.5** 本機離線 LLM。

完整涵蓋 **Windows x64**（支援 **AMD / NVIDIA / Intel 顯卡加速**）、**macOS (Apple Silicon arm64)**、**Android (arm64-v8a)** 與 **iOS / iPadOS 18+**，支援**全系統音訊擷取**、**麥克風即時收音**與**影片／音檔離線轉錄**。

---

## 系統架構總覽

```mermaid
flowchart LR
    A["音訊來源 (系統音訊 / 麥克風 / 影片與音檔)"] --> B["Silero VAD v5 (低延遲人聲切片)"]
    B --> C["Cohere Transcribe 2.0 (ONNX Runtime: Nano 450M / Full 2.1B)"]
    C --> D["翻譯引擎 (MarianMT 主力 / Qwen3.5 / 混合直譯 / Apple 離線 / API)"]
    D --> E["OpenCC 後處理 (台灣繁中轉換與日文漢字保護)"]
    E --> F["輸出介面 (懸浮字幕 / PiP 子母畫面 / 即時動態 / SRT 與 TXT 匯出)"]
```

- **隱私優先**：語音辨識、VAD 切片、MarianMT 翻譯與 Qwen3.5 GGUF 推論皆可在裝置本機離線完成，不會上傳音訊。
- **跨平台核心共用**：Android 與 Desktop 共用 `cohere-asr-core/` 核心邏輯；iOS / iPadOS 則採用原生 Swift + Objective-C++ `OrtBridge` 與 `llama.cpp`（支援 Metal GPU）。

---

## 下載與支援平台總覽

| 平台 | 版本 | 下載方式／檔案 | 最低系統需求 |
| --- | --- | --- | --- |
| **Windows (x64)** | `v1.4.0` | [CohereTranscribe2-1.4.0.msi](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v1.4.0) · [免安裝 Portable ZIP](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v1.4.0) | Windows 10/11 x64（支援 DX12 顯卡加速） |
| **macOS (Apple Silicon)** | `v1.4.0` | [CohereTranscribe2-macOS-arm64.dmg](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v1.4.0) | macOS 13+（`arm64` M1/M2/M3/M4） |
| **iOS / iPadOS** | `v1.3.0-ios` | [完整版 IPA（含 Extension）](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v1.3.0-ios) · [單包相容版 SingleApp-NoExt IPA](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v1.3.0-ios) · [Xcode 原始碼包](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v1.3.0-ios) | iOS 18+ / iPadOS 18+（`arm64`） |
| **Android** | `1.10.0`（`versionCode 12`） | **由原始碼自行建置**（`./gradlew :app:assembleRelease`）— 詳見 [Android 建置與安裝](#android) | Android 9+（`minSdk 28`、`arm64-v8a`、16 KB 對齊） |

每個 GitHub Release 皆隨附 `SHA256SUMS.txt` 可供驗證檔案完整性。

> **提醒**：本公開儲存庫不放置預編譯 Android APK 連結；請依下方指令由原始碼自行建置 Release APK。

---

## PC 顯卡硬體加速（AMD / NVIDIA / Intel）

桌面版 `v1.4.0` 導入 **ONNX Runtime 1.32.0 Plugin Execution Provider** 架構，Windows x64 版支援 **DXGI 自動顯卡偵測**、**多顯卡指定切換**，以及失敗自動回退 CPU：

| 加速後端 | 支援顯卡 | 安裝方式 | 推薦語音模型 | 說明 |
| --- | --- | --- | --- | --- |
| **WebGPU (DirectX 12)**（內建） | **AMD Radeon**、**NVIDIA GeForce / RTX**、**Intel Arc / Iris Xe / UHD** | **隨版內建免設定**（MSI / Portable ZIP） | **Nano 450M FP32 (GPU)**（約 1.84 GB） | 透過 Dawn + DirectX 12 加速；FP32 可避免 INT8 部分算子回退 CPU。 |
| **Intel OpenVINO™ GPU / NPU** | **Intel Arc / Iris Xe / UHD** 與 **Core Ultra NPU** | 設定頁**一鍵下載**（約 124 MB，內含完整執行庫） | **Nano 450M INT8** 或 **FP32** | 免另裝 OpenVINO SDK，同時支援 INT8 與 FP32。 |
| **NVIDIA CUDA 13 / 12 Plugin EP** | **NVIDIA RTX / GTX** 獨立顯卡 | 設定頁**一鍵下載**（約 146 MB / 292 MB）+ 系統 CUDA Toolkit 與 cuDNN 9 | **Nano 450M FP32 (GPU)** 或 **INT8** | NVIDIA 最高效能路徑；若缺少 cuDNN 9 會自動嘗試 `enable_cudnn=0` 或回退 WebGPU/CPU。 |
| **自動 GPU (`gpu_auto`)** | 全部支援顯卡 | 自動偵測 | 依顯卡自動對應 | 自動優先 CUDA（NVIDIA + 已安裝）→ OpenVINO（Intel + 已安裝）→ WebGPU。 |
| **Apple CoreML** | Apple Silicon M 系列（ANE / GPU） | macOS 內建 | Nano 450M INT8 | 僅限 macOS。 |

> **多顯卡電腦**：可在「模型與設定」的**指定顯卡**選單手動指定獨顯（例如 AMD Radeon 或 NVIDIA RTX），並按下**套用並重新載入目前模型**。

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

### `v1.4.0` / `v1.3.0` / `1.10.0` / `v1.3.0-ios` 體驗優化重點
- **快速開始檢查卡**：主畫面偵測到尚未載入語音模型或尚未安裝 MarianMT 語言包時，直接提供一鍵前往設定的引導。
- **即時語言切換器**：頂部工具列與設定頁皆可秒切介面語系，並同步更新 iOS 子母畫面（PiP）預設提示文字。
- **紀錄與匯出升級**：支援關鍵字搜尋、輸入模式篩選標籤、**全部清空**確認對話框、逐筆複製成功提示（`✓`），以及 `.srt` / `.txt` 雙語字幕匯出。
- **即時動態優化**：新增一鍵**清空字幕**按鈕、雙語複製回饋提示與自動淡出狀態橫幅。
- **桌面版懸浮字幕視窗**：支援寬度預設切換（`精簡` / `加寬` / `超寬`）、自動記憶拖曳位置與一鍵**重置位置**。
- **iOS / iPadOS 操作優化**：新增來源／目標語言**一鍵互換**按鈕、扁長低遮擋 PiP 字幕比例預設，以及 App 內**直接下載 MarianMT 與 Qwen3.5 GGUF 模型**。

> 為確保翻譯品質穩定，LLM 翻譯系統提示詞（system prompt）維持固定，不隨介面語系改變。

---

## 翻譯引擎比較

| 翻譯引擎 | 速度 | 離線運作 | 算力／耗電 | 說明 |
| --- | --- | --- | --- | --- |
| **MarianMT / Bergamot（主力推薦）** | 極快 | 是 | 極低 | 6 層神經機器翻譯，支援直譯與英文樞紐轉譯（`MUL→EN→ZH`、`JA→EN→ZH`、`KO→EN→ZH`）並搭配 OpenCC 繁中轉換。 |
| **Qwen3.5 0.8B / 2B（本機 LLM）** | 中等～偏慢 | 是 | **非常吃算力、記憶體與電量** | 語意最自然精準。iOS / iPadOS 提供**App 內直接下載**（`llama.cpp` + Metal GPU，`0.8B` 約 508 MB / `2B` 約 1.19 GB）；桌面與 Android 支援本機 GGUF / Ollama / llama.cpp。 |
| **混合智慧直譯（Google + 離線備援）** | 快 | 斷線備援 | 極低 | 優先低延遲線上直譯，斷線自動回退至 MarianMT 或 Apple 原生離線翻譯（iOS 18+）。 |
| **Apple 原生離線翻譯（`iOS 18+`）** | 快 | 是 | 低 | 呼叫系統內建 `Translation` 框架免網路翻譯。 |
| **自訂 OpenAI / Ollama / LM Studio API** | 視主機而定 | 選用 | 視主機而定 | 支援任何相容 OpenAI 格式的本機或遠端端點。 |

> **使用建議**：日常即時字幕與長時觀看請優先使用 **MarianMT**；若追求最高語意精準度且裝置記憶體與電力充足，再切換至 **Qwen3.5**。

### 語音辨識模型（Cohere Transcribe 2.0 ONNX）
| 模型版本 | 檔案大小 | 建議裝置 |
| --- | --- | --- |
| **Nano 450M INT8（預設推薦）** | 約 955 MB | 適合 CPU、手機、平板（iPhone / iPad / Android）與一般筆電，低延遲且省記憶體。 |
| **Nano 450M FP32（GPU 加速推薦）** | 約 1.84 GB | 適合 **Windows AMD / NVIDIA / Intel 顯卡**（WebGPU / CUDA），避免 INT8 部分算子回退 CPU。 |
| **Full 2.1B INT8** | 約 2.91 GB | 建議桌面電腦、Apple Silicon Mac，或 12–16 GB RAM 的 iPad Pro（M 系列）。 |

---

## 四大平台安裝教學

### Windows（`v1.4.0`）
1. 前往 [Release v1.4.0](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v1.4.0) 下載 `CohereTranscribe2-1.4.0.msi`（安裝版）或 `CohereTranscribe2-Windows-x64-Portable.zip`（免安裝版）。
2. 因未購買商業程式碼簽章，若 Windows SmartScreen 跳出「Windows 已保護您的電腦」，請點選**其他資訊** → **仍要執行**。
3. 系統音訊擷取採用 **WASAPI Loopback**，免裝額外虛擬音效線材。
4. 於「模型與設定」啟用顯卡加速：
   - **免設定通用顯卡（AMD / NVIDIA / Intel）**：選擇**自動 GPU 加速**或 **WebGPU 通用顯卡**，並下載 **Nano 450M FP32（GPU 加速推薦）**。
   - **Intel Arc / Iris Xe / UHD**：可一鍵下載內建完整執行庫的 **Intel OpenVINO™ 1.9.0** 插件。
   - **NVIDIA RTX / GTX（已裝 CUDA Toolkit）**：可一鍵下載 **CUDA 13 / 12 Plugin EP** 取得最高效能。

### macOS（`v1.4.0`，Apple Silicon `arm64`）
1. 前往 [Release v1.4.0](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v1.4.0) 下載 `CohereTranscribe2-macOS-arm64.dmg`，開啟後將 **CohereTranscribe2.app** 拖入「應用程式」（`/Applications`）。
2. Ad-hoc 簽章版本請先於終端機解除 Gatekeeper 隔離屬性：
   ```bash
   xattr -cr /Applications/CohereTranscribe2.app
   ```
3. 開啟後至「系統設定 → 隱私權與安全性」允許**螢幕與系統音訊錄製**與**麥克風**權限，必要時依提示重開 App。

### Android（`1.10.0`，由原始碼建置）
1. 準備 JDK 17+ 與 Android SDK（`compileSdk 36`）。
2. 執行以下指令建置 `arm64-v8a`（16 KB 頁面大小對齊）Release APK：
   ```bash
   ./gradlew :app:assembleRelease
   ```
   輸出 APK 位於 `app/build/outputs/apk/release/`。
3. 使用 `adb install -r app/build/outputs/apk/release/*.apk` 安裝或傳至手機安裝。
4. 首次開啟請依序授權：
   - **顯示在其他應用程式上層**（懸浮字幕視窗）
   - **螢幕擷取 / MediaProjection**（全系統音訊辨識）
   - **麥克風**與**通知權限**（即時收音與前景服務控制）
   - 建議將電池用量設為**不受限制**，避免背景服務被系統中止。

### iOS / iPadOS（`v1.3.0-ios`）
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
   - **桌面版**：點選開始擷取系統音訊（Windows 使用 WASAPI、macOS 使用 ScreenCaptureKit），字幕會即時顯示於懸浮視窗。
   - **Android**：啟動跨 App 系統音訊並允許螢幕擷取，即可透過懸浮視窗即時顯示雙語字幕。
   - **iOS / iPadOS（`1 → 2 → 3` 步驟，完整版 IPA）**：
     1. 先於「模型與設定」下載並載入 **Nano 450M INT8** 與 **MarianMT** 語言包（或 **Qwen3.5 GGUF**）。
     2. 點擊啟動 **PiP 子母畫面字幕**（可切換扁長比例預設：`1280×104` 超扁長條、`1280×136` 推薦預設、`1080×168` 標準寬條）。
     3. 點擊 App 內**廣播選擇按鈕**（或從控制中心「螢幕錄製」選擇 *CohereBroadcastExtension*），音訊會透過本機 `127.0.0.1:45821` 傳入主 App 即時辨識。
2. **麥克風即時收音模式**
   - 適合面對面會議、外放聲音，或受 **DRM 保護**而無法擷取系統音訊的串流影片（如 Netflix、Disney+、Apple TV+）。
3. **影片／音檔離線轉錄**
   - 匯入本機影音檔（iOS / iPadOS 支援相簿 `PhotosPicker` 與「檔案」App）離線轉錄並產生雙語 `.srt` / `.txt` 字幕。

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
- **為什麼 Qwen3.5 速度比較慢且裝置會發熱？**
  `Qwen3.5 0.8B / 2B` 屬於自迴歸大型語言模型，語意較自然但**非常吃算力、記憶體與電量**。一般即時追劇或開會建議使用 **MarianMT**。
- **側載安裝完後 iPadOS 下載模型一直失敗怎麼辦？**
  請確認安裝／續簽時使用的 **WireGuard VPN** 已於完成後**關閉**。
- **macOS 提示應用程式「已損毀」或無法開啟？**
  請在終端機執行 `xattr -cr /Applications/CohereTranscribe2.app`。
- **iPhone 或 6–8 GB RAM 的 iPad 建議選哪個模型？**
  請優先選擇 **Nano 450M INT8**（約 955 MB）與 **MarianMT**（每包約 110–114 MB），可避免 iOS Jetsam 記憶體不足閃退。
- **開啟 YouTube 的子母畫面會把字幕 PiP 擠掉嗎？**
  iOS / iPadOS 同時僅允許一個系統 PiP 視窗；在 iPadOS 上建議搭配 **Split View / Slide Over / Stage Manager** 並排觀看。

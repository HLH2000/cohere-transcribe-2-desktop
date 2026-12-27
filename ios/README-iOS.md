[English Root README](../README.md) | [繁體中文主說明](../README.zh-TW.md)

# Cohere Transcribe 2.0 — iOS / iPadOS 原生版本（`v1.3.0-ios`）

支援 **iOS 18+ / iPadOS 18+**（通用自適應介面：iPad Split View / Stage Manager 使用側邊欄，iPhone 使用底部標籤列）。

## `v1.3.0-ios` 更新亮點
- **五國語言介面 + 跟隨系統即時切換**：支援 `System / 自動`、`繁體中文 (台灣)`、`English`、`日本語`、`한국어`、`简体中文`，頂部工具列 🌐 選單與設定頁皆可免重啟切換，並同步更新 PiP 子母畫面預設提示文字。
- **體驗優化**：新增快速開始檢查卡、來源／目標語言一鍵互換按鈕、即時動態「清空」按鈕、雙語複製成功回饋（`✓`），以及歷史紀錄「全部清空」確認對話框。
- **App 內直接下載 Qwen3.5 GGUF 與 MarianMT**：免再依賴外部 API，直接在設定頁下載並離線推論。
- **扁長低遮擋 PiP 字幕條**：內建 `1280×104`（超扁長條）、`1280×136`（推薦預設）、`1080×168`（標準寬條）三種比例。

## 功能特色
- **本機離線語音辨識（Cohere Transcribe 2.0）**：採用官方 `Microsoft.ML.OnnxRuntime` 1.23.2（靜態 `onnxruntime.xcframework`），支援 **CPU**、**CoreML (ANE/GPU)** 與 **XNNPACK**，並內建自動回退 CPU。
- **神經網路人聲偵測（Silero VAD v5）**：隨 App 內建 `silero_vad.onnx`，低延遲切片。
- **三模式即時辨識與獨立延遲統計**：
  1. **跨 App 螢幕廣播（ReplayKit Broadcast Upload Extension + PiP 子母畫面字幕）**：延伸模組獨立運作（< 15 MB 記憶體），透過本機迴環 `127.0.0.1:45821` 傳送 16 kHz PCM 音訊給主 App，完全不上傳雲端。
  2. **麥克風即時收音**：低延遲雙語即時字幕，適合面對面對話、外放與 DRM 保護影音。
  3. **影片／音檔離線轉錄**：支援 `PhotosPicker` 相簿影片與「檔案」App 匯入音訊／影片（`AVAssetReader`）。
- **翻譯引擎（MarianMT 主力 + Qwen3.5 離線 LLM）**：
  - **MarianMT 離線神經翻譯（主力推薦 • 極速免網路）**：每包約 110–114 MB，支援英文樞紐多語轉譯與 OpenCC 台灣繁中轉換。
  - **本機 Qwen3.5 離線 LLM（`llama.cpp` + Metal GPU）**：支援直接下載 `Qwen3.5 0.8B`（約 508 MB）與 `Qwen3.5 2B`（約 1.19 GB），或自行匯入 `.gguf`；準確度高但**較吃算力、記憶體與電量**。
  - **混合直譯（Google 線上 + MarianMT / Apple 離線備援）**。
  - **Apple 原生離線翻譯（iOS 18+）**：透過系統 `Translation` 框架免費離線翻譯。
  - **自訂 API**：相容 OpenAI / Ollama / LM Studio。
- **紀錄與匯出**：支援搜尋、輸入模式篩選、複製回饋與一鍵分享 `.srt` / `.txt` 雙語字幕檔。

## 安裝方式

### 方式一：安裝未簽章 `.ipa`（側載）
前往 [Release v1.3.0-ios](https://github.com/HLH2000/cohere-transcribe-2-desktop/releases/tag/v1.3.0-ios) 下載：
- **`CohereTranscribe2-iOS-iPadOS-arm64-unsigned.ipa`（完整版）**：內含 `CohereBroadcastExtension`，支援跨 App 音訊 + PiP 懸浮字幕，建議優先使用。
- **`CohereTranscribe2-iOS-iPadOS-SingleApp-NoExt-unsigned.ipa`（單包相容版）**：不含 Extension，適合不支援延伸模組的安裝方式，或僅使用麥克風／影片檔案模式。

可使用以下工具重簽安裝：
- **Sideloadly**（Windows / macOS，推薦）
- **AltStore / SideStore**（免費 Apple ID 需每 7 天續簽一次），訂閱源網址：
  ```text
  https://raw.githubusercontent.com/HLH2000/cohere-transcribe-2-desktop/main/ios/repo.json
  ```
- **TrollStore / ESign / 付費企業或個人開發者憑證**（可免 7 天續簽）

> **iPadOS 27 本機側載提醒（`a-Shell mini` / `WireGuard` / `siboot`）**：
> - 若安裝或續簽時出現 `127.0.0.1:51820` 連接埠被佔用，請先於多工切換器上滑關閉另一個佔用 WireGuard 的 App（如 SideStore 或 `siboot`）。
> - **完成安裝或續簽後，請關閉 WireGuard VPN**，確保正常網路與模型下載順暢。
> - 免費 Apple ID 需**每 7 天續簽一次**；若更換 Bundle ID，主 App 與 `CohereBroadcastExtension` 必須使用同一個簽章 Team，且 Extension Bundle ID 須以主 App Bundle ID 為前綴（如 `com.yourname.cohere.broadcast`）。本版透過本機 TCP 迴環傳輸 PCM，即使 App Group ID 被側載工具改寫仍可正常運作。

### 方式二：使用 Xcode 自行編譯簽章（macOS）
下載並解壓 `CohereTranscribe2-iOS-iPadOS-Xcode-Source.zip` 後，在終端機執行：
```bash
cd ios
./scripts/setup_xcode.sh
open CohereTranscribeIOS.xcodeproj
```
1. 在 `CohereTranscribeIOS` target 的 **Signing & Capabilities** 選擇你的 Apple ID / Team（可自行修改 Bundle ID）。
2. 在 `CohereBroadcastExtension` target 選擇相同 Team，Bundle ID 設為 `<主App Bundle ID>.broadcast`。
3. 連接 iPhone / iPad（iOS 18+）按下 Run（`Cmd+R`）。

## 跨 App 字幕操作步驟（`1 → 2 → 3`）
1. 在「模型與設定」下載並載入 **Nano 450M INT8** 與 **MarianMT** 語言包（或 **Qwen3.5 GGUF**）。
2. 切到「即時與轉錄」啟動 **PiP 子母畫面字幕**，可選擇 `1280×104` / `1280×136` / `1080×168` 扁長寬條。
3. 點擊**廣播選擇器**（或從控制中心「螢幕錄製」選擇 *CohereBroadcastExtension*），開始播放其他 App 影音即可顯示雙語字幕。

## 模型選擇與記憶體建議
| 模型 | 檔案大小 | 建議裝置 |
| --- | --- | --- |
| **Nano 450M INT8（預設推薦）** | 約 955 MB | 所有支援 iOS 18 的 iPhone 與 iPad，低延遲且不易觸發 Jetsam 記憶體回收。 |
| **Full 2.1B INT8** | 約 2.91 GB | **僅建議 12–16 GB RAM 的 iPad Pro（M 系列）**。6–8 GB RAM 裝置可能因記憶體不足閃退。 |
| **MarianMT 語言包（主力推薦）** | 約 110–114 MB / 包 | 全機型適用，極速低功耗。 |
| **Qwen3.5 0.8B / 2B GGUF** | 約 508 MB / 1.19 GB | 準確度高但較吃算力與電量；`2B` 建議 8 GB+ RAM iPad。 |

## iOS / iPadOS 系統限制說明
- **跨 App 音訊**：iOS 不提供系統級 loopback 錄音，需透過控制中心或 App 內 `RPSystemBroadcastPickerView` 啟動 ReplayKit 螢幕廣播。受 **DRM 保護**（如 Netflix、Disney+、Apple TV+）或**電話通話**的音訊會被 iOS 系統自動靜音，此時請改用「麥克風即時模式」。
- **子母畫面（PiP）懸浮字幕**：使用 `AVPictureInPictureController` + `AVSampleBufferDisplayLayer` 在其他 App 上方顯示雙語字幕。iOS 同一時間僅允許一個 PiP 視窗；在 iPadOS 上若與影片 App 衝突，建議搭配 **Split View / Slide Over / Stage Manager** 並排顯示。
- **背景運作**：開啟跨 App 監聽或麥克風時 App 使用 `audio` 背景模式維持常駐；請勿手動上滑強制關閉主 App。

# Cohere Transcribe 2.0 — iOS / iPadOS 原生版本

支援 **iOS 18+ / iPadOS 18+**（通用自適應介面：iPad Split View / Stage Manager 使用側邊欄，iPhone 使用底部標籤列）。

## 功能特色
- **本機離線語音辨識（Cohere Transcribe 2.0）**：使用官方微軟 `Microsoft.ML.OnnxRuntime` 1.23.2（靜態 `onnxruntime.xcframework`），支援 **CPU**、**CoreML (ANE/GPU)** 與 **XNNPACK**，並內建自動回退 CPU。
- **神經網路人聲偵測（Silero VAD v5）**：隨 App 內建 `silero_vad.onnx`，低延遲切片（與 Android v1.6.0 一致預設值）。
- **三模式即時辨識與獨立延遲統計**：
  1. **跨 App 螢幕廣播（ReplayKit Broadcast Upload Extension + PiP 子母畫面字幕）**：延伸模組獨立運作（< 15 MB 記憶體），透過本機迴環 `127.0.0.1:45821` 傳送 16 kHz PCM 音訊給主 App，完全不上傳雲端。
  2. **麥克風即時收音**：低延遲雙語即時字幕，適合面對面對話、外放與 DRM 保護影音。
  3. **影片／音檔離線轉錄**：支援 `PhotosPicker` 相簿影片與「檔案」App 匯入音訊/影片（`AVAssetReader`）。
- **雙語翻譯與台灣繁中轉換**：
  - **混合直譯（預設）**：Google 線上低延遲直譯，斷線自動回退 Apple 原生離線翻譯。
  - **Apple 原生離線翻譯（iOS 18+）**：透過系統 `Translation` 框架免費離線翻譯。
  - **自訂 API**：相容 OpenAI / Ollama / LM Studio。
  - 內建 OpenCC 雙階段繁中轉換並保護日文漢字。
- **紀錄與匯出**：支援搜尋、複製與一鍵分享 `.srt` / `.txt` 雙語字幕檔。

## 安裝方式

### 方式一：安裝未簽章 `.ipa`（側載）
Release 內的 `CohereTranscribe2-iOS-iPadOS-arm64-unsigned.ipa` 為 CI 在無付費蘋果開發者憑證環境下編譯的 **arm64 未簽章封裝**，可用以下工具重簽後安裝：
- **Sideloadly**（Windows / macOS，推薦）
- **AltStore / SideStore**（免費 Apple ID 需每 7 天自動/手動續簽一次）
- **TrollStore / ESign / 付費企業或個人開發者憑證**（可免 7 天續簽）

> 注意：側載免費 Apple ID 若更換 Bundle Identifier，主 App 與 `CohereBroadcastExtension` 必須使用相同的簽章 Team，且 Extension 的 Bundle ID 必須以主 App Bundle ID 為前綴（例如 `com.yourname.cohere.broadcast`）。本版採用本機 TCP 迴環傳輸 PCM，因此即使 App Group ID 被側載工具改寫仍可正常串流。

### 方式二：使用 Xcode 自行編譯簽章（Mac）
下載並解壓 `CohereTranscribe2-iOS-iPadOS-Xcode-Source.zip` 後，在終端機執行：
```bash
cd ios
./scripts/setup_xcode.sh
open CohereTranscribeIOS.xcodeproj
```
1. 在 `CohereTranscribeIOS` target 的 **Signing & Capabilities** 選擇你的 Apple ID / Team（可自行修改 Bundle ID）。
2. 在 `CohereBroadcastExtension` target 選擇相同 Team，Bundle ID 設為 `<主App Bundle ID>.broadcast`。
3. 連接 iPhone / iPad（iOS 18+）按下 Run (`Cmd+R`)。

## 模型選擇與記憶體建議
| 模型 | 檔案大小 | 建議裝置 |
| --- | --- | --- |
| **Nano 450M INT8（預設推薦）** | ~955 MB | 所有支援 iOS 18 的 iPhone 與 iPad，低延遲且不易觸發系統記憶體回收（Jetsam）。 |
| **Full 2.1B INT8** | ~2.91 GB | **僅建議 12–16 GB RAM 的 iPad Pro（M 系列）**。6–8 GB RAM 裝置可能因記憶體不足閃退。 |

## iOS / iPadOS 系統限制說明
- **跨 App 音訊**：iOS 不提供系統級 loopback 錄音，需透過控制中心或 App 內 `RPSystemBroadcastPickerView` 啟動 ReplayKit 螢幕廣播。受 **DRM 保護**（如 Netflix、Disney+、Apple TV+）或**電話通話**的音訊會被 iOS 系統自動靜音，此時請改用「麥克風即時模式」。
- **子母畫面（PiP）懸浮字幕**：使用 `AVPictureInPictureController` + `AVSampleBufferDisplayLayer` 在其他 App 上方顯示雙語字幕。iOS 同一時間僅允許一個 PiP 視窗；若在 YouTube / 影片 App 開啟系統 PiP，可能會互相取代，在 iPadOS 上建議搭配 **Split View / Slide Over / Stage Manager** 並排顯示。
- **背景運作**：開啟跨 App 監聽或麥克風時 App 使用 `audio` 背景模式維持常駐；請勿手動上滑強制關閉主 App。

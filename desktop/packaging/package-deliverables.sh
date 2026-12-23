#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"
OUT_ROOT="/home/antigravity"
WIN_JAR="$REPO_ROOT/desktop/build/libs/cohere-transcribe-desktop-win-x64.jar"
MAC_JAR="$REPO_ROOT/desktop/build/libs/cohere-transcribe-desktop-macos-arm64.jar"
WIN_EXE="$REPO_ROOT/desktop/native/windows/cohere-win-audio.exe"
MAC_SRC="$REPO_ROOT/desktop/native/macos/CohereMacAudio"
MAC_BUILD_SCRIPT="$REPO_ROOT/desktop/native/macos/build-and-run-macos.sh"

for f in "$WIN_JAR" "$MAC_JAR" "$WIN_EXE" "$MAC_BUILD_SCRIPT"; do
  if [[ ! -f "$f" ]]; then
    echo "ERROR: Missing required build artifact: $f" >&2
    exit 1
  fi
done

STAGE="$(mktemp -d)"
trap 'rm -rf "$STAGE"' EXIT

# --- Package Windows x64 portable kit ---
WIN_STAGE="$STAGE/win/CohereTranscribe2-Windows-x64"
mkdir -p "$WIN_STAGE/native"
cp "$WIN_JAR" "$WIN_STAGE/cohere-transcribe-desktop-win-x64.jar"
cp "$WIN_EXE" "$WIN_STAGE/native/cohere-win-audio.exe"

cat > "$WIN_STAGE/Start-CohereTranscribe.bat" <<'BAT'
@echo off
chcp 65001 >nul
setlocal
cd /d "%~dp0"

where java >nul 2>nul
if errorlevel 1 (
    echo [錯誤] 尚未偵測到 Java 17 以上版本。
    echo 請開啟 PowerShell 或命令提示字元執行以下指令安裝：
    echo   winget install EclipseAdoptium.Temurin.17.JRE
    echo 安裝完成後請重新啟動此啟動檔。
    pause
    exit /b 1
)

for /f "tokens=3" %%v in ('java -version 2^>^&1 ^| findstr /i "version"') do set JAVA_VER=%%~v
set "COHERE_HELPER_PATH=%~dp0native\cohere-win-audio.exe"
echo 正在啟動 Cohere Transcribe 2.0 桌面版 (Java %JAVA_VER%)...
start "" javaw -Xmx4g -Dfile.encoding=UTF-8 -jar "%~dp0cohere-transcribe-desktop-win-x64.jar"
if errorlevel 1 (
    java -Xmx4g -Dfile.encoding=UTF-8 -jar "%~dp0cohere-transcribe-desktop-win-x64.jar"
    pause
)
BAT

cat > "$WIN_STAGE/Start-CohereTranscribe.vbs" <<'VBS'
Set shell = CreateObject("WScript.Shell")
Set fso = CreateObject("Scripting.FileSystemObject")
baseDir = fso.GetParentFolderName(WScript.ScriptFullName)
shell.CurrentDirectory = baseDir
shell.Environment("PROCESS")("COHERE_HELPER_PATH") = baseDir & "\native\cohere-win-audio.exe"
On Error Resume Next
rc = shell.Run("javaw -Xmx4g -Dfile.encoding=UTF-8 -jar """ & baseDir & "\cohere-transcribe-desktop-win-x64.jar""", 0, False)
If Err.Number <> 0 Or rc <> 0 Then
    shell.Run "cmd /c """ & baseDir & "\Start-CohereTranscribe.bat""", 1, False
End If
VBS

cat > "$WIN_STAGE/README-Windows.txt" <<'TXT'
Cohere Transcribe 2.0 桌面版 (Windows x64) v1.0.0
================================================

一、系統需求
1. Windows 10 / 11 (x64)
2. Java 17 或以上版本（若尚未安裝，在 PowerShell 執行：）
   winget install EclipseAdoptium.Temurin.17.JRE

二、啟動方式
1. 完整解壓縮本 ZIP 至任意資料夾（請勿直接在壓縮檔內雙擊）。
2. 雙擊 Start-CohereTranscribe.bat（或 Start-CohereTranscribe.vbs 靜音無黑框啟動）。
3. 首次開啟請至左側「模型與設定」下載：
   - Nano (450M INT8, ~955 MB)：速度最快，適合即時字幕
   - Full (2.1B INT8, ~2.9 GB)：準確率最高，記憶體充裕推薦

三、功能特色
- 全系統音訊輸出內錄：透過內建 native\cohere-win-audio.exe (WASAPI Loopback)，
  免安裝虛擬音效卡即可擷取 YouTube、瀏覽器、遊戲、Zoom/Teams/Discord 等幾乎所有音訊，
  支援熱插拔耳機／藍牙裝置自動重連。
- 影片／音檔解碼：透過 Windows Media Foundation 直接解碼 mp4/m4a/mp3/aac/wma/mov/wav，
  不需另裝 ffmpeg（若要解碼 mkv/webm 可另裝 ffmpeg）。
- 置頂透明懸浮字幕窗：支援滑鼠拖曳、自動淡化微標頭、一鍵切換全系統／麥克風、
  以及滑鼠點擊穿透鎖定（可從主視窗左側「解除穿透鎖定」恢復）。
- 翻譯引擎：預設 Google 智慧直譯 + 台灣繁中 OpenCC（不誤傷日文漢字），
  也支援自訂 API / 本機 Ollama / LM Studio。
- 紀錄與匯出：支援搜尋與匯出雙語 .srt / .txt 字幕檔。

四、常見排解
- Windows SmartScreen 提示未知發行者：點「其他資訊」→「仍要執行」。
- 字幕顯示「無系統內錄訊號」：確認預設播放裝置與「音訊輸出裝置」一致，
  或切換至麥克風收音模式。
TXT

WIN_ZIP="$OUT_ROOT/CohereTranscribe2-Desktop-Windows-x64-v1.0.0.zip"
rm -f "$WIN_ZIP"
(cd "$STAGE/win" && zip -r -9 "$WIN_ZIP" "CohereTranscribe2-Windows-x64" >/dev/null)

# --- Package macOS Apple Silicon (arm64) turnkey kit ---
MAC_STAGE="$STAGE/mac/CohereTranscribe2-macOS-arm64-kit"
mkdir -p "$MAC_STAGE/native/macos"
cp "$MAC_JAR" "$MAC_STAGE/cohere-transcribe-desktop-macos-arm64.jar"
cp -R "$MAC_SRC" "$MAC_STAGE/native/macos/CohereMacAudio"
cp "$MAC_BUILD_SCRIPT" "$MAC_STAGE/build-and-run-macos.sh"
chmod +x "$MAC_STAGE/build-and-run-macos.sh"

cat > "$MAC_STAGE/README-macOS.txt" <<'TXT'
Cohere Transcribe 2.0 桌面版 (macOS Apple Silicon arm64) v1.0.0
================================================================

由於本安裝套件是在 Linux 環境建置，Apple 的 Core Audio Process Tap 擷取模組
需要在你的 Mac 上做一次本機 Swift 編譯並封裝為 .app（約 15～30 秒）。

一、事前需求
1. macOS 13+（建議 macOS 14.2+ 可使用免錄影權限的 Core Audio Process Tap；
   macOS 26+ 另支援 Apple 原生離線 TranslationSession）。
2. Xcode Command Line Tools：
   xcode-select --install
3. Java 17 或以上版本（Homebrew）：
   brew install --cask temurin@17

二、一鍵編譯封裝並啟動
1. 解壓縮本 ZIP 後，在「終端機」切換到此資料夾：
   chmod +x build-and-run-macos.sh
   ./build-and-run-macos.sh
2. 腳本會自動完成：
   - 編譯原生 cohere-mac-audio (Core Audio Process Tap + ScreenCaptureKit fallback + AVAssetReader)
   - 封裝產生 CohereTranscribe2.app（含 NSAudioCaptureUsageDescription 與 NSMicrophoneUsageDescription）
   - 執行本機 ad-hoc 簽章並自動啟動 App

   ※ 之後可直接雙擊 CohereTranscribe2.app 啟動，無需再執行腳本。
   ※ 若僅想封裝不啟動，可執行：./build-and-run-macos.sh --build-only

三、首次系統權限授權
- 首次點擊「啟動即時懸浮字幕（全系統）」時，macOS 會詢問系統音訊錄製權限；
  若系統顯示靜音警告，請至「系統設定 → 隱私權與安全性 → 螢幕與系統音訊錄製」勾選
  Cohere Transcribe 2.0 後重新啟動 App。
- 若使用麥克風模式，請於提示時允許麥克風權限。

四、功能特色
- 免安裝 BlackHole 虛擬音效卡，支援全系統音訊擷取並自動排除自身行程。
- 透過 macOS NSWindow 原生層級設定，懸浮字幕可浮於全螢幕 YouTube / 影片上方且不搶焦點。
- Apple Silicon 支援 CPU 多核心與 CoreML（自動回退保護）。
- 翻譯引擎支援 Google 智慧直譯 + 台灣繁中 OpenCC、自訂 API / Ollama，
  以及 macOS 26+ Apple 原生離線翻譯。
TXT

MAC_ZIP="$OUT_ROOT/CohereTranscribe2-Desktop-macOS-arm64-v1.0.0-kit.zip"
rm -f "$MAC_ZIP"
(cd "$STAGE/mac" && zip -r -9 "$MAC_ZIP" "CohereTranscribe2-macOS-arm64-kit" >/dev/null)

echo "=== Packaged Deliverables ==="
ls -lh "$WIN_ZIP" "$MAC_ZIP"
sha256sum "$WIN_ZIP" "$MAC_ZIP"
unzip -t "$WIN_ZIP" | tail -n 2
unzip -t "$MAC_ZIP" | tail -n 2

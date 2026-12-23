#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
BUILD_ONLY=false
if [[ "${1:-}" == "--build-only" ]]; then
  BUILD_ONLY=true
fi

# Locate Swift helper package (works both inside repo and inside extracted kit ZIP)
if [[ -d "$SCRIPT_DIR/CohereMacAudio" ]]; then
  SWIFT_PKG="$SCRIPT_DIR/CohereMacAudio"
elif [[ -d "$SCRIPT_DIR/native/macos/CohereMacAudio" ]]; then
  SWIFT_PKG="$SCRIPT_DIR/native/macos/CohereMacAudio"
else
  echo "錯誤：找不到 CohereMacAudio Swift 套件目錄。" >&2
  exit 1
fi

# Locate macOS arm64 fat JAR
JAR_PATH=""
for candidate in \
  "$SCRIPT_DIR/cohere-transcribe-desktop-macos-arm64.jar" \
  "$SCRIPT_DIR/../../build/libs/cohere-transcribe-desktop-macos-arm64.jar"; do
  if [[ -f "$candidate" ]]; then
    JAR_PATH="$(cd "$(dirname "$candidate")" && pwd)/$(basename "$candidate")"
    break
  fi
done

if [[ -z "$JAR_PATH" ]]; then
  echo "錯誤：找不到 cohere-transcribe-desktop-macos-arm64.jar。" >&2
  exit 1
fi

if [[ "$(uname -s)" != "Darwin" ]]; then
  echo "錯誤：此腳本必須在 macOS（建議 Apple Silicon）上執行。" >&2
  exit 1
fi

if ! command -v swift >/dev/null 2>&1; then
  echo "錯誤：尚未安裝 Xcode Command Line Tools。請先執行：xcode-select --install" >&2
  exit 1
fi

if ! command -v java >/dev/null 2>&1; then
  echo "錯誤：尚未安裝 Java 17+。建議安裝：brew install --cask temurin@17" >&2
  exit 1
fi

echo "[1/3] 編譯原生 macOS 音訊擷取工具 (Core Audio Process Tap + AVAssetReader)..."
(
  cd "$SWIFT_PKG"
  swift build -c release \
    -Xlinker -sectcreate -Xlinker __TEXT -Xlinker __info_plist -Xlinker "$SWIFT_PKG/Info.plist"
)
HELPER_BIN="$SWIFT_PKG/.build/release/cohere-mac-audio"
if [[ ! -x "$HELPER_BIN" ]]; then
  echo "錯誤：swift build 未產生 $HELPER_BIN" >&2
  exit 1
fi

APP_DIR="$SCRIPT_DIR/CohereTranscribe2.app"
echo "[2/3] 建立 $APP_DIR ..."
rm -rf "$APP_DIR"
mkdir -p "$APP_DIR/Contents/MacOS" "$APP_DIR/Contents/Resources/native"

cp "$JAR_PATH" "$APP_DIR/Contents/Resources/cohere-transcribe-desktop-macos-arm64.jar"
cp "$HELPER_BIN" "$APP_DIR/Contents/Resources/native/cohere-mac-audio"
chmod +x "$APP_DIR/Contents/Resources/native/cohere-mac-audio"

cat > "$APP_DIR/Contents/Info.plist" <<'PLIST'
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
    <key>CFBundleExecutable</key>
    <string>CohereTranscribe2</string>
    <key>CFBundleIdentifier</key>
    <string>com.cohere.transcribe.desktop</string>
    <key>CFBundleName</key>
    <string>Cohere Transcribe 2.0</string>
    <key>CFBundleDisplayName</key>
    <string>Cohere Transcribe 2.0</string>
    <key>CFBundlePackageType</key>
    <string>APPL</string>
    <key>CFBundleShortVersionString</key>
    <string>1.0.0</string>
    <key>CFBundleVersion</key>
    <string>1</string>
    <key>LSMinimumSystemVersion</key>
    <string>13.0</string>
    <key>NSHighResolutionCapable</key>
    <true/>
    <key>NSAudioCaptureUsageDescription</key>
    <string>需要系統音訊錄製權限以擷取正在播放的影音與應用程式音訊，產生即時雙語翻譯字幕。</string>
    <key>NSMicrophoneUsageDescription</key>
    <string>需要麥克風權限以進行即時語音辨識與翻譯。</string>
</dict>
</plist>
PLIST

cat > "$APP_DIR/Contents/MacOS/CohereTranscribe2" <<'LAUNCHER'
#!/usr/bin/env bash
set -euo pipefail
CONTENTS_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
RES_DIR="$CONTENTS_DIR/Resources"
export COHERE_HELPER_PATH="$RES_DIR/native/cohere-mac-audio"
JAVA_BIN="$(command -v java || true)"
if [[ -z "$JAVA_BIN" && -x "/opt/homebrew/opt/openjdk@17/bin/java" ]]; then
  JAVA_BIN="/opt/homebrew/opt/openjdk@17/bin/java"
fi
if [[ -z "$JAVA_BIN" && -x "/usr/local/opt/openjdk@17/bin/java" ]]; then
  JAVA_BIN="/usr/local/opt/openjdk@17/bin/java"
fi
if [[ -z "$JAVA_BIN" ]]; then
  osascript -e 'display dialog "尚未偵測到 Java 17+，請在終端機執行：brew install --cask temurin@17" buttons {"好"} default button 1'
  exit 1
fi
exec "$JAVA_BIN" -Xmx4g -Dfile.encoding=UTF-8 \
  -Dapple.awt.application.name="Cohere Transcribe 2.0" \
  -jar "$RES_DIR/cohere-transcribe-desktop-macos-arm64.jar"
LAUNCHER
chmod +x "$APP_DIR/Contents/MacOS/CohereTranscribe2"

echo "[3/3] 本機 ad-hoc 簽章..."
codesign --force --deep --sign - "$APP_DIR"

echo "完成！已產生：$APP_DIR"
if [[ "$BUILD_ONLY" == "false" ]]; then
  echo "正在啟動 Cohere Transcribe 2.0 ..."
  open "$APP_DIR"
fi

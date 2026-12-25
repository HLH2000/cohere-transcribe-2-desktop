#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
IOS_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"

"$SCRIPT_DIR/stage_resources.sh"
"$SCRIPT_DIR/fetch_onnxruntime.sh"
"$SCRIPT_DIR/fetch_llama.sh"

if ! command -v xcodegen >/dev/null 2>&1; then
  if command -v brew >/dev/null 2>&1; then
    echo "[setup_xcode] Installing xcodegen via Homebrew..."
    brew install xcodegen
  else
    echo "ERROR: xcodegen is not installed. Install it via: brew install xcodegen" >&2
    exit 1
  fi
fi

cd "$IOS_DIR"
xcodegen generate

echo ""
echo "================================================================"
echo "Cohere Transcribe 2.0 iOS / iPadOS Xcode project generated!"
echo "Open: $IOS_DIR/CohereTranscribeIOS.xcodeproj"
echo ""
echo "Personal Signing Steps:"
echo "  1. Select target 'CohereTranscribeIOS' -> Signing & Capabilities"
echo "     -> Choose your Apple ID / Team and adjust Bundle Identifier if needed."
echo "  2. Select target 'CohereBroadcastExtension' -> Signing & Capabilities"
echo "     -> Choose the same Team and use '<app-bundle-id>.broadcast'."
echo "  3. Select your iPhone / iPad (iOS 18+) and press Run (Cmd+R)."
echo "================================================================"

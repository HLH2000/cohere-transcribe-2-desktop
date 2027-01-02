#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
IOS_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
REPO_ROOT="$(cd "$IOS_DIR/.." && pwd)"

VAD_SRC="$REPO_ROOT/app/src/main/assets/vad/silero_vad.onnx"
VAD_DST_DIR="$IOS_DIR/Resources/vad"
OPENCC_SRC_DIR="$REPO_ROOT/app/src/main/assets/opencc"
OPENCC_DST_DIR="$IOS_DIR/Resources/opencc"

mkdir -p "$VAD_DST_DIR" "$OPENCC_DST_DIR"

if [ -f "$VAD_SRC" ]; then
  cp -f "$VAD_SRC" "$VAD_DST_DIR/silero_vad.onnx"
elif [ ! -f "$VAD_DST_DIR/silero_vad.onnx" ]; then
  echo "ERROR: Missing silero_vad.onnx at both $VAD_SRC and $VAD_DST_DIR/silero_vad.onnx" >&2
  exit 1
fi

FIRERED_SRC="$REPO_ROOT/app/src/main/assets/vad/firered_vad.onnx"
if [ -f "$FIRERED_SRC" ]; then
  cp -f "$FIRERED_SRC" "$VAD_DST_DIR/firered_vad.onnx"
elif [ ! -f "$VAD_DST_DIR/firered_vad.onnx" ]; then
  echo "ERROR: Missing firered_vad.onnx at both $FIRERED_SRC and $VAD_DST_DIR/firered_vad.onnx" >&2
  exit 1
fi

for f in STCharacters.txt STPhrases.txt TWVariants.txt TWPhrases.txt; do
  if [ -f "$OPENCC_SRC_DIR/$f" ]; then
    cp -f "$OPENCC_SRC_DIR/$f" "$OPENCC_DST_DIR/$f"
  elif [ ! -f "$OPENCC_DST_DIR/$f" ]; then
    echo "ERROR: Missing OpenCC dictionary $f" >&2
    exit 1
  fi
done

echo "[stage_resources] Staged Silero VAD v5, FireRedVAD, and OpenCC dictionaries into $IOS_DIR/Resources/"
ls -lh "$VAD_DST_DIR/silero_vad.onnx" "$VAD_DST_DIR/firered_vad.onnx" "$OPENCC_DST_DIR"

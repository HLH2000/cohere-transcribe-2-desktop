#!/usr/bin/env bash
set -euo pipefail

LLAMA_BUILD="${LLAMA_BUILD:-b13373}"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
IOS_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
VENDOR_DIR="$IOS_DIR/Vendor"
XCFRAMEWORK_DIR="$VENDOR_DIR/llama.xcframework"
HEADERS_DIR="$VENDOR_DIR/llama-headers"
STAMP_FILE="$VENDOR_DIR/.llama_version"

if [ -d "$XCFRAMEWORK_DIR" ] && [ -f "$HEADERS_DIR/llama.h" ] && [ -f "$STAMP_FILE" ] && [ "$(cat "$STAMP_FILE")" = "$LLAMA_BUILD" ]; then
  echo "[fetch_llama] llama.cpp ${LLAMA_BUILD} XCFramework already prepared at $XCFRAMEWORK_DIR"
  exit 0
fi

mkdir -p "$VENDOR_DIR"
TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

ZIP_URL="https://github.com/ggml-org/llama.cpp/releases/download/${LLAMA_BUILD}/llama-${LLAMA_BUILD}-xcframework.zip"
echo "[fetch_llama] Downloading official llama.cpp ${LLAMA_BUILD} XCFramework..."
curl -fL --retry 3 --retry-delay 2 -o "$TMP_DIR/llama-xcframework.zip" "$ZIP_URL"

rm -rf "$XCFRAMEWORK_DIR" "$HEADERS_DIR"
unzip -q -o "$TMP_DIR/llama-xcframework.zip" -d "$TMP_DIR/extracted"

FOUND_XCF="$(find "$TMP_DIR/extracted" -maxdepth 4 -type d -name 'llama.xcframework' | head -n 1 || true)"
if [ -z "$FOUND_XCF" ]; then
  echo "ERROR: Extracted archive did not contain llama.xcframework" >&2
  find "$TMP_DIR/extracted" -maxdepth 3 >&2
  exit 1
fi

mv "$FOUND_XCF" "$XCFRAMEWORK_DIR"

if [ ! -d "$XCFRAMEWORK_DIR/ios-arm64" ]; then
  echo "ERROR: Missing ios-arm64 slice in llama.xcframework" >&2
  ls -la "$XCFRAMEWORK_DIR" >&2
  exit 1
fi

SIM_SLICE="$(find "$XCFRAMEWORK_DIR" -maxdepth 1 -type d -name 'ios-*simulator*' | head -n 1 || true)"
if [ -z "$SIM_SLICE" ]; then
  echo "ERROR: Missing iOS Simulator slice in llama.xcframework" >&2
  ls -la "$XCFRAMEWORK_DIR" >&2
  exit 1
fi

mkdir -p "$HEADERS_DIR"
HEADER_SRC=""
for candidate in \
  "$XCFRAMEWORK_DIR/ios-arm64/llama.framework/Headers" \
  "$XCFRAMEWORK_DIR/ios-arm64/Headers" \
  "$XCFRAMEWORK_DIR/Headers"; do
  if [ -f "$candidate/llama.h" ]; then
    HEADER_SRC="$candidate"
    break
  fi
done

if [ -z "$HEADER_SRC" ]; then
  FOUND_H="$(find "$XCFRAMEWORK_DIR" -name 'llama.h' | head -n 1 || true)"
  if [ -n "$FOUND_H" ]; then
    HEADER_SRC="$(dirname "$FOUND_H")"
  fi
fi

if [ -z "$HEADER_SRC" ]; then
  echo "ERROR: Could not locate llama.h inside $XCFRAMEWORK_DIR" >&2
  exit 1
fi

cp -R "$HEADER_SRC/." "$HEADERS_DIR/"
echo "$LLAMA_BUILD" > "$STAMP_FILE"

echo "[fetch_llama] Ready: llama.cpp ${LLAMA_BUILD}"
echo "  XCFramework: $XCFRAMEWORK_DIR"
echo "  Headers:     $HEADERS_DIR"
file "$XCFRAMEWORK_DIR/ios-arm64/llama.framework/llama" || true
ls -la "$HEADERS_DIR" | head -n 30

#!/usr/bin/env bash
set -euo pipefail

LLAMA_BUILD="${LLAMA_BUILD:-b13373}"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
IOS_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
VENDOR_DIR="$IOS_DIR/Vendor"
XCFRAMEWORK_DIR="$VENDOR_DIR/llama.xcframework"
IPHONEOS_DIR="$VENDOR_DIR/iphoneos"
HEADERS_DIR="$VENDOR_DIR/llama-headers"
STAMP_FILE="$VENDOR_DIR/.llama_version"

if [ -d "$IPHONEOS_DIR/llama.framework" ] && [ -f "$HEADERS_DIR/llama.h" ] && [ -f "$STAMP_FILE" ] && [ "$(cat "$STAMP_FILE")" = "$LLAMA_BUILD" ]; then
  echo "[fetch_llama] llama.cpp ${LLAMA_BUILD} iOS framework already prepared at $IPHONEOS_DIR/llama.framework"
  exit 0
fi

mkdir -p "$VENDOR_DIR"
TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

ZIP_URL="https://github.com/ggml-org/llama.cpp/releases/download/${LLAMA_BUILD}/llama-${LLAMA_BUILD}-xcframework.zip"
echo "[fetch_llama] Downloading official llama.cpp ${LLAMA_BUILD} XCFramework..."
curl -fL --retry 3 --retry-delay 2 -o "$TMP_DIR/llama-xcframework.zip" "$ZIP_URL"

rm -rf "$XCFRAMEWORK_DIR" "$IPHONEOS_DIR" "$HEADERS_DIR"
unzip -q -o "$TMP_DIR/llama-xcframework.zip" -d "$TMP_DIR/extracted"

FOUND_XCF="$(find "$TMP_DIR/extracted" -maxdepth 4 -type d -name 'llama.xcframework' | head -n 1 || true)"
if [ -z "$FOUND_XCF" ]; then
  echo "ERROR: Extracted archive did not contain llama.xcframework" >&2
  find "$TMP_DIR/extracted" -maxdepth 3 >&2
  exit 1
fi

if [ ! -d "$FOUND_XCF/ios-arm64/llama.framework" ]; then
  echo "ERROR: Missing ios-arm64/llama.framework inside llama.xcframework" >&2
  ls -la "$FOUND_XCF" >&2
  exit 1
fi

mkdir -p "$IPHONEOS_DIR" "$HEADERS_DIR"
cp -R "$FOUND_XCF/ios-arm64/llama.framework" "$IPHONEOS_DIR/llama.framework"

HEADER_SRC=""
for candidate in \
  "$IPHONEOS_DIR/llama.framework/Headers" \
  "$FOUND_XCF/ios-arm64/Headers" \
  "$FOUND_XCF/Headers"; do
  if [ -f "$candidate/llama.h" ]; then
    HEADER_SRC="$candidate"
    break
  fi
done

if [ -z "$HEADER_SRC" ]; then
  FOUND_H="$(find "$FOUND_XCF" -name 'llama.h' | head -n 1 || true)"
  if [ -n "$FOUND_H" ]; then
    HEADER_SRC="$(dirname "$FOUND_H")"
  fi
fi

if [ -z "$HEADER_SRC" ]; then
  echo "ERROR: Could not locate llama.h inside $FOUND_XCF" >&2
  exit 1
fi

cp -R "$HEADER_SRC/." "$HEADERS_DIR/"
echo "$LLAMA_BUILD" > "$STAMP_FILE"

echo "[fetch_llama] Ready: llama.cpp ${LLAMA_BUILD}"
echo "  Device Framework: $IPHONEOS_DIR/llama.framework"
echo "  Headers:          $HEADERS_DIR"
file "$IPHONEOS_DIR/llama.framework/llama" || true
ls -la "$HEADERS_DIR" | head -n 30

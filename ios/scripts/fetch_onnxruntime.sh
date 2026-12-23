#!/usr/bin/env bash
set -euo pipefail

ORT_VERSION="${ORT_VERSION:-1.23.2}"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
IOS_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
VENDOR_DIR="$IOS_DIR/Vendor"
XCFRAMEWORK_DIR="$VENDOR_DIR/onnxruntime.xcframework"
HEADERS_DIR="$VENDOR_DIR/onnxruntime-headers"
STAMP_FILE="$VENDOR_DIR/.ort_version"

if [ -d "$XCFRAMEWORK_DIR" ] && [ -f "$HEADERS_DIR/onnxruntime_c_api.h" ] && [ -f "$STAMP_FILE" ] && [ "$(cat "$STAMP_FILE")" = "$ORT_VERSION" ]; then
  echo "[fetch_onnxruntime] ONNX Runtime $ORT_VERSION already prepared at $XCFRAMEWORK_DIR"
  exit 0
fi

mkdir -p "$VENDOR_DIR"
TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

NUPKG_URL="https://api.nuget.org/v3-flatcontainer/microsoft.ml.onnxruntime/${ORT_VERSION}/microsoft.ml.onnxruntime.${ORT_VERSION}.nupkg"
echo "[fetch_onnxruntime] Downloading Microsoft.ML.OnnxRuntime ${ORT_VERSION} from NuGet..."
curl -fL --retry 3 --retry-delay 2 -o "$TMP_DIR/ort.nupkg" "$NUPKG_URL"

echo "[fetch_onnxruntime] Extracting runtimes/ios/native/onnxruntime.xcframework.zip..."
unzip -q -o "$TMP_DIR/ort.nupkg" "runtimes/ios/native/onnxruntime.xcframework.zip" -d "$TMP_DIR"

XCF_ZIP="$TMP_DIR/runtimes/ios/native/onnxruntime.xcframework.zip"
if [ ! -f "$XCF_ZIP" ]; then
  echo "ERROR: Missing runtimes/ios/native/onnxruntime.xcframework.zip inside NuGet package" >&2
  exit 1
fi

rm -rf "$XCFRAMEWORK_DIR" "$HEADERS_DIR"
unzip -q -o "$XCF_ZIP" -d "$TMP_DIR/xcf"

if [ ! -d "$TMP_DIR/xcf/onnxruntime.xcframework" ]; then
  echo "ERROR: Extracted archive did not contain onnxruntime.xcframework" >&2
  exit 1
fi

mv "$TMP_DIR/xcf/onnxruntime.xcframework" "$XCFRAMEWORK_DIR"

# Verify required slices
if [ ! -d "$XCFRAMEWORK_DIR/ios-arm64" ]; then
  echo "ERROR: Missing ios-arm64 slice in onnxruntime.xcframework" >&2
  ls -la "$XCFRAMEWORK_DIR" >&2
  exit 1
fi
SIM_SLICE="$(find "$XCFRAMEWORK_DIR" -maxdepth 1 -type d -name 'ios-*simulator*' | head -n 1 || true)"
if [ -z "$SIM_SLICE" ]; then
  echo "ERROR: Missing iOS Simulator slice in onnxruntime.xcframework" >&2
  ls -la "$XCFRAMEWORK_DIR" >&2
  exit 1
fi

# Mirror headers into a flat predictable directory for HEADER_SEARCH_PATHS
mkdir -p "$HEADERS_DIR"
HEADER_SRC=""
for candidate in \
  "$XCFRAMEWORK_DIR/ios-arm64/onnxruntime.framework/Headers" \
  "$XCFRAMEWORK_DIR/ios-arm64/Headers" \
  "$XCFRAMEWORK_DIR/Headers"; do
  if [ -f "$candidate/onnxruntime_c_api.h" ]; then
    HEADER_SRC="$candidate"
    break
  fi
done

if [ -z "$HEADER_SRC" ]; then
  FOUND="$(find "$XCFRAMEWORK_DIR" -name 'onnxruntime_c_api.h' | head -n 1 || true)"
  if [ -n "$FOUND" ]; then
    HEADER_SRC="$(dirname "$FOUND")"
  fi
fi

if [ -z "$HEADER_SRC" ]; then
  echo "ERROR: Could not locate onnxruntime_c_api.h inside $XCFRAMEWORK_DIR" >&2
  exit 1
fi

cp -R "$HEADER_SRC/." "$HEADERS_DIR/"
echo "$ORT_VERSION" > "$STAMP_FILE"

echo "[fetch_onnxruntime] Ready: ORT $ORT_VERSION"
echo "  XCFramework: $XCFRAMEWORK_DIR"
echo "  Headers:     $HEADERS_DIR"
ls -la "$HEADERS_DIR" | head -n 30

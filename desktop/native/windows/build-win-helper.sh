#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SRC="$SCRIPT_DIR/cohere_win_audio.cpp"
OUT="$SCRIPT_DIR/cohere-win-audio.exe"

if ! command -v x86_64-w64-mingw32-g++ >/dev/null 2>&1; then
  echo "ERROR: x86_64-w64-mingw32-g++ not found. Install mingw-w64 first." >&2
  exit 1
fi

x86_64-w64-mingw32-g++ \
  -O2 -std=c++17 -Wall -Wextra -DUNICODE -D_UNICODE \
  "$SRC" -o "$OUT" \
  -static -static-libgcc -static-libstdc++ \
  -lole32 -lavrt -lmfplat -lmfreadwrite -lmfuuid -luuid -lksuser -ldxgi -lshell32 -lwinmm

echo "Built $OUT"
file "$OUT"
echo "Dynamic DLL imports:"
x86_64-w64-mingw32-objdump -p "$OUT" | grep "DLL Name"

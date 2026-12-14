#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
DEXADAPT_DIR="${DEXADAPT_DIR:-../dexadapt}"
if [[ -f "$DEXADAPT_DIR/scripts/build-dexkit.py" ]]; then
  PYTHON=$(command -v python3 || command -v python || true)
  [[ -n "$PYTHON" ]] || { echo "错误：未找到 python3 或 python" >&2; exit 1; }
  "$PYTHON" "$DEXADAPT_DIR/scripts/build-dexkit.py"
elif [[ -f "$DEXADAPT_DIR/scripts/build-dexkit-desktop.sh" ]]; then
  bash "$DEXADAPT_DIR/scripts/build-dexkit-desktop.sh"
else
  echo "错误：未找到 $DEXADAPT_DIR/scripts/build-dexkit.py 或 build-dexkit-desktop.sh" >&2
  exit 1
fi

#!/usr/bin/env bash
# ClearKit v2.8.0 真机功能与 120Hz 性能验收脚本（CK28-13 & CK28-14，B2-P1-05/06 加固版）
# 用法：
#   bash scripts/verify_device.sh --functional [--serial <device-serial>]
#   bash scripts/verify_device.sh --performance [--serial <device-serial>] [--min-samples 600]
#   bash scripts/verify_device.sh --all [--serial <device-serial>]
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

MODE="all"
SERIAL="${ANDROID_SERIAL:-}"
MIN_SAMPLES="600"
REPORT_BASE_DIR="$ROOT_DIR/catalog/build/reports/device-metrics"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --functional) MODE="functional"; shift ;;
    --performance) MODE="performance"; shift ;;
    --all) MODE="all"; shift ;;
    --serial) SERIAL="$2"; shift 2 ;;
    --min-samples) MIN_SAMPLES="$2"; shift 2 ;;
    *) echo "未知参数：$1" >&2; exit 2 ;;
  esac
done

if ! command -v adb >/dev/null 2>&1; then
  echo "✗ 未找到 adb 命令，请确认 Android platform-tools 在 PATH 中" >&2
  exit 1
fi

if [[ -z "$SERIAL" ]]; then
  DEVICES=($(adb devices | awk 'NR>1 && $2=="device" {print $1}'))
  if [[ ${#DEVICES[@]} -eq 0 ]]; then
    echo "✗ 未检测到任何在线 Android 设备（adb devices 为空）" >&2
    exit 1
  fi
  if [[ ${#DEVICES[@]} -gt 1 ]]; then
    echo "✗ 检测到多台设备 (${DEVICES[*]})，请通过 --serial 或 ANDROID_SERIAL 指定目标设备序列号以防能力错配" >&2
    exit 1
  fi
  SERIAL="${DEVICES[0]}"
fi

export ANDROID_SERIAL="$SERIAL"
echo "==> [真机目标] ANDROID_SERIAL=$ANDROID_SERIAL"
adb -s "$ANDROID_SERIAL" devices -l | grep -F "$ANDROID_SERIAL" || true

GRADLE="./gradlew"
PYTHON="python3"
if [[ "${OS:-}" == "Windows_NT" ]]; then
  GRADLE="./gradlew.bat"
  if ! command -v python3 >/dev/null 2>&1 && command -v python >/dev/null 2>&1; then
    PYTHON="python"
  fi
fi

run_functional() {
  echo "==> [门禁 E] 构建并执行 Debug 真机功能 androidTest（显式排除 catalog.perf）"
  "$GRADLE" :catalog:assembleDebug :catalog:assembleDebugAndroidTest :catalog:connectedDebugAndroidTest \
    -Pandroid.testInstrumentationRunnerArguments.notPackage=io.github.wzgrx.clearkit.catalog.perf \
    --no-daemon --no-watch-fs --console=plain
}

run_performance() {
  echo "==> [门禁 F] 构建并执行 Perf R8 真机 120Hz FrameMetrics 与重组审计"
  local run_id="perf-$(date +%Y%m%d-%H%M%S)-$$"
  local run_report_dir="$REPORT_BASE_DIR/$run_id"
  local remote_dir="/data/local/tmp/clearkit-device-metrics/$run_id"

  # B2-P1-05：每次运行使用唯一 runId 目录，并在测试前清理旧目录，绝不复用历史报告
  rm -rf "$run_report_dir"
  mkdir -p "$run_report_dir"
  adb -s "$ANDROID_SERIAL" shell "rm -rf '$remote_dir'"
  # MIUI/HyperOS 非 debuggable perf 包后台拉起测试 Activity 需要允许 10021（不影响非 MIUI 设备）
  adb -s "$ANDROID_SERIAL" shell "appops set io.github.wzgrx.clearkit.catalog 10021 allow 2>/dev/null || true"

  "$GRADLE" -Pclearkit.androidTestBuildType=perf \
    :catalog:assemblePerf :catalog:assemblePerfAndroidTest :catalog:connectedPerfAndroidTest \
    -Pandroid.testInstrumentationRunnerArguments.package=io.github.wzgrx.clearkit.catalog.perf \
    -Pandroid.testInstrumentationRunnerArguments.clearkitRunId="$run_id" \
    -Pandroid.testInstrumentationRunnerArguments.clearkitMinSamples="$MIN_SAMPLES" \
    --no-daemon --no-watch-fs --console=plain

  echo "==> [拉取真机性能证据] runId=$run_id"
  local required_files=(
    "device-info.json"
    "display-mode.json"
    "frame-metrics-raw.json"
    "frame-metrics-summary.json"
    "compose-recomposition.json"
    "window-lifecycle.log"
  )
  for f in "${required_files[@]}"; do
    if ! adb -s "$ANDROID_SERIAL" pull "$remote_dir/$f" "$run_report_dir/$f"; then
      echo "✗ 拉取真机性能证据失败（拒绝复用旧报告）：$remote_dir/$f" >&2
      exit 1
    fi
    if [[ ! -s "$run_report_dir/$f" ]]; then
      echo "✗ 拉取的真机性能证据为空：$run_report_dir/$f" >&2
      exit 1
    fi
  done

  "$PYTHON" tools/check_device_metrics.py \
    --input "$run_report_dir" \
    --min-samples "$MIN_SAMPLES" \
    --expected-run-id "$run_id"
}

case "$MODE" in
  functional) run_functional ;;
  performance) run_performance ;;
  all)
    run_functional
    run_performance
    ;;
esac

echo "✓ ClearKit 真机验证完成（mode=$MODE, serial=$ANDROID_SERIAL）"

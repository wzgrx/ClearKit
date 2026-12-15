#!/usr/bin/env bash
# ClearKit 仓库统一本地门禁：
#   bash scripts/verify.sh          # Python 工具/API/文档门禁 + :clearkit-ui / :clearkit-view / :catalog 单测、视觉回归、Release Lint(0 问题) 与 MavenLocal 发布
#   bash scripts/verify.sh --full   # 额外执行 AGENTS.md 规定的完整流程：生成临时模块 -> git init -> 跑完生成项目 verify.sh -> 验证 guard.sh 拦截 -> 清理临时目录
set -euo pipefail

REPO="$(cd "$(dirname "$0")/.." && pwd)"
cd "$REPO"

FULL=false
for arg in "$@"; do
  case "$arg" in
    --full) FULL=true ;;
    *) echo "未知参数：$arg（支持 --full）" >&2; exit 2 ;;
  esac
done

PYTHON=""
for cand in python3 python; do
  if command -v "$cand" >/dev/null 2>&1 && "$cand" -c 'import sys; raise SystemExit(0 if sys.version_info >= (3, 9) else 1)' >/dev/null 2>&1; then
    PYTHON="$cand"
    break
  fi
done
if [[ -z "$PYTHON" ]]; then
  echo "错误：未找到可用的 Python 3（已尝试 python3 与 python）" >&2
  exit 1
fi

echo "==> [1/3] 运行 Python 工具单测、公开 API 守护、文档死链与 Pure View 三零源码校验"
"$PYTHON" -m unittest discover -s "$REPO/tests" -v
"$PYTHON" "$REPO/tools/check_api.py"
"$PYTHON" "$REPO/tools/check_docs.py"
"$PYTHON" "$REPO/tools/check_view_boundary.py"

if [[ -z "${ANDROID_HOME:-}" ]]; then
  if [[ -n "${ANDROID_SDK_ROOT:-}" && -d "$ANDROID_SDK_ROOT" ]]; then
    ANDROID_HOME="$ANDROID_SDK_ROOT"
  elif [[ -d "$HOME/Android/Sdk" ]]; then
    ANDROID_HOME="$HOME/Android/Sdk"
  elif [[ -n "${LOCALAPPDATA:-}" && -d "$LOCALAPPDATA/Android/Sdk" ]]; then
    ANDROID_HOME="$LOCALAPPDATA/Android/Sdk"
  elif [[ -d "$HOME/Library/Android/sdk" ]]; then
    ANDROID_HOME="$HOME/Library/Android/sdk"
  else
    ANDROID_HOME="$HOME/Android/Sdk"
  fi
fi
export ANDROID_HOME
if [[ ! -d "$ANDROID_HOME" ]]; then
  echo "错误：未找到 ANDROID_HOME ($ANDROID_HOME)" >&2
  exit 1
fi

TEMP_ROOT=""
cleanup() {
  if [[ -n "$TEMP_ROOT" && -d "$TEMP_ROOT" ]]; then
    rm -rf "$TEMP_ROOT"
  fi
}
trap cleanup EXIT

echo "==> [2/3] 构建、单测、视觉渲染回归、Release Lint、Compose 稳定性与二进制 ABI 守卫及 Maven Local 发布"
"$REPO/gradlew" --console=plain \
  :clearkit-ui:testDebugUnitTest \
  :clearkit-view:testDebugUnitTest \
  :catalog:testDebugUnitTest \
  :clearkit-ui:lintRelease \
  :clearkit-view:lintRelease \
  :catalog:lintRelease \
  :catalog:assembleRelease \
  verifyComposeStability \
  checkBinaryAbi \
  publishToMavenLocal

"$PYTHON" "$REPO/tools/check_compose_stability.py"
"$PYTHON" "$REPO/tools/check_view_boundary.py" --require-aar

lint_issues=0
for mod in "$REPO/ui/compose" "$REPO/ui/view" "$REPO/catalog"; do
  xml="$mod/build/reports/lint-results-release.xml"
  if [[ ! -f "$xml" ]]; then
    echo "错误：未找到 Lint 报告 $xml" >&2
    exit 1
  fi
  n=$(grep -cE '<issue([[:space:]]|$)' "$xml" || true)
  if [[ "$n" -gt 0 ]]; then
    lint_issues=$((lint_issues + n))
    echo "Lint 问题（$mod）：" >&2
    "$PYTHON" - "$xml" <<'PY' >&2
import sys, xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
for issue in root.findall(".//issue"):
    iid = issue.attrib.get("id", "")
    loc = issue.find("location")
    f = loc.attrib.get("file", "") if loc is not None else ""
    ln = loc.attrib.get("line", "") if loc is not None else ""
    print(f'id="{iid}" file="{f}" line="{ln}"')
PY
  fi
done
if [[ "$lint_issues" -gt 0 ]]; then
  echo "错误：ClearKit 存在 $lint_issues 个 Release Lint 问题" >&2
  exit 1
fi
echo "✓ :clearkit-ui / :clearkit-view / :catalog 单测、视觉回归、Release Lint（0 问题）与 MavenLocal 全部通过"

if $FULL; then
  PARENT="$(dirname "$REPO")"
  DEXADAPT_PATH="${DEXADAPT_DIR:-$PARENT/dexadapt}"
  if [[ ! -d "$DEXADAPT_PATH" ]]; then
    echo "错误：--full 需要与 ClearKit 并排存在 $PARENT/dexadapt（或通过 DEXADAPT_DIR 指定）" >&2
    exit 1
  fi
  to_host_path() {
    if command -v cygpath >/dev/null 2>&1; then
      cygpath -m "$1"
    else
      printf '%s\n' "$1"
    fi
  }
  export CLEARKIT_DIR="$(to_host_path "$REPO")"
  export DEXADAPT_DIR="$(to_host_path "$DEXADAPT_PATH")"
  TEMP_ROOT="$(mktemp -d "$PARENT/.clearkit-starter-verify.XXXXXX")"
  TEMP_MOD="$TEMP_ROOT/mod"
  echo "==> [3/3] 生成临时模块项目并执行完整 verify.sh + guard.sh 越界验证"
  "$PYTHON" "$REPO/tools/new_module.py" \
    --out "$TEMP_MOD" \
    --name "验证净界" \
    --host "验证宿主" \
    --host-package "com.example.verifyhost" \
    --package "io.github.wzgrx.verifyclear" \
    --code "VerifyClear" \
    --repo "wzgrx/VerifyClear" \
    --launch-activity "com.example.verifyhost.MainActivity"

  (
    cd "$TEMP_MOD"
    git init -q
    git config user.name "ClearKit Verify"
    git config user.email "verify@clearkit.local"
    git config core.hooksPath .githooks
    git add -A
    git commit -q -m "从 ClearKit 模板生成"
    bash scripts/verify.sh

    "$PYTHON" - <<'PY'
import hashlib, json, pathlib, xml.etree.ElementTree as ET
tests = skipped = failures = errors = 0
for p in pathlib.Path('.').glob('**/build/test-results/*/TEST-*.xml'):
    root = ET.parse(p).getroot()
    tests += int(root.attrib.get('tests', 0))
    skipped += int(root.attrib.get('skipped', 0))
    failures += int(root.attrib.get('failures', 0))
    errors += int(root.attrib.get('errors', 0))
apk = pathlib.Path('app/build/outputs/apk/release/app-release.apk')
apk_bytes = apk.stat().st_size if apk.is_file() else 0
apk_sha = hashlib.sha256(apk.read_bytes()).hexdigest() if apk.is_file() else ""
print("VERIFY_METRICS=" + json.dumps({
    "tests": {"tests": tests, "skipped": skipped, "failures": failures, "errors": errors},
    "generatedApkBytes": apk_bytes,
    "generatedApkSha256": apk_sha,
}, ensure_ascii=False))
PY

    # 故意改框架目录验证 guard.sh 会拦截
    echo "// guard check" >> hook/runtime/src/main/kotlin/io/github/wzgrx/verifyclear/hook/runtime/ModuleLog.kt
    if bash scripts/guard.sh >/dev/null 2>&1; then
      echo "错误：guard.sh 未能拦住对 hook/runtime 框架文件的越界修改！" >&2
      exit 1
    fi
    git checkout -- hook/runtime/src/main/kotlin/io/github/wzgrx/verifyclear/hook/runtime/ModuleLog.kt
    bash scripts/guard.sh
  )
  echo "✓ 临时生成模块完整 verify.sh 与 guard.sh 越界拦截全部验证通过"
else
  echo "==> [3/3] 跳过临时模板生成门禁（传 --full 可执行完整生成与构建验证）"
fi

echo "ClearKit 仓库本地门禁全部通过"

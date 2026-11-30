#!/usr/bin/env bash
# ClearKit 仓库统一本地门禁：
#   bash scripts/verify.sh          # Python 工具与模板卫生单测 + :clearkit-ui / :clearkit-view 单测与 Release Lint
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

echo "==> [1/3] 运行 Python 工具与模板卫生单测（tests/test_tools.py）"
python3 -m unittest discover -s "$REPO/tests" -v

: "${ANDROID_HOME:=$HOME/Android/Sdk}"
export ANDROID_HOME
if [[ ! -d "$ANDROID_HOME" ]]; then
  echo "错误：未找到 ANDROID_HOME ($ANDROID_HOME)" >&2
  exit 1
fi

HARNESS="$(mktemp -d /tmp/clearkit-ui-verify.XXXXXX)"
TEMP_MOD=""
cleanup() {
  rm -rf "$HARNESS"
  if [[ -n "$TEMP_MOD" && -d "$TEMP_MOD" ]]; then
    rm -rf "$TEMP_MOD"
  fi
}
trap cleanup EXIT

echo "==> [2/3] 构建、单测并 Lint :clearkit-ui 与 :clearkit-view"
mkdir -p "$HARNESS/gradle"
cp "$REPO/starter/gradle/libs.versions.toml" "$HARNESS/gradle/libs.versions.toml"
cp "$REPO/starter/gradle.properties" "$HARNESS/gradle.properties"
cat > "$HARNESS/settings.gradle.kts" <<EOF
pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\\\.android.*")
                includeGroupByRegex("com\\\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "clearkit-ui-verify"
include(":clearkit-ui", ":clearkit-view")
project(":clearkit-ui").projectDir = file("$REPO/ui/compose")
project(":clearkit-view").projectDir = file("$REPO/ui/view")
EOF
cat > "$HARNESS/build.gradle.kts" <<'EOF'
plugins {
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.compose) apply false
}
EOF

"$REPO/starter/gradlew" -p "$HARNESS" --console=plain --no-configuration-cache \
  :clearkit-ui:testDebugUnitTest \
  :clearkit-view:testDebugUnitTest \
  :clearkit-ui:lintRelease \
  :clearkit-view:lintRelease

lint_issues=0
for mod in "$REPO/ui/compose" "$REPO/ui/view"; do
  xml="$mod/build/reports/lint-results-release.xml"
  if [[ ! -f "$xml" ]]; then
    echo "错误：未找到 Lint 报告 $xml" >&2
    exit 1
  fi
  n=$(grep -cE '<issue([[:space:]]|$)' "$xml" || true)
  if [[ "$n" -gt 0 ]]; then
    lint_issues=$((lint_issues + n))
    echo "Lint 问题（$mod）：" >&2
    grep -o 'id="[^"]*"\|file="[^"]*"\|line="[^"]*"' "$xml" | paste -sd' ' | sed 's/ id=/\nid=/g' >&2
  fi
done
if [[ "$lint_issues" -gt 0 ]]; then
  echo "错误：ClearKit UI 库存在 $lint_issues 个 Lint 问题" >&2
  exit 1
fi
echo "✓ :clearkit-ui 与 :clearkit-view 单测与 Release Lint（0 问题）全部通过"

if $FULL; then
  PARENT="$(dirname "$REPO")"
  if [[ ! -d "$PARENT/dexadapt" ]]; then
    echo "错误：--full 需要与 ClearKit 并排存在 $PARENT/dexadapt" >&2
    exit 1
  fi
  TEMP_MOD="$(mktemp -d "$PARENT/.clearkit-starter-verify.XXXXXX")"
  rm -rf "$TEMP_MOD"
  echo "==> [3/3] 生成临时模块项目并执行完整 verify.sh + guard.sh 越界验证"
  python3 "$REPO/tools/new_module.py" \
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

    python3 - <<'PY'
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

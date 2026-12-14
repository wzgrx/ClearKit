#!/usr/bin/env bash
# ClearKit 一键发版与演练脚本：
#   bash scripts/release.sh --dry-run            # 本地演练：跑全量门禁 + 打包 zip / validation.json / SHA256SUMS.txt，不改 git/GitHub
#   bash scripts/release.sh --publish <title>    # 正式发版：要求干净工作区且已打好 v<VERSION> 标签，创建 GitHub Release 并上传三件套
set -euo pipefail

REPO="$(cd "$(dirname "$0")/.." && pwd)"
cd "$REPO"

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

MODE="dry-run"
TITLE=""
while [[ $# -gt 0 ]]; do
  case "$1" in
    --dry-run) MODE="dry-run"; shift ;;
    --publish)
      if [[ $# -lt 2 || -z "${2:-}" ]]; then
        echo "错误：--publish 需要提供发布标题，用法：bash scripts/release.sh --publish \"发布标题\"" >&2
        exit 2
      fi
      MODE="publish"
      TITLE="$2"
      shift 2
      ;;
    *) echo "用法：bash scripts/release.sh [--dry-run | --publish \"发布标题\"]" >&2; exit 2 ;;
  esac
done

VERSION="$(tr -d '[:space:]' < "$REPO/VERSION")"
TAG="v$VERSION"
COMMIT="$(git rev-parse HEAD)"

echo "==> 目标版本：$VERSION（tag=$TAG, commit=${COMMIT:0:7}, mode=$MODE）"

if [[ "$MODE" == "publish" ]]; then
  if [[ -n "$(git status --porcelain)" ]]; then
    echo "错误：工作区有未提交改动，正式发版前请先提交并打标签 $TAG" >&2
    exit 1
  fi
  if ! TAG_COMMIT="$(git rev-parse "$TAG^{commit}" 2>/dev/null)"; then
    echo "错误：未找到本地标签 $TAG，请先 git tag -a $TAG -m \"ClearKit $VERSION\" && git push origin main $TAG" >&2
    exit 1
  fi
  if [[ "$TAG_COMMIT" != "$COMMIT" ]]; then
    echo "错误：本地标签 $TAG 指向 ${TAG_COMMIT:0:7}，与当前 HEAD (${COMMIT:0:7}) 不一致" >&2
    exit 1
  fi
fi

TMP_BASE="${TMPDIR:-/tmp}"
TMP_BASE="${TMP_BASE%/}"
WORK_TMP="$(mktemp -d "$TMP_BASE/clearkit-release.XXXXXX")"
LOG_FILE="$WORK_TMP/verify.log"
OUT_DIR="$WORK_TMP/dist"
mkdir -p "$OUT_DIR"
cleanup() {
  rm -rf "$WORK_TMP"
}
trap cleanup EXIT

compute_sha256() {
  if command -v sha256sum >/dev/null 2>&1; then
    sha256sum "$@"
  elif command -v shasum >/dev/null 2>&1; then
    shasum -a 256 "$@"
  else
    "$PYTHON" - "$@" <<'PY'
import hashlib, pathlib, sys
for name in sys.argv[1:]:
    h = hashlib.sha256(pathlib.Path(name).read_bytes()).hexdigest()
    print(f"{h}  {name}")
PY
  fi
}

echo "==> [1/3] 执行完整本地门禁（scripts/verify.sh --full）"
bash "$REPO/scripts/verify.sh" --full | tee "$LOG_FILE"

METRICS_LINE="$(grep '^VERIFY_METRICS=' "$LOG_FILE" | tail -n 1 | sed 's/^VERIFY_METRICS=//')"
if [[ -z "$METRICS_LINE" ]]; then
  echo "错误：未在 verify.sh 输出中采集到 VERIFY_METRICS" >&2
  exit 1
fi

echo "==> [2/3] 生成发布源码包、validation.json 与 SHA256SUMS.txt"
ZIP_NAME="ClearKit-$VERSION.zip"
ARCHIVE_REF="$([[ "$MODE" == "publish" ]] && echo "$TAG" || echo "HEAD")"
git archive --format=zip --prefix="ClearKit-$VERSION/" "$ARCHIVE_REF" -o "$OUT_DIR/$ZIP_NAME"

"$PYTHON" - "$OUT_DIR/validation.json" "$VERSION" "$COMMIT" "$METRICS_LINE" "$REPO" <<'PY'
import json, pathlib, re, sys
out_path, version, commit, metrics_raw, repo = sys.argv[1:6]
root = pathlib.Path(repo)
metrics = json.loads(metrics_raw)
dexadapt = (root / "starter" / "gradle" / "dexadapt.commit").read_text(encoding="utf-8").strip()
wrapper = (root / "gradle" / "wrapper" / "gradle-wrapper.properties").read_text(encoding="utf-8")
gradle_m = re.search(r"gradle-([0-9.]+)-(?:bin|all)\.zip", wrapper)
toml = (root / "gradle" / "libs.versions.toml").read_text(encoding="utf-8")
agp_m = re.search(r'^\s*agp\s*=\s*"([^"]+)"', toml, flags=re.M)
bom_m = re.search(r'^\s*composeBom\s*=\s*"([^"]+)"', toml, flags=re.M)
payload = {
    "version": version,
    "commit": commit,
    "tests": metrics["tests"],
    "lintIssueCount": 0,
    "generatedApkBytes": metrics["generatedApkBytes"],
    "generatedApkSha256": metrics["generatedApkSha256"],
    "dexadaptCommit": dexadapt,
    "gradle": gradle_m.group(1) if gradle_m else "unknown",
    "agp": agp_m.group(1) if agp_m else "unknown",
    "composeBom": bom_m.group(1) if bom_m else "unknown",
}
pathlib.Path(out_path).write_text(json.dumps(payload, indent=2, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")
PY

(
  cd "$OUT_DIR"
  compute_sha256 "$ZIP_NAME" validation.json > SHA256SUMS.txt
  cat SHA256SUMS.txt
)

if [[ "$MODE" == "dry-run" ]]; then
  echo "==> [3/3] 演练模式完成（未推送 git / 未创建 GitHub Release）："
  cat "$OUT_DIR/validation.json"
  exit 0
fi

RELEASE_TITLE="${TITLE:-ClearKit $VERSION}"
NOTES_FILE="$OUT_DIR/release-notes.md"
"$PYTHON" - "$REPO/CHANGELOG.md" "$VERSION" "$NOTES_FILE" <<'PY'
import pathlib, re, sys
text = pathlib.Path(sys.argv[1]).read_text(encoding="utf-8")
ver = sys.argv[2]
m = re.search(rf"^## {re.escape(ver)}[^\n]*\n(.*?)(?=^## |\Z)", text, flags=re.M | re.S)
body = m.group(1).strip() if m else f"ClearKit {ver}"
pathlib.Path(sys.argv[3]).write_text(f"# ClearKit {ver}\n\n{body}\n", encoding="utf-8", newline="\n")
PY

echo "==> [3/3] 发布 GitHub Release $TAG"
gh release create "$TAG" \
  --repo wzgrx/ClearKit \
  --title "$RELEASE_TITLE" \
  -F "$NOTES_FILE" \
  "$OUT_DIR/$ZIP_NAME" \
  "$OUT_DIR/SHA256SUMS.txt" \
  "$OUT_DIR/validation.json"
echo "✓ 已完成 ClearKit $VERSION 发布"

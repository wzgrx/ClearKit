#!/usr/bin/env python3
"""
ClearKit 文档一致性与死链门禁（零外部依赖）：
1. 扫描仓库内所有 Markdown 文件（排除 starter/ 模板与构建目录），检查站内相对链接指向真实存在的文件或目录；
2. 校验 VERSION 与 README.md / CHANGELOG.md 头部版本引用保持一致（允许 CHANGELOG.md 存在未发布段）。
"""
from __future__ import annotations

import pathlib
import re
import sys

REPO = pathlib.Path(__file__).resolve().parent.parent
SKIP_DIRS = {".git", ".gradle", "build", "starter", "out", "__pycache__"}
LINK_RE = re.compile(r"!?\[[^\]]*\]\(([^)\s]+)(?:\s+\"[^\"]*\")?\)")
FENCE_RE = re.compile(r"```.*?```", flags=re.S)
INLINE_CODE_RE = re.compile(r"`[^`]*`")


def iter_markdown_files() -> list[pathlib.Path]:
    files: list[pathlib.Path] = []
    for p in sorted(REPO.rglob("*.md")):
        if any(part in SKIP_DIRS for part in p.relative_to(REPO).parts):
            continue
        files.append(p)
    return files


def check_links() -> list[str]:
    errors: list[str] = []
    for md in iter_markdown_files():
        raw = md.read_text(encoding="utf-8")
        cleaned = INLINE_CODE_RE.sub("", FENCE_RE.sub("", raw))
        for m in LINK_RE.finditer(cleaned):
            target = m.group(1).strip()
            if not target or target.startswith(("#", "http://", "https://", "mailto:", "file://")):
                continue
            if "<" in target or ">" in target:
                continue
            path_part = target.split("#", 1)[0].split("?", 1)[0]
            if not path_part:
                continue
            resolved = (md.parent / path_part).resolve()
            if not resolved.exists():
                errors.append(f"死链：{md.relative_to(REPO)} -> {target}")
    return errors


def check_version_consistency() -> list[str]:
    errors: list[str] = []
    ver_file = REPO / "VERSION"
    if not ver_file.is_file():
        return ["缺少 VERSION 文件"]
    version = ver_file.read_text(encoding="utf-8").strip()
    if not re.fullmatch(r"\d+\.\d+\.\d+(?:-[0-9A-Za-z.]+)?", version):
        errors.append(f"VERSION 格式非法：{version}")
        return errors

    readme = (REPO / "README.md").read_text(encoding="utf-8")
    if f"v{version}" not in readme and version not in readme:
        errors.append(f"README.md 未包含当前版本 {version}")

    changelog = (REPO / "CHANGELOG.md").read_text(encoding="utf-8")
    has_unreleased = "## 未发布" in changelog or "## Unreleased" in changelog
    has_version_heading = f"## {version}" in changelog
    if not has_version_heading and not has_unreleased:
        errors.append(f"CHANGELOG.md 缺少 ## {version} 或 ## 未发布 章节")
    return errors


def main() -> int:
    link_errors = check_links()
    ver_errors = check_version_consistency()
    all_errors = link_errors + ver_errors
    if all_errors:
        for e in all_errors:
            print("错误：" + e, file=sys.stderr)
        return 1
    md_count = len(iter_markdown_files())
    version = (REPO / "VERSION").read_text(encoding="utf-8").strip()
    print(f"✓ 文档门禁通过（已扫描 {md_count} 篇 Markdown，0 死链，版本 {version} 一致）")
    return 0


if __name__ == "__main__":
    sys.exit(main())

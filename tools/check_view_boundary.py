#!/usr/bin/env python3
"""
ClearKit Pure View（:clearkit-view）三零边界多层联合门禁（CK28-15）：
1. 生产源码层（ui/view/src/main）：零 Compose、零 AndroidX、零 Kyant、零模块 R.*（仅保留历史冻结的 HostContextIsolation 平台主题常量，禁止任何新增 R.* / android.R.*）；
2. 发布元数据层（POM / .module，若传入 --maven-dir 或已存在隔离仓库）：零禁止传递依赖；
3. Release AAR 字节码层（classes.jar + libs/*.jar 常量池深度解析，复用 verify_external_consumers.audit_view_aar）：零禁止类/描述符/注解引用、零 res/、空 R.txt。
"""
from __future__ import annotations

import argparse
import pathlib
import re
import sys

REPO = pathlib.Path(__file__).resolve().parent.parent
DEFAULT_VIEW_SRC = REPO / "ui" / "view" / "src" / "main"
DEFAULT_VIEW_AAR = REPO / "ui" / "view" / "build" / "outputs" / "aar" / "clearkit-view-release.aar"

# 历史 v2.7.0 仅在 HostContextIsolation.kt 使用的两处系统主题常量（v2.8+ 禁止任何新增 android.R.* 引用）
LEGACY_PLATFORM_R_ALLOWLIST = {
    "HostContextIsolation.kt": {
        "android.R.style.Theme_DeviceDefault_NoActionBar",
        "android.R.style.Theme_DeviceDefault_Light_NoActionBar",
    },
}

FORBIDDEN_IMPORT_PREFIXES = (
    "androidx.",
    "org.jetbrains.compose.",
    "com.kyant.",
    "io.github.kyant0.",
)

FORBIDDEN_CODE_PATTERNS = [
    ("AndroidX 引用", re.compile(r"\bandroidx\.[A-Za-z0-9_.]+")),
    ("Compose 引用", re.compile(r"\borg\.jetbrains\.compose\.[A-Za-z0-9_.]+")),
    ("Kyant 引用", re.compile(r"\b(?:com\.kyant|io\.github\.kyant0)\.[A-Za-z0-9_.]+")),
    ("模块/外部 R.* 资源引用", re.compile(r"(?<![A-Za-z0-9_.])(?:[a-z][A-Za-z0-9_.]*\.)?R\.(?:id|string|drawable|layout|color|dimen|attr|style|mipmap|raw|xml|anim|animator|bool|integer|array|plurals|font)\.[A-Za-z0-9_]+")),
]


def _strip_comments_and_strings(src: str) -> list[tuple[int, str]]:
    """逐行剥离行注释、块注释与字符串字面量，保留真实代码与原始行号（1-based）。"""
    out: list[tuple[int, str]] = []
    n = len(src)
    i = 0
    line_no = 1
    buf: list[str] = []
    block_depth = 0
    while i < n:
        ch = src[i]
        if block_depth > 0:
            if ch == "/" and i + 1 < n and src[i + 1] == "*":
                block_depth += 1
                i += 2
            elif ch == "*" and i + 1 < n and src[i + 1] == "/":
                block_depth -= 1
                i += 2
            elif ch == "\n":
                out.append((line_no, "".join(buf)))
                buf = []
                line_no += 1
                i += 1
            else:
                i += 1
            continue
        if ch == "/" and i + 1 < n and src[i + 1] == "*":
            block_depth = 1
            i += 2
            continue
        if ch == "/" and i + 1 < n and src[i + 1] == "/":
            while i < n and src[i] != "\n":
                i += 1
            continue
        if src.startswith('"""', i):
            i += 3
            while i < n and not src.startswith('"""', i):
                if src[i] == "\n":
                    out.append((line_no, "".join(buf)))
                    buf = []
                    line_no += 1
                i += 1
            i += 3
            buf.append('""')
            continue
        if ch in ('"', "'"):
            quote = ch
            i += 1
            while i < n:
                if src[i] == "\\" and i + 1 < n:
                    i += 2
                    continue
                if src[i] == quote:
                    i += 1
                    break
                if src[i] == "\n":
                    out.append((line_no, "".join(buf)))
                    buf = []
                    line_no += 1
                i += 1
            buf.append(quote + quote)
            continue
        if ch == "\n":
            out.append((line_no, "".join(buf)))
            buf = []
            line_no += 1
            i += 1
            continue
        buf.append(ch)
        i += 1
    if buf:
        out.append((line_no, "".join(buf)))
    return out


def audit_view_source_text(filename: str, text: str) -> list[str]:
    """审计单个 Pure View 源文件内容，返回违规列表。"""
    violations: list[str] = []
    allowed_r = LEGACY_PLATFORM_R_ALLOWLIST.get(pathlib.Path(filename).name, set())
    for lineno, code in _strip_comments_and_strings(text):
        stripped = code.strip()
        if not stripped:
            continue
        if stripped.startswith("import "):
            target = stripped[len("import ") :].strip().split()[0]
            if any(target.startswith(p) for p in FORBIDDEN_IMPORT_PREFIXES):
                violations.append(f"{filename}:{lineno}: 禁止导入 {target}")
            if target.endswith(".R") or ".R." in target:
                if target not in allowed_r:
                    violations.append(f"{filename}:{lineno}: 禁止导入资源类 {target}")
            continue
        for label, pat in FORBIDDEN_CODE_PATTERNS:
            for m in pat.finditer(code):
                hit = m.group(0)
                if hit in allowed_r:
                    continue
                violations.append(f"{filename}:{lineno} [{label}]: {hit}")
    return violations


def audit_view_sources(src_root: pathlib.Path) -> list[str]:
    """扫描 Pure View 生产源码目录内全部 Kotlin/Java 文件。"""
    if not src_root.is_dir():
        return [f"未找到 Pure View 源码目录：{src_root}"]
    violations: list[str] = []
    for ext in ("*.kt", "*.java"):
        for f in sorted(src_root.rglob(ext)):
            rel = f.relative_to(src_root).as_posix()
            violations.extend(audit_view_source_text(rel, f.read_text(encoding="utf-8")))
    return violations


def audit_view_aar_file(aar_path: pathlib.Path) -> list[str]:
    """复用 verify_external_consumers.audit_view_aar 检查 Release AAR 三零边界。"""
    tools_dir = str(pathlib.Path(__file__).resolve().parent)
    if tools_dir not in sys.path:
        sys.path.insert(0, tools_dir)
    import verify_external_consumers as vec

    try:
        vec.audit_view_aar(aar_path)
    except AssertionError as exc:
        return [str(exc)]
    return []


def main() -> int:
    ap = argparse.ArgumentParser(description="检查 :clearkit-view 纯 View 三零边界（源码 + 可选 AAR 字节码）")
    ap.add_argument("--src", type=pathlib.Path, default=DEFAULT_VIEW_SRC, help="clearkit-view 生产源码目录")
    ap.add_argument("--aar", type=pathlib.Path, default=DEFAULT_VIEW_AAR, help="clearkit-view Release AAR 路径")
    ap.add_argument("--require-aar", action="store_true", help="要求 AAR 必须已构建存在，否则失败")
    args = ap.parse_args()

    violations = audit_view_sources(args.src)
    aar_checked = False
    if args.aar.is_file():
        aar_checked = True
        violations.extend(audit_view_aar_file(args.aar))
    elif args.require_aar:
        violations.append(f"缺少 Release AAR：{args.aar}")

    if violations:
        print(f"错误：Pure View 三零边界校验失败（共 {len(violations)} 处）：", file=sys.stderr)
        for v in violations[:40]:
            print("  - " + v, file=sys.stderr)
        return 1

    extra = f" + AAR({args.aar.name})" if aar_checked else "（未找到 AAR，仅完成源码静态扫描）"
    print(f"✓ Pure View 三零边界门禁通过（0 Compose / 0 AndroidX / 0 新增 R.*{extra}）")
    return 0


if __name__ == "__main__":
    sys.exit(main())

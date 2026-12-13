#!/usr/bin/env python3
"""
ClearKit 文档一致性、死链与 Kotlin 代码块 API 签名门禁（零外部依赖，v2.5.0）：
1. 扫描仓库内所有 Markdown 文件（排除 starter/ 模板与构建目录），检查站内相对链接指向真实存在的文件或目录；
2. 校验 VERSION 与 README.md / CHANGELOG.md 头部版本引用保持一致（允许 CHANGELOG.md 存在未发布段）；
3. 解析 docs/**/*.md 与 ui/README.md 中的 ```kotlin 代码块，对照 ui/api/*.api 校验核心入口调用的命名参数名是否存在，
   彻底杜绝文档示例与真实 API 发生静默漂移。
"""
from __future__ import annotations

import pathlib
import re
import sys

REPO = pathlib.Path(__file__).resolve().parent.parent
SKIP_DIRS = {".git", ".gradle", "build", "starter", "out", "__pycache__"}
LINK_RE = re.compile(r"!?\[[^\]]*\]\(([^)\s]+)(?:\s+\"[^\"]*\")?\)")
FENCE_RE = re.compile(r"```.*?```", flags=re.S)
KOTLIN_FENCE_RE = re.compile(r"```kotlin\s*\n(.*?)```", flags=re.S)
INLINE_CODE_RE = re.compile(r"`[^`]*`")

HOST_UI_DSL_FUNCS = {
    "sectionHeader",
    "sectionLabel",
    "textInput",
    "searchBar",
    "switchRow",
    "toggleRow",
    "actionRow",
    "hueActionRow",
    "sliderRow",
    "checkboxRow",
    "optionRow",
    "chipRow",
    "flowChipGroup",
    "pillButton",
    "expandableCard",
    "progressBar",
    "stackedMetricBar",
    "codeBlock",
    "logBlock",
    "metricTile",
    "emptyState",
    "errorState",
    "hideChip",
    "pagerBar",
    "compactTarget",
    "insetPill",
    "smoothRounded",
    "smoothTopRounded",
    "hueBadge",
    "hueTile",
}

QUALIFIED_OWNERS = {
    "HostUi",
    "HostSheet",
    "HostDialog",
    "HostToast",
    "HostThemeResolver",
    "HostWindow",
    "HostFloatingPanel",
    "HostFloatingCapsule",
    "HostToolPanel",
    "HostNavPanel",
    "HostAdaptCard",
    "HostContextIsolation",
    "HostMotionPolicy",
    "HostIcons",
    "HostBackDispatcherCompat",
    "HostOverlayStack",
    "HostTouchGate",
    "HostDecorLayers",
    "HostInsets",
    "HostHaptics",
    "HostPinyinMatcher",
    "HostWallpaperPalette",
    "HostPagination",
    "ClearAccent",
    "ViewAccent",
    "ClearPinyinMatcher",
    "ClearIcons",
}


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


def _strip_comments_and_strings(code: str) -> str:
    """保留源码长度结构，但将注释与字符串字面量内容替换为空格以便安全词法匹配。"""
    out: list[str] = []
    n = len(code)
    i = 0
    while i < n:
        ch = code[i]
        if ch == "/" and i + 1 < n and code[i + 1] == "/":
            while i < n and code[i] != "\n":
                out.append(" ")
                i += 1
            continue
        if ch == "/" and i + 1 < n and code[i + 1] == "*":
            depth = 1
            out.extend("  ")
            i += 2
            while i < n and depth > 0:
                if code[i] == "/" and i + 1 < n and code[i + 1] == "*":
                    depth += 1
                    out.extend("  ")
                    i += 2
                elif code[i] == "*" and i + 1 < n and code[i + 1] == "/":
                    depth -= 1
                    out.extend("  ")
                    i += 2
                else:
                    out.append("\n" if code[i] == "\n" else " ")
                    i += 1
            continue
        if code.startswith('"""', i):
            out.extend('"""')
            i += 3
            while i < n:
                if code.startswith('"""', i):
                    out.extend('"""')
                    i += 3
                    break
                out.append("\n" if code[i] == "\n" else " ")
                i += 1
            continue
        if ch in ('"', "'"):
            quote = ch
            out.append(quote)
            i += 1
            while i < n:
                if code[i] == "\\" and i + 1 < n:
                    out.extend("  ")
                    i += 2
                    continue
                if code[i] == quote:
                    out.append(quote)
                    i += 1
                    break
                out.append(" ")
                i += 1
            continue
        out.append(ch)
        i += 1
    return "".join(out)


def _split_top_level_args(args_str: str) -> list[str]:
    parts: list[str] = []
    buf: list[str] = []
    paren = brace = bracket = angle = 0
    for ch in args_str:
        if ch == "(":
            paren += 1
        elif ch == ")":
            paren = max(0, paren - 1)
        elif ch == "{":
            brace += 1
        elif ch == "}":
            brace = max(0, brace - 1)
        elif ch == "[":
            bracket += 1
        elif ch == "]":
            bracket = max(0, bracket - 1)
        elif ch == "<":
            angle += 1
        elif ch == ">":
            angle = max(0, angle - 1)
        elif ch == "," and paren == 0 and brace == 0 and bracket == 0 and angle == 0:
            item = "".join(buf).strip()
            if item:
                parts.append(item)
            buf = []
            continue
        buf.append(ch)
    tail = "".join(buf).strip()
    if tail:
        parts.append(tail)
    return parts


def _extract_balanced_parens(text: str, open_pos: int) -> tuple[str, int] | None:
    if open_pos >= len(text) or text[open_pos] != "(":
        return None
    depth = 0
    for i in range(open_pos, len(text)):
        ch = text[i]
        if ch == "(":
            depth += 1
        elif ch == ")":
            depth -= 1
            if depth == 0:
                return text[open_pos + 1 : i], i + 1
    return None


def _parse_param_names(params_blob: str) -> set[str]:
    names: set[str] = set()
    for part in _split_top_level_args(params_blob):
        # 去掉前导修饰符（val / var / private / vararg / crossinline / noinline）
        cleaned = re.sub(r"^(?:(?:private|internal|protected|public|val|var|vararg|crossinline|noinline)\s+)+", "", part)
        m = re.match(r"([A-Za-z_]\w*)\s*:", cleaned)
        if m:
            names.add(m.group(1))
    return names


def load_api_param_index(api_dir: pathlib.Path | None = None) -> dict[str, set[str]]:
    """解析 `ui/api/*.api`，构建 `调用符号名 -> 合法命名参数名集合` 索引。"""
    directory = api_dir or (REPO / "ui" / "api")
    index: dict[str, set[str]] = {}
    if not directory.is_dir():
        return index

    def register(key: str, params: set[str]) -> None:
        index.setdefault(key, set()).update(params)

    for api_file in sorted(directory.glob("*.api")):
        for raw in api_file.read_text(encoding="utf-8").splitlines():
            line = raw.strip()
            if not line or line.startswith("#") or " :: " not in line:
                continue
            _, rest = line.split(" :: ", 1)
            cur = rest.strip()
            while cur.startswith("@"):
                m = re.match(r"@([A-Za-z_]\w*)\s+", cur)
                if not m:
                    break
                cur = cur[m.end() :]

            # 定位首个非泛型 '('
            angle = 0
            open_pos = -1
            for idx, ch in enumerate(cur):
                if ch == "<":
                    angle += 1
                elif ch == ">":
                    angle = max(0, angle - 1)
                elif ch == "(" and angle == 0:
                    open_pos = idx
                    break
            if open_pos < 0:
                continue
            extracted = _extract_balanced_parens(cur, open_pos)
            if extracted is None:
                continue
            params_blob, _ = extracted
            params = _parse_param_names(params_blob)
            head = cur[:open_pos].strip()

            # 情况 1: Owner.Companion.fun methodName / Owner.fun methodName
            m_member = re.match(r"^([A-Za-z_]\w*)(?:\.Companion)?\.(?:[a-z]+\s+)*fun\s+(?:<[^>]+>\s*)?([A-Za-z_]\w*)$", head)
            if m_member:
                owner, method = m_member.group(1), m_member.group(2)
                register(f"{owner}.{method}", params)
                if owner == "HostUi" and method in HOST_UI_DSL_FUNCS:
                    register(method, params)
                continue

            # 情况 2: 顶层或扩展函数 fun [Receiver.]name
            m_fun = re.match(r"^(?:[a-z]+\s+)*fun\s+(?:<[^>]+>\s*)?(?:[A-Za-z_][\w.<>?]*\.)?([A-Za-z_]\w*)$", head)
            if m_fun:
                register(m_fun.group(1), params)
                continue

            # 情况 3: 类型主构造器 [data] class Name[<T>]
            m_cls = re.match(r"^(?:[a-z]+\s+)*class\s+([A-Za-z_]\w*)(?:<[^>]+>)?$", head)
            if m_cls:
                register(m_cls.group(1), params)
                continue

            # 情况 4: 次构造器 Owner.constructor
            m_ctor = re.match(r"^([A-Za-z_]\w*)\.constructor$", head)
            if m_ctor:
                register(m_ctor.group(1), params)
                continue

    return index


def check_kotlin_snippet(
    code: str,
    api_index: dict[str, set[str]],
    source_label: str,
) -> list[str]:
    """校验一段 Kotlin 文档代码块中的 ClearKit 核心入口命名参数是否在 API 索引内。"""
    errors: list[str] = []
    cleaned = _strip_comments_and_strings(code)
    in_host_dsl = any(tok in cleaned for tok in ("HostSheet", "HostDialog", "HostFloatingPanel", "HostUi", "HostNavPage"))

    # 1. 限定调用：Owner.method(...)
    qual_re = re.compile(r"\b([A-Za-z_]\w*)\.([A-Za-z_]\w*)\s*\(")
    for m in qual_re.finditer(cleaned):
        owner, method = m.group(1), m.group(2)
        if owner not in QUALIFIED_OWNERS:
            continue
        key = f"{owner}.{method}"
        allowed = api_index.get(key)
        if allowed is None:
            continue
        extracted = _extract_balanced_parens(cleaned, m.end() - 1)
        if extracted is None:
            continue
        args_blob, _ = extracted
        for arg in _split_top_level_args(args_blob):
            nm = re.match(r"^([A-Za-z_]\w*)\s*=(?!=)", arg)
            if nm and nm.group(1) not in allowed:
                errors.append(
                    f"文档 API 漂移：{source_label} 中 {key}(...) 使用了不存在的命名参数 `{nm.group(1)}`（合法参数：{sorted(allowed)}）"
                )

    # 2. 非限定核心入口调用与 HostUi DSL 接收者调用
    unqual_re = re.compile(r"(?<![.\w])([A-Za-z_]\w*)\s*\(")
    for m in unqual_re.finditer(cleaned):
        name = m.group(1)
        # 跳过声明头 `fun Foo(` / `class Foo(`
        prefix = cleaned[max(0, m.start() - 16) : m.start()]
        if re.search(r"\b(?:fun|class|interface|object)\s+$", prefix):
            continue
        is_host_dsl = in_host_dsl and name in HOST_UI_DSL_FUNCS
        is_core_symbol = (
            name.startswith(("Clear", "Host", "LivePreview", "Preview", "Adaptive", "Hero"))
            or name in {
                "clearColors",
                "clearViewColors",
                "PageFrame",
                "LazyPageFrame",
                "SwitchRow",
                "NavRow",
                "ListRow",
                "SliderRow",
                "CheckboxRow",
                "PillButton",
                "BottomActions",
                "SummaryBannerCard",
                "EmptyStateCard",
                "ErrorStateCard",
                "StatusDot",
                "SeverityBadge",
                "Segmented",
                "FilterPills",
                "ExpandableCard",
                "SplitButton",
                "FloatingActionBar",
                "UnsavedGuard",
                "ConfirmDialog",
                "InputDialog",
            }
        )
        if not (is_host_dsl or is_core_symbol):
            continue
        allowed = api_index.get(name)
        if allowed is None:
            continue
        extracted = _extract_balanced_parens(cleaned, m.end() - 1)
        if extracted is None:
            continue
        args_blob, _ = extracted
        for arg in _split_top_level_args(args_blob):
            nm = re.match(r"^([A-Za-z_]\w*)\s*=(?!=)", arg)
            if nm and nm.group(1) not in allowed:
                errors.append(
                    f"文档 API 漂移：{source_label} 中 {name}(...) 使用了不存在的命名参数 `{nm.group(1)}`（合法参数：{sorted(allowed)}）"
                )

    return errors


def check_kotlin_doc_snippets(api_dir: pathlib.Path | None = None) -> list[str]:
    """扫描 `docs/**/*.md` 与 `ui/README.md` 中的 kotlin 代码块并校验命名参数。"""
    api_index = load_api_param_index(api_dir)
    if not api_index:
        return ["无法从 ui/api/*.api 加载公开 API 索引"]

    targets: list[pathlib.Path] = []
    docs_dir = REPO / "docs"
    if docs_dir.is_dir():
        targets.extend(sorted(docs_dir.rglob("*.md")))
    ui_readme = REPO / "ui" / "README.md"
    if ui_readme.is_file():
        targets.append(ui_readme)

    errors: list[str] = []
    for md in targets:
        raw = md.read_text(encoding="utf-8")
        rel = str(md.relative_to(REPO))
        for block_idx, m in enumerate(KOTLIN_FENCE_RE.finditer(raw), start=1):
            errors.extend(check_kotlin_snippet(m.group(1), api_index, f"{rel}#kotlin-{block_idx}"))
    return errors


def main() -> int:
    link_errors = check_links()
    ver_errors = check_version_consistency()
    snippet_errors = check_kotlin_doc_snippets()
    all_errors = link_errors + ver_errors + snippet_errors
    if all_errors:
        for e in all_errors:
            print("错误：" + e, file=sys.stderr)
        return 1
    md_count = len(iter_markdown_files())
    version = (REPO / "VERSION").read_text(encoding="utf-8").strip()
    print(f"✓ 文档门禁通过（已扫描 {md_count} 篇 Markdown，0 死链，0 代码块 API 漂移，版本 {version} 一致）")
    return 0


if __name__ == "__main__":
    sys.exit(main())

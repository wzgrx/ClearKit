#!/usr/bin/env python3
"""
ClearKit 公开 Kotlin API 表面守护工具（零外部插件依赖，v2.5.0 注解保留 + 破坏性分级版）：
完整词法扫描 ui/compose 与 ui/view 源码中的顶层与类/对象/接口/伴生对象公开声明，
生成排序后的确定性签名清单（ui/api/*.api）：
- 彻底修复多行签名遇默认参数 `=` 截断问题（括号/尖括号/花括号严格配平）；
- 彻底消除主构造参数 `val`/`var` 泄漏为伪顶层声明；
- 完整覆盖 `class` / `interface` / `object` / `companion object` / `enum` 内部全部公开成员；
- 保留关键语义注解白名单（`@Composable`、`@Immutable`、`@Stable`、`@JvmOverloads`）进入快照；
- 在 diff 报告中自动区分 `[BREAKING]`（删减、改名、改类型、删注解、破坏既有参数）与 `[ADDITIVE]`（纯新增符号、追加尾部默认参数或新增安全注解）。
- 检查模式（默认）：核对当前源码与 ui/api/*.api 是否完全一致；若有未登记的新增或破坏性变更立即报非零退出码（可传 `--allow-additive` 仅拦截破坏性变更）。
- 更新模式（--update）：维护者显式确认 API 变更后刷新 ui/api/*.api 基线文件。
"""
from __future__ import annotations

import argparse
from dataclasses import dataclass
import difflib
import pathlib
import re
import sys

REPO = pathlib.Path(__file__).resolve().parent.parent
MODULES = {
    "clearkit-ui": REPO / "ui" / "compose" / "src" / "main" / "kotlin",
    "clearkit-view": REPO / "ui" / "view" / "src" / "main" / "kotlin",
}
API_DIR = REPO / "ui" / "api"

MODIFIERS = {
    "public",
    "private",
    "internal",
    "protected",
    "sealed",
    "data",
    "value",
    "enum",
    "abstract",
    "open",
    "final",
    "inline",
    "noinline",
    "crossinline",
    "reified",
    "expect",
    "actual",
    "operator",
    "infix",
    "suspend",
    "tailrec",
    "external",
    "const",
    "lateinit",
    "override",
    "annotation",
    "inner",
    "companion",
    "vararg",
}

DECL_KEYWORDS = {"class", "interface", "object", "fun", "val", "var", "typealias", "constructor"}
TYPE_DECL_KEYWORDS = {"class", "interface", "object"}
SKIP_VISIBILITY = {"private", "internal"}
TRACKED_ANNOTATIONS = {"Composable", "Immutable", "Stable", "JvmOverloads"}


@dataclass(frozen=True)
class Token:
    kind: str  # "ID", "STR", "SYM", "NL"
    text: str


def tokenize(src: str) -> list[Token]:
    """Kotlin 词法分析器：正确剥离行注释、嵌套块注释，保留字符串/字符字面量、反引号标识符与符号。"""
    tokens: list[Token] = []
    n = len(src)
    i = 0
    while i < n:
        ch = src[i]
        # 行注释
        if ch == "/" and i + 1 < n and src[i + 1] == "/":
            i += 2
            while i < n and src[i] != "\n":
                i += 1
            continue
        # 嵌套块注释
        if ch == "/" and i + 1 < n and src[i + 1] == "*":
            depth = 1
            i += 2
            while i < n and depth > 0:
                if src[i] == "/" and i + 1 < n and src[i + 1] == "*":
                    depth += 1
                    i += 2
                elif src[i] == "*" and i + 1 < n and src[i + 1] == "/":
                    depth -= 1
                    i += 2
                else:
                    i += 1
            continue
        # 换行（作为声明终止边界）
        if ch == "\n":
            tokens.append(Token("NL", "\n"))
            i += 1
            continue
        if ch in " \t\r":
            i += 1
            continue
        # 原始多行字符串 """..."""
        if src.startswith('"""', i):
            start = i
            i += 3
            while i < n:
                if src.startswith('"""', i):
                    i += 3
                    while i < n and src[i] == '"':
                        i += 1
                    break
                i += 1
            tokens.append(Token("STR", src[start:i]))
            continue
        # 普通字符串 "..."
        if ch == '"':
            start = i
            i += 1
            while i < n:
                if src[i] == "\\" and i + 1 < n:
                    i += 2
                    continue
                if src[i] == '"':
                    i += 1
                    break
                i += 1
            tokens.append(Token("STR", src[start:i]))
            continue
        # 字符字面量 '...'
        if ch == "'":
            start = i
            i += 1
            while i < n:
                if src[i] == "\\" and i + 1 < n:
                    i += 2
                    continue
                if src[i] == "'":
                    i += 1
                    break
                i += 1
            tokens.append(Token("STR", src[start:i]))
            continue
        # 反引号标识符 `...`
        if ch == "`":
            start = i
            i += 1
            while i < n and src[i] != "`":
                i += 1
            if i < n:
                i += 1
            tokens.append(Token("ID", src[start:i]))
            continue
        # 标识符或数字
        if ch.isalpha() or ch == "_":
            start = i
            i += 1
            while i < n and (src[i].isalnum() or src[i] == "_"):
                i += 1
            tokens.append(Token("ID", src[start:i]))
            continue
        if ch.isdigit():
            start = i
            i += 1
            while i < n and (src[i].isalnum() or src[i] in "._"):
                i += 1
            tokens.append(Token("ID", src[start:i]))
            continue
        # 双字符符号
        if i + 1 < n and src[i : i + 2] in ("->", "..", "::", "?.", "==", "!=", "<=", ">=", "&&", "||"):
            tokens.append(Token("SYM", src[i : i + 2]))
            i += 2
            continue
        tokens.append(Token("SYM", ch))
        i += 1
    return tokens


def _collapse_whitespace_outside_strings(s: str) -> str:
    """仅合并字符串与字符字面量之外的连续空白，保留字面量内部原始空白（P2-08）。"""
    out: list[str] = []
    n = len(s)
    i = 0
    pending_space = False
    while i < n:
        if s.startswith('"""', i):
            if pending_space and out:
                out.append(" ")
            pending_space = False
            start = i
            i += 3
            while i < n:
                if s.startswith('"""', i):
                    i += 3
                    while i < n and s[i] == '"':
                        i += 1
                    break
                i += 1
            out.append(s[start:i])
            continue
        ch = s[i]
        if ch in ('"', "'"):
            if pending_space and out:
                out.append(" ")
            pending_space = False
            quote = ch
            start = i
            i += 1
            while i < n:
                if s[i] == "\\" and i + 1 < n:
                    i += 2
                    continue
                if s[i] == quote:
                    i += 1
                    break
                i += 1
            out.append(s[start:i])
            continue
        if ch.isspace():
            pending_space = True
            i += 1
            continue
        if pending_space and out:
            out.append(" ")
        pending_space = False
        out.append(ch)
        i += 1
    return "".join(out)


def format_tokens(toks: list[Token]) -> str:
    """将 Token 序列规范化为紧凑且可读的单行 Kotlin 声明签名（保留字符串字面量内部空白）。"""
    parts: list[str] = []
    for t in toks:
        if t.kind == "NL":
            continue
        parts.append(t.text)
    s = " ".join(parts)
    s = re.sub(r"\s*,\s*\)", ")", s)
    s = re.sub(r"\s*,\s*>", ">", s)
    s = re.sub(r"\s*\(\s*", "(", s)
    s = re.sub(r"\s*\)", ")", s)
    s = re.sub(r"\s*<\s*", "<", s)
    s = re.sub(r"\s*>", ">", s)
    s = re.sub(r"\s*:\s*", ": ", s)
    s = re.sub(r"\s*,\s*", ", ", s)
    s = re.sub(r"\s*\.\s*", ".", s)
    s = re.sub(r"\s*\?", "?", s)
    s = re.sub(r"\s*\.\.\s*", "..", s)
    s = re.sub(r"\s*::\s*", "::", s)
    s = re.sub(r"\s*->\s*", " -> ", s)
    s = re.sub(r"\(\s*", "(", s)
    s = re.sub(r"@\s+", "@", s)
    s = re.sub(r"(\bfun|\bclass|\binterface|\btypealias)<", r"\1 <", s)
    s = re.sub(r">\(", "> (", s)
    s = _collapse_whitespace_outside_strings(s).strip()
    return s


class KotlinApiParser:
    def __init__(self, tokens: list[Token], include_visibility_details: bool = False):
        self.tokens = tokens
        self.n = len(tokens)
        self.i = 0
        self.pkg = ""
        self.entries: list[str] = []
        self.include_visibility_details = include_visibility_details

    def peek(self, offset: int = 0) -> Token | None:
        idx = self.i + offset
        return self.tokens[idx] if 0 <= idx < self.n else None

    def skip_nl(self) -> None:
        while self.i < self.n and self.tokens[self.i].kind == "NL":
            self.i += 1

    def skip_balanced(self, open_sym: str, close_sym: str) -> None:
        if self.i >= self.n or self.tokens[self.i].text != open_sym:
            return
        depth = 0
        while self.i < self.n:
            t = self.tokens[self.i].text
            if t == open_sym:
                depth += 1
            elif t == close_sym:
                depth -= 1
                if depth == 0:
                    self.i += 1
                    return
            self.i += 1

    def read_balanced(self, open_sym: str, close_sym: str) -> list[Token]:
        out: list[Token] = []
        if self.i >= self.n or self.tokens[self.i].text != open_sym:
            return out
        depth = 0
        while self.i < self.n:
            tok = self.tokens[self.i]
            out.append(tok)
            if tok.text == open_sym:
                depth += 1
            elif tok.text == close_sym:
                depth -= 1
                self.i += 1
                if depth == 0:
                    return out
                continue
            self.i += 1
        return out

    def consume_annotation(self) -> str | None:
        """消费一条 `@...` 注解，若属于关键语义注解白名单则返回其简名（否则返回 None）。"""
        self.i += 1  # '@'
        use_site: str | None = None
        if self.i + 1 < self.n and self.tokens[self.i + 1].text == ":":
            use_site = self.tokens[self.i].text
            self.i += 2
        if self.i < self.n and self.tokens[self.i].text == "[":
            self.skip_balanced("[", "]")
            return None
        name_parts: list[str] = []
        while self.i < self.n and self.tokens[self.i].kind == "ID":
            name_parts.append(self.tokens[self.i].text)
            self.i += 1
            if self.i < self.n and self.tokens[self.i].text == ".":
                self.i += 1
            else:
                break
        if self.i < self.n and self.tokens[self.i].text == "<":
            self.skip_balanced("<", ">")
        if self.i < self.n and self.tokens[self.i].text == "(":
            self.skip_balanced("(", ")")
        if use_site in ("file",):
            return None
        short_name = name_parts[-1] if name_parts else ""
        return short_name if short_name in TRACKED_ANNOTATIONS else None

    def skip_annotation(self) -> None:
        self.consume_annotation()

    def skip_statement_expr(self) -> None:
        """跳过 `=` 右侧的函数体或属性初始化表达式（括号/花括号全配平），停在下一个顶层/成员声明边界。"""
        paren = brace = bracket = 0
        while self.i < self.n:
            tok = self.tokens[self.i]
            if tok.text == "(":
                paren += 1
            elif tok.text == ")":
                paren = max(0, paren - 1)
            elif tok.text == "{":
                brace += 1
            elif tok.text == "}":
                if paren == 0 and brace == 0 and bracket == 0:
                    return
                brace = max(0, brace - 1)
            elif tok.text == "[":
                bracket += 1
            elif tok.text == "]":
                bracket = max(0, bracket - 1)
            elif paren == 0 and brace == 0 and bracket == 0:
                if tok.text == ";":
                    self.i += 1
                    return
                if tok.kind == "NL":
                    j = self.i + 1
                    while j < self.n and self.tokens[j].kind == "NL":
                        j += 1
                    if j >= self.n:
                        self.i = j
                        return
                    nxt = self.tokens[j]
                    if nxt.text in (".", "?.", "?:", "+", "-", "*", "/", "%", "&&", "||", "==", "!=", "<=", ">=", "->", "{", "else", "catch", "finally", "to"):
                        self.i = j
                        continue
                    self.i = j
                    return
            self.i += 1

    def parse(self) -> list[str]:
        self.parse_scope(owners=[], is_enum=False)
        return self.entries

    def parse_scope(self, owners: list[str], is_enum: bool) -> None:
        if is_enum:
            self.parse_enum_entries(owners)

        while self.i < self.n:
            self.skip_nl()
            if self.i >= self.n:
                break
            tok = self.tokens[self.i]
            if tok.text == "}":
                self.i += 1
                return
            if tok.text == ";":
                self.i += 1
                continue

            # 顶层 package / import
            if not owners and tok.text == "package":
                self.i += 1
                parts = []
                while self.i < self.n and self.tokens[self.i].kind != "NL" and self.tokens[self.i].text != ";":
                    parts.append(self.tokens[self.i].text)
                    self.i += 1
                self.pkg = "".join(parts)
                continue
            if not owners and tok.text == "import":
                self.i += 1
                while self.i < self.n and self.tokens[self.i].kind != "NL" and self.tokens[self.i].text != ";":
                    self.i += 1
                continue

            # 收集注解与修饰符前的空白
            anns: list[str] = []
            while self.i < self.n:
                self.skip_nl()
                if self.i < self.n and self.tokens[self.i].text == "@":
                    kept = self.consume_annotation()
                    if kept:
                        anns.append(kept)
                else:
                    break
            if self.i >= self.n or self.tokens[self.i].text == "}":
                continue

            # init { ... } 代码块
            if self.tokens[self.i].text == "init":
                self.i += 1
                self.skip_nl()
                if self.i < self.n and self.tokens[self.i].text == "{":
                    self.skip_balanced("{", "}")
                continue

            # 属性自定义 getter/setter（当作为独立行跟随在 val/var 后时）
            if self.tokens[self.i].text in ("get", "set"):
                nxt = self.peek(1)
                if nxt is not None and nxt.text == "(":
                    self.skip_accessor()
                    continue

            # 收集修饰符与穿插注解（注意 `fun interface`）
            mods: list[str] = []
            while self.i < self.n:
                self.skip_nl()
                if self.i >= self.n:
                    break
                cur = self.tokens[self.i]
                if cur.text == "@":
                    kept = self.consume_annotation()
                    if kept:
                        anns.append(kept)
                    continue
                if cur.kind == "ID" and cur.text in MODIFIERS:
                    mods.append(cur.text)
                    self.i += 1
                    continue
                if cur.kind == "ID" and cur.text == "fun":
                    j = self.i + 1
                    while j < self.n and self.tokens[j].kind == "NL":
                        j += 1
                    if j < self.n and self.tokens[j].text == "interface":
                        mods.append("fun")
                        self.i = j
                        continue
                break

            if self.i >= self.n:
                break
            cur = self.tokens[self.i]

            if "companion" in mods and cur.text == "object":
                self.parse_type_decl(owners, mods, anns)
                continue

            if cur.kind == "ID" and cur.text in DECL_KEYWORDS:
                if cur.text in TYPE_DECL_KEYWORDS:
                    self.parse_type_decl(owners, mods, anns)
                elif cur.text == "fun":
                    self.parse_fun_decl(owners, mods, anns)
                elif cur.text in ("val", "var"):
                    self.parse_prop_decl(owners, mods, anns)
                elif cur.text == "typealias":
                    self.parse_typealias_decl(owners, mods, anns)
                elif cur.text == "constructor":
                    self.parse_constructor_decl(owners, mods, anns)
                continue

            if cur.text == "{":
                self.skip_balanced("{", "}")
            elif cur.text == "(":
                self.skip_balanced("(", ")")
            else:
                self.i += 1

    def parse_enum_entries(self, owners: list[str]) -> None:
        while self.i < self.n:
            self.skip_nl()
            if self.i >= self.n:
                return
            t = self.tokens[self.i].text
            if t == "}":
                return
            if t == ";":
                self.i += 1
                return
            if t == "@":
                self.skip_annotation()
                continue
            if self.tokens[self.i].kind == "ID":
                entry_name = self.tokens[self.i].text
                self.i += 1
                self.skip_nl()
                if self.i < self.n and self.tokens[self.i].text == "(":
                    self.skip_balanced("(", ")")
                self.skip_nl()
                if self.i < self.n and self.tokens[self.i].text == "{":
                    self.skip_balanced("{", "}")
                self.record(owners, f"enum {entry_name}")
                self.skip_nl()
                if self.i < self.n and self.tokens[self.i].text == ",":
                    self.i += 1
                    continue
                if self.i < self.n and self.tokens[self.i].text == ";":
                    self.i += 1
                    return
                if self.i < self.n and self.tokens[self.i].text == "}":
                    return
            else:
                self.i += 1

    def skip_accessor(self) -> None:
        self.i += 1
        self.skip_nl()
        if self.i < self.n and self.tokens[self.i].text == "(":
            self.skip_balanced("(", ")")
        self.skip_nl()
        if self.i < self.n and self.tokens[self.i].text == "=":
            self.i += 1
            self.skip_statement_expr()
        elif self.i < self.n and self.tokens[self.i].text == "{":
            self.skip_balanced("{", "}")

    def record(self, owners: list[str], decl: str, anns: list[str] | None = None) -> None:
        prefix = ".".join(owners) + "." if owners else ""
        ann_prefix = "".join(f"@{a} " for a in sorted(set(anns))) if anns else ""
        self.entries.append(f"{self.pkg} :: {ann_prefix}{prefix}{decl}")

    def is_public(self, mods: list[str]) -> bool:
        return not any(m in SKIP_VISIBILITY for m in mods)

    def parse_type_decl(self, owners: list[str], mods: list[str], anns: list[str]) -> None:
        kw = self.tokens[self.i].text
        self.i += 1
        self.skip_nl()

        is_companion = "companion" in mods and kw == "object"
        name = "Companion"
        if self.i < self.n and self.tokens[self.i].kind == "ID":
            name = self.tokens[self.i].text
            self.i += 1

        header: list[Token] = [Token("ID", m) for m in mods if m != "public"]
        header.append(Token("ID", kw))
        header.append(Token("ID", name))

        self.skip_nl()
        if self.i < self.n and self.tokens[self.i].text == "<":
            header.extend(self.read_balanced("<", ">"))

        self.skip_nl()
        ctor_private = False
        ctor_vis: str | None = None
        ctor_anns: list[str] = []
        saved = self.i
        ctor_mods: list[str] = []
        while self.i < self.n and self.tokens[self.i].text == "@":
            kept = self.consume_annotation()
            if kept:
                ctor_anns.append(kept)
            self.skip_nl()
        while self.i < self.n and self.tokens[self.i].kind == "ID" and self.tokens[self.i].text in MODIFIERS:
            ctor_mods.append(self.tokens[self.i].text)
            self.i += 1
            self.skip_nl()
        if self.i < self.n and self.tokens[self.i].text == "constructor":
            ctor_vis = next((m for m in ctor_mods if m in ("private", "internal", "protected")), None)
            ctor_private = any(m in SKIP_VISIBILITY for m in ctor_mods)
            self.i += 1
            self.skip_nl()
        else:
            self.i = saved
            ctor_anns = []

        if self.i < self.n and self.tokens[self.i].text == "(":
            params = self.read_balanced("(", ")")
            if not ctor_private:
                header.extend(self.clean_ctor_params(params))

        self.skip_nl()
        if self.i < self.n and self.tokens[self.i].text == ":":
            self.i += 1
            super_toks = self.read_supertypes_until_body()
            if super_toks:
                header.append(Token("SYM", ":"))
                header.extend(super_toks)

        self.skip_nl()
        if self.i < self.n and self.tokens[self.i].text == "where":
            while self.i < self.n and self.tokens[self.i].text != "{" and self.tokens[self.i].kind != "NL":
                header.append(self.tokens[self.i])
                self.i += 1

        public_type = self.is_public(mods)
        if public_type and not is_companion:
            merged_anns = anns + ([] if ctor_private else ctor_anns)
            decl_text = format_tokens(header)
            if self.include_visibility_details and ctor_vis is not None:
                decl_text = f"{decl_text}; {ctor_vis} constructor"
            self.record(owners, decl_text, merged_anns)

        self.skip_nl()
        if self.i < self.n and self.tokens[self.i].text == "{":
            self.i += 1
            if public_type:
                self.parse_scope(owners + [name], is_enum=("enum" in mods))
            else:
                depth = 1
                while self.i < self.n and depth > 0:
                    if self.tokens[self.i].text == "{":
                        depth += 1
                    elif self.tokens[self.i].text == "}":
                        depth -= 1
                    self.i += 1

    def clean_ctor_params(self, params: list[Token]) -> list[Token]:
        out: list[Token] = []
        j = 0
        m = len(params)
        while j < m:
            tok = params[j]
            if tok.kind == "NL":
                j += 1
                continue
            if tok.text == "@":
                if j + 1 < m and params[j + 1].text == "Composable":
                    out.append(tok)
                    out.append(params[j + 1])
                    j += 2
                    continue
                j += 1
                if j + 1 < m and params[j + 1].text == ":":
                    j += 2
                while j < m and params[j].kind == "ID":
                    j += 1
                    if j < m and params[j].text == ".":
                        j += 1
                    else:
                        break
                if j < m and params[j].text == "(":
                    d = 0
                    while j < m:
                        if params[j].text == "(":
                            d += 1
                        elif params[j].text == ")":
                            d -= 1
                            if d == 0:
                                j += 1
                                break
                        j += 1
                continue
            out.append(tok)
            j += 1
        return out

    def read_supertypes_until_body(self) -> list[Token]:
        out: list[Token] = []
        paren = angle = 0
        while self.i < self.n:
            tok = self.tokens[self.i]
            if tok.text == "(":
                if angle == 0 and paren == 0:
                    self.skip_balanced("(", ")")
                    continue
                paren += 1
            elif tok.text == ")":
                paren = max(0, paren - 1)
            elif tok.text == "<":
                angle += 1
            elif tok.text == ">":
                angle = max(0, angle - 1)
            elif paren == 0 and angle == 0:
                if tok.text in ("{", "}", ";", "where"):
                    return out
                if tok.kind == "NL":
                    j = self.i + 1
                    while j < self.n and self.tokens[j].kind == "NL":
                        j += 1
                    if j >= self.n or self.tokens[j].text in ("{", "}", "where"):
                        self.i = j
                        return out
                    if out and out[-1].text == ",":
                        self.i = j
                        continue
                    if self.tokens[j].text == ",":
                        self.i = j
                        continue
                    self.i = j
                    return out
            if tok.kind != "NL":
                out.append(tok)
            self.i += 1
        return out

    def parse_constructor_decl(self, owners: list[str], mods: list[str], anns: list[str]) -> None:
        self.i += 1
        self.skip_nl()
        params: list[Token] = []
        if self.i < self.n and self.tokens[self.i].text == "(":
            params = self.clean_ctor_params(self.read_balanced("(", ")"))
        self.skip_nl()
        if self.i < self.n and self.tokens[self.i].text == ":":
            self.i += 1
            self.skip_nl()
            if self.i < self.n and self.tokens[self.i].text in ("this", "super"):
                self.i += 1
                self.skip_nl()
                if self.i < self.n and self.tokens[self.i].text == "(":
                    self.skip_balanced("(", ")")
        self.skip_nl()
        if self.i < self.n and self.tokens[self.i].text == "{":
            self.skip_balanced("{", "}")
        if self.is_public(mods):
            header = [Token("ID", m) for m in mods if m != "public"] + [Token("ID", "constructor")] + params
            self.record(owners, format_tokens(header), anns)

    def parse_fun_decl(self, owners: list[str], mods: list[str], anns: list[str]) -> None:
        self.i += 1
        header: list[Token] = [Token("ID", m) for m in mods if m != "public"] + [Token("ID", "fun")]

        self.skip_nl()
        if self.i < self.n and self.tokens[self.i].text == "<":
            header.extend(self.read_balanced("<", ">"))
            self.skip_nl()

        while self.i < self.n:
            tok = self.tokens[self.i]
            if tok.text == "(":
                break
            if tok.text == "<":
                header.extend(self.read_balanced("<", ">"))
                continue
            if tok.text in ("{", "=", ";", "}"):
                break
            if tok.kind != "NL":
                header.append(tok)
            self.i += 1

        if self.i < self.n and self.tokens[self.i].text == "(":
            header.extend(self.clean_ctor_params(self.read_balanced("(", ")")))

        self.skip_nl()
        if self.i < self.n and self.tokens[self.i].text == ":":
            header.append(self.tokens[self.i])
            self.i += 1
            header.extend(self.read_type_expr())

        self.skip_nl()
        if self.i < self.n and self.tokens[self.i].text == "where":
            while self.i < self.n and self.tokens[self.i].text not in ("{", "=", ";", "}") and self.tokens[self.i].kind != "NL":
                header.append(self.tokens[self.i])
                self.i += 1

        self.skip_nl()
        if self.i < self.n and self.tokens[self.i].text == "{":
            self.skip_balanced("{", "}")
        elif self.i < self.n and self.tokens[self.i].text == "=":
            self.i += 1
            self.skip_statement_expr()

        if self.is_public(mods) and "override" not in mods:
            self.record(owners, format_tokens(header), anns)

    def parse_prop_decl(self, owners: list[str], mods: list[str], anns: list[str]) -> None:
        kw = self.tokens[self.i].text
        self.i += 1
        header: list[Token] = [Token("ID", m) for m in mods if m != "public"] + [Token("ID", kw)]

        self.skip_nl()
        if self.i < self.n and self.tokens[self.i].text == "<":
            header.extend(self.read_balanced("<", ">"))
            self.skip_nl()

        while self.i < self.n:
            tok = self.tokens[self.i]
            if tok.text in (":", "=", "{", ";", "}") or tok.kind == "NL":
                break
            if tok.text == "by":
                break
            if tok.text == "<":
                header.extend(self.read_balanced("<", ">"))
                continue
            header.append(tok)
            self.i += 1

        self.skip_nl()
        if self.i < self.n and self.tokens[self.i].text == ":":
            header.append(self.tokens[self.i])
            self.i += 1
            header.extend(self.read_type_expr())

        self.skip_nl()
        if self.i < self.n and self.tokens[self.i].text in ("=", "by"):
            self.i += 1
            self.skip_statement_expr()

        getter_anns: list[str] = []
        setter_vis: str | None = None
        while self.i < self.n:
            saved = self.i
            self.skip_nl()
            acc_anns: list[str] = []
            while self.i < self.n and self.tokens[self.i].text == "@":
                kept = self.consume_annotation()
                if kept:
                    acc_anns.append(kept)
                self.skip_nl()
            acc_mods: list[str] = []
            while self.i < self.n and self.tokens[self.i].kind == "ID" and self.tokens[self.i].text in MODIFIERS:
                acc_mods.append(self.tokens[self.i].text)
                self.i += 1
                self.skip_nl()
            if self.i < self.n and self.tokens[self.i].text in ("get", "set"):
                acc_kw = self.tokens[self.i].text
                nxt = self.peek(1)
                if nxt is not None and nxt.text == "(":
                    if acc_kw == "get":
                        getter_anns.extend(acc_anns)
                    else:
                        setter_vis = next((m for m in acc_mods if m in ("private", "internal", "protected")), setter_vis)
                    self.skip_accessor()
                    continue
                if acc_kw == "set" and (nxt is None or nxt.kind == "NL" or nxt.text in (";", "}")):
                    setter_vis = next((m for m in acc_mods if m in ("private", "internal", "protected")), setter_vis)
                    self.i += 1
                    continue
            self.i = saved
            break

        if self.is_public(mods) and "override" not in mods:
            decl_text = format_tokens(header)
            if self.include_visibility_details and kw == "var" and setter_vis is not None:
                decl_text = f"{decl_text}; {setter_vis} set"
            self.record(owners, decl_text, anns + getter_anns)

    def parse_typealias_decl(self, owners: list[str], mods: list[str], anns: list[str]) -> None:
        self.i += 1
        header: list[Token] = [Token("ID", m) for m in mods if m != "public"] + [Token("ID", "typealias")]
        self.skip_nl()
        while self.i < self.n and self.tokens[self.i].text != "=" and self.tokens[self.i].kind != "NL":
            if self.tokens[self.i].text == "<":
                header.extend(self.read_balanced("<", ">"))
            else:
                header.append(self.tokens[self.i])
                self.i += 1
        if self.i < self.n and self.tokens[self.i].text == "=":
            header.append(self.tokens[self.i])
            self.i += 1
            header.extend(self.read_type_expr())
        if self.is_public(mods):
            self.record(owners, format_tokens(header), anns)

    def read_type_expr(self) -> list[Token]:
        out: list[Token] = []
        paren = angle = 0
        while self.i < self.n:
            tok = self.tokens[self.i]
            if tok.text == "(":
                paren += 1
                out.append(tok)
                self.i += 1
                continue
            if tok.text == ")":
                paren = max(0, paren - 1)
                out.append(tok)
                self.i += 1
                continue
            if tok.text == "<":
                angle += 1
                out.append(tok)
                self.i += 1
                continue
            if tok.text == ">":
                angle = max(0, angle - 1)
                out.append(tok)
                self.i += 1
                continue
            if paren == 0 and angle == 0:
                if tok.text in ("{", "=", ";", "}", "where", "by"):
                    return out
                if tok.kind == "NL":
                    j = self.i + 1
                    while j < self.n and self.tokens[j].kind == "NL":
                        j += 1
                    if j < self.n and self.tokens[j].text in ("->", "."):
                        self.i = j
                        continue
                    return out
                if tok.text in ("get", "set") and (self.peek(1) and self.peek(1).text == "("):
                    return out
                if tok.text == "@" and out:
                    return out
            if tok.kind != "NL":
                out.append(tok)
            self.i += 1
        return out


@dataclass(frozen=True)
class ParsedEntry:
    raw: str
    pkg: str
    annotations: frozenset[str]
    identity: str
    params: tuple[str, ...] | None
    tail: str


def _split_top_level(text: str, sep: str = ",") -> list[str]:
    parts: list[str] = []
    buf: list[str] = []
    paren = angle = brace = bracket = 0
    in_str = False
    str_ch = ""
    i = 0
    while i < len(text):
        ch = text[i]
        if in_str:
            buf.append(ch)
            if ch == "\\" and i + 1 < len(text):
                i += 1
                buf.append(text[i])
            elif ch == str_ch:
                in_str = False
            i += 1
            continue
        if ch in ('"', "'"):
            in_str = True
            str_ch = ch
            buf.append(ch)
            i += 1
            continue
        if ch == "(":
            paren += 1
        elif ch == ")":
            paren = max(0, paren - 1)
        elif ch == "<":
            angle += 1
        elif ch == ">" and (i == 0 or text[i - 1] != "-"):
            angle = max(0, angle - 1)
        elif ch == "{":
            brace += 1
        elif ch == "}":
            brace = max(0, brace - 1)
        elif ch == "[":
            bracket += 1
        elif ch == "]":
            bracket = max(0, bracket - 1)
        elif ch == sep and paren == 0 and angle == 0 and brace == 0 and bracket == 0:
            item = "".join(buf).strip()
            if item:
                parts.append(item)
            buf = []
            i += 1
            continue
        buf.append(ch)
        i += 1
    last = "".join(buf).strip()
    if last:
        parts.append(last)
    return parts


def _find_matching_paren(text: str, open_idx: int) -> int:
    depth = 0
    in_str = False
    str_ch = ""
    i = open_idx
    while i < len(text):
        ch = text[i]
        if in_str:
            if ch == "\\" and i + 1 < len(text):
                i += 2
                continue
            if ch == str_ch:
                in_str = False
            i += 1
            continue
        if ch in ('"', "'"):
            in_str = True
            str_ch = ch
        elif ch == "(":
            depth += 1
        elif ch == ")":
            depth -= 1
            if depth == 0:
                return i
        i += 1
    return -1


def _parse_api_entry(line: str) -> ParsedEntry:
    if " :: " in line:
        pkg, rest = line.split(" :: ", 1)
    else:
        pkg, rest = "", line
    anns: set[str] = set()
    cur = rest.strip()
    while cur.startswith("@"):
        m = re.match(r"@([A-Za-z_]\w*)\s+", cur)
        if not m:
            break
        anns.add(m.group(1))
        cur = cur[m.end() :]

    # 找到首个签名括号 (...)（跳过泛型 <...>、函数类型箭头 -> 与扩展接收者括号 (...).ext）
    angle = 0
    open_idx = -1
    close_idx = -1
    idx = 0
    while idx < len(cur):
        ch = cur[idx]
        if ch == "<":
            angle += 1
        elif ch == ">" and (idx == 0 or cur[idx - 1] != "-"):
            angle = max(0, angle - 1)
        elif ch == "(" and angle == 0:
            matched = _find_matching_paren(cur, idx)
            if matched >= 0:
                after = cur[matched + 1 :].lstrip()
                if after.startswith(".") or after.startswith("?."):
                    idx = matched + 1
                    continue
            open_idx = idx
            close_idx = matched
            break
        elif ch in (":", ";") and angle == 0:
            # 属性或无参类型声明
            break
        idx += 1

    if open_idx < 0:
        if ":" in cur:
            ident, tail = cur.split(":", 1)
            return ParsedEntry(line, pkg, frozenset(anns), f"{pkg} :: {ident.strip()}", None, ":" + tail.strip())
        if ";" in cur:
            ident, tail = cur.split(";", 1)
            return ParsedEntry(line, pkg, frozenset(anns), f"{pkg} :: {ident.strip()}", None, ";" + tail.strip())
        return ParsedEntry(line, pkg, frozenset(anns), f"{pkg} :: {cur}", None, "")

    if close_idx < 0:
        return ParsedEntry(line, pkg, frozenset(anns), f"{pkg} :: {cur}", None, "")

    ident = cur[:open_idx].strip()
    raw_params = cur[open_idx + 1 : close_idx].strip()
    params = tuple(_split_top_level(raw_params, ",")) if raw_params else ()
    tail = cur[close_idx + 1 :].strip()
    return ParsedEntry(line, pkg, frozenset(anns), f"{pkg} :: {ident}", params, tail)


def _param_has_default(param: str) -> bool:
    paren = angle = brace = bracket = 0
    in_str = False
    str_ch = ""
    idx = 0
    while idx < len(param):
        ch = param[idx]
        if in_str:
            if ch == "\\" and idx + 1 < len(param):
                idx += 2
                continue
            if ch == str_ch:
                in_str = False
            idx += 1
            continue
        if ch in ('"', "'"):
            in_str = True
            str_ch = ch
        elif ch == "(":
            paren += 1
        elif ch == ")":
            paren = max(0, paren - 1)
        elif ch == "<":
            angle += 1
        elif ch == ">" and (idx == 0 or param[idx - 1] != "-"):
            angle = max(0, angle - 1)
        elif ch == "{":
            brace += 1
        elif ch == "}":
            brace = max(0, brace - 1)
        elif ch == "[":
            bracket += 1
        elif ch == "]":
            bracket = max(0, bracket - 1)
        elif ch == "=" and paren == 0 and angle == 0 and brace == 0 and bracket == 0:
            if idx + 1 < len(param) and param[idx + 1] == "=":
                idx += 2
                continue
            return True
        idx += 1
    return False


def _strip_param_default(param: str) -> str:
    """移除参数顶层的 `= defaultExpr`，返回参数名与类型部分。"""
    paren = angle = brace = bracket = 0
    in_str = False
    str_ch = ""
    idx = 0
    while idx < len(param):
        ch = param[idx]
        if in_str:
            if ch == "\\" and idx + 1 < len(param):
                idx += 2
                continue
            if ch == str_ch:
                in_str = False
            idx += 1
            continue
        if ch in ('"', "'"):
            in_str = True
            str_ch = ch
        elif ch == "(":
            paren += 1
        elif ch == ")":
            paren = max(0, paren - 1)
        elif ch == "<":
            angle += 1
        elif ch == ">" and (idx == 0 or param[idx - 1] != "-"):
            angle = max(0, angle - 1)
        elif ch == "{":
            brace += 1
        elif ch == "}":
            brace = max(0, brace - 1)
        elif ch == "[":
            bracket += 1
        elif ch == "]":
            bracket = max(0, bracket - 1)
        elif ch == "=" and paren == 0 and angle == 0 and brace == 0 and bracket == 0:
            if idx + 1 < len(param) and param[idx + 1] == "=":
                idx += 2
                continue
            return param[:idx].strip()
        idx += 1
    return param.strip()


def _param_is_function_type(param: str) -> bool:
    """判断参数是否为可直接承接尾随 Lambda 的函数类型（如 `() -> Unit`、`(() -> Unit)?`、`@Composable RowScope.() -> Unit`）。"""
    decl = _strip_param_default(param)
    # 定位首个顶层 `:` 分离参数名与类型表达式
    paren = angle = brace = bracket = 0
    colon_idx = -1
    for idx, ch in enumerate(decl):
        if ch == "(":
            paren += 1
        elif ch == ")":
            paren = max(0, paren - 1)
        elif ch == "<":
            angle += 1
        elif ch == ">" and (idx == 0 or decl[idx - 1] != "-"):
            angle = max(0, angle - 1)
        elif ch == "{":
            brace += 1
        elif ch == "}":
            brace = max(0, brace - 1)
        elif ch == "[":
            bracket += 1
        elif ch == "]":
            bracket = max(0, bracket - 1)
        elif ch == ":" and paren == 0 and angle == 0 and brace == 0 and bracket == 0:
            colon_idx = idx
            break
    if colon_idx < 0:
        return False
    type_expr = decl[colon_idx + 1 :].strip()
    # 剥离可空后缀与外层成对括号（如 `(() -> Unit)?`、`(@Composable () -> Unit)?`）
    while True:
        prev = type_expr
        type_expr = type_expr.rstrip("?").strip()
        if type_expr.startswith("(") and _find_matching_paren(type_expr, 0) == len(type_expr) - 1:
            type_expr = type_expr[1:-1].strip()
        if type_expr == prev:
            break
    # 检查类型顶层（非泛型 `<...>`、非内层括号）是否存在函数箭头 `->`
    paren = angle = brace = bracket = 0
    i = 0
    while i < len(type_expr):
        ch = type_expr[i]
        if ch == "-" and i + 1 < len(type_expr) and type_expr[i + 1] == ">":
            if paren == 0 and angle == 0 and brace == 0 and bracket == 0:
                return True
            i += 2
            continue
        if ch == "(":
            paren += 1
        elif ch == ")":
            paren = max(0, paren - 1)
        elif ch == "<":
            angle += 1
        elif ch == ">":
            angle = max(0, angle - 1)
        elif ch == "{":
            brace += 1
        elif ch == "}":
            brace = max(0, brace - 1)
        elif ch == "[":
            bracket += 1
        elif ch == "]":
            bracket = max(0, bracket - 1)
        i += 1
    return False


def _is_additive_evolution(old: ParsedEntry, new: ParsedEntry) -> bool:
    """判定同标识声明变更是否属于源码向后兼容的纯增量演进。"""
    # 删除任何关键语义注解（如 @Immutable / @Stable / @Composable / @JvmOverloads）属于破坏性变更
    if not old.annotations.issubset(new.annotations):
        return False
    # @Composable 属性只能同态（普通函数升级为 @Composable 会破坏非 Composable 调用方）
    if ("Composable" in new.annotations) != ("Composable" in old.annotations):
        return False
    if old.tail != new.tail:
        return False
    if old.params is None and new.params is None:
        return True
    if old.params is None or new.params is None:
        return False
    if len(new.params) < len(old.params):
        return False
    if new.params[: len(old.params)] != old.params:
        return False
    # P1-21：在尾部函数类型参数之后追加任何参数（即使带默认值）都会破坏既有尾随 Lambda 调用，保守判定为 BREAKING
    if len(new.params) > len(old.params) and old.params and _param_is_function_type(old.params[-1]):
        return False
    return all(_param_has_default(p) for p in new.params[len(old.params) :])


def classify_api_diff(expected_lines: list[str], actual_lines: list[str]) -> tuple[list[str], list[str]]:
    """
    对比基线与当前公开 API，返回 `(breaking_items, additive_items)`：
    - `[BREAKING]`：删除声明、删除关键语义注解、修改返回类型、修改/删除既有参数或新增必填参数；
    - `[ADDITIVE]`：新增声明、仅追加尾部带默认值参数、或新增 `@Immutable`/`@Stable`/`@JvmOverloads` 注解。
    """
    exp_clean = {ln.strip() for ln in expected_lines if ln.strip() and not ln.strip().startswith("#")}
    act_clean = {ln.strip() for ln in actual_lines if ln.strip() and not ln.strip().startswith("#")}
    removed = [_parse_api_entry(ln) for ln in sorted(exp_clean - act_clean)]
    added = [_parse_api_entry(ln) for ln in sorted(act_clean - exp_clean)]

    added_by_id: dict[str, list[ParsedEntry]] = {}
    for entry in added:
        added_by_id.setdefault(entry.identity, []).append(entry)

    used_added: set[str] = set()
    breaking: list[str] = []
    additive: list[str] = []

    for old in removed:
        candidates = [c for c in added_by_id.get(old.identity, []) if c.raw not in used_added]
        matched_additive = next((c for c in candidates if _is_additive_evolution(old, c)), None)
        if matched_additive is not None:
            used_added.add(matched_additive.raw)
            additive.append(f"[ADDITIVE] ~ {old.raw}\n             -> {matched_additive.raw}")
        elif candidates:
            best = candidates[0]
            used_added.add(best.raw)
            breaking.append(f"[BREAKING] ~ {old.raw}\n             -> {best.raw}")
        else:
            breaking.append(f"[BREAKING] - {old.raw}")

    for entry in added:
        if entry.raw not in used_added:
            additive.append(f"[ADDITIVE] + {entry.raw}")

    return breaking, additive


def extract_source_api(src: str, *, include_visibility_details: bool = False) -> list[str]:
    """直接从 Kotlin 源码字符串提取公开 API 签名列表（便于单元测试）。"""
    parser = KotlinApiParser(tokenize(src), include_visibility_details=include_visibility_details)
    return parser.parse()


def extract_file_api(path: pathlib.Path, root: pathlib.Path, *, include_visibility_details: bool = False) -> list[str]:
    return extract_source_api(
        path.read_text(encoding="utf-8"),
        include_visibility_details=include_visibility_details,
    )


def build_snapshot(src_root: pathlib.Path, *, include_visibility_details: bool = False) -> str:
    items: list[str] = []
    for kt in sorted(src_root.rglob("*.kt")):
        items.extend(extract_file_api(kt, src_root, include_visibility_details=include_visibility_details))
    unique = sorted(set(items))
    header = "# ClearKit Public API Snapshot (auto-generated by tools/check_api.py --update)\n"
    return header + "\n".join(unique) + "\n"


def main() -> int:
    ap = argparse.ArgumentParser(description="检查或刷新 ClearKit 公开 Kotlin API 签名快照")
    ap.add_argument("--update", action="store_true", help="将当前公开 API 写入 ui/api/*.api")
    ap.add_argument(
        "--allow-additive",
        action="store_true",
        help="允许纯增量 API 变更通过检查，仅在存在 [BREAKING] 变更时返回非零退出码",
    )
    ap.add_argument(
        "--strict-visibility",
        action="store_true",
        help="额外将非公开 setter 与非公开主构造器可见性纳入签名比较（默认保持与现有快照兼容）",
    )
    args = ap.parse_args()

    API_DIR.mkdir(parents=True, exist_ok=True)
    failed = False

    for name, src_root in MODULES.items():
        if not src_root.is_dir():
            print(f"错误：未找到源码目录 {src_root}", file=sys.stderr)
            return 2
        actual = build_snapshot(src_root, include_visibility_details=args.strict_visibility)
        target = API_DIR / f"{name}.api"
        if args.update:
            target.write_text(actual, encoding="utf-8", newline="\n")
            count = len(actual.splitlines()) - 1
            print(f"已更新 {target.relative_to(REPO)}（{count} 条公开声明）")
            continue

        if not target.is_file():
            print(f"错误：缺少 API 基线文件 {target.relative_to(REPO)}，请先运行 python3 tools/check_api.py --update", file=sys.stderr)
            failed = True
            continue
        expected = target.read_text(encoding="utf-8")
        if actual != expected:
            breaking, additive = classify_api_diff(expected.splitlines(), actual.splitlines())
            if args.allow_additive and not breaking:
                print(
                    f"✓ {name} 仅含 {len(additive)} 条增量 API 变更（--allow-additive 已放行，0 条破坏性变更）"
                )
                continue
            failed = True
            print(
                f"错误：{name} 公开 API 与基线 {target.relative_to(REPO)} 不一致"
                f"（BREAKING={len(breaking)}, ADDITIVE={len(additive)}）：",
                file=sys.stderr,
            )
            for item in breaking[:40]:
                print("  " + item, file=sys.stderr)
            for item in additive[:40]:
                print("  " + item, file=sys.stderr)
            if not breaking and not additive:
                diff = difflib.unified_diff(
                    expected.splitlines(),
                    actual.splitlines(),
                    fromfile=str(target.relative_to(REPO)),
                    tofile=f"{name} (current)",
                    lineterm="",
                )
                for line in list(diff)[:80]:
                    print("  " + line, file=sys.stderr)
            print("  若为有意变更公开 API，请运行 python3 tools/check_api.py --update 并同步更新 CHANGELOG.md。", file=sys.stderr)
        else:
            count = len(actual.splitlines()) - 1
            print(f"✓ {name} 公开 API 守护通过（{count} 条声明与基线完全一致）")

    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())

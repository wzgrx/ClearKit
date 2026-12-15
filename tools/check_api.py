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
import json
import pathlib
import re
import subprocess
import sys

REPO = pathlib.Path(__file__).resolve().parent.parent
MODULES = {
    "clearkit-ui": REPO / "ui" / "compose" / "src" / "main" / "kotlin",
    "clearkit-view": REPO / "ui" / "view" / "src" / "main" / "kotlin",
}
API_DIR = REPO / "ui" / "api"
DEFAULT_POLICY_PATH = REPO / "tools" / "api_policy.json"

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
TRACKED_ANNOTATIONS = {"Composable", "Immutable", "Stable", "JvmOverloads", "ClearExperimentalApi"}


@dataclass(frozen=True)
class ApiRecord:
    signature: str
    direct_experimental: bool
    inherited_experimental: bool
    opted_in_only: bool
    top_symbol: str

    @property
    def effective_experimental(self) -> bool:
        return self.direct_experimental or self.inherited_experimental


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
        self.records: list[ApiRecord] = []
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

    def consume_annotation_detail(self) -> tuple[str | None, bool]:
        """消费一条 `@...` 注解，返回 `(tracked_short_name_or_none, is_opt_in_annotation)`。"""
        self.i += 1  # '@'
        use_site: str | None = None
        if self.i + 1 < self.n and self.tokens[self.i + 1].text == ":":
            use_site = self.tokens[self.i].text
            self.i += 2
        if self.i < self.n and self.tokens[self.i].text == "[":
            self.skip_balanced("[", "]")
            return None, False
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
            return None, False
        short_name = name_parts[-1] if name_parts else ""
        is_opt_in = short_name == "OptIn"
        return (short_name if short_name in TRACKED_ANNOTATIONS else None), is_opt_in

    def consume_annotation(self) -> str | None:
        """消费一条 `@...` 注解，若属于关键语义注解白名单则返回其简名（否则返回 None）。"""
        kept, _ = self.consume_annotation_detail()
        return kept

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
        self.parse_scope(owners=[], is_enum=False, owner_experimental=False)
        return self.entries

    def parse_scope(self, owners: list[str], is_enum: bool, owner_experimental: bool = False) -> None:
        if is_enum:
            self.parse_enum_entries(owners, owner_experimental=owner_experimental)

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
            saw_opt_in = False
            while self.i < self.n:
                self.skip_nl()
                if self.i < self.n and self.tokens[self.i].text == "@":
                    kept, is_opt_in = self.consume_annotation_detail()
                    if kept:
                        anns.append(kept)
                    if is_opt_in:
                        saw_opt_in = True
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
                    kept, is_opt_in = self.consume_annotation_detail()
                    if kept:
                        anns.append(kept)
                    if is_opt_in:
                        saw_opt_in = True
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
                self.parse_type_decl(owners, mods, anns, owner_experimental=owner_experimental, saw_opt_in=saw_opt_in)
                continue

            if cur.kind == "ID" and cur.text in DECL_KEYWORDS:
                if cur.text in TYPE_DECL_KEYWORDS:
                    self.parse_type_decl(owners, mods, anns, owner_experimental=owner_experimental, saw_opt_in=saw_opt_in)
                elif cur.text == "fun":
                    self.parse_fun_decl(owners, mods, anns, owner_experimental=owner_experimental, saw_opt_in=saw_opt_in)
                elif cur.text in ("val", "var"):
                    self.parse_prop_decl(owners, mods, anns, owner_experimental=owner_experimental, saw_opt_in=saw_opt_in)
                elif cur.text == "typealias":
                    self.parse_typealias_decl(owners, mods, anns, owner_experimental=owner_experimental, saw_opt_in=saw_opt_in)
                elif cur.text == "constructor":
                    self.parse_constructor_decl(owners, mods, anns, owner_experimental=owner_experimental, saw_opt_in=saw_opt_in)
                continue

            if cur.text == "{":
                self.skip_balanced("{", "}")
            elif cur.text == "(":
                self.skip_balanced("(", ")")
            else:
                self.i += 1

    def parse_enum_entries(self, owners: list[str], owner_experimental: bool = False) -> None:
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
                self.record(owners, f"enum {entry_name}", owner_experimental=owner_experimental)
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

    def record(
        self,
        owners: list[str],
        decl: str,
        anns: list[str] | None = None,
        *,
        owner_experimental: bool = False,
        saw_opt_in: bool = False,
    ) -> None:
        prefix = ".".join(owners) + "." if owners else ""
        ann_set = set(anns) if anns else set()
        ann_prefix = "".join(f"@{a} " for a in sorted(ann_set)) if ann_set else ""
        sig = f"{self.pkg} :: {ann_prefix}{prefix}{decl}"
        self.entries.append(sig)
        direct_exp = "ClearExperimentalApi" in ann_set
        top_sym = owners[0] if owners else extract_top_symbol(sig)
        self.records.append(
            ApiRecord(
                signature=sig,
                direct_experimental=direct_exp,
                inherited_experimental=owner_experimental,
                opted_in_only=(saw_opt_in and not direct_exp and not owner_experimental),
                top_symbol=top_sym,
            )
        )

    def is_public(self, mods: list[str]) -> bool:
        return not any(m in SKIP_VISIBILITY for m in mods)

    def parse_type_decl(
        self,
        owners: list[str],
        mods: list[str],
        anns: list[str],
        *,
        owner_experimental: bool = False,
        saw_opt_in: bool = False,
    ) -> None:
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
        child_owner_experimental = owner_experimental or ("ClearExperimentalApi" in anns)
        if public_type and not is_companion:
            merged_anns = anns + ([] if ctor_private else ctor_anns)
            decl_text = format_tokens(header)
            if self.include_visibility_details and ctor_vis is not None:
                decl_text = f"{decl_text}; {ctor_vis} constructor"
            self.record(
                owners,
                decl_text,
                merged_anns,
                owner_experimental=owner_experimental,
                saw_opt_in=saw_opt_in,
            )

        self.skip_nl()
        if self.i < self.n and self.tokens[self.i].text == "{":
            self.i += 1
            if public_type:
                self.parse_scope(owners + [name], is_enum=("enum" in mods), owner_experimental=child_owner_experimental)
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

    def parse_constructor_decl(
        self,
        owners: list[str],
        mods: list[str],
        anns: list[str],
        *,
        owner_experimental: bool = False,
        saw_opt_in: bool = False,
    ) -> None:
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
            self.record(owners, format_tokens(header), anns, owner_experimental=owner_experimental, saw_opt_in=saw_opt_in)

    def parse_fun_decl(
        self,
        owners: list[str],
        mods: list[str],
        anns: list[str],
        *,
        owner_experimental: bool = False,
        saw_opt_in: bool = False,
    ) -> None:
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
            self.record(owners, format_tokens(header), anns, owner_experimental=owner_experimental, saw_opt_in=saw_opt_in)

    def parse_prop_decl(
        self,
        owners: list[str],
        mods: list[str],
        anns: list[str],
        *,
        owner_experimental: bool = False,
        saw_opt_in: bool = False,
    ) -> None:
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
            self.record(owners, decl_text, anns + getter_anns, owner_experimental=owner_experimental, saw_opt_in=saw_opt_in)

    def parse_typealias_decl(
        self,
        owners: list[str],
        mods: list[str],
        anns: list[str],
        *,
        owner_experimental: bool = False,
        saw_opt_in: bool = False,
    ) -> None:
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
            self.record(owners, format_tokens(header), anns, owner_experimental=owner_experimental, saw_opt_in=saw_opt_in)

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


def extract_top_symbol(signature: str) -> str:
    """从规范化 API 签名行提取顶层符号名（兼容 `fun interface`、泛型函数、扩展接收者与成员声明）。"""
    rest = signature.split(" :: ", 1)[1] if " :: " in signature else signature
    cur = rest.strip()
    while cur.startswith("@"):
        m = re.match(r"@([A-Za-z_]\w*)\s+", cur)
        if not m:
            break
        cur = cur[m.end() :]
    m_type = re.match(
        r"^(?:(?:data|sealed|enum|value|abstract|open|inline|annotation|const|override|suspend|operator|infix|fun)\s+)*"
        r"(?:class|interface|object|typealias)\s+([A-Za-z_]\w*)",
        cur,
    )
    if m_type:
        return m_type.group(1)
    m_decl = re.match(
        r"^(?:(?:inline|suspend|operator|infix|const|override|tailrec|external|open|abstract|final)\s+)*"
        r"(?:fun|val|var)\s+(?:<[^>]+>\s+)?(?:[A-Za-z_]\w*(?:<[^>]+>)?\.)?([A-Za-z_]\w*)",
        cur,
    )
    if m_decl:
        return m_decl.group(1)
    return cur.split(".", 1)[0].split("(", 1)[0].strip()


def _is_additive_evolution(old: ParsedEntry, new: ParsedEntry) -> bool:
    """判定同标识声明变更是否属于源码向后兼容的纯增量演进。"""
    # 删除任何关键语义注解（如 @Immutable / @Stable / @Composable / @JvmOverloads / @ClearExperimentalApi）属于破坏性变更
    if not old.annotations.issubset(new.annotations):
        return False
    # 历史稳定 API 追溯追加 @ClearExperimentalApi 会破坏启用 -Werror 的下游消费者，严格判 BREAKING
    if "ClearExperimentalApi" in new.annotations and "ClearExperimentalApi" not in old.annotations:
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


def extract_source_api_records(src: str, *, include_visibility_details: bool = False) -> list[ApiRecord]:
    """从 Kotlin 源码提取公开 API 签名及其 @ClearExperimentalApi / @OptIn 治理元数据。"""
    parser = KotlinApiParser(tokenize(src), include_visibility_details=include_visibility_details)
    parser.parse()
    return parser.records


def extract_file_api(path: pathlib.Path, root: pathlib.Path, *, include_visibility_details: bool = False) -> list[str]:
    return extract_source_api(
        path.read_text(encoding="utf-8"),
        include_visibility_details=include_visibility_details,
    )


def build_module_records(src_root: pathlib.Path, *, include_visibility_details: bool = False) -> dict[str, ApiRecord]:
    """扫描模块源码目录，返回 `signature -> ApiRecord` 映射。"""
    by_sig: dict[str, ApiRecord] = {}
    for kt in sorted(src_root.rglob("*.kt")):
        for rec in extract_source_api_records(
            kt.read_text(encoding="utf-8"),
            include_visibility_details=include_visibility_details,
        ):
            prev = by_sig.get(rec.signature)
            if prev is None or (rec.effective_experimental and not prev.effective_experimental):
                by_sig[rec.signature] = rec
    return by_sig


def build_snapshot(src_root: pathlib.Path, *, include_visibility_details: bool = False) -> str:
    items: list[str] = []
    for kt in sorted(src_root.rglob("*.kt")):
        items.extend(extract_file_api(kt, src_root, include_visibility_details=include_visibility_details))
    unique = sorted(set(items))
    header = "# ClearKit Public API Snapshot (auto-generated by tools/check_api.py --update)\n"
    return header + "\n".join(unique) + "\n"


def canonical_signature_without_experimental(sig: str) -> str:
    """
    剥离规范签名中的 `@ClearExperimentalApi` 注解，生成独立于实验标记的声明身份键（B2-P1-02）：
    确保对既有稳定声明回溯追加 `@ClearExperimentalApi` 时，仍能与历史基线稳定声明精确对齐并被阻断。
    """
    if " :: " not in sig:
        return sig.strip()
    pkg, rest = sig.split(" :: ", 1)
    anns: list[str] = []
    cur = rest.strip()
    while cur.startswith("@"):
        m = re.match(r"^@([A-Za-z_]\w*)\s+(.*)$", cur)
        if not m:
            break
        ann_name = m.group(1)
        if ann_name != "ClearExperimentalApi":
            anns.append(ann_name)
        cur = m.group(2)
    ann_prefix = "".join(f"@{a} " for a in sorted(set(anns)))
    return f"{pkg.strip()} :: {ann_prefix}{cur}"


def _extract_decl_body_without_annotations(sig: str) -> tuple[str, str]:
    """返回 `(pkg, decl_without_annotations)`，用于识别类型声明与成员归属前缀。"""
    if " :: " not in sig:
        return "", sig.strip()
    pkg, rest = sig.split(" :: ", 1)
    cur = rest.strip()
    while cur.startswith("@"):
        m = re.match(r"^@[A-Za-z_]\w*\s+(.*)$", cur)
        if not m:
            break
        cur = m.group(1)
    return pkg.strip(), cur


def _extract_baseline_identity_sets(base_sigs: set[str]) -> tuple[set[str], set[str]]:
    """
    从历史基线签名集解析：
    - `all_identities`：全部历史声明剥离 `@ClearExperimentalApi` 后的规范身份键；
    - `stable_identities`：历史上为稳定（既无自身 `@ClearExperimentalApi` 也无历史实验父类型）的声明身份键。
    """
    exp_owner_prefixes: set[tuple[str, str]] = set()
    for sig in base_sigs:
        parsed = _parse_api_entry(sig)
        if "ClearExperimentalApi" not in parsed.annotations:
            continue
        pkg, body = _extract_decl_body_without_annotations(sig)
        m_type = re.match(
            r"^(?:(?:[A-Za-z_]\w*\.)*)?(?:(?:sealed|data|value|enum|abstract|open|final|inner|annotation|fun)\s+)*"
            r"(?:class|interface|object)\s+([A-Za-z_]\w*)",
            body,
        )
        if m_type:
            # 提取完整嵌套前缀，例如 Outer.Inner
            m_prefix = re.match(r"^((?:[A-Za-z_]\w*\.)+)", body)
            owner_prefix = (m_prefix.group(1) if m_prefix else "") + m_type.group(1)
            exp_owner_prefixes.add((pkg, owner_prefix))

    all_ids: set[str] = set()
    stable_ids: set[str] = set()
    for sig in base_sigs:
        ident = canonical_signature_without_experimental(sig)
        all_ids.add(ident)
        parsed = _parse_api_entry(sig)
        if "ClearExperimentalApi" in parsed.annotations:
            continue
        pkg, body = _extract_decl_body_without_annotations(sig)
        inherited_exp = any(
            pkg == ep_pkg and (body.startswith(ep_owner + ".") or body.startswith(ep_owner + " "))
            for ep_pkg, ep_owner in exp_owner_prefixes
        )
        if not inherited_exp:
            stable_ids.add(ident)
    return all_ids, stable_ids


def _has_valid_promotion_evidence(promo: dict | None) -> bool:
    if not isinstance(promo, dict):
        return False
    ev = promo.get("promotionEvidence")
    if not isinstance(ev, list):
        return False
    distinct_non_empty = {item.strip() for item in ev if isinstance(item, str) and item.strip()}
    return len(distinct_non_empty) >= 2


def load_policy_baseline_sigs(
    policy: dict,
    module_names: list[str] | tuple[str, ...] | set[str],
    *,
    api_dir: pathlib.Path = API_DIR,
    repo_dir: pathlib.Path = REPO,
) -> tuple[dict[str, set[str]], list[str]]:
    """
    加载 `policy.baselineVersion` 对应的历史冻结 API 基线（B2-P1-01）：
    优先读取仓库内冻结文件 `ui/api/baselines/v<baselineVersion>/<module>.api`，
    若不存在则回退读取 `git show v<baselineVersion>:ui/api/<module>.api`；
    任一模块缺失或为空均返回错误，绝不静默跳过历史基线校验。
    """
    errors: list[str] = []
    baseline_ver = str(policy.get("baselineVersion", "")).strip()
    if not baseline_ver:
        return {}, ["api_policy.json 缺少非空 baselineVersion，无法加载历史稳定基线"]

    result: dict[str, set[str]] = {}
    for mod in sorted(module_names):
        text: str | None = None
        frozen_path = api_dir / "baselines" / f"v{baseline_ver}" / f"{mod}.api"
        if frozen_path.is_file():
            text = frozen_path.read_text(encoding="utf-8")
        else:
            for ref in (f"v{baseline_ver}", baseline_ver):
                proc = subprocess.run(
                    ["git", "-C", str(repo_dir), "show", f"{ref}:ui/api/{mod}.api"],
                    capture_output=True,
                    text=True,
                    encoding="utf-8",
                    errors="replace",
                )
                if proc.returncode == 0 and proc.stdout.strip():
                    text = proc.stdout
                    break
        if text is None:
            errors.append(
                f"[{mod}] 无法加载历史基线 v{baseline_ver}（既缺少 {frozen_path} 也无法通过 git show 读取）"
            )
            continue
        sigs = {ln.strip() for ln in text.splitlines() if ln.strip() and not ln.strip().startswith("#")}
        if not sigs:
            errors.append(f"[{mod}] 历史基线 v{baseline_ver} 为空")
            continue
        result[mod] = sigs
    return result, errors


def validate_api_policy(
    policy: dict,
    records_by_module: dict[str, dict[str, ApiRecord]],
    baseline_sigs_by_module: dict[str, set[str]] | None = None,
) -> tuple[list[str], dict]:
    """
    校验 CK28-12 公开 API 治理策略（B2-P1-01 / B2-P1-02 加固版）：
    - 必须基于历史稳定基线校验；基线不完整或为空直接判失败；
    - 历史稳定 API（含 STABLE_WATCH 观察名单）严禁追溯追加 `@ClearExperimentalApi`
      （先剥离 `@ClearExperimentalApi` 生成规范身份键再比对，即使登记在 `experimental` 也无条件阻断）；
    - 新增公开 API 必须具备有效 `@ClearExperimentalApi`（自身或所属公开类型）并在 policy.experimental 中按规范化签名登记；
    - 仅使用 `@OptIn` 不得被当作实验声明；
    - 实验声明被移除 `@ClearExperimentalApi`（晋升 Stable）必须具备 `promotions` 登记与 >=2 条非空独立晋升依据；
    - `stableWatch` 登记的全部零调用符号不得无迁移记录被删除。
    """
    errors: list[str] = []
    bootstrap_exceptions = set(policy.get("bootstrapExceptions", []))
    stable_watch = policy.get("stableWatch", {})
    exp_entries = policy.get("experimental", [])
    promotions = policy.get("promotions", [])

    if baseline_sigs_by_module is not None:
        for mod in sorted(records_by_module.keys()):
            b = baseline_sigs_by_module.get(mod)
            if not b:
                errors.append(f"[{mod}] 历史基线缺失或为空，禁止跳过 API 策略校验")

    exp_by_mod_sig: dict[tuple[str, str], dict] = {}
    for item in exp_entries:
        key = (item.get("module", ""), item.get("signature", ""))
        if not key[0] or not key[1]:
            errors.append(f"api_policy.json experimental 项缺少 module 或 signature：{item}")
            continue
        if key in exp_by_mod_sig:
            errors.append(f"api_policy.json experimental 存在重复签名登记：{key}")
            continue
        exp_by_mod_sig[key] = item

    promo_by_mod_sig: dict[tuple[str, str], dict] = {}
    for item in promotions:
        key = (item.get("module", ""), item.get("signature", ""))
        promo_by_mod_sig[key] = item

    report_modules: dict[str, dict] = {}

    for mod, rec_map in records_by_module.items():
        base_sigs = baseline_sigs_by_module.get(mod) if baseline_sigs_by_module else None
        base_all_ids: set[str] | None = None
        base_stable_ids: set[str] | None = None
        historical_exp_ids: set[str] | None = None
        base_parsed_by_id: dict[str, list[ParsedEntry]] = {}
        if base_sigs is not None:
            base_all_ids, base_stable_ids = _extract_baseline_identity_sets(base_sigs)
            historical_exp_ids = base_all_ids - base_stable_ids
            for b_sig in base_sigs:
                pe = _parse_api_entry(b_sig)
                base_parsed_by_id.setdefault(pe.identity, []).append(pe)

        top_symbols_present = {rec.top_symbol for rec in rec_map.values()}
        watch_list = stable_watch.get(mod, [])
        watch_set = set(watch_list)

        # 1. 核查观察名单符号完整性
        for sym in watch_list:
            if sym not in top_symbols_present:
                errors.append(f"[{mod}] STABLE_WATCH 符号缺失且无迁移记录：{sym}")

        exp_active_count = 0
        watch_decl_count = 0

        for sig, rec in sorted(rec_map.items()):
            in_watch = rec.top_symbol in watch_set
            if in_watch:
                watch_decl_count += 1
            if rec.effective_experimental:
                exp_active_count += 1

            cur_ident = canonical_signature_without_experimental(sig)
            was_in_baseline = base_all_ids is not None and cur_ident in base_all_ids
            was_historically_stable = base_stable_ids is not None and cur_ident in base_stable_ids
            was_historically_experimental = historical_exp_ids is not None and cur_ident in historical_exp_ids

            # 2. 历史稳定 API / 观察名单严禁追溯标实验（B2-P1-02：按剥离实验注解后的身份键比对，无条件拦截，即使已登记 experimental 也不放行）
            if in_watch and rec.effective_experimental and (base_all_ids is None or was_in_baseline):
                errors.append(f"[{mod}] STABLE_WATCH 符号禁止追溯标记 @ClearExperimentalApi：{sig}")
            if was_historically_stable and rec.effective_experimental:
                errors.append(
                    f"[{mod}] [BREAKING] 历史稳定 API 禁止追溯标记 @ClearExperimentalApi（不得借 experimental 登记绕过）：{sig}"
                )

            # 2b. B2-P1-02-R1：历史实验 API（base_all_ids - base_stable_ids）独立校验晋升依据，堵死“去注解+删 policy.experimental 绕过晋升审计”
            if was_historically_experimental and not rec.effective_experimental and sig not in bootstrap_exceptions:
                promo = promo_by_mod_sig.get((mod, sig)) or promo_by_mod_sig.get((mod, cur_ident))
                if not _has_valid_promotion_evidence(promo):
                    errors.append(
                        f"[{mod}] 历史实验 API 晋升缺少有效依据（需 >=2 项非空独立证据，禁止通过删除 experimental 登记绕过）：{sig}"
                    )

            # 3. 检查每个实际带有效 @ClearExperimentalApi 的声明必须在 policy.experimental 登记
            if rec.effective_experimental:
                entry = exp_by_mod_sig.get((mod, sig))
                if entry is None:
                    errors.append(f"[{mod}] 实验声明缺少 api_policy.json 登记：{sig}")
                elif entry.get("status") != "EXPERIMENTAL":
                    errors.append(f"[{mod}] 仍带 @ClearExperimentalApi 的声明状态应为 EXPERIMENTAL：{sig}")

            # 4. 如果提供了基线，检查新增公开 API 必须带有效 @ClearExperimentalApi（排除自举注解例外、纯增量演化既有稳定签名与已晋升项）
            if base_all_ids is not None and not was_in_baseline and sig not in bootstrap_exceptions:
                cur_parsed = _parse_api_entry(sig)
                is_additive_of_existing_stable = any(
                    _is_additive_evolution(old_pe, cur_parsed)
                    for old_pe in base_parsed_by_id.get(cur_parsed.identity, [])
                    if "ClearExperimentalApi" not in old_pe.annotations
                )
                if not is_additive_of_existing_stable and not rec.effective_experimental:
                    promo = promo_by_mod_sig.get((mod, sig))
                    if not _has_valid_promotion_evidence(promo):
                        hint = "（检测到仅含 @OptIn，@OptIn 不代表声明自身为实验 API）" if rec.opted_in_only else ""
                        errors.append(f"[{mod}] 新增公开 API 缺少 @ClearExperimentalApi 标记或晋升依据{hint}：{sig}")

        # 5. 检查 policy.experimental 中登记的每条声明是否仍存在于源码，若已移除实验标记则需有效晋升依据
        for (e_mod, e_sig), entry in exp_by_mod_sig.items():
            if e_mod != mod:
                continue
            rec = rec_map.get(e_sig)
            if rec is None:
                # 剥离 @ClearExperimentalApi 检查是否已被晋升移除注解
                promoted_sig = canonical_signature_without_experimental(e_sig)
                promoted_rec = rec_map.get(promoted_sig)
                if promoted_rec is not None and not promoted_rec.effective_experimental:
                    promo = promo_by_mod_sig.get((mod, promoted_sig))
                    if not _has_valid_promotion_evidence(promo):
                        errors.append(f"[{mod}] 实验 API 移除 @ClearExperimentalApi 缺少充分晋升依据（需 >=2 项非空独立证据）：{promoted_sig}")
                else:
                    errors.append(f"[{mod}] api_policy.json 登记的实验 API 在源码中未找到：{e_sig}")
            elif not rec.effective_experimental:
                promo = promo_by_mod_sig.get((mod, e_sig))
                if not _has_valid_promotion_evidence(promo):
                    errors.append(f"[{mod}] 实验 API 已不具备有效 @ClearExperimentalApi 但缺少晋升依据：{e_sig}")

        report_modules[mod] = {
            "totalDeclarations": len(rec_map),
            "stableWatchSymbols": len(watch_list),
            "stableWatchDeclarations": watch_decl_count,
            "experimentalDeclarations": exp_active_count,
            "baselineDeclarations": len(base_sigs) if base_sigs is not None else 0,
        }

    report = {
        "version": policy.get("version", ""),
        "baselineVersion": policy.get("baselineVersion", ""),
        "baselineChecked": baseline_sigs_by_module is not None,
        "modules": report_modules,
        "errorCount": len(errors),
        "errors": errors,
    }
    return errors, report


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
    ap.add_argument(
        "--policy",
        type=pathlib.Path,
        default=DEFAULT_POLICY_PATH,
        help="API 治理策略 JSON 路径（默认 tools/api_policy.json，存在时自动校验）",
    )
    ap.add_argument(
        "--skip-policy",
        action="store_true",
        help="跳过 api_policy.json 治理校验",
    )
    ap.add_argument(
        "--policy-report",
        type=pathlib.Path,
        default=None,
        help="将治理校验报告输出为 JSON 文件",
    )
    args = ap.parse_args()

    API_DIR.mkdir(parents=True, exist_ok=True)
    failed = False
    records_by_module: dict[str, dict[str, ApiRecord]] = {}

    for name, src_root in MODULES.items():
        if not src_root.is_dir():
            print(f"错误：未找到源码目录 {src_root}", file=sys.stderr)
            return 2
        records_by_module[name] = build_module_records(src_root, include_visibility_details=args.strict_visibility)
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

    if not args.skip_policy:
        if not args.policy.is_file():
            failed = True
            print(f"错误：缺少 API 治理策略文件 {args.policy}，禁止静默跳过策略校验", file=sys.stderr)
        else:
            policy_data = json.loads(args.policy.read_text(encoding="utf-8"))
            baseline_sigs_by_module, baseline_errors = load_policy_baseline_sigs(
                policy_data,
                list(records_by_module.keys()),
            )
            policy_errors: list[str] = list(baseline_errors)
            report: dict = {
                "version": policy_data.get("version", ""),
                "baselineVersion": policy_data.get("baselineVersion", ""),
                "baselineChecked": not baseline_errors,
                "modules": {},
                "errorCount": len(policy_errors),
                "errors": policy_errors,
            }
            if not baseline_errors:
                v_errors, report = validate_api_policy(
                    policy_data,
                    records_by_module,
                    baseline_sigs_by_module,
                )
                policy_errors.extend(v_errors)
            if args.policy_report is not None:
                args.policy_report.parent.mkdir(parents=True, exist_ok=True)
                args.policy_report.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
            if policy_errors:
                failed = True
                print(f"错误：API 治理策略校验失败（共 {len(policy_errors)} 项）：", file=sys.stderr)
                for err in policy_errors[:40]:
                    print("  - " + err, file=sys.stderr)
            else:
                print(
                    "✓ API 治理策略通过（已核对历史基线 v"
                    + str(policy_data.get("baselineVersion", ""))
                    + "）："
                    + ", ".join(
                        f"{m}(base={d['baselineDeclarations']}, watch={d['stableWatchSymbols']}, exp={d['experimentalDeclarations']})"
                        for m, d in report["modules"].items()
                    )
                )

    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())

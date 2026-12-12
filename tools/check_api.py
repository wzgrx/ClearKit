#!/usr/bin/env python3
"""
ClearKit 公开 Kotlin API 表面守护工具（零外部插件依赖，v2.3.0 词法/作用域树重写版）：
完整词法扫描 ui/compose 与 ui/view 源码中的顶层与类/对象/接口/伴生对象公开声明，
生成排序后的确定性签名清单（ui/api/*.api）：
- 彻底修复多行签名遇默认参数 `=` 截断问题（括号/尖括号/花括号严格配平）；
- 彻底消除主构造参数 `val`/`var` 泄漏为伪顶层声明；
- 完整覆盖 `class` / `interface` / `object` / `companion object` / `enum` 内部全部公开成员（如 `HostUi.*`、`HostSheet.*`、`ClearIcons.*`）。
- 检查模式（默认）：核对当前源码与 ui/api/*.api 是否完全一致；若有未登记的新增或破坏性变更立即报非零退出码。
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


def format_tokens(toks: list[Token]) -> str:
    """将 Token 序列规范化为紧凑且可读的单行 Kotlin 声明签名。"""
    parts: list[str] = []
    for t in toks:
        if t.kind == "NL":
            continue
        parts.append(t.text)
    s = " ".join(parts)
    # 规整标点间距，消除源码换行/尾部逗号带来的无意义抖动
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
    # 恢复函数类型或泛型尖括号前后的合法空格
    s = re.sub(r"(\bfun|\bclass|\binterface|\btypealias)<", r"\1 <", s)
    s = re.sub(r">\(", "> (", s)
    s = re.sub(r"\s+", " ", s).strip()
    return s


class KotlinApiParser:
    def __init__(self, tokens: list[Token]):
        self.tokens = tokens
        self.n = len(tokens)
        self.i = 0
        self.pkg = ""
        self.entries: list[str] = []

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

    def skip_annotation(self) -> None:
        # 当前位于 '@'
        self.i += 1
        # 可选 use-site target: @get:..., @file:..., @Suppress(...)
        if self.i + 1 < self.n and self.tokens[self.i + 1].text == ":":
            self.i += 2
        if self.i < self.n and self.tokens[self.i].text == "[":
            self.skip_balanced("[", "]")
            return
        # 注解名（可能含点分路径）
        while self.i < self.n and self.tokens[self.i].kind == "ID":
            self.i += 1
            if self.i < self.n and self.tokens[self.i].text == ".":
                self.i += 1
            else:
                break
        if self.i < self.n and self.tokens[self.i].text == "<":
            self.skip_balanced("<", ">")
        if self.i < self.n and self.tokens[self.i].text == "(":
            self.skip_balanced("(", ")")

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
                    # 看换行后是否继续当前表达式（如 `.foo`、`?.`、`+`、`&&`、`||`、`else`、`catch`、`finally`、`{`）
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
                    # 否则判断为表达式结束
                    self.i = j
                    return
            self.i += 1

    def parse(self) -> list[str]:
        self.parse_scope(owners=[], is_enum=False)
        return self.entries

    def parse_scope(self, owners: list[str], is_enum: bool) -> None:
        # 枚举类先消费枚举常量，直到 ';' 或 '}'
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

            # 跳过注解与修饰符前的空白
            while self.i < self.n:
                self.skip_nl()
                if self.i < self.n and self.tokens[self.i].text == "@":
                    self.skip_annotation()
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

            # 收集修饰符（注意 `fun interface`）
            mods: list[str] = []
            while self.i < self.n:
                self.skip_nl()
                if self.i >= self.n:
                    break
                cur = self.tokens[self.i]
                if cur.text == "@":
                    self.skip_annotation()
                    continue
                if cur.kind == "ID" and cur.text in MODIFIERS:
                    mods.append(cur.text)
                    self.i += 1
                    continue
                # `fun interface` 特殊语法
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

            # 匿名 companion object { ... }（companion 已被吸入 mods）
            if "companion" in mods and cur.text == "object":
                self.parse_type_decl(owners, mods)
                continue

            if cur.kind == "ID" and cur.text in DECL_KEYWORDS:
                if cur.text in TYPE_DECL_KEYWORDS:
                    self.parse_type_decl(owners, mods)
                elif cur.text == "fun":
                    self.parse_fun_decl(owners, mods)
                elif cur.text in ("val", "var"):
                    self.parse_prop_decl(owners, mods)
                elif cur.text == "typealias":
                    self.parse_typealias_decl(owners, mods)
                elif cur.text == "constructor":
                    self.parse_constructor_decl(owners, mods)
                continue

            # 兜底：跳过无法识别的语句或块，避免死循环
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
        # 跳过 get()/set(...) 及其 '=' 表达式或 '{...}' 块
        self.i += 1  # get/set
        self.skip_nl()
        if self.i < self.n and self.tokens[self.i].text == "(":
            self.skip_balanced("(", ")")
        self.skip_nl()
        if self.i < self.n and self.tokens[self.i].text == "=":
            self.i += 1
            self.skip_statement_expr()
        elif self.i < self.n and self.tokens[self.i].text == "{":
            self.skip_balanced("{", "}")

    def record(self, owners: list[str], decl: str) -> None:
        prefix = ".".join(owners) + "." if owners else ""
        self.entries.append(f"{self.pkg} :: {prefix}{decl}")

    def is_public(self, mods: list[str]) -> bool:
        return not any(m in SKIP_VISIBILITY for m in mods)

    def parse_type_decl(self, owners: list[str], mods: list[str]) -> None:
        kw = self.tokens[self.i].text  # class / interface / object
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

        # 类型参数 <...>
        self.skip_nl()
        if self.i < self.n and self.tokens[self.i].text == "<":
            header.extend(self.read_balanced("<", ">"))

        # 可选主构造器修饰符（如 private constructor(...) / internal constructor(...) / constructor(...)）
        self.skip_nl()
        ctor_private = False
        saved = self.i
        ctor_mods: list[str] = []
        while self.i < self.n and self.tokens[self.i].text == "@":
            self.skip_annotation()
            self.skip_nl()
        while self.i < self.n and self.tokens[self.i].kind == "ID" and self.tokens[self.i].text in MODIFIERS:
            ctor_mods.append(self.tokens[self.i].text)
            self.i += 1
            self.skip_nl()
        if self.i < self.n and self.tokens[self.i].text == "constructor":
            ctor_private = any(m in SKIP_VISIBILITY for m in ctor_mods)
            self.i += 1
            self.skip_nl()
        else:
            # 不是 constructor 修饰符，回退
            self.i = saved

        # 主构造器参数列表 (...)
        if self.i < self.n and self.tokens[self.i].text == "(":
            params = self.read_balanced("(", ")")
            if not ctor_private:
                header.extend(self.clean_ctor_params(params))

        # 父类/接口列表 `: ...` 直到 '{' 或换行后的非延续/下个声明
        self.skip_nl()
        if self.i < self.n and self.tokens[self.i].text == ":":
            self.i += 1
            super_toks = self.read_supertypes_until_body()
            if super_toks:
                header.append(Token("SYM", ":"))
                header.extend(super_toks)

        # 可选 where 子句
        self.skip_nl()
        if self.i < self.n and self.tokens[self.i].text == "where":
            while self.i < self.n and self.tokens[self.i].text != "{" and self.tokens[self.i].kind != "NL":
                header.append(self.tokens[self.i])
                self.i += 1

        public_type = self.is_public(mods)
        if public_type and not is_companion:
            self.record(owners, format_tokens(header))

        # 类体 { ... }
        self.skip_nl()
        if self.i < self.n and self.tokens[self.i].text == "{":
            self.i += 1
            if public_type:
                self.parse_scope(owners + [name], is_enum=("enum" in mods))
            else:
                # 跳过整个非公开类型体
                depth = 1
                while self.i < self.n and depth > 0:
                    if self.tokens[self.i].text == "{":
                        depth += 1
                    elif self.tokens[self.i].text == "}":
                        depth -= 1
                    self.i += 1

    def clean_ctor_params(self, params: list[Token]) -> list[Token]:
        """保留主构造参数列表，剥离内部 `@Annotation(...)`（避免注解噪音），不泄露为独立声明。"""
        out: list[Token] = []
        j = 0
        m = len(params)
        while j < m:
            tok = params[j]
            if tok.kind == "NL":
                j += 1
                continue
            if tok.text == "@":
                # 保留 @Composable 标记类型参数，其余注解略过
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
        """读取类型声明的 `: SuperType, Interface` 头部，剔除父类构造实参，停在 `{` 或声明结尾。"""
        out: list[Token] = []
        paren = angle = 0
        while self.i < self.n:
            tok = self.tokens[self.i]
            if tok.text == "(":
                # 父类构造调用实参跳过，不进入公开 API 签名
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
                    # 若逗号在行尾，延续到下一行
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

    def parse_constructor_decl(self, owners: list[str], mods: list[str]) -> None:
        self.i += 1  # constructor
        self.skip_nl()
        params: list[Token] = []
        if self.i < self.n and self.tokens[self.i].text == "(":
            params = self.clean_ctor_params(self.read_balanced("(", ")"))
        # 跳过 `: this(...)` / `: super(...)`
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
            self.record(owners, format_tokens(header))

    def parse_fun_decl(self, owners: list[str], mods: list[str]) -> None:
        self.i += 1  # 'fun'
        header: list[Token] = [Token("ID", m) for m in mods if m != "public"] + [Token("ID", "fun")]

        self.skip_nl()
        # 可选泛型参数 <T, R>
        if self.i < self.n and self.tokens[self.i].text == "<":
            header.extend(self.read_balanced("<", ">"))
            self.skip_nl()

        # 函数名（可能带接收者类型，如 LazyListScope.clearCardItems / Modifier.liquidGlass / BoxScope.CoverBadge）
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

        # 完整参数列表 (...)（严格配平括号，保留全部参数及其默认值）
        if self.i < self.n and self.tokens[self.i].text == "(":
            header.extend(self.clean_ctor_params(self.read_balanced("(", ")")))

        # 可选返回类型 `: ReturnType` 与 `where` 子句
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

        # 跳过函数实现体（`{ ... }` 或 `= ...`）
        self.skip_nl()
        if self.i < self.n and self.tokens[self.i].text == "{":
            self.skip_balanced("{", "}")
        elif self.i < self.n and self.tokens[self.i].text == "=":
            self.i += 1
            self.skip_statement_expr()

        if self.is_public(mods) and "override" not in mods:
            self.record(owners, format_tokens(header))

    def parse_prop_decl(self, owners: list[str], mods: list[str]) -> None:
        kw = self.tokens[self.i].text  # val / var
        self.i += 1
        header: list[Token] = [Token("ID", m) for m in mods if m != "public"] + [Token("ID", kw)]

        self.skip_nl()
        if self.i < self.n and self.tokens[self.i].text == "<":
            header.extend(self.read_balanced("<", ">"))
            self.skip_nl()

        # 属性名（可带接收者，如 `Clear.colors` 或 `BoxScope.foo`）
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

        # 可选显式类型 `: Type`
        self.skip_nl()
        if self.i < self.n and self.tokens[self.i].text == ":":
            header.append(self.tokens[self.i])
            self.i += 1
            header.extend(self.read_type_expr())

        # 跳过初始化器 `= expr` 或委托 `by expr`
        self.skip_nl()
        if self.i < self.n and self.tokens[self.i].text in ("=", "by"):
            self.i += 1
            self.skip_statement_expr()

        # 跳过紧跟的自定义 getter/setter（包括 `private set` / `@Composable get() = ...`）
        while self.i < self.n:
            saved = self.i
            self.skip_nl()
            while self.i < self.n and self.tokens[self.i].text == "@":
                self.skip_annotation()
                self.skip_nl()
            acc_mods: list[str] = []
            while self.i < self.n and self.tokens[self.i].kind == "ID" and self.tokens[self.i].text in MODIFIERS:
                acc_mods.append(self.tokens[self.i].text)
                self.i += 1
                self.skip_nl()
            if self.i < self.n and self.tokens[self.i].text in ("get", "set"):
                nxt = self.peek(1)
                if nxt is not None and nxt.text == "(":
                    self.skip_accessor()
                    continue
                if self.tokens[self.i].text == "set" and (nxt is None or nxt.kind == "NL" or nxt.text in (";", "}")):
                    # `private set` 无参数简写
                    self.i += 1
                    continue
            self.i = saved
            break

        if self.is_public(mods) and "override" not in mods:
            self.record(owners, format_tokens(header))

    def parse_typealias_decl(self, owners: list[str], mods: list[str]) -> None:
        self.i += 1  # typealias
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
            self.record(owners, format_tokens(header))

    def read_type_expr(self) -> list[Token]:
        """读取返回类型或属性类型（支持函数类型 `(@Composable (Int) -> Unit)?`、泛型 `<A, B>`）。"""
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
                    # 看换行后是不是 `->` 或 `.` 续接类型
                    j = self.i + 1
                    while j < self.n and self.tokens[j].kind == "NL":
                        j += 1
                    if j < self.n and self.tokens[j].text in ("->", "."):
                        self.i = j
                        continue
                    return out
                # 防止把同行后面的 `get()` / `set(` 吃进类型
                if tok.text in ("get", "set") and (self.peek(1) and self.peek(1).text == "("):
                    return out
                if tok.text == "@" and out:
                    # 修饰后续 `get()` 的注解（如 `@Composable get() = ...`）
                    return out
            if tok.kind != "NL":
                out.append(tok)
            self.i += 1
        return out


def extract_source_api(src: str) -> list[str]:
    """直接从 Kotlin 源码字符串提取公开 API 签名列表（便于单元测试）。"""
    parser = KotlinApiParser(tokenize(src))
    return parser.parse()


def extract_file_api(path: pathlib.Path, root: pathlib.Path) -> list[str]:
    return extract_source_api(path.read_text(encoding="utf-8"))


def build_snapshot(src_root: pathlib.Path) -> str:
    items: list[str] = []
    for kt in sorted(src_root.rglob("*.kt")):
        items.extend(extract_file_api(kt, src_root))
    unique = sorted(set(items))
    header = "# ClearKit Public API Snapshot (auto-generated by tools/check_api.py --update)\n"
    return header + "\n".join(unique) + "\n"


def main() -> int:
    ap = argparse.ArgumentParser(description="检查或刷新 ClearKit 公开 Kotlin API 签名快照")
    ap.add_argument("--update", action="store_true", help="将当前公开 API 写入 ui/api/*.api")
    args = ap.parse_args()

    API_DIR.mkdir(parents=True, exist_ok=True)
    failed = False

    for name, src_root in MODULES.items():
        if not src_root.is_dir():
            print(f"错误：未找到源码目录 {src_root}", file=sys.stderr)
            return 2
        actual = build_snapshot(src_root)
        target = API_DIR / f"{name}.api"
        if args.update:
            target.write_text(actual, encoding="utf-8")
            count = len(actual.splitlines()) - 1
            print(f"已更新 {target.relative_to(REPO)}（{count} 条公开声明）")
            continue

        if not target.is_file():
            print(f"错误：缺少 API 基线文件 {target.relative_to(REPO)}，请先运行 python3 tools/check_api.py --update", file=sys.stderr)
            failed = True
            continue
        expected = target.read_text(encoding="utf-8")
        if actual != expected:
            failed = True
            print(f"错误：{name} 公开 API 与基线 {target.relative_to(REPO)} 不一致：", file=sys.stderr)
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

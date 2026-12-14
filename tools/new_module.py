#!/usr/bin/env python3
"""
从 ClearKit 的模板（starter/）生成一个新的净界模块项目。

用法（参数都要给，不会交互提问）：

    python3 tools/new_module.py \
        --out ~/projects/foo-clear \
        --name 某某净界 --host 某某视频 \
        --host-package com.foo.video \
        --package io.github.wzgrx.fooclear \
        --code FooClear \
        --repo wzgrx/FooClear \
        [--launch-activity com.foo.video.MainActivity] \
        [--accent "#D6336C"] \
        [--preset single|multi]

做的事：
1. 把 starter/ 复制到 --out（不复制 build、.gradle 这些构建产物）；
2. 替换占位：包名 io.github.clearkit.starter、模块英文名 ClearStarter / clearstarter、仓库 OWNER/ClearStarter、
   宿主包名 com.example.host、启动页、中文名【模块】【宿主】；
3. 若指定 --accent，按 WCAG AA ≥ 4.5:1 算法自动推导浅/深强调组并同步写入 App 端 Theme.kt 与宿主端 HostTheme.kt；
4. 若指定 --preset multi，额外生成多目标聚合模块架构指南 docs/MULTI_TARGET_GUIDE.md；
5. 把源码目录 io/github/clearkit/starter 挪到新包名对应的目录，恢复可执行权限，并校验零占位残留。
"""
import argparse
import os
import re
import shutil
import stat
import sys
import tempfile
from pathlib import Path

KIT = Path(__file__).resolve().parent.parent
STARTER = KIT / "starter"
SKIP_DIRS = {"build", ".gradle", ".kotlin", ".idea", "out", ".git"}
SKIP_FILES = {"local.properties"}
TEXT_EXT = {
    ".kt", ".kts", ".xml", ".md", ".sh", ".py", ".yaml", ".yml", ".json", ".list", ".prop", ".properties",
    ".toml", ".html", ".txt", ".pro", ".gitignore", ".commit", ".bat", "",
}
OLD_PKG = "io.github.clearkit.starter"


def fail(msg: str) -> None:
    print("错误：" + msg, file=sys.stderr)
    sys.exit(1)


def parse_hex_rgb(text: str) -> tuple[int, int, int]:
    s = text.strip().lstrip("#")
    if not re.fullmatch(r"[0-9a-fA-F]{6}", s):
        fail(f"--accent 必须是 6 位十六进制颜色，例如 #D6336C：{text}")
    return int(s[0:2], 16), int(s[2:4], 16), int(s[4:6], 16)


def _mix_rgb(a: tuple[int, int, int], b: tuple[int, int, int], t: float) -> tuple[int, int, int]:
    return tuple(max(0, min(255, round(a[i] + (b[i] - a[i]) * t))) for i in range(3))


def _rel_luminance(rgb: tuple[int, int, int]) -> float:
    def ch(v: int) -> float:
        x = v / 255.0
        return x / 12.92 if x <= 0.03928 else ((x + 0.055) / 1.055) ** 2.4
    return 0.2126 * ch(rgb[0]) + 0.7152 * ch(rgb[1]) + 0.0722 * ch(rgb[2])


def contrast_ratio_rgb(a: tuple[int, int, int], b: tuple[int, int, int]) -> float:
    la, lb = _rel_luminance(a) + 0.05, _rel_luminance(b) + 0.05
    return max(la, lb) / min(la, lb)


def _ensure_contrast(fg: tuple[int, int, int], bg: tuple[int, int, int], target: tuple[int, int, int], min_ratio: float = 4.5):
    if contrast_ratio_rgb(fg, bg) >= min_ratio:
        return fg
    for step in range(1, 21):
        cand = _mix_rgb(fg, target, step / 20.0)
        if contrast_ratio_rgb(cand, bg) >= min_ratio:
            return cand
    return target


def _best_on(bg: tuple[int, int, int]) -> tuple[int, int, int]:
    white, dark = (255, 255, 255), (26, 26, 26)
    return dark if contrast_ratio_rgb(dark, bg) > contrast_ratio_rgb(white, bg) else white


def _hex(rgb: tuple[int, int, int]) -> str:
    return f"{rgb[0]:02X}{rgb[1]:02X}{rgb[2]:02X}"


def derive_accent_tokens(seed_hex: str) -> dict[str, str]:
    seed = parse_hex_rgb(seed_hex)
    white, black = (255, 255, 255), (0, 0, 0)
    dark_ground, dark_surface = (15, 20, 19), (24, 32, 32)
    light_on = _best_on(seed)
    light_soft = _mix_rgb(white, seed, 0.12)
    light_ink = _ensure_contrast(_mix_rgb(seed, black, 0.25), white, (17, 19, 23))
    dark_accent = _mix_rgb(seed, white, 0.45)
    dark_on = _best_on(dark_accent)
    dark_soft = _mix_rgb(dark_ground, seed, 0.24)
    dark_ink = _ensure_contrast(_mix_rgb(dark_accent, white, 0.30), dark_surface, white)
    dark_hero = _mix_rgb(dark_ground, seed, 0.35)
    return {
        "light_accent": _hex(seed),
        "light_on": _hex(light_on),
        "light_soft": _hex(light_soft),
        "light_ink": _hex(light_ink),
        "dark_accent": _hex(dark_accent),
        "dark_on": _hex(dark_on),
        "dark_soft": _hex(dark_soft),
        "dark_ink": _hex(dark_ink),
        "dark_hero": _hex(dark_hero),
    }


def apply_accent(root: Path, package: str, seed_hex: str) -> dict[str, str]:
    t = derive_accent_tokens(seed_hex)
    pkg_rel = Path(*package.split("."))
    matched_files = 0
    theme_kt = root / "app" / "src" / "main" / "kotlin" / pkg_rel / "app" / "ui" / "theme" / "Theme.kt"
    if theme_kt.is_file():
        s = theme_kt.read_text(encoding="utf-8")
        # 兼容 v2.3 ClearKit 单源委托种子与历史静态色槽
        repl = [
            ("val DEFAULT_ACCENT_COLOR = Color(0xFF0B6E69)", f"val DEFAULT_ACCENT_COLOR = Color(0xFF{t['light_accent']})"),
            ("accent = Color(0xFF0B6E69),", f"accent = Color(0xFF{t['light_accent']}),"),
            ("onAccent = Color.White,", f"onAccent = Color(0xFF{t['light_on']}),"),
            ("accentSoft = Color(0xFFDCF1EE),", f"accentSoft = Color(0xFF{t['light_soft']}),"),
            ("accentInk = Color(0xFF08524E),", f"accentInk = Color(0xFF{t['light_ink']}),"),
            ("ok = Color(0xFF0B6E69),", f"ok = Color(0xFF{t['light_accent']}),"),
            ("hero = Color(0xFF0B6E69),", f"hero = Color(0xFF{t['light_accent']}),"),
            ("accent = Color(0xFF4FD1C5),", f"accent = Color(0xFF{t['dark_accent']}),"),
            ("onAccent = Color(0xFF00302C),", f"onAccent = Color(0xFF{t['dark_on']}),"),
            ("accentSoft = Color(0xFF1E3F3C),", f"accentSoft = Color(0xFF{t['dark_soft']}),"),
            ("accentInk = Color(0xFF7FE3DA),", f"accentInk = Color(0xFF{t['dark_ink']}),"),
            ("ok = Color(0xFF4FD1C5),", f"ok = Color(0xFF{t['dark_accent']}),"),
            ("hero = Color(0xFF133B38),", f"hero = Color(0xFF{t['dark_hero']}),"),
        ]
        hits = 0
        for old, new in repl:
            if old in s:
                hits += 1
                s = s.replace(old, new)
        if hits == 0:
            fail(f"--accent 未能在 {theme_kt.relative_to(root).as_posix()} 中匹配到任何强调色替换锚点")
        theme_kt.write_text(s, encoding="utf-8", newline="\n")
        matched_files += 1

    host_theme = root / "hook" / "ui" / "src" / "main" / "kotlin" / pkg_rel / "hook" / "ui" / "HostTheme.kt"
    if host_theme.is_file():
        s = host_theme.read_text(encoding="utf-8")
        repl = [
            ('const val DEFAULT_ACCENT_HEX = "#0B6E69"', f'const val DEFAULT_ACCENT_HEX = "#{t["light_accent"]}"'),
            ('val accent = c("#0B6E69", "#4FD1C5")', f'val accent = c("#{t["light_accent"]}", "#{t["dark_accent"]}")'),
            ('val onAccent = c("#FFFFFF", "#00302C")', f'val onAccent = c("#{t["light_on"]}", "#{t["dark_on"]}")'),
            ('val accentText = c("#0B6E69", "#4FD1C5")', f'val accentText = c("#{t["light_ink"]}", "#{t["dark_ink"]}")'),
            ('val accentSoft = c("#DCF1EE", "#1E3F3C")', f'val accentSoft = c("#{t["light_soft"]}", "#{t["dark_soft"]}")'),
            ('val onAccentSoft = c("#08524E", "#7FE3DA")', f'val onAccentSoft = c("#{t["light_ink"]}", "#{t["dark_ink"]}")'),
            ('val ok = c("#0B6E69", "#4FD1C5")', f'val ok = c("#{t["light_accent"]}", "#{t["dark_accent"]}")'),
            ('val inverseAccent = c("#4FD1C5", "#0B6E69")', f'val inverseAccent = c("#{t["dark_accent"]}", "#{t["light_accent"]}")'),
            ('val onInverseAccent = c("#00302C", "#FFFFFF")', f'val onInverseAccent = c("#{t["dark_on"]}", "#{t["light_on"]}")'),
            ('val okSoft = c("#DCF1EE", "#1E3F3C")', f'val okSoft = c("#{t["light_soft"]}", "#{t["dark_soft"]}")'),
        ]
        hits = 0
        for old, new in repl:
            if old in s:
                hits += 1
                s = s.replace(old, new)
        if hits == 0:
            fail(f"--accent 未能在 {host_theme.relative_to(root).as_posix()} 中匹配到任何强调色替换锚点")
        host_theme.write_text(s, encoding="utf-8", newline="\n")
        matched_files += 1

    if matched_files == 0:
        fail("--accent 替换失败：未在生成工程中找到 Theme.kt 或 HostTheme.kt")
    return t


def write_multi_target_guide(root: Path, name: str, code: str) -> None:
    doc = root / "docs" / "MULTI_TARGET_GUIDE.md"
    doc.parent.mkdir(parents=True, exist_ok=True)
    doc.write_text(
        f"""# {name}（{code}）多目标聚合架构指引

本项目以 `--preset multi` 生成，适合同时覆盖多个宿主应用（参考 ClearKit 家族多目标模块分层）：

## 推荐模块拆分
- `:core:model` / `:core:settings` / `:core:symbols`：跨目标共享的数据模型、配置存储与符号描述。
- `:core:hook-runtime` / `:core:host-ui`：基于 ClearKit `:clearkit-view` 的宿主悬浮胶囊、拖拽抽屉与队列 Toast，各目标共享一套宿主端控件。
- `:target:<app>`：每个宿主独立成模块，各自维护声明式功能注册表、实物预览与 DexKit 符号查询，互不泄漏包名与内部类。
- `:app`：聚合全部 `:target:*` 目标面板，复用 `:clearkit-ui` 的 `ClearShell(adaptive = true)`、`LazyPageFrame`、`HeroCarousel` 与 `LivePreviewCanvas`。
""",
        encoding="utf-8",
        newline="\n",
    )


def check_args(a) -> None:
    if not re.fullmatch(r"[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*){2,}", a.package):
        fail(f"--package 要像 io.github.你的名字.模块名（全小写，至少三段）：{a.package}")
    if not re.fullmatch(r"[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z][a-zA-Z0-9_]*)+", a.host_package):
        fail(f"--host-package 不像包名：{a.host_package}")
    if not re.fullmatch(r"[A-Z][A-Za-z0-9]+", a.code):
        fail(f"--code 要用英文大驼峰，例如 FooClear：{a.code}")
    if not re.fullmatch(r"[\w.-]+/[\w.-]+", a.repo):
        fail(f"--repo 要写成 所有者/仓库名：{a.repo}")
    if a.launch_activity and "." not in a.launch_activity:
        fail(f"--launch-activity 要写完整类名：{a.launch_activity}")
    if a.accent:
        parse_hex_rgb(a.accent)
    if not a.name.strip() or not a.host.strip():
        fail("--name 和 --host 不能是空的")
    if not STARTER.is_dir():
        fail(f"找不到模板目录 {STARTER}")


def copy_tree(dst: Path) -> None:
    def ignore(_dir, names):
        return [n for n in names if n in SKIP_DIRS or n in SKIP_FILES]
    shutil.copytree(STARTER, dst, ignore=ignore)


def ensure_executables(root: Path) -> None:
    """确保 gradlew、scripts/*、.githooks/* 具备可执行权限。"""
    candidates = [root / "gradlew"]
    scripts_dir = root / "scripts"
    if scripts_dir.is_dir():
        candidates += [p for p in scripts_dir.iterdir() if p.is_file() and p.suffix in {".sh", ".py"}]
    hooks_dir = root / ".githooks"
    if hooks_dir.is_dir():
        candidates += [p for p in hooks_dir.iterdir() if p.is_file()]
    for p in candidates:
        if p.is_file():
            mode = p.stat().st_mode
            p.chmod(mode | stat.S_IXUSR | stat.S_IXGRP | stat.S_IXOTH)


def replacements(a):
    pairs = [
        ("OWNER/ClearStarter", a.repo),
        (OLD_PKG, a.package),
        ("io/github/clearkit/starter", a.package.replace(".", "/")),
        ("ClearStarter", a.code),
        ("clearstarter", a.code.lower()),
    ]
    if a.launch_activity:
        pairs.append(("com.example.host.MainActivity", a.launch_activity))
    pairs += [
        ("com.example.host", a.host_package),
        ("【模块】", a.name),
        ("【宿主】", a.host),
    ]
    return pairs


def rewrite_text(root: Path, pairs) -> int:
    # 单次正则扫描替换（长键在前），避免替换结果被后续占位词再次误替换
    ordered = sorted(pairs, key=lambda kv: len(kv[0]), reverse=True)
    mapping = dict(ordered)
    pattern = re.compile("|".join(re.escape(k) for k, _ in ordered)) if ordered else None
    n = 0
    for p in root.rglob("*"):
        if not p.is_file() or (p.suffix not in TEXT_EXT and p.name not in {"gradlew"}):
            continue
        raw = p.read_bytes()
        try:
            s_raw = raw.decode("utf-8")
        except UnicodeDecodeError:
            continue
        s = s_raw.replace("\r\n", "\n").replace("\r", "\n")
        t = pattern.sub(lambda m: mapping[m.group(0)], s) if pattern else s
        rel_parts = p.relative_to(root).parts
        is_bat = p.suffix.lower() == ".bat"
        is_unix_script = p.name == "gradlew" or p.suffix == ".sh" or ".githooks" in rel_parts
        needs_lf_fix = is_unix_script and b"\r" in raw
        if t != s or needs_lf_fix:
            p.write_text(t, encoding="utf-8", newline="\r\n" if is_bat else "\n")
            if t != s:
                n += 1
    return n


def move_packages(root: Path, package: str) -> int:
    old_rel = Path("io/github/clearkit/starter")
    new_rel = Path(*package.split("."))
    moved = 0
    for src_root in [d for d in root.rglob("kotlin") if d.is_dir()]:
        old = src_root / old_rel
        if not old.is_dir():
            continue
        new = src_root / new_rel
        if old.resolve() == new.resolve():
            continue
        # 经同源根临时目录中转，安全支持新包名为旧包前缀或子包（如 io.github.clearkit.starter.xxx）
        tmp_stage = Path(tempfile.mkdtemp(prefix=".pkgmove-", dir=src_root))
        staged = tmp_stage / "pkg"
        try:
            shutil.move(str(old), str(staged))
            d = old.parent
            while d != src_root and d.is_dir() and not any(d.iterdir()):
                d.rmdir()
                d = d.parent
            new.parent.mkdir(parents=True, exist_ok=True)
            if new.exists():
                for child in list(staged.iterdir()):
                    shutil.move(str(child), str(new / child.name))
            else:
                shutil.move(str(staged), str(new))
        finally:
            shutil.rmtree(tmp_stage, ignore_errors=True)
        moved += 1
    return moved


def _path_prefixes(posix_path: str) -> set[str]:
    parts = [seg for seg in posix_path.split("/") if seg]
    return {"/".join(parts[:i]) for i in range(1, len(parts) + 1)}


def leftovers(root: Path, launch_given: bool, *, package: str = "", code: str = "", repo: str = ""):
    bad = [OLD_PKG, "ClearStarter", "clearstarter", "【模块】", "【宿主】", "OWNER/"]
    if launch_given:
        bad.append("com.example.host")
    # 避免 --code / --package / --repo 本身合法包含占位子串（如 MyClearStarter 或旧包前缀）时误杀
    exempt_tokens: list[str] = []
    if repo and repo != "OWNER/ClearStarter":
        exempt_tokens.append(repo)
    if package and package != OLD_PKG:
        exempt_tokens.append(package)
        exempt_tokens.append(package.replace(".", "/"))
    if code and code != "ClearStarter":
        exempt_tokens.append(code)
    if code and code.lower() != "clearstarter":
        exempt_tokens.append(code.lower())
    exempt_tokens = sorted(set(exempt_tokens), key=len, reverse=True)

    hits = []
    for p in root.rglob("*"):
        if not p.is_file() or (p.suffix not in TEXT_EXT and p.name not in {"gradlew"}):
            continue
        try:
            s = p.read_text(encoding="utf-8")
        except UnicodeDecodeError:
            continue
        checked = s
        for tok in exempt_tokens:
            checked = checked.replace(tok, "")
        for b in bad:
            if b in checked:
                hits.append(f"{p.relative_to(root).as_posix()}: {b}")
    new_pkg_posix = package.replace(".", "/") if package else ""
    allowed_prefixes = _path_prefixes(new_pkg_posix) if (new_pkg_posix and "clearkit/starter" in new_pkg_posix) else set()
    for p in root.rglob("*"):
        rel_posix = p.relative_to(root).as_posix()
        if "clearkit/starter" in rel_posix:
            if new_pkg_posix and "clearkit/starter" in new_pkg_posix:
                if new_pkg_posix in rel_posix:
                    continue
                if p.is_dir() and any(rel_posix.endswith(pref) for pref in allowed_prefixes):
                    continue
            hits.append(f"目录没挪走：{rel_posix}")
    return hits


def main() -> None:
    ap = argparse.ArgumentParser(description="从 ClearKit 模板生成新的净界模块")
    ap.add_argument("--out", required=True, help="新项目目录（必须不存在）")
    ap.add_argument("--name", required=True, help="模块中文名，例如 某某净界（先和维护者确认）")
    ap.add_argument("--host", required=True, help="宿主中文名，例如 某某视频")
    ap.add_argument("--host-package", required=True, help="宿主包名，例如 com.foo.video")
    ap.add_argument("--package", required=True, help="模块包名（也是代码包名），例如 io.github.wzgrx.fooclear")
    ap.add_argument("--code", required=True, help="模块英文名（大驼峰），例如 FooClear")
    ap.add_argument("--repo", required=True, help="GitHub 仓库，例如 wzgrx/FooClear")
    ap.add_argument("--launch-activity", default="", help="宿主启动页完整类名（不知道就先不给，见 docs/11「查启动页类名」）")
    ap.add_argument("--accent", default="", help="可选：6 位强调色种子（例如 #D6336C），自动按 WCAG AA 推导并写入双端主题")
    ap.add_argument("--preset", choices=["single", "multi"], default="single", help="工程预设：single（单宿主）或 multi（多目标聚合）")
    a = ap.parse_args()
    check_args(a)
    out = Path(os.path.expanduser(a.out)).resolve()
    if out.exists() or out.is_symlink():
        fail(f"{out} 已经存在；换个目录，或者确认没用后自己删掉")

    # 在同父目录独占临时目录内完成全部生成与校验，绝不在失败或并发冲突时误删已有的 out 目录
    out.parent.mkdir(parents=True, exist_ok=True)
    tmp_dir = Path(tempfile.mkdtemp(prefix=f".{out.name}.tmp-", dir=out.parent))
    staging = tmp_dir / "project"
    try:
        copy_tree(staging)
        changed = rewrite_text(staging, replacements(a))
        moved = move_packages(staging, a.package)
        accent_tokens = apply_accent(staging, a.package, a.accent) if a.accent else None
        if a.preset == "multi":
            write_multi_target_guide(staging, a.name, a.code)
        ensure_executables(staging)
        left = leftovers(staging, bool(a.launch_activity), package=a.package, code=a.code, repo=a.repo)
        if left:
            print("错误：还有没替换的占位（已自动清理临时目录）：", file=sys.stderr)
            for h in left[:40]:
                print("  " + h, file=sys.stderr)
            sys.exit(1)
        if out.exists() or out.is_symlink():
            fail(f"{out} 已经存在；换个目录，或者确认没用后自己删掉")
        try:
            os.rename(staging, out)
        except OSError as exc:
            if out.exists() or out.is_symlink():
                fail(f"{out} 已经存在；换个目录，或者确认没用后自己删掉")
            raise exc
    finally:
        shutil.rmtree(tmp_dir, ignore_errors=True)
    print(f"已生成 {out}：替换了 {changed} 个文件，挪了 {moved} 个源码目录")
    if accent_tokens:
        print(f"已应用强调色种子 #{accent_tokens['light_accent']}（浅色 ink #{accent_tokens['light_ink']} / 深色 accent #{accent_tokens['dark_accent']}）")
    if a.preset == "multi":
        print("已生成多目标聚合指引：docs/MULTI_TARGET_GUIDE.md")
    dexadapt_override = os.environ.get("DEXADAPT_DIR", "").strip()
    dexadapt = (out / dexadapt_override) if dexadapt_override else (out.parent / "dexadapt")
    candidates = [out.parent / "ClearKit", out.parent / "clear-kit"]
    override = os.environ.get("CLEARKIT_DIR", "")
    if override.strip():
        candidates.insert(0, out / override)
    has_clearkit = any((p / "ui/compose").is_dir() and (p / "ui/view").is_dir() for p in candidates)
    print()
    print("下一步：")
    if not dexadapt.is_dir():
        print(f"  0. 没找到 {dexadapt}：DexAdapt 要和项目并排放（见 ClearKit docs/10-environment.md「DexAdapt」）")
    if not has_clearkit:
        print("  0b. 未找到共用 UI 库，请设置 CLEARKIT_DIR 或将仓库放在 ../ClearKit 或 ../clear-kit（见 ClearKit ui/README.md）")
    print(f"  1. cd {out} && git init && git config core.hooksPath .githooks && git add -A && git commit -m '从 ClearKit 模板生成'")
    print("  2. scripts/verify.sh --fast   # 应该全部通过")
    if not a.launch_activity:
        print("  3. 宿主启动页类名还没填：按 ClearKit docs/11-cookbook.md「查启动页类名」改 ExampleSymbols.kt")
    print("  4. 读新项目的 AGENTS.md，从 docs/TASKS.md 的 T01 开始")


if __name__ == "__main__":
    main()

#!/usr/bin/env python3
"""ClearKit 工具链与模板卫生单测（仅使用 Python 标准库）。"""
import ast
import importlib.util
import os
from pathlib import Path
import re
import stat
import subprocess
import sys
import tempfile
import unittest
import xml.etree.ElementTree as ET

KIT = Path(__file__).resolve().parent.parent
ANDROID_NS = "{http://schemas.android.com/apk/res/android}"


def _load_module(name: str, path: Path):
    spec = importlib.util.spec_from_file_location(name, path)
    mod = importlib.util.module_from_spec(spec)
    assert spec and spec.loader
    sys.modules[name] = mod
    spec.loader.exec_module(mod)
    return mod


svg2vector = _load_module("svg2vector", KIT / "tools" / "svg2vector.py")
new_module = _load_module("new_module", KIT / "tools" / "new_module.py")
check_api = _load_module("check_api", KIT / "tools" / "check_api.py")
check_docs = _load_module("check_docs", KIT / "tools" / "check_docs.py")
verify_ext = _load_module("verify_external_consumers", KIT / "tools" / "verify_external_consumers.py")


class Svg2VectorTest(unittest.TestCase):
    def test_all_bundled_svgs_convert_to_valid_xml_within_viewport(self):
        svg_dir = KIT / "blender" / "specs" / "svg"
        svgs = sorted(svg_dir.glob("*.svg"))
        self.assertTrue(svgs, "blender/specs/svg 下应至少有一个示例 SVG")
        for svg in svgs:
            xml_text = svg2vector.convert(str(svg), size=108, fit=0.6)
            root = ET.fromstring(xml_text)
            self.assertEqual(root.tag, "vector")
            vw = float(root.attrib[ANDROID_NS + "viewportWidth"])
            vh = float(root.attrib[ANDROID_NS + "viewportHeight"])
            self.assertAlmostEqual(vw, 108.0)
            self.assertAlmostEqual(vh, 108.0)
            paths = list(root.findall("path"))
            self.assertTrue(paths, f"{svg.name} 未生成任何 <path>")
            for p in paths:
                d = p.attrib[ANDROID_NS + "pathData"]
                self.assertTrue(d.strip(), f"{svg.name} 生成了空 pathData")
                # 逐命令解析端点坐标，校验落在 [0, 108] 画布内（不把弧线旋转角 -28 等误判为坐标）
                toks = re.findall(r"[MmLlHhVvCcSsQqTtAaZz]|[-+]?(?:\d+\.?\d*|\.\d+)(?:[eE][-+]?\d+)?", d)
                idx = 0
                cmd = None
                cx = cy = 0.0
                points = []
                while idx < len(toks):
                    t = toks[idx]
                    if re.fullmatch(r"[A-Za-z]", t):
                        cmd = t
                        idx += 1
                        if cmd in "Zz":
                            continue
                    assert cmd is not None
                    up = cmd.upper()
                    rel = cmd.islower()
                    n = svg2vector.ARGC[up]
                    args = [float(x) for x in toks[idx : idx + n]]
                    idx += n
                    if up in "MLT":
                        cx = cx + args[0] if rel else args[0]
                        cy = cy + args[1] if rel else args[1]
                        points.append((cx, cy))
                    elif up == "H":
                        cx = cx + args[0] if rel else args[0]
                        points.append((cx, cy))
                    elif up == "V":
                        cy = cy + args[0] if rel else args[0]
                        points.append((cx, cy))
                    elif up in "CSQ":
                        for k in range(0, n, 2):
                            px = cx + args[k] if rel else args[k]
                            py = cy + args[k + 1] if rel else args[k + 1]
                            points.append((px, py))
                        cx, cy = points[-1]
                    elif up == "A":
                        cx = cx + args[5] if rel else args[5]
                        cy = cy + args[6] if rel else args[6]
                        points.append((cx, cy))
                    if up == "M":
                        cmd = "l" if rel else "L"
                self.assertTrue(points, f"{svg.name} 未解析到有效坐标点")
                for px, py in points:
                    self.assertTrue(-1.0 <= px <= 109.0 and -1.0 <= py <= 109.0, f"{svg.name} 坐标越界：({px}, {py})")

    def test_clamped_rounded_rect_compact_arc_and_empty_polyline(self):
        sample_svg = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24">
            <rect x="2" y="2" width="10" height="8" rx="99" ry="99" fill="#000"/>
            <path d="M4 12a5 5 0 0110 0z" fill="#000"/>
            <polyline points="" stroke="#000"/>
            <g transform="translate(24,0) scale(-1,1)">
                <path d="M4 4A4 4 0 0 1 8 8" fill="none" stroke="#000" stroke-width="2"/>
            </g>
        </svg>"""
        with tempfile.TemporaryDirectory() as td:
            src = Path(td) / "sample.svg"
            out = Path(td) / "nested" / "ic_out.xml"
            src.write_text(sample_svg, encoding="utf-8")
            proc = subprocess.run(
                [sys.executable, str(KIT / "tools" / "svg2vector.py"), str(src), "-o", str(out), "--size", "24"],
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertEqual(proc.returncode, 0, proc.stderr)
            self.assertTrue(out.is_file())
            root = ET.fromstring(out.read_text(encoding="utf-8"))
            paths = list(root.findall("path"))
            # 空 polyline 被忽略，其余 3 个形状全部成功转换
            self.assertEqual(len(paths), 3)
            # 确认紧凑弧线 a5 5 0 0110 0 被正确拆分为 large=0 sweep=1 dx=10 dy=0（按 fit=0.9 缩放）
            self.assertIn(" 0 1 ", paths[1].attrib[ANDROID_NS + "pathData"])
            # 确认镜像 scale(-1, 1) 自动翻转 sweep 标志（1 -> 0）
            self.assertIn(" 0 0 ", paths[2].attrib[ANDROID_NS + "pathData"])

    def test_opacity_use_expansion_and_batch_dir(self):
        sample_svg = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24">
            <defs><circle id="dot" cx="4" cy="4" r="2" fill="#000"/></defs>
            <g opacity="0.5">
                <use href="#dot" x="2" y="3"/>
                <path d="M2 20L22 20" fill="none" stroke="#000" stroke-width="2" stroke-opacity="0.5"/>
            </g>
        </svg>"""
        with tempfile.TemporaryDirectory() as td:
            in_dir = Path(td) / "svgs"
            out_dir = Path(td) / "drawables"
            in_dir.mkdir()
            (in_dir / "demo-icon.svg").write_text(sample_svg, encoding="utf-8")
            proc = subprocess.run(
                [sys.executable, str(KIT / "tools" / "svg2vector.py"), "--batch-dir", str(in_dir), "-o", str(out_dir), "--size", "24"],
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertEqual(proc.returncode, 0, proc.stderr)
            out_xml = out_dir / "ic_demo_icon.xml"
            self.assertTrue(out_xml.is_file())
            root = ET.fromstring(out_xml.read_text(encoding="utf-8"))
            paths = list(root.findall("path"))
            self.assertEqual(len(paths), 2)
            self.assertEqual(paths[0].attrib.get(ANDROID_NS + "fillAlpha"), "0.5")
            self.assertEqual(paths[1].attrib.get(ANDROID_NS + "strokeAlpha"), "0.25")
            self.assertNotIn(b"\r", out_xml.read_bytes(), "svg2vector 输出必须为 LF 换行")

    def test_z_followed_by_garbage_exits_without_infinite_loop(self):
        for bad_d in ["M 0 0 L 10 10 Z garbage", "M 0 0 z 5 5", "M 0 0 L 10", "M 0 0 A 5 5 0 0 1 10"]:
            with self.assertRaises(SystemExit, msg=f"畸形路径应报错退出：{bad_d}"):
                svg2vector.transform_path(bad_d, 1.0, 1.0, 0.0, 0.0)

        bad_svg = '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"><path d="M 0 0 L 10 10 Z @@@"/></svg>'
        with tempfile.TemporaryDirectory() as td:
            src = Path(td) / "bad.svg"
            out = Path(td) / "out.xml"
            src.write_text(bad_svg, encoding="utf-8")
            proc = subprocess.run(
                [sys.executable, str(KIT / "tools" / "svg2vector.py"), str(src), "-o", str(out), "--size", "24"],
                capture_output=True,
                text=True,
                timeout=5,
                check=False,
            )
            self.assertNotEqual(proc.returncode, 0)
            self.assertFalse(out.exists())

    def test_batch_dir_rejects_name_collisions_without_overwriting(self):
        svg_a = '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"><rect x="2" y="2" width="10" height="10"/></svg>'
        svg_b = '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"><circle cx="12" cy="12" r="6"/></svg>'
        for pair in [("Home.svg", "ic_home.svg"), ("a-b.svg", "a_b.svg")]:
            with tempfile.TemporaryDirectory() as td:
                in_dir = Path(td) / "in"
                out_dir = Path(td) / "out"
                in_dir.mkdir()
                (in_dir / pair[0]).write_text(svg_a, encoding="utf-8")
                (in_dir / pair[1]).write_text(svg_b, encoding="utf-8")
                proc = subprocess.run(
                    [sys.executable, str(KIT / "tools" / "svg2vector.py"), "--batch-dir", str(in_dir), "-o", str(out_dir), "--size", "24"],
                    capture_output=True,
                    text=True,
                    check=False,
                )
                self.assertNotEqual(proc.returncode, 0, f"重名冲突 {pair} 必须报错退出")
                self.assertFalse(out_dir.exists(), "发生冲突前不应写出任何文件")

    def test_initial_relative_m_preserves_translation_and_implicit_relative_l(self):
        # viewBox (10, 20, 20, 20), size=100, fit=0.5 -> s=2.5, ox=(100-50)/2 - 10*2.5 = 0, oy=(100-50)/2 - 20*2.5 = -25
        # 首条 m 12 24 4 6 -> 起点 (12*2.5+0, 24*2.5-25) = (30, 35)，隐式后续相对增量 (4*2.5, 6*2.5) = (10, 15)
        res = svg2vector.transform_path("m 12 24 4 6", 2.5, 2.5, 0.0, -25.0)
        self.assertEqual(res, "M 30 35 l 10 15")
        # 显式后续 l 不重复输出两个 l
        res2 = svg2vector.transform_path("m 12 24 l 4 6", 2.5, 2.5, 0.0, -25.0)
        self.assertEqual(res2, "M 30 35 l 10 15")

    def test_polygon_compact_negatives_style_precedence_polyline_fill_and_mirror_arc_rot(self):
        sample_svg = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24">
            <polygon points="0,0 10-20 20,10" fill="#000"/>
            <polyline points="2,2 10,2 10,10" fill="#000" stroke="#000"/>
            <line x1="0" y1="0" x2="10" y2="10" fill="#000" stroke="#000"/>
            <rect x="2" y="2" width="10" height="10" fill="#000" opacity="0.2" style="fill:none; stroke:#000; opacity:0.5"/>
            <g transform="translate(24,0) scale(-1,1)">
                <path d="M4 4A4 6 30 0 1 8 8" fill="none" stroke="#000" stroke-width="2"/>
            </g>
        </svg>"""
        with tempfile.TemporaryDirectory() as td:
            src = Path(td) / "rich.svg"
            src.write_text(sample_svg, encoding="utf-8")
            root = ET.fromstring(svg2vector.convert(str(src), size=24, fit=1.0))
            paths = list(root.findall("path"))
            self.assertEqual(len(paths), 5)
            # polygon 支持 10-20 紧邻负数
            self.assertIn("L 10 -20", paths[0].attrib[ANDROID_NS + "pathData"])
            # polyline 保留合法填充，仅 line 强制取消填充
            self.assertEqual(paths[1].attrib.get(ANDROID_NS + "fillColor"), "#FF000000")
            self.assertIsNone(paths[2].attrib.get(ANDROID_NS + "fillColor"))
            self.assertEqual(paths[2].attrib.get(ANDROID_NS + "strokeColor"), "#FF000000")
            # style 优先级高于展示属性，且 opacity 只应用一次（0.5 而非 0.2 * 0.5 = 0.1）
            self.assertIsNone(paths[3].attrib.get(ANDROID_NS + "fillColor"))
            self.assertEqual(paths[3].attrib.get(ANDROID_NS + "strokeColor"), "#FF000000")
            self.assertEqual(paths[3].attrib.get(ANDROID_NS + "strokeAlpha"), "0.5")
            # 镜像翻转同时取反弧线旋转角 (30 -> -30) 与翻转 sweep (1 -> 0)
            self.assertIn("A 4 6 -30 0 0 ", paths[4].attrib[ANDROID_NS + "pathData"])


class NewModuleAndStarterHygieneTest(unittest.TestCase):
    def test_starter_has_zero_concrete_host_leaks(self):
        forbidden = [
            "哔哩哔哩",
            "小红书",
            "B站",
            "BiliClear",
            "ShuClear",
            "WeClear",
            "OmniClear",
            "tv.danmaku.bili",
            "com.xingin.xhs",
            "com.xingin",
            "bili_jct",
            "SESSDATA",
            "BcTheme",
            "bc-bridge",
            "bc-adapt-",
            "BcAdapt",
            "BcBridge",
            "BcSettings",
            "BcForeground",
            "BcLauncher",
            "bc-restart",
            "bc-root",
            "bc.shots",
            "0x6263",
            "clearSponsor",
            "sponsor.",
        ]
        starter = KIT / "starter"
        hits = []
        for p in starter.rglob("*"):
            if not p.is_file() or any(part in new_module.SKIP_DIRS for part in p.parts):
                continue
            if p.suffix not in new_module.TEXT_EXT:
                continue
            try:
                text = p.read_text(encoding="utf-8")
            except UnicodeDecodeError:
                continue
            for kw in forbidden:
                if kw in text:
                    hits.append(f"{p.relative_to(KIT)}: {kw}")
        self.assertEqual(hits, [], f"starter 模板中不得残留具体宿主/模块名或品牌泄漏：{hits[:10]}")

    def test_starter_main_kotlin_has_zero_runcatching_throwable_catch_and_bang_bang(self):
        starter = KIT / "starter"
        rules = [
            ("runCatching", re.compile(r"\brunCatching\b")),
            ("catch(Throwable)", re.compile(r"\bcatch\s*\([^)]*\bThrowable\b")),
            ("not-null !!", re.compile(r"!!")),
        ]
        hits = []
        for p in sorted(starter.rglob("*.kt")):
            if any(part in new_module.SKIP_DIRS for part in p.parts):
                continue
            rel_posix = p.relative_to(starter).as_posix()
            if "/src/main/" not in rel_posix:
                continue
            text = p.read_text(encoding="utf-8")
            for idx, line in enumerate(text.splitlines(), 1):
                for label, pattern in rules:
                    if pattern.search(line):
                        hits.append(f"{rel_posix}:{idx} [{label}]: {line.strip()}")
        self.assertEqual(hits, [], f"starter src/main Kotlin 不得包含裸 runCatching / catch(Throwable) / !!：{hits[:10]}")

    def test_new_module_generates_clean_project_with_executable_scripts(self):
        with tempfile.TemporaryDirectory() as td:
            out = Path(td) / "demo-clear"
            proc = subprocess.run(
                [
                    sys.executable,
                    str(KIT / "tools" / "new_module.py"),
                    "--out", str(out),
                    "--name", "示例净界",
                    "--host", "示例应用",
                    "--host-package", "com.demo.sample",
                    "--package", "io.github.demo.democlear",
                    "--code", "DemoClear",
                    "--repo", "demo/DemoClear",
                    "--launch-activity", "com.demo.sample.MainActivity",
                ],
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertEqual(proc.returncode, 0, proc.stderr + proc.stdout)
            self.assertEqual(new_module.leftovers(out, launch_given=True), [])
            self.assertTrue((out / "app" / "src" / "main" / "kotlin" / "io" / "github" / "demo" / "democlear").is_dir())
            for exe in [out / "gradlew", out / "scripts" / "verify.sh", out / "scripts" / "guard.sh", out / ".githooks" / "pre-commit"]:
                self.assertTrue(exe.is_file(), f"缺少文件：{exe}")
                if os.name != "nt":
                    self.assertTrue(bool(exe.stat().st_mode & stat.S_IXUSR), f"缺少可执行权限：{exe}")

    def test_new_module_rejects_invalid_package(self):
        with tempfile.TemporaryDirectory() as td:
            out = Path(td) / "bad-clear"
            proc = subprocess.run(
                [
                    sys.executable,
                    str(KIT / "tools" / "new_module.py"),
                    "--out", str(out),
                    "--name", "示例净界",
                    "--host", "示例应用",
                    "--host-package", "com.demo.sample",
                    "--package", "Bad.Package",
                    "--code", "DemoClear",
                    "--repo", "demo/DemoClear",
                ],
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertNotEqual(proc.returncode, 0)
            self.assertFalse(out.exists())

    def test_new_module_applies_accent_and_multi_preset(self):
        with tempfile.TemporaryDirectory() as td:
            out = Path(td) / "multi-clear"
            proc = subprocess.run(
                [
                    sys.executable,
                    str(KIT / "tools" / "new_module.py"),
                    "--out", str(out),
                    "--name", "多端净界",
                    "--host", "聚合宿主",
                    "--host-package", "com.demo.multi",
                    "--package", "io.github.demo.multiclear",
                    "--code", "MultiClear",
                    "--repo", "demo/MultiClear",
                    "--launch-activity", "com.demo.multi.MainActivity",
                    "--accent", "#D6336C",
                    "--preset", "multi",
                ],
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertEqual(proc.returncode, 0, proc.stderr + proc.stdout)
            theme_kt = (out / "app/src/main/kotlin/io/github/demo/multiclear/app/ui/theme/Theme.kt").read_text(encoding="utf-8")
            host_kt = (out / "hook/ui/src/main/kotlin/io/github/demo/multiclear/hook/ui/HostTheme.kt").read_text(encoding="utf-8")
            self.assertIn("0xFFD6336C", theme_kt)
            self.assertIn("#D6336C", host_kt)
            self.assertTrue((out / "docs/MULTI_TARGET_GUIDE.md").is_file())

    def test_new_module_writes_lf_for_unix_scripts_and_never_deletes_existing_out(self):
        with tempfile.TemporaryDirectory() as td:
            # 1. 验证生成的 gradlew / scripts/*.sh / .githooks/pre-commit 全为 LF（零 \r）
            out = Path(td) / "lf-clear"
            proc = subprocess.run(
                [
                    sys.executable,
                    str(KIT / "tools" / "new_module.py"),
                    "--out", str(out),
                    "--name", "换行净界",
                    "--host", "示例应用",
                    "--host-package", "com.demo.lf",
                    "--package", "io.github.demo.lfclear",
                    "--code", "LfClear",
                    "--repo", "demo/LfClear",
                    "--launch-activity", "com.demo.lf.MainActivity",
                ],
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertEqual(proc.returncode, 0, proc.stderr + proc.stdout)
            unix_scripts = [out / "gradlew", out / ".githooks" / "pre-commit"] + list((out / "scripts").glob("*.sh"))
            self.assertTrue(unix_scripts)
            for script in unix_scripts:
                self.assertNotIn(b"\r", script.read_bytes(), f"生成的脚本含 CRLF：{script.relative_to(out)}")

            # 2. 目标目录已存在时失败不得删除他人已有目录与文件
            sentinel = out / "user_important.txt"
            sentinel.write_text("keep-me", encoding="utf-8")
            proc2 = subprocess.run(
                [
                    sys.executable,
                    str(KIT / "tools" / "new_module.py"),
                    "--out", str(out),
                    "--name", "冲突净界",
                    "--host", "示例应用",
                    "--host-package", "com.demo.lf",
                    "--package", "io.github.demo.lfclear",
                    "--code", "LfClear",
                    "--repo", "demo/LfClear",
                ],
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertNotEqual(proc2.returncode, 0)
            self.assertTrue(sentinel.is_file(), "目标目录已存在失败时绝不可误删原目录")
            self.assertEqual(sentinel.read_text(encoding="utf-8"), "keep-me")

            # 3. 模拟并发竞态：在通过初始 exists() 检查后、最终 rename 前他人创建了目标目录，不得删除他人目录且清理临时目录
            race_out = Path(td) / "race-clear"
            race_sentinel = race_out / "other_worker.txt"
            orig_copy_tree = new_module.copy_tree

            def racing_copy_tree(dst: Path) -> None:
                orig_copy_tree(dst)
                race_out.mkdir(parents=True, exist_ok=True)
                race_sentinel.write_text("from-other-worker", encoding="utf-8")

            orig_argv = sys.argv
            try:
                new_module.copy_tree = racing_copy_tree
                sys.argv = [
                    "new_module.py",
                    "--out", str(race_out),
                    "--name", "竞态净界",
                    "--host", "示例应用",
                    "--host-package", "com.demo.race",
                    "--package", "io.github.demo.raceclear",
                    "--code", "RaceClear",
                    "--repo", "demo/RaceClear",
                ]
                with self.assertRaises(SystemExit) as cm:
                    new_module.main()
                self.assertNotEqual(cm.exception.code, 0)
            finally:
                new_module.copy_tree = orig_copy_tree
                sys.argv = orig_argv
            self.assertTrue(race_sentinel.is_file(), "并发失败绝不可删除另一进程创建的目标目录")
            self.assertEqual(race_sentinel.read_text(encoding="utf-8"), "from-other-worker")
            leftover_tmps = [p for p in Path(td).iterdir() if p.name.startswith(".race-clear.tmp-")]
            self.assertEqual(leftover_tmps, [], f"失败后应清理自身临时目录：{leftover_tmps}")

    def test_new_module_leftovers_catches_windows_paths_and_supports_prefix_package_and_code(self):
        with tempfile.TemporaryDirectory() as td:
            # 1. 验证 leftovers 在 Windows 路径分隔符下也能检出 clearkit/starter 目录残留
            fake = Path(td) / "fake"
            stray = fake / "app" / "src" / "main" / "kotlin" / "io" / "github" / "clearkit" / "starter" / "Dummy.kt"
            stray.parent.mkdir(parents=True)
            stray.write_text("package demo\n", encoding="utf-8", newline="\n")
            hits = new_module.leftovers(fake, launch_given=False)
            self.assertTrue(any("目录没挪走" in h for h in hits), f"应检出旧包目录残留：{hits}")

            # 2. 验证 --package 为旧包前缀扩展（io.github.clearkit.starter.sub）且 --code 含 ClearStarter 时正常生成
            out_prefix = Path(td) / "prefix-clear"
            proc = subprocess.run(
                [
                    sys.executable,
                    str(KIT / "tools" / "new_module.py"),
                    "--out", str(out_prefix),
                    "--name", "前缀净界",
                    "--host", "示例应用",
                    "--host-package", "com.demo.prefix",
                    "--package", "io.github.clearkit.starter.sub",
                    "--code", "MyClearStarter",
                    "--repo", "demo/MyClearStarter",
                    "--launch-activity", "com.demo.prefix.MainActivity",
                ],
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertEqual(proc.returncode, 0, proc.stderr + proc.stdout)
            self.assertTrue(
                (out_prefix / "app/src/main/kotlin/io/github/clearkit/starter/sub/app/MainActivity.kt").is_file()
            )
            self.assertEqual(
                new_module.leftovers(
                    out_prefix,
                    launch_given=True,
                    package="io.github.clearkit.starter.sub",
                    code="MyClearStarter",
                    repo="demo/MyClearStarter",
                ),
                [],
            )

            # 3. 验证 apply_accent 零命中时报错退出而非静默成功
            empty_root = Path(td) / "no-accent"
            empty_theme = empty_root / "app/src/main/kotlin/io/github/demo/foo/app/ui/theme/Theme.kt"
            empty_theme.parent.mkdir(parents=True)
            empty_theme.write_text("package io.github.demo.foo.app.ui.theme\n", encoding="utf-8", newline="\n")
            with self.assertRaises(SystemExit):
                new_module.apply_accent(empty_root, "io.github.demo.foo", "#D6336C")

    def test_verify_scripts_embedded_python_valid_lf_and_env_overrides(self):
        # P0-01：验证 starter/scripts/verify.sh 全部内嵌 Python 片段语法合法且可解析真实 Lint XML，且脚本保持 LF
        for rel in ["scripts/verify.sh", "starter/scripts/verify.sh", "starter/scripts/build-dexkit-desktop.sh"]:
            raw = (KIT / rel).read_bytes()
            self.assertNotIn(b"\r", raw, f"Unix 脚本不得包含 CRLF：{rel}")

        starter_verify = (KIT / "starter/scripts/verify.sh").read_text(encoding="utf-8")
        snippets = re.findall(r'"\$PYTHON" -c \'(.*?)\'', starter_verify, re.S)
        self.assertGreaterEqual(len(snippets), 3, "starter/scripts/verify.sh 应包含 Lint/apksigner/APK 校验脚本")
        for idx, code in enumerate(snippets, 1):
            try:
                ast.parse(code)
            except SyntaxError as exc:
                self.fail(f"starter/scripts/verify.sh 第 {idx} 段内嵌 Python 语法错误：{exc}")

        # 实跑第一段 Lint XML 解析器，验证有 issue 与 0 issue 均正常输出计数
        with tempfile.TemporaryDirectory() as td:
            lint_xml = Path(td) / "lint-results-release.xml"
            lint_xml.write_text(
                '<?xml version="1.0" encoding="UTF-8"?>\n'
                '<issues format="6"><issue id="DemoLint" severity="Error"><location file="A.kt" line="12"/></issue></issues>\n',
                encoding="utf-8",
            )
            proc = subprocess.run(
                [sys.executable, "-c", snippets[0], str(lint_xml), "app"],
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertEqual(proc.returncode, 0, proc.stderr)
            self.assertEqual(proc.stdout.strip(), "1")
            self.assertIn("id=DemoLint", proc.stderr)

        # P0-02：确认 --full 显式导出 CLEARKIT_DIR/DEXADAPT_DIR 且 starter/settings.gradle.kts 支持两者覆盖
        root_verify = (KIT / "scripts/verify.sh").read_text(encoding="utf-8")
        self.assertIn("export CLEARKIT_DIR=", root_verify)
        self.assertIn("export DEXADAPT_DIR=", root_verify)
        self.assertIn('DEXADAPT_DIR="${DEXADAPT_DIR:-../dexadapt}"', starter_verify)
        starter_settings = (KIT / "starter/settings.gradle.kts").read_text(encoding="utf-8")
        self.assertIn('System.getenv("DEXADAPT_DIR")', starter_settings)
        self.assertIn('System.getenv("CLEARKIT_DIR")', starter_settings)


class CheckApiGuardTest(unittest.TestCase):
    def test_multiline_default_params_preserved_without_truncation(self):
        src_v1 = """
        package demo.ui

        @Composable
        fun ClearSheet(
            visible: Boolean,
            onDismiss: () -> Unit,
            title: String? = null,
            subtitle: String? = null,
            cardWrap: Boolean = true,
            footer: (@Composable () -> Unit)? = null,
            content: @Composable () -> Unit,
        ) {
            val local = 1
        }
        """
        src_v2 = src_v1.replace("cardWrap: Boolean = true", "cardWrap: Boolean = false")
        api_v1 = check_api.extract_source_api(src_v1)
        api_v2 = check_api.extract_source_api(src_v2)
        self.assertEqual(len(api_v1), 1)
        sig = api_v1[0]
        self.assertEqual(sig.count("("), sig.count(")"), f"括号未配平：{sig}")
        self.assertIn("cardWrap: Boolean = true", sig)
        self.assertIn("footer: (@Composable() -> Unit)? = null", sig)
        self.assertIn("content: @Composable() -> Unit", sig)
        self.assertNotEqual(api_v1, api_v2, "修改第 5 个默认参数后应被 API 守护立即检出")

    def test_constructor_vals_do_not_leak_as_top_level_properties(self):
        src = """
        package demo.ui

        data class SampleConfig(
            val title: String = "ClearKit",
            val count: Int = 3,
            val enabled: Boolean = true,
        )
        """
        api = check_api.extract_source_api(src)
        self.assertEqual(len(api), 1, f"主构造参数不应泄漏为独立声明：{api}")
        self.assertIn("data class SampleConfig(", api[0])
        self.assertEqual(api[0].count("("), api[0].count(")"))

    def test_members_and_companion_objects_are_tracked_and_private_excluded(self):
        src_before = """
        package demo.view

        object HostUi {
            fun switchRow(title: String, checked: Boolean = false): Int = 0
            private fun secretHelper(): Unit = Unit
        }

        class HostSheet private constructor() {
            companion object {
                fun show(title: String, cancelable: Boolean = true) {}
                fun edit(title: String, onSave: () -> Unit) {}
            }
        }

        object ClearIcons {
            val Home: String get() = "home"
        }

        internal class InternalOnly {
            fun ignored() {}
        }
        """
        src_after = src_before.replace("fun show(title: String, cancelable: Boolean = true) {}", "")
        api_before = check_api.extract_source_api(src_before)
        api_after = check_api.extract_source_api(src_after)
        self.assertTrue(any("HostUi.fun switchRow(" in e for e in api_before), api_before)
        self.assertTrue(any("HostSheet.Companion.fun show(" in e for e in api_before), api_before)
        self.assertTrue(any("HostSheet.Companion.fun edit(" in e for e in api_before), api_before)
        self.assertTrue(any("ClearIcons.val Home: String" in e for e in api_before), api_before)
        self.assertFalse(any("secretHelper" in e or "InternalOnly" in e or "ignored" in e for e in api_before), api_before)
        self.assertNotEqual(api_before, api_after, "删除 HostSheet.show 后必须触发 API diff")

    def test_api_snapshots_cover_members_and_have_balanced_parens(self):
        ui_api = (KIT / "ui" / "api" / "clearkit-ui.api").read_text(encoding="utf-8")
        view_api = (KIT / "ui" / "api" / "clearkit-view.api").read_text(encoding="utf-8")
        for name, text in [("clearkit-ui.api", ui_api), ("clearkit-view.api", view_api)]:
            for line in text.splitlines():
                if not line or line.startswith("#"):
                    continue
                self.assertEqual(line.count("("), line.count(")"), f"{name} 存在括号未配平签名：{line}")
        for expected in [
            "ClearIcons.val Home",
            "fun ClearCardGroup(",
            "fun ClearCodeBlock(",
            "fun <T> ClearChipGroup(",
            "fun PreviewControlBar(",
        ]:
            self.assertIn(expected, ui_api, f"clearkit-ui.api 缺少关键签名：{expected}")
        for expected in [
            "HostUi.fun switchRow(",
            "HostSheet.Companion.fun show(",
            "HostSheet.Companion.fun edit(",
            "HostWindow.fun configureCleanDialogWindow(",
            "HostFloatingPanel.Companion.fun show(",
            "class SmoothRoundRectDrawable(",
        ]:
            self.assertIn(expected, view_api, f"clearkit-view.api 缺少关键签名：{expected}")

    def test_semantic_annotations_retained_and_diff_classifies_breaking_vs_additive(self):
        src_v1 = """
        package demo.ui

        @Immutable
        data class DemoColors(val accent: Int)

        @Stable
        class DemoController

        @Composable
        fun DemoRow(title: String, checked: Boolean = false) {}

        object DemoHelper {
            @JvmOverloads
            fun format(value: Int, unit: String = "") : String = ""
        }
        """
        api_v1 = check_api.extract_source_api(src_v1)
        self.assertTrue(any("@Immutable data class DemoColors(" in s for s in api_v1), api_v1)
        self.assertTrue(any("@Stable class DemoController" in s for s in api_v1), api_v1)
        self.assertTrue(any("@Composable fun DemoRow(" in s for s in api_v1), api_v1)
        self.assertTrue(any("@JvmOverloads DemoHelper.fun format(" in s for s in api_v1), api_v1)

        # 纯尾部追加默认参数 + 新增函数 -> ADDITIVE，0 BREAKING
        src_additive = src_v1.replace(
            "fun DemoRow(title: String, checked: Boolean = false) {}",
            "fun DemoRow(title: String, checked: Boolean = false, enabled: Boolean = true) {}\n@Composable\nfun DemoBadge(text: String) {}",
        )
        breaking_add, additive_add = check_api.classify_api_diff(api_v1, check_api.extract_source_api(src_additive))
        self.assertEqual(breaking_add, [], f"纯增量变更不应判定为 BREAKING：{breaking_add}")
        self.assertEqual(len(additive_add), 2, additive_add)

        # 删除 @Immutable 注解 -> BREAKING
        src_drop_immutable = src_v1.replace("@Immutable\n", "")
        breaking_ann, _ = check_api.classify_api_diff(api_v1, check_api.extract_source_api(src_drop_immutable))
        self.assertEqual(len(breaking_ann), 1, "删除 @Immutable 必须被判定为 BREAKING")
        self.assertIn("[BREAKING]", breaking_ann[0])

        # 删除参数 -> BREAKING
        src_drop_param = src_v1.replace("checked: Boolean = false", "")
        breaking_param, _ = check_api.classify_api_diff(api_v1, check_api.extract_source_api(src_drop_param))
        self.assertEqual(len(breaking_param), 1, breaking_param)

    def test_check_docs_detects_drifted_named_params_in_kotlin_snippets(self):
        api_index = check_docs.load_api_param_index()
        bad_snippet = """
        HostSheet.show(activity, title = "测试", colors = colors) { container ->
            container.addView(sectionHeader("分组", trailing = "旧参数"))
        }
        HostSheet.edit(activity, title = "编辑", colors = colors, onSave = { true }) {
            addView(textInput(value = "旧参数"))
        }
        """
        errs = check_docs.check_kotlin_snippet(bad_snippet, api_index, "test.md#kotlin-1")
        joined = "\n".join(errs)
        self.assertIn("trailing", joined)
        self.assertIn("onSave", joined)
        self.assertIn("value", joined)

        good_snippet = """
        HostSheet.show(activity, title = "测试", colors = colors) { container ->
            container.addView(sectionHeader("分组", actionLabel = "更多") {})
        }
        HostSheet.edit(activity, title = "编辑", colors = colors, onConfirm = { true }) {
            addView(textInput(initial = "新参数"))
        }
        """
        good_errs = check_docs.check_kotlin_snippet(good_snippet, api_index, "test.md#kotlin-2")
        self.assertEqual(good_errs, [], f"合法文档示例不应报错：{good_errs}")

    def test_check_api_handles_function_arrow_in_generics_trailing_lambda_breaking_whitespace_and_visibility(self):
        # 1. 泛型包含函数箭头 `->`：`Map<() -> Unit, Int>` 不得提前清零 angle 导致参数误切分
        parts = check_api._split_top_level("handlers: Map<() -> Unit, Int>, enabled: Boolean = true")
        self.assertEqual(parts, ["handlers: Map<() -> Unit, Int>", "enabled: Boolean = true"])
        entry = check_api._parse_api_entry(
            "demo.ui :: fun register(handlers: Map<() -> Unit, Int>, enabled: Boolean = true): Unit"
        )
        self.assertEqual(entry.params, ("handlers: Map<() -> Unit, Int>", "enabled: Boolean = true"))

        # 2. P1-21：尾部函数类型参数后追加带默认值参数破坏尾随 Lambda 调用 -> 判定为 [BREAKING]
        old_lambda = ["demo.ui :: fun render(title: String, content: () -> Unit)"]
        new_lambda = ["demo.ui :: fun render(title: String, content: () -> Unit, enabled: Boolean = true)"]
        br_l, add_l = check_api.classify_api_diff(old_lambda, new_lambda)
        self.assertEqual(len(br_l), 1, f"尾部 lambda 后追加默认参数应判 BREAKING：{br_l} / {add_l}")
        self.assertEqual(add_l, [])

        # 可空函数类型尾部参数同理判 BREAKING
        old_null_l = ["demo.ui :: @Composable fun Card(content: (@Composable() -> Unit)? = null)"]
        new_null_l = ["demo.ui :: @Composable fun Card(content: (@Composable() -> Unit)? = null, pad: Int = 0)"]
        br_nl, _ = check_api.classify_api_diff(old_null_l, new_null_l)
        self.assertEqual(len(br_nl), 1, br_nl)

        # 非函数类型参数（即便泛型内含 `->`）后追加默认参数仍为 ADDITIVE
        old_map = ["demo.ui :: fun register(handlers: Map<() -> Unit, Int>)"]
        new_map = ["demo.ui :: fun register(handlers: Map<() -> Unit, Int>, enabled: Boolean = true)"]
        br_m, add_m = check_api.classify_api_diff(old_map, new_map)
        self.assertEqual(br_m, [], br_m)
        self.assertEqual(len(add_m), 1, add_m)

        # 3. P2-08：规范化空白保留字符串字面量内部空白
        s1 = check_api.extract_source_api('package demo\nfun fmt(sep: String = "a  b") {}')
        s2 = check_api.extract_source_api('package demo\nfun fmt(sep: String = "a b") {}')
        self.assertNotEqual(s1, s2, "字符串字面量内部空白不得被折叠")
        self.assertIn('"a  b"', s1[0])

        # 4. P1-20：严格可见性模式下可检出 private set 与 private constructor 收缩
        prop_open = check_api.extract_source_api(
            "package demo\nclass Box {\n    var enabled: Boolean = true\n}\n",
            include_visibility_details=True,
        )
        prop_priv = check_api.extract_source_api(
            "package demo\nclass Box {\n    var enabled: Boolean = true\n        private set\n}\n",
            include_visibility_details=True,
        )
        br_prop, _ = check_api.classify_api_diff(prop_open, prop_priv)
        self.assertEqual(len(br_prop), 1, f"增加 private set 应判 BREAKING：{br_prop}")

        ctor_open = check_api.extract_source_api("package demo\nclass Item\n", include_visibility_details=True)
        ctor_priv = check_api.extract_source_api("package demo\nclass Item private constructor()\n", include_visibility_details=True)
        br_ctor, _ = check_api.classify_api_diff(ctor_open, ctor_priv)
        self.assertEqual(len(br_ctor), 1, f"收缩为 private constructor 应判 BREAKING：{br_ctor}")

    def test_check_docs_overloads_arrow_generics_url_decode_and_version_bounds(self):
        # 1. 多重载分组校验与泛型内 `->` 参数解析
        with tempfile.TemporaryDirectory() as td:
            api_dir = Path(td)
            (api_dir / "sample.api").write_text(
                "\n".join(
                    [
                        "demo.ui :: @Composable fun ClearPanel(title: String, handlers: Map<() -> Unit, Int>, onClose: () -> Unit)",
                        "demo.ui :: @Composable fun ClearPanel(headerId: Int, compact: Boolean = false)",
                    ]
                )
                + "\n",
                encoding="utf-8",
                newline="\n",
            )
            idx = check_docs.load_api_param_index(api_dir)
            self.assertEqual(len(idx["ClearPanel"]), 2)
            self.assertIn(frozenset({"title", "handlers", "onClose"}), idx["ClearPanel"])
            self.assertIn(frozenset({"headerId", "compact"}), idx["ClearPanel"])

            # 合法单重载调用通过
            ok_errs = check_docs.check_kotlin_snippet(
                'ClearPanel(title = "A", handlers = mapOf<() -> Unit, Int>(), onClose = {})',
                idx,
                "overload.md#1",
            )
            self.assertEqual(ok_errs, [], ok_errs)

            # 混用两个重载的互斥命名参数报错
            mix_errs = check_docs.check_kotlin_snippet(
                'ClearPanel(title = "A", compact = true)',
                idx,
                "overload.md#2",
            )
            self.assertEqual(len(mix_errs), 1, mix_errs)
            self.assertIn("混用", mix_errs[0])

        # 2. Markdown 链接 %20 解码与越界目录校验
        with tempfile.TemporaryDirectory() as td:
            root = Path(td) / "repo"
            docs = root / "docs"
            docs.mkdir(parents=True)
            (docs / "my guide.md").write_text("# ok\n", encoding="utf-8", newline="\n")
            (Path(td) / "secret.md").write_text("# outside\n", encoding="utf-8", newline="\n")
            (docs / "index.md").write_text(
                "[ok](my%20guide.md)\n[escape](../../secret.md)\n",
                encoding="utf-8",
                newline="\n",
            )
            link_errs = check_docs.check_links(root)
            self.assertEqual(len(link_errs), 1, f"仅应报越界链接，%20 链接应通过：{link_errs}")
            self.assertIn("越界链接", link_errs[0])

        # 3. 版本边界校验（2.5.0 不得误匹配 2.5.01）
        bad_ver_errs = check_docs.check_version_texts("2.5.0", "# ClearKit\n当前版本 v2.5.01\n", "## 2.5.01\n")
        self.assertEqual(len(bad_ver_errs), 2, bad_ver_errs)
        ok_ver_errs = check_docs.check_version_texts("2.5.0", "# ClearKit\n当前版本 v2.5.0\n", "## 2.5.0（2026-12-14）\n")
        self.assertEqual(ok_ver_errs, [], ok_ver_errs)


class RepoGovernanceToolsTest(unittest.TestCase):
    def test_luminance_threshold_starter_dependencies_and_ci_checks(self):
        source = (KIT / "tools/new_module.py").read_text(encoding="utf-8")
        self.assertIn("<= 0.04045", source)
        self.assertNotIn("0.03928", source)
        settings = (KIT / "starter/settings.gradle.kts").read_text(encoding="utf-8")
        self.assertNotIn("api.xposed.info", settings)
        libs = (KIT / "starter/gradle/libs.versions.toml").read_text(encoding="utf-8")
        for dep in ("vosk-android", "androidx-glance-appwidget", "ksp"):
            self.assertNotIn(dep, libs)
        ci = (KIT / ".github/workflows/ci.yml").read_text(encoding="utf-8")
        for python in ("python3", "python"):
            self.assertIn(f"{python} tools/check_compose_stability.py", ci)
            self.assertIn(f"{python} tools/check_view_boundary.py --require-aar", ci)

    def test_shell_scripts_use_lf_line_endings(self):
        scripts = sorted((KIT / "scripts").glob("*.sh")) + sorted((KIT / "starter" / "scripts").glob("*.sh"))
        self.assertTrue(scripts, "仓库应包含受管 Shell 脚本")
        for script in scripts:
            self.assertNotIn(b"\r", script.read_bytes(), f"Shell 脚本包含 CRLF/CR：{script.relative_to(KIT)}")

    def test_public_api_guard_and_docs_guard_pass(self):
        for script in [KIT / "tools" / "check_api.py", KIT / "tools" / "check_docs.py"]:
            proc = subprocess.run([sys.executable, str(script)], capture_output=True, text=True, check=False)
            self.assertEqual(proc.returncode, 0, f"{script.name} 失败：\n{proc.stdout}\n{proc.stderr}")

    def test_view_aar_bytecode_constant_pool_scanner_and_libs_jar(self):
        import io
        import struct
        import zipfile

        def make_class_bytes(class_names: list[str], descriptors: list[str] | None = None) -> bytes:
            descriptors = descriptors or []
            # 常量池布局：utf8 列表 + CONSTANT_Class 列表 + CONSTANT_NameAndType 列表
            utf8s = list(class_names) + list(descriptors)
            if descriptors:
                utf8s.append("m")
            name_idx_for_nat = len(utf8s)  # 最后一个 utf8 为方法名 "m"
            cp_entries: list[bytes] = []
            for text in utf8s:
                raw = text.encode("utf-8")
                cp_entries.append(struct.pack(">BH", 1, len(raw)) + raw)
            for i in range(len(class_names)):
                cp_entries.append(struct.pack(">BH", 7, i + 1))
            for j in range(len(descriptors)):
                cp_entries.append(struct.pack(">BHH", 12, name_idx_for_nat, len(class_names) + j + 1))
            cp_count = len(cp_entries) + 1
            return struct.pack(">IHHH", 0xCAFEBABE, 0, 61, cp_count) + b"".join(cp_entries)

        def make_jar_bytes(files: dict[str, bytes]) -> bytes:
            buf = io.BytesIO()
            with zipfile.ZipFile(buf, "w") as jf:
                for k, v in files.items():
                    jf.writestr(k, v)
            return buf.getvalue()

        # 1. 合法类：仅引用 java/lang/Object、android/R$style 与允许的 SDK RecentlyNullable 桩注解
        clean_cls = make_class_bytes(
            ["io/github/wzgrx/clearkit/view/Clean", "android/R$style", "androidx/annotation/RecentlyNullable"],
            ["(Landroid/content/Context;)V"],
        )
        self.assertEqual(verify_ext.audit_class_bytecode("Clean.class", clean_cls), [])

        # 2. 仅通过 CONSTANT_Class 引用 androidx 内部名（无 L...; 描述符）必须被拦截
        bad_androidx_cls = make_class_bytes(["io/github/wzgrx/clearkit/view/Bad", "androidx/core/app/ActivityCompat"])
        hits = verify_ext.audit_class_bytecode("Bad.class", bad_androidx_cls)
        self.assertTrue(any("CONSTANT_Class" in h and "androidx/core/app/ActivityCompat" in h for h in hits), hits)

        # 3. 外部 R$id 引用必须被拦截（非 android/R）
        bad_r_cls = make_class_bytes(["io/github/wzgrx/clearkit/view/BadR", "com/example/host/R$id"])
        hits_r = verify_ext.audit_class_bytecode("BadR.class", bad_r_cls)
        self.assertTrue(any("com/example/host/R$id" in h for h in hits_r), hits_r)

        # 4. AAR 内 libs/nested.jar 藏匿 androidx 引用必须被 audit_view_aar 拦截
        with tempfile.TemporaryDirectory() as td:
            aar_path = Path(td) / "bad-view.aar"
            with zipfile.ZipFile(aar_path, "w") as zf:
                zf.writestr("R.txt", "")
                zf.writestr("classes.jar", make_jar_bytes({"io/github/wzgrx/clearkit/view/Clean.class": clean_cls}))
                zf.writestr("libs/nested.jar", make_jar_bytes({"com/hidden/Sneaky.class": bad_androidx_cls}))
            with self.assertRaises(AssertionError) as cm:
                verify_ext.audit_view_aar(aar_path)
            self.assertIn("libs/nested.jar", str(cm.exception))

    def test_windows_ci_pwsh_steps_do_not_swallow_python_exit_codes(self):
        ci_text = (KIT / ".github" / "workflows" / "ci.yml").read_text(encoding="utf-8")
        win_section = ci_text.split("windows-tools-and-build:", 1)[1].split("starter-e2e:", 1)[0]
        # 校验 Windows job 中每条 python 调用均配有独立退出码传播或独立 step，严禁连写三条无检查命令
        self.assertIn("if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }", win_section)
        self.assertNotIn("python -m unittest discover -s tests -v\n          python tools/check_api.py", win_section)


if __name__ == "__main__":
    unittest.main()

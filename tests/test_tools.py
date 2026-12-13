#!/usr/bin/env python3
"""ClearKit 工具链与模板卫生单测（仅使用 Python 标准库）。"""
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


class NewModuleAndStarterHygieneTest(unittest.TestCase):
    def test_starter_has_zero_concrete_host_leaks(self):
        forbidden = ["哔哩哔哩", "小红书", "B站", "BiliClear", "ShuClear", "WeClear", "OmniClear", "tv.danmaku.bili", "com.xingin.xhs"]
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
        self.assertEqual(hits, [], f"starter 模板中不得残留具体宿主/模块名：{hits[:10]}")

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


class RepoGovernanceToolsTest(unittest.TestCase):
    def test_public_api_guard_and_docs_guard_pass(self):
        for script in [KIT / "tools" / "check_api.py", KIT / "tools" / "check_docs.py"]:
            proc = subprocess.run([sys.executable, str(script)], capture_output=True, text=True, check=False)
            self.assertEqual(proc.returncode, 0, f"{script.name} 失败：\n{proc.stdout}\n{proc.stderr}")


if __name__ == "__main__":
    unittest.main()

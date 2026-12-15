#!/usr/bin/env python3
"""CK28-15 Pure View 三零边界（源码 + 字节码）正反例单测。"""
import importlib.util
from pathlib import Path
import sys
import unittest

KIT = Path(__file__).resolve().parent.parent


def _load_module(name: str, path: Path):
    spec = importlib.util.spec_from_file_location(name, path)
    mod = importlib.util.module_from_spec(spec)
    assert spec and spec.loader
    sys.modules[name] = mod
    spec.loader.exec_module(mod)
    return mod


boundary = _load_module("check_view_boundary_test_mod", KIT / "tools" / "check_view_boundary.py")


class ViewBoundaryTest(unittest.TestCase):
    def test_current_clearkit_view_sources_pass_three_zero_boundary(self):
        violations = boundary.audit_view_sources(KIT / "ui" / "view" / "src" / "main")
        self.assertEqual(violations, [], f"clearkit-view 生产源码违反三零边界：{violations}")

    def test_rejects_androidx_compose_and_resource_refs_in_view_source(self):
        bad_androidx = """
        package io.github.wzgrx.clearkit.view
        import androidx.core.view.ViewCompat
        fun bad() = ViewCompat.generateViewId()
        """
        hits = boundary.audit_view_source_text("BadAndroidx.kt", bad_androidx)
        self.assertTrue(any("androidx" in h for h in hits), hits)

        bad_r = """
        package io.github.wzgrx.clearkit.view
        fun badRes(): Int = R.id.title
        """
        hits_r = boundary.audit_view_source_text("BadR.kt", bad_r)
        self.assertTrue(any("R.id.title" in h for h in hits_r), hits_r)

        bad_android_r_new = """
        package io.github.wzgrx.clearkit.view
        fun badPlatformRes(): Int = android.R.string.ok
        """
        hits_ar = boundary.audit_view_source_text("NewFile.kt", bad_android_r_new)
        self.assertTrue(any("android.R.string.ok" in h for h in hits_ar), hits_ar)

        # 注释和字符串中的 R.id / androidx 不得误报
        clean_with_comments = '''
        package io.github.wzgrx.clearkit.view
        // 严禁使用 androidx.core 或 R.id.foo
        fun clean(): String = "no androidx.compose or R.string.bar here"
        '''
        self.assertEqual(boundary.audit_view_source_text("Clean.kt", clean_with_comments), [])


if __name__ == "__main__":
    unittest.main()

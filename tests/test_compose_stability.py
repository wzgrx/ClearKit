#!/usr/bin/env python3
"""CK28-09 Compose 稳定性报告解析与白名单审计门禁单元测试。"""
import importlib.util
from pathlib import Path
import sys
import tempfile
import unittest

KIT = Path(__file__).resolve().parent.parent


def _load_module(name: str, path: Path):
    spec = importlib.util.spec_from_file_location(name, path)
    mod = importlib.util.module_from_spec(spec)
    assert spec and spec.loader
    sys.modules[name] = mod
    spec.loader.exec_module(mod)
    return mod


stability = _load_module("check_compose_stability_test_mod", KIT / "tools" / "check_compose_stability.py")


class ComposeStabilityGateTest(unittest.TestCase):
    def test_current_whitelist_has_no_wildcards_or_target_classes(self):
        cfg = (KIT / "ui" / "compose" / "compose_compiler_config.conf").read_text(encoding="utf-8")
        errs = stability.audit_whitelist_config(cfg)
        self.assertEqual(errs, [], errs)

    def test_rejects_wildcards_target_whitelist_unstable_and_empty_reports(self):
        bad_cfg = """
        io.github.wzgrx.clearkit.ui.theme.**
        io.github.wzgrx.clearkit.ui.shell.PageStores
        """
        errs = stability.audit_whitelist_config(bad_cfg)
        self.assertEqual(len(errs), 2, errs)

        with tempfile.TemporaryDirectory() as td:
            rep = Path(td)
            cfg = rep / "conf.txt"
            cfg.write_text("io.github.wzgrx.clearkit.ui.theme.ClearColors\n", encoding="utf-8")

            # 1. 空目录 -> 失败
            e_empty, _ = stability.evaluate_stability(rep, cfg, min_restartable=1, min_total_classes=5)
            self.assertTrue(e_empty)

            # 2. 完整 5 个目标类全部 stable + 100% skippable -> 通过
            classes_ok = "\n".join(f"stable class {c} {{\n}}" for c in stability.REQUIRED_TARGET_CLASSES)
            csv_ok = "package,name,composable,skippable,restartable,readonly,inline,isLambda\np,Fn,1,1,1,0,0,0\n"
            (rep / "m-classes.txt").write_text(classes_ok, encoding="utf-8")
            (rep / "m-composables.csv").write_text(csv_ok, encoding="utf-8")
            e_ok, summary = stability.evaluate_stability(rep, cfg, min_restartable=1, min_total_classes=5)
            self.assertEqual(e_ok, [], e_ok)
            self.assertEqual(summary["stableClasses"], 5)
            self.assertEqual(summary["unstableClasses"], 0)

            # 3. 混入 1 个 unstable 类 -> 失败
            (rep / "m-classes.txt").write_text(classes_ok + "\nunstable class demo.Bad {\n}\n", encoding="utf-8")
            e_bad, _ = stability.evaluate_stability(rep, cfg, min_restartable=1, min_total_classes=5)
            self.assertTrue(any("unstable" in e for e in e_bad), e_bad)

            # 4. 存在不可跳过 composable -> 失败
            (rep / "m-classes.txt").write_text(classes_ok, encoding="utf-8")
            (rep / "m-composables.csv").write_text(csv_ok + "p,SlowFn,1,0,1,0,0,0\n", encoding="utf-8")
            e_skip, _ = stability.evaluate_stability(rep, cfg, min_restartable=1, min_total_classes=5)
            self.assertTrue(any("不可跳过" in e for e in e_skip), e_skip)


if __name__ == "__main__":
    unittest.main()

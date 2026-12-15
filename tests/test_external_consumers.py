"""tests/test_external_consumers.py — CK28-15 外部消费者 GMM 探针、POM-only、配置集合与负例验收测试。"""
from __future__ import annotations

import json
import pathlib
import sys
import tempfile
import unittest

REPO = pathlib.Path(__file__).resolve().parent.parent
sys.path.insert(0, str(REPO / "tools"))

import check_view_boundary as cvb  # noqa: E402
import verify_external_consumers as vec  # noqa: E402


def _make_valid_report(
    *,
    version: str = "2.8.0",
    probe: str | None = "ck28-probe-abc",
    bom_probe: str | None = "USE_DEFAULT",
    include_bom: bool = True,
    include_ui: bool = True,
    include_view: bool = True,
    ui_version: str | None = None,
    view_version: str | None = None,
    extra_components: list[dict] | None = None,
    unresolved: list[str] | None = None,
    omit_config: str | None = None,
) -> dict:
    attrs = {vec.GMM_PROBE_ATTR: probe} if probe is not None else {}
    effective_bom_probe = probe if bom_probe == "USE_DEFAULT" else bom_probe
    bom_attrs = {vec.GMM_PROBE_ATTR: effective_bom_probe} if effective_bom_probe is not None else {}
    comps = []
    if include_bom:
        comps.append(
            {
                "group": vec.GROUP_ID,
                "module": "clearkit-bom",
                "version": version,
                "variants": [{"name": "apiElements", "attributes": dict(bom_attrs)}],
            }
        )
    if include_ui:
        comps.append(
            {
                "group": vec.GROUP_ID,
                "module": "clearkit-ui",
                "version": ui_version or version,
                "variants": [{"name": "releaseRuntimeElements", "attributes": dict(attrs)}],
            }
        )
    if include_view:
        comps.append(
            {
                "group": vec.GROUP_ID,
                "module": "clearkit-view",
                "version": view_version or version,
                "variants": [{"name": "releaseRuntimeElements", "attributes": dict(attrs)}],
            }
        )
    if extra_components:
        comps.extend(extra_components)

    configs = {}
    for cfg in vec.REQUIRED_PROD_CONFIGS:
        if cfg == omit_config:
            continue
        configs[cfg] = {
            "resolvedEdgeCount": len(comps) + 2,
            "unresolvedDependencies": list(unresolved or []),
            "projectSubstitutions": [],
            "components": comps,
        }
    return {"project": "test-consumer", "configurations": configs}


class ExternalConsumersGateTest(unittest.TestCase):
    def test_valid_gmm_and_pom_only_reports_pass(self) -> None:
        gmm_rep = _make_valid_report(probe="probe-123")
        self.assertEqual(
            vec.validate_resolution_report(
                gmm_rep,
                expected_version="2.8.0",
                expected_modules={"clearkit-ui", "clearkit-view"},
                expected_probe="probe-123",
            ),
            [],
        )

        pom_rep = _make_valid_report(probe=None, include_ui=False, include_view=True)
        self.assertEqual(
            vec.validate_resolution_report(
                pom_rep,
                expected_version="2.8.0",
                expected_modules={"clearkit-view"},
                forbid_probe=True,
                require_pure_view=True,
            ),
            [],
        )

    def test_negative_missing_module_file_fails_gmm_probe_prep(self) -> None:
        """负例 1：删除 .module 时，默认 GMM 探针准备工作必须失败。"""
        with tempfile.TemporaryDirectory() as td:
            src = pathlib.Path(td) / "src"
            dst = pathlib.Path(td) / "dst"
            for art in ("clearkit-bom", "clearkit-ui", "clearkit-view"):
                d = src / vec.GROUP_PATH / art / "2.8.0"
                d.mkdir(parents=True)
                if art != "clearkit-view":
                    (d / f"{art}-2.8.0.module").write_text(json.dumps({"variants": [{}]}), encoding="utf-8")
                if art != "clearkit-bom":
                    (d / f"{art}-2.8.0.aar").write_bytes(b"PK\x05\x06" + b"\x00" * 18)
            with self.assertRaises(AssertionError):
                vec.prepare_gmm_probed_repo(src, dst, "2.8.0", "probe-xyz")

    def test_negative_wrong_or_missing_gmm_probe_fails(self) -> None:
        """负例 2：GMM 探针缺失或值不匹配必须失败。"""
        missing_probe = _make_valid_report(probe=None)
        errs_missing = vec.validate_resolution_report(
            missing_probe,
            expected_version="2.8.0",
            expected_modules={"clearkit-ui", "clearkit-view"},
            expected_probe="probe-expected",
        )
        self.assertTrue(any("未携带预期 GMM 探针" in e for e in errs_missing), errs_missing)

        wrong_probe = _make_valid_report(probe="probe-stale")
        errs_wrong = vec.validate_resolution_report(
            wrong_probe,
            expected_version="2.8.0",
            expected_modules={"clearkit-ui", "clearkit-view"},
            expected_probe="probe-expected",
        )
        self.assertTrue(any("未携带预期 GMM 探针" in e for e in errs_wrong), errs_wrong)

    def test_negative_pom_only_silently_redirected_to_gmm_fails(self) -> None:
        """负例 3：POM-only 路径静默重定向至 GMM（出现探针属性）必须失败。"""
        leaked = _make_valid_report(probe="leaked-gmm-probe")
        errs = vec.validate_resolution_report(
            leaked,
            expected_version="2.8.0",
            expected_modules={"clearkit-ui", "clearkit-view"},
            forbid_probe=True,
        )
        self.assertTrue(any("POM-only" in e and "GMM 探针" in e for e in errs), errs)

    def test_negative_missing_release_runtime_classpath_fails(self) -> None:
        """负例 4：缺失 releaseRuntimeClasspath 必须失败。"""
        rep = _make_valid_report(omit_config="releaseRuntimeClasspath")
        errs = vec.validate_resolution_report(
            rep,
            expected_version="2.8.0",
            expected_modules={"clearkit-ui", "clearkit-view"},
        )
        self.assertTrue(any("releaseRuntimeClasspath" in e for e in errs), errs)

    def test_negative_unresolved_transitive_dependency_fails(self) -> None:
        """负例 5：引入不存在的传递依赖边必须失败。"""
        rep = _make_valid_report(unresolved=["com.nonexistent:ghost-lib:9.9.9 (not found)"])
        errs = vec.validate_resolution_report(
            rep,
            expected_version="2.8.0",
            expected_modules={"clearkit-ui", "clearkit-view"},
        )
        self.assertTrue(any("未解析传递依赖边" in e for e in errs), errs)

    def test_negative_bom_version_mismatch_fails(self) -> None:
        """负例 6：BOM 中 UI 与 View 版本不一致必须失败。"""
        rep = _make_valid_report(ui_version="2.8.0", view_version="2.7.0")
        errs = vec.validate_resolution_report(
            rep,
            expected_version="2.8.0",
            expected_modules={"clearkit-ui", "clearkit-view"},
        )
        self.assertTrue(any("BOM 版本未对齐" in e for e in errs), errs)

    def test_negative_view_only_androidx_transitive_dependency_fails(self) -> None:
        """负例 7：View-only 引入一个 AndroidX 传递依赖必须失败。"""
        rep = _make_valid_report(
            include_ui=False,
            include_view=True,
            extra_components=[
                {"group": "androidx.core", "module": "core-ktx", "version": "1.15.0", "variants": []}
            ],
        )
        errs = vec.validate_resolution_report(
            rep,
            expected_version="2.8.0",
            expected_modules={"clearkit-view"},
            require_pure_view=True,
        )
        self.assertTrue(any("Pure View 消费者违规引入禁止组件" in e for e in errs), errs)

    def test_negative_view_source_resource_reference_fails(self) -> None:
        """负例 8：View 源码加入一处非平台 R.* 资源引用必须被三零边界门禁拦截。"""
        with tempfile.TemporaryDirectory() as td:
            src = pathlib.Path(td)
            (src / "Bad.kt").write_text("package p\nfun bad() = R.drawable.ic_bad\n", encoding="utf-8")
            hits = cvb.audit_view_sources(src)
            self.assertTrue(any("R." in h for h in hits), hits)

    def test_negative_b2_p1_10_missing_legacy_270_artifacts_fails_without_downgrade(self) -> None:
        """B2-P1-10：缺真实 v2.7.0 制品时必须直接失败，严禁静默降级为 2.8.0->2.8.0 自测。"""
        with tempfile.TemporaryDirectory() as td:
            empty_m2 = pathlib.Path(td) / "empty-m2"
            empty_m2.mkdir()
            with self.assertRaises(AssertionError) as ctx:
                vec.resolve_legacy_compile_baseline("2.8.0", legacy_version="2.7.0", m2_root=empty_m2)
            self.assertIn("2.7.0", str(ctx.exception))

    def test_negative_b2_p1_12_bom_fallback_to_pom_and_null_config_values_fail(self) -> None:
        """B2-P1-12：clearkit-bom 单独回退 POM 漏探针，以及配置值为 null 均必须报错。"""
        bom_no_probe = _make_valid_report(probe="probe-xyz", bom_probe=None)
        errs_bom = vec.validate_resolution_report(
            bom_no_probe,
            expected_version="2.8.0",
            expected_modules={"clearkit-bom", "clearkit-ui", "clearkit-view"},
            expected_probe="probe-xyz",
        )
        self.assertTrue(any("clearkit-bom" in e and "GMM 探针" in e for e in errs_bom), errs_bom)

        null_cfgs = {
            "project": "null-consumer",
            "configurations": {cfg: None for cfg in vec.REQUIRED_PROD_CONFIGS},
        }
        errs_null = vec.validate_resolution_report(
            null_cfgs,
            expected_version="2.8.0",
            expected_modules={"clearkit-bom", "clearkit-view"},
        )
        self.assertEqual(len(errs_null), len(vec.REQUIRED_PROD_CONFIGS), errs_null)
        self.assertTrue(all("配置报告节点非法" in e for e in errs_null), errs_null)


if __name__ == "__main__":
    unittest.main()

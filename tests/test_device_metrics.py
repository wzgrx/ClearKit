"""tests/test_device_metrics.py — CK28-14 / B2-P1-03~09 真机 120Hz FrameMetrics 与重组性能门禁单测。"""
from __future__ import annotations

import json
import pathlib
import sys
import tempfile
import unittest

REPO = pathlib.Path(__file__).resolve().parent.parent
sys.path.insert(0, str(REPO / "tools"))

import check_device_metrics as cdm  # noqa: E402


def _make_raw_frames(count: int = 640, *, period_ns: int = 8_333_333, total_ns: int = 3_400_000) -> list[dict]:
    base_vsync = 100_000_000_000
    frames = []
    for i in range(count):
        t = total_ns + (i % 10) * 100_000
        frames.append(
            {
                "totalNs": t,
                "vsyncNs": base_vsync + i * period_ns,
                "deadlineNs": 8_333_333,
            }
        )
    return frames


def _make_good_scenario(sid: str, **overrides) -> dict:
    item = {
        "scenario": sid,
        "refreshRateHz": 120.0,
        "effectiveRefreshRateHz": 120.0,
        "sampleCount": 640,
        "p50Ms": 3.8,
        "p95Ms": 4.3,
        "p99Ms": 4.3,
        "deadlineMissRatio": 0.0,
        "maxConsecutiveOverBudget": 0,
        "estimatedMissedVsyncs": 0,
        "estimatedMissedVsyncRatio": 0.0,
        "over50msCount": 0,
        "droppedMetricReports": 0,
    }
    item.update(overrides)
    return item


def _make_good_summary(run_id: str = "perf-test-1", **scenario_overrides) -> dict:
    scenarios = []
    for sid in cdm.REQUIRED_SCENARIOS:
        ov = scenario_overrides.get(sid, {})
        scenarios.append(_make_good_scenario(sid, **ov))
    return {"runId": run_id, "scenarios": scenarios}


def _make_good_raw(run_id: str = "perf-test-1", count: int = 640) -> dict:
    return {
        "runId": run_id,
        "scenarios": {
            sid: {
                "refreshRateHz": 120.0,
                "droppedMetricReports": 0,
                "frames": _make_raw_frames(count=count),
            }
            for sid in cdm.REQUIRED_SCENARIOS
        },
    }


def _make_good_recomposition(run_id: str = "perf-test-1", **overrides) -> dict:
    data = {
        "runId": run_id,
        "pageStackFixedContentExtraRecompositions": 0,
        "pageStackFixedContentExtraMeasures": 0,
        "pageStackTransitionsSampled": 4,
        "sliderWholePageRecompositions": 0,
        "sliderDragEventsSampled": 20,
        "insetsListenerReinstallsDuringIme": 0,
        "imeInsetsCallbacksObserved": 10,
        "cardFlowMutationsTested": 4,
        "cardFlowMaxPassesPerMutation": 2,
        "cardFlowPostSettleRecompositions": 0,
        "cardFlowConverged": True,
    }
    data.update(overrides)
    return data


def _write_valid_dir(root: pathlib.Path, run_id: str = "perf-test-1", build_type: str = "perf") -> None:
    (root / "device-info.json").write_text(
        json.dumps(
            {
                "runId": run_id,
                "model": "25102RKBEC",
                "androidSdk": 35,
                "buildType": build_type,
                "debuggable": build_type != "perf",
                "refreshRateHz": 120.0,
            }
        ),
        encoding="utf-8",
    )
    (root / "display-mode.json").write_text(
        json.dumps({"runId": run_id, "refreshRateHz": 120.0, "expectedFrameBudgetMs": 8.333}),
        encoding="utf-8",
    )
    (root / "frame-metrics-summary.json").write_text(
        json.dumps(_make_good_summary(run_id=run_id)),
        encoding="utf-8",
    )
    (root / "frame-metrics-raw.json").write_text(
        json.dumps(_make_good_raw(run_id=run_id)),
        encoding="utf-8",
    )
    (root / "compose-recomposition.json").write_text(
        json.dumps(_make_good_recomposition(run_id=run_id)),
        encoding="utf-8",
    )


class DeviceMetricsGateTest(unittest.TestCase):
    def test_valid_120hz_perf_with_raw_recomputation_passes(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            root = pathlib.Path(td)
            _write_valid_dir(root, run_id="perf-ok-1", build_type="perf")
            errors = cdm.validate_device_report_dir(root, expected_run_id="perf-ok-1")
            self.assertEqual(errors, [], errors)

    def test_rejects_debug_build_type_and_mismatched_run_id(self) -> None:
        """B2-P1-05 & B2-P1-06：Debug 报告与 runId 不一致必须拒绝。"""
        with tempfile.TemporaryDirectory() as td:
            root = pathlib.Path(td)
            _write_valid_dir(root, run_id="perf-1", build_type="debug")
            errs_debug = cdm.validate_device_report_dir(root, expected_run_id="perf-1")
            self.assertTrue(any("非 perf 构建" in e for e in errs_debug), errs_debug)

            _write_valid_dir(root, run_id="perf-old", build_type="perf")
            errs_stale = cdm.validate_device_report_dir(root, expected_run_id="perf-new")
            self.assertTrue(any("expected_run_id" in e for e in errs_stale), errs_stale)

    def test_rejects_missing_effective_hz_nan_negative_and_truncated_raw(self) -> None:
        """B2-P1-09：缺有效刷新率（禁止回退标称值）、NaN、负数与截断原始帧必须全部拦截。"""
        # 1. 删除 effectiveRefreshRateHz 不得回退 refreshRateHz
        no_eff = _make_good_summary()
        del no_eff["scenarios"][0]["effectiveRefreshRateHz"]
        errs_no_eff = cdm.validate_frame_summary(no_eff)
        self.assertTrue(any("effectiveRefreshRateHz" in e for e in errs_no_eff), errs_no_eff)

        # 2. 负数与 NaN 必须拒绝
        neg = _make_good_summary(F01={"p95Ms": -1.0, "deadlineMissRatio": -0.5, "droppedMetricReports": -1})
        errs_neg = cdm.validate_frame_summary(neg)
        self.assertTrue(any("p95Ms" in e for e in errs_neg), errs_neg)
        self.assertTrue(any("deadlineMissRatio" in e for e in errs_neg), errs_neg)
        self.assertTrue(any("droppedMetricReports" in e for e in errs_neg), errs_neg)

        with tempfile.TemporaryDirectory() as td:
            root = pathlib.Path(td)
            _write_valid_dir(root, run_id="perf-nan")
            (root / "frame-metrics-summary.json").write_text(
                '{"runId":"perf-nan","scenarios":[{"scenario":"F01","p95Ms":NaN}]}',
                encoding="utf-8",
            )
            errs_nan = cdm.validate_device_report_dir(root, expected_run_id="perf-nan")
            self.assertTrue(any("NaN" in e or "非有限" in e for e in errs_nan), errs_nan)

        # 3. 原始帧被截断（如仅 200 帧 vs summary 640 帧）必须被主机端复算拦截
        raw_trunc = _make_good_raw(count=200)
        errs_trunc = cdm.validate_frame_summary(_make_good_summary(), raw_data=raw_trunc)
        self.assertTrue(any("不一致" in e for e in errs_trunc), errs_trunc)

    def test_b2_p1_07_vsync_rounding_long_stall_and_missing_timestamps(self) -> None:
        """B2-P1-07：整数倍周期不虚算、>150ms 大卡顿不被过滤、无时间戳直接报错。"""
        # 1. 120Hz 下 16,666,667ns 恰好是 2 个周期 -> 漏帧应为 1（旧 ceil 算法会错算成 2）
        base = 10_000_000_000
        frames_2x = [
            {"totalNs": 3_000_000, "vsyncNs": base, "deadlineNs": 8_333_333},
            {"totalNs": 3_000_000, "vsyncNs": base + 8_333_333, "deadlineNs": 8_333_333},
            {"totalNs": 3_000_000, "vsyncNs": base + 8_333_333 + 16_666_667, "deadlineNs": 8_333_333},
        ]
        recomp, errs = cdm.recompute_scenario_from_raw(
            "F01", {"refreshRateHz": 120.0, "droppedMetricReports": 0, "frames": frames_2x}
        )
        self.assertEqual(errs, [], errs)
        assert recomp is not None
        self.assertEqual(recomp["estimatedMissedVsyncs"], 1)

        # 2. 200ms (>150ms) 真实大卡顿绝不被过滤，必须计入 missedVsyncs (~23)
        frames_stall = [
            {"totalNs": 3_000_000, "vsyncNs": base, "deadlineNs": 8_333_333},
            {"totalNs": 3_000_000, "vsyncNs": base + 200_000_000, "deadlineNs": 8_333_333},
        ]
        recomp_stall, errs_stall = cdm.recompute_scenario_from_raw(
            "F01", {"refreshRateHz": 120.0, "droppedMetricReports": 0, "frames": frames_stall}
        )
        self.assertEqual(errs_stall, [], errs_stall)
        assert recomp_stall is not None
        self.assertGreaterEqual(recomp_stall["estimatedMissedVsyncs"], 20)

        # 3. 无有效 Vsync 时间戳（全 0）必须报错，绝不回退标称 120Hz
        frames_no_ts = [
            {"totalNs": 3_000_000, "vsyncNs": 0, "deadlineNs": 8_333_333},
            {"totalNs": 3_000_000, "vsyncNs": 0, "deadlineNs": 8_333_333},
        ]
        recomp_none, errs_none = cdm.recompute_scenario_from_raw(
            "F01", {"refreshRateHz": 120.0, "droppedMetricReports": 0, "frames": frames_no_ts}
        )
        self.assertIsNone(recomp_none)
        self.assertTrue(any("Vsync" in e for e in errs_none), errs_none)

        # 4. B2-P1-07-R1：600 帧中仅前 2 帧有效时间戳、其余 598 帧为 0，必须直接拒绝
        frames_partial_zero = [
            {"totalNs": 4_000_000, "vsyncNs": base, "deadlineNs": 8_333_333},
            {"totalNs": 4_000_000, "vsyncNs": base + 8_333_333, "deadlineNs": 8_333_333},
        ] + [{"totalNs": 4_000_000, "vsyncNs": 0, "deadlineNs": 8_333_333} for _ in range(598)]
        recomp_pzero, errs_pzero = cdm.recompute_scenario_from_raw(
            "F01", {"refreshRateHz": 120.0, "droppedMetricReports": 0, "frames": frames_partial_zero}
        )
        self.assertIsNone(recomp_pzero)
        self.assertTrue(any("非严格递增" in e or "Vsync" in e for e in errs_pzero), errs_pzero)

        # 5. B2-P1-07-R1：重复或倒退的 vsyncNs 必须直接拒绝
        frames_non_mono = [
            {"totalNs": 4_000_000, "vsyncNs": base, "deadlineNs": 8_333_333},
            {"totalNs": 4_000_000, "vsyncNs": base + 8_333_333, "deadlineNs": 8_333_333},
            {"totalNs": 4_000_000, "vsyncNs": base + 8_333_333, "deadlineNs": 8_333_333},
        ]
        recomp_nm, errs_nm = cdm.recompute_scenario_from_raw(
            "F01", {"refreshRateHz": 120.0, "droppedMetricReports": 0, "frames": frames_non_mono}
        )
        self.assertIsNone(recomp_nm)
        self.assertTrue(any("非严格递增" in e for e in errs_nm), errs_nm)

    def test_rejects_empty_missing_scenario_low_samples_60hz_and_dropped_reports(self) -> None:
        self.assertTrue(cdm.validate_frame_summary({"scenarios": []}))

        partial = _make_good_summary()
        partial["scenarios"] = partial["scenarios"][:-1]
        errs_missing = cdm.validate_frame_summary(partial)
        self.assertTrue(any("F10" in e for e in errs_missing), errs_missing)

        errs_60hz = cdm.validate_frame_summary(_make_good_summary(F01={"effectiveRefreshRateHz": 60.0}))
        self.assertTrue(any("60.00Hz" in e for e in errs_60hz), errs_60hz)

        errs_samples = cdm.validate_frame_summary(_make_good_summary(F02={"sampleCount": 120}))
        self.assertTrue(any("样本不足" in e for e in errs_samples), errs_samples)

        errs_dropped = cdm.validate_frame_summary(_make_good_summary(F03={"droppedMetricReports": 2}))
        self.assertTrue(any("droppedMetricReports" in e for e in errs_dropped), errs_dropped)

        base = _make_good_summary(F04={"p95Ms": 4.0})
        cur = _make_good_summary(F04={"p95Ms": 4.4, "p99Ms": 4.5})
        errs_reg = cdm.validate_frame_summary(cur, baseline_data=base)
        self.assertTrue(any("回退" in e for e in errs_reg), errs_reg)

    def test_rejects_recomposition_regressions_and_missing_proof_counters(self) -> None:
        errs = cdm.validate_recomposition_report(
            _make_good_recomposition(
                pageStackFixedContentExtraRecompositions=2,
                insetsListenerReinstallsDuringIme=1,
                cardFlowConverged=False,
                imeInsetsCallbacksObserved=0,
            )
        )
        self.assertEqual(len(errs), 4, errs)

        # B2-P1-04-R1：验证 4/10/10/4 严格下限与 cardFlowMaxPassesPerMutation / postSettle 校验
        errs_bounds = cdm.validate_recomposition_report(
            _make_good_recomposition(
                pageStackTransitionsSampled=3,
                sliderDragEventsSampled=9,
                imeInsetsCallbacksObserved=9,
                cardFlowMutationsTested=3,
                cardFlowMaxPassesPerMutation=7,
                cardFlowPostSettleRecompositions=1,
            )
        )
        self.assertEqual(len(errs_bounds), 6, errs_bounds)

        errs_zero_passes = cdm.validate_recomposition_report(
            _make_good_recomposition(cardFlowMaxPassesPerMutation=0)
        )
        self.assertTrue(any("cardFlowMaxPassesPerMutation" in e for e in errs_zero_passes), errs_zero_passes)

    def test_b2_p1_06_r1_strict_debuggable_false_required(self) -> None:
        """B2-P1-06-R1：缺字段、null、字符串、数字 1/0 与 True 均必须拒绝，仅严格布尔 False 放行。"""
        for bad_val in ("__MISSING__", None, "false", "true", 0, 1, True):
            with tempfile.TemporaryDirectory() as td:
                root = pathlib.Path(td)
                _write_valid_dir(root, run_id="perf-dbg", build_type="perf")
                info = json.loads((root / "device-info.json").read_text(encoding="utf-8"))
                if bad_val == "__MISSING__":
                    info.pop("debuggable", None)
                else:
                    info["debuggable"] = bad_val
                (root / "device-info.json").write_text(json.dumps(info), encoding="utf-8")
                errs = cdm.validate_device_report_dir(root, expected_run_id="perf-dbg")
                self.assertTrue(
                    any("debuggable=false" in e for e in errs),
                    f"bad_val={bad_val!r} 应被拒绝，实得 errs={errs}",
                )

    def test_b2_p1_09_r1_raw_cross_checks_and_full_hard_thresholds(self) -> None:
        """B2-P1-09-R1：raw.droppedMetricReports!=0、raw/summary 刷新率不一致、小数舍入掩盖 P95 越界必须全部拦截。"""
        # 1. raw.droppedMetricReports = 3 vs summary = 0 -> 阻断
        raw_dropped = _make_good_raw()
        raw_dropped["scenarios"]["F01"]["droppedMetricReports"] = 3
        errs_drop = cdm.validate_frame_summary(_make_good_summary(), raw_data=raw_dropped)
        self.assertTrue(any("droppedMetricReports" in e for e in errs_drop), errs_drop)

        # 2. raw.refreshRateHz = 60.0 vs summary = 120.0 -> 阻断
        raw_60 = _make_good_raw()
        raw_60["scenarios"]["F02"]["refreshRateHz"] = 60.0
        errs_60 = cdm.validate_frame_summary(_make_good_summary(), raw_data=raw_60)
        self.assertTrue(any("标称刷新率" in e for e in errs_60), errs_60)

        # 3. 原始复算 P95 = 8.3304ms（略超 8.33ms），summary 舍入为 8.330ms 试图逃逸 -> 主机独立硬阈值重检必须拦截
        base_vsync = 100_000_000_000
        sneaky_frames = []
        for i in range(640):
            # 让 P95 精确落在 8,330,400ns = 8.3304ms（不超过 deadline 8,333,333ns，但超过 max_p95_ms=8.33ms）
            t_ns = 8_330_400 if i >= 580 else 3_000_000
            sneaky_frames.append({"totalNs": t_ns, "vsyncNs": base_vsync + i * 8_333_333, "deadlineNs": 8_333_333})
        raw_sneaky = _make_good_raw()
        raw_sneaky["scenarios"]["F03"]["frames"] = sneaky_frames
        summary_sneaky = _make_good_summary(
            F03={"p50Ms": 3.0, "p95Ms": 8.330, "p99Ms": 8.330, "deadlineMissRatio": 0.0}
        )
        errs_sneaky = cdm.validate_frame_summary(summary_sneaky, raw_data=raw_sneaky)
        self.assertTrue(
            any("原始帧复算 P95=8.3304ms > 8.33ms" in e for e in errs_sneaky),
            errs_sneaky,
        )


if __name__ == "__main__":
    unittest.main()

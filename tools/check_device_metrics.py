#!/usr/bin/env python3
"""
ClearKit v2.8.0 真机 120Hz FrameMetrics 与 Compose 重组性能门禁校验工具（CK28-14，B2-P1-03~09 终审加固版）。
强制拒绝：
- 非 perf 构建（buildType != "perf" 或 debuggable == true）；
- 缺失/不一致 runId 或缺失必需证据文件（含 frame-metrics-raw.json / display-mode.json）；
- NaN / Infinity / 负数 / 缺省回退标称刷新率；
- 空数据、缺失必测场景（F01–F10）、样本不足（默认 600）、标称 120Hz 实际降频（非 118–122Hz）；
- 原始帧数据不完整或主机端独立复算结果与 summary 不一致；
- 指标回调丢失（droppedMetricReports > 0）、P50/P95/P99/超预算占比超标、以及 Compose 稳态重组回退。
"""
from __future__ import annotations

import argparse
from dataclasses import dataclass
import json
import math
import pathlib
import sys

REPO = pathlib.Path(__file__).resolve().parent.parent
DEFAULT_REPORT_DIR = REPO / "catalog" / "build" / "reports" / "device-metrics"

REQUIRED_SCENARIOS = (
    "F01",
    "F02",
    "F03",
    "F04",
    "F05",
    "F06",
    "F07",
    "F08",
    "F09",
    "F10",
)


@dataclass(frozen=True)
class Thresholds:
    min_hz: float = 118.0
    max_hz: float = 122.0
    min_samples: int = 600
    max_p50_ms: float = 5.5
    max_p95_ms: float = 8.33
    max_p99_ms: float = 16.67
    max_deadline_miss_ratio: float = 0.02
    max_consecutive_over_budget: int = 3
    max_missed_vsync_ratio: float = 0.02
    max_over_50ms_count: int = 0
    max_dropped_metric_reports: int = 0
    max_p95_regression_ratio: float = 0.05


def _reject_non_finite_constant(token: str) -> None:
    raise ValueError(f"JSON 含非法非有限浮点常量：{token}")


def _load_json(path: pathlib.Path, label: str) -> dict | list:
    if not path.is_file():
        raise ValueError(f"缺少性能证据文件：{label} ({path})")
    raw = path.read_text(encoding="utf-8").strip()
    if not raw:
        raise ValueError(f"性能证据文件为空：{label} ({path})")
    try:
        return json.loads(raw, parse_constant=_reject_non_finite_constant)
    except (json.JSONDecodeError, ValueError) as exc:
        raise ValueError(f"性能证据 JSON 格式非法：{label} ({exc})") from exc


def _require_finite_float(
    obj: dict,
    key: str,
    prefix: str,
    errors: list[str],
    *,
    min_val: float | None = None,
    max_val: float | None = None,
    strictly_positive: bool = False,
) -> float | None:
    if key not in obj:
        errors.append(f"{prefix}: 缺少必检数值字段 {key}")
        return None
    raw = obj[key]
    if isinstance(raw, bool) or not isinstance(raw, (int, float)):
        errors.append(f"{prefix}: 字段 {key} 类型非法（必须为有限数字，实得 {raw!r}）")
        return None
    val = float(raw)
    if not math.isfinite(val):
        errors.append(f"{prefix}: 字段 {key} 为非有限数值 ({raw!r})")
        return None
    if strictly_positive and val <= 0.0:
        errors.append(f"{prefix}: 字段 {key}={val} 必须大于 0")
        return None
    if min_val is not None and val < min_val:
        errors.append(f"{prefix}: 字段 {key}={val} 小于合法下界 {min_val}")
        return None
    if max_val is not None and val > max_val:
        errors.append(f"{prefix}: 字段 {key}={val} 超过合法上界 {max_val}")
        return None
    return val


def _require_non_neg_int(obj: dict, key: str, prefix: str, errors: list[str]) -> int | None:
    if key not in obj:
        errors.append(f"{prefix}: 缺少必检整数字段 {key}")
        return None
    raw = obj[key]
    if isinstance(raw, bool) or not isinstance(raw, int):
        errors.append(f"{prefix}: 字段 {key} 必须为非负整数（实得 {raw!r}）")
        return None
    if raw < 0:
        errors.append(f"{prefix}: 字段 {key}={raw} 不得为负数")
        return None
    return raw


def _percentile_nearest_rank(sorted_vals: list[float], p: float) -> float:
    if not sorted_vals:
        return 0.0
    rank = max(1, min(len(sorted_vals), math.ceil(p * len(sorted_vals))))
    return sorted_vals[rank - 1]


def recompute_scenario_from_raw(
    sid: str,
    raw_entry: dict,
    *,
    fallback_refresh_hz: float | None = None,
) -> tuple[dict | None, list[str]]:
    """
    主机端独立从 frame-metrics-raw.json 原始帧序列复算统计指标（B2-P1-07-R1 & B2-P1-09-R1）：
    - 强制读取 raw.refreshRateHz 与 raw.droppedMetricReports（绝不静默跳过或回退）；
    - 去重后强制要求全部帧 vsyncNs > 0 且严格递增，有效间隔数必须等于 sampleCount - 1；
    - 使用 nearest-integer 周期 round(delta / nominalPeriodNs) - 1，消除 ceil() 误判；
    - 绝不过滤 >150ms 大卡顿。
    """
    errors: list[str] = []
    if not isinstance(raw_entry, dict):
        return None, [f"{sid}: frame-metrics-raw 条目必须为 JSON 对象"]

    refresh_hz = _require_finite_float(
        raw_entry, "refreshRateHz", f"{sid}(raw)", errors, strictly_positive=True
    )
    dropped_reports = _require_non_neg_int(raw_entry, "droppedMetricReports", f"{sid}(raw)", errors)
    if refresh_hz is None or dropped_reports is None:
        return None, errors

    frames = raw_entry.get("frames")
    if not isinstance(frames, list) or not frames:
        errors.append(f"{sid}(raw): frames 列表缺失或为空")
        return None, errors

    totals_ms: list[float] = []
    vsyncs: list[int] = []
    fallback_budget_ns = round(1_000_000_000.0 / refresh_hz)
    miss_count = 0
    cur_consec = 0
    max_consec = 0
    over_50ms = 0

    for idx, f in enumerate(frames):
        if not isinstance(f, dict):
            errors.append(f"{sid}(raw)[{idx}]: 帧记录必须为对象")
            return None, errors
        t_ns = _require_non_neg_int(f, "totalNs", f"{sid}(raw)[{idx}]", errors)
        v_ns = _require_non_neg_int(f, "vsyncNs", f"{sid}(raw)[{idx}]", errors)
        d_ns = _require_non_neg_int(f, "deadlineNs", f"{sid}(raw)[{idx}]", errors)
        if t_ns is None or v_ns is None or d_ns is None:
            return None, errors
        if t_ns <= 0:
            errors.append(f"{sid}(raw)[{idx}]: totalNs={t_ns} 必须大于 0")
            return None, errors
        # B2-P1-07-R1：去重后要求全部样本 vsyncNs > 0 且严格递增，杜绝 600 帧中大量 0 时间戳假绿
        if v_ns <= 0 or (vsyncs and v_ns <= vsyncs[-1]):
            errors.append(f"{sid}(raw)[{idx}]: Vsync 时间戳无效或非严格递增 (vsyncNs={v_ns})")
            return None, errors

        totals_ms.append(t_ns / 1_000_000.0)
        vsyncs.append(v_ns)
        budget = d_ns if d_ns > 0 else fallback_budget_ns
        if t_ns > budget:
            miss_count += 1
            cur_consec += 1
            if cur_consec > max_consec:
                max_consec = cur_consec
        else:
            cur_consec = 0
        if t_ns > 50_000_000:
            over_50ms += 1

    totals_ms.sort()
    p50 = _percentile_nearest_rank(totals_ms, 0.50)
    p95 = _percentile_nearest_rank(totals_ms, 0.95)
    p99 = _percentile_nearest_rank(totals_ms, 0.99)

    nominal_period_ns = 1_000_000_000.0 / refresh_hz
    vsync_deltas: list[int] = []
    missed_vsyncs = 0
    for i in range(1, len(vsyncs)):
        prev = vsyncs[i - 1]
        curr = vsyncs[i]
        delta = curr - prev
        vsync_deltas.append(delta)
        slots = max(1, round(delta / nominal_period_ns))
        if slots > 1:
            missed_vsyncs += slots - 1

    if len(frames) < 2 or len(vsync_deltas) != len(frames) - 1:
        errors.append(
            f"{sid}(raw): 有效递增 Vsync 间隔数 ({len(vsync_deltas)}) 必须等于 sampleCount - 1 ({len(frames) - 1})"
        )
        return None, errors

    vsync_deltas.sort()
    median_ns = float(vsync_deltas[len(vsync_deltas) // 2])
    effective_hz = 1_000_000_000.0 / median_ns if median_ns > 0.0 else 0.0
    total_slots = max(1, len(frames) + missed_vsyncs)

    return (
        {
            "sampleCount": len(frames),
            "refreshRateHz": refresh_hz,
            "droppedMetricReports": dropped_reports,
            "effectiveRefreshRateHz": effective_hz,
            "p50Ms": p50,
            "p95Ms": p95,
            "p99Ms": p99,
            "deadlineMissRatio": miss_count / float(len(frames)),
            "maxConsecutiveOverBudget": max_consec,
            "estimatedMissedVsyncs": missed_vsyncs,
            "estimatedMissedVsyncRatio": missed_vsyncs / float(total_slots),
            "over50msCount": over_50ms,
        },
        errors,
    )


def validate_frame_summary(
    summary_data: dict,
    thresholds: Thresholds = Thresholds(),
    baseline_data: dict | None = None,
    required_scenarios: tuple[str, ...] = REQUIRED_SCENARIOS,
    raw_data: dict | None = None,
) -> list[str]:
    """校验 frame-metrics-summary.json（及可选 frame-metrics-raw.json 独立复算），返回违规原因列表。"""
    errors: list[str] = []
    if not isinstance(summary_data, dict):
        return ["frame-metrics-summary.json 根节点必须为 JSON 对象"]

    scenarios = summary_data.get("scenarios")
    if not isinstance(scenarios, list) or not scenarios:
        return ["frame-metrics-summary.json 缺少有效的 scenarios 采样数据（拒绝空数据）"]

    by_id: dict[str, dict] = {}
    for entry in scenarios:
        if not isinstance(entry, dict):
            errors.append("scenarios 中存在非对象条目")
            continue
        sid = str(entry.get("scenario", "")).strip()
        if not sid:
            errors.append("存在缺少 scenario 字段的采样条目")
            continue
        if sid in by_id:
            errors.append(f"场景 {sid} 重复上报")
            continue
        by_id[sid] = entry

    missing = [s for s in required_scenarios if s not in by_id]
    if missing:
        errors.append(f"缺少必测性能场景：{', '.join(missing)}")

    baseline_map: dict[str, dict] = {}
    if baseline_data and isinstance(baseline_data.get("scenarios"), list):
        for b in baseline_data["scenarios"]:
            if isinstance(b, dict) and b.get("scenario"):
                baseline_map[str(b["scenario"])] = b

    raw_scenarios = raw_data.get("scenarios") if isinstance(raw_data, dict) else None
    if raw_data is not None and not isinstance(raw_scenarios, dict):
        errors.append("frame-metrics-raw.json 缺少有效的 scenarios 对象映射")
        raw_scenarios = None

    for sid, item in sorted(by_id.items()):
        refresh_hz = _require_finite_float(item, "refreshRateHz", sid, errors, strictly_positive=True)
        # B2-P1-09：严禁缺失 effectiveRefreshRateHz 时回退 refreshRateHz
        effective_hz = _require_finite_float(item, "effectiveRefreshRateHz", sid, errors, strictly_positive=True)
        sample_count = _require_non_neg_int(item, "sampleCount", sid, errors)
        p50 = _require_finite_float(item, "p50Ms", sid, errors, strictly_positive=True)
        p95 = _require_finite_float(item, "p95Ms", sid, errors, strictly_positive=True)
        p99 = _require_finite_float(item, "p99Ms", sid, errors, strictly_positive=True)
        deadline_miss = _require_finite_float(item, "deadlineMissRatio", sid, errors, min_val=0.0, max_val=1.0)
        consec = _require_non_neg_int(item, "maxConsecutiveOverBudget", sid, errors)
        missed_vsyncs = _require_non_neg_int(item, "estimatedMissedVsyncs", sid, errors)
        missed_vsync_ratio = _require_finite_float(
            item, "estimatedMissedVsyncRatio", sid, errors, min_val=0.0, max_val=1.0
        )
        over_50ms = _require_non_neg_int(item, "over50msCount", sid, errors)
        dropped_reports = _require_non_neg_int(item, "droppedMetricReports", sid, errors)

        if refresh_hz is not None and not (thresholds.min_hz <= refresh_hz <= thresholds.max_hz):
            errors.append(
                f"{sid}: 屏幕标称刷新率异常 {refresh_hz:.2f}Hz（要求 {thresholds.min_hz:.0f}–{thresholds.max_hz:.0f}Hz）"
            )
        if effective_hz is not None and not (thresholds.min_hz <= effective_hz <= thresholds.max_hz):
            errors.append(
                f"{sid}: 动画实际 Vsync 有效刷新率异常 {effective_hz:.2f}Hz（疑似降频或无效时间戳，拒绝计入 120Hz 验收）"
            )
        if sample_count is not None and sample_count < thresholds.min_samples:
            errors.append(f"{sid}: 有效帧样本不足 {sample_count} < {thresholds.min_samples}")
        if dropped_reports is not None and dropped_reports > thresholds.max_dropped_metric_reports:
            errors.append(
                f"{sid}: 帧指标回调丢失 droppedMetricReports={dropped_reports} > {thresholds.max_dropped_metric_reports}（需重采）"
            )
        if p50 is not None and p95 is not None and p50 > p95 + 1e-6:
            errors.append(f"{sid}: 百分位单调性异常 P50={p50:.3f}ms > P95={p95:.3f}ms")
        if p95 is not None and p99 is not None and p95 > p99 + 1e-6:
            errors.append(f"{sid}: 百分位单调性异常 P95={p95:.3f}ms > P99={p99:.3f}ms")
        if p50 is not None and p50 > thresholds.max_p50_ms:
            errors.append(f"{sid}: P50={p50:.3f}ms > {thresholds.max_p50_ms:.2f}ms")
        if p95 is not None and p95 > thresholds.max_p95_ms:
            errors.append(f"{sid}: P95={p95:.3f}ms > {thresholds.max_p95_ms:.2f}ms")
        if p99 is not None and p99 > thresholds.max_p99_ms:
            errors.append(f"{sid}: P99={p99:.3f}ms > {thresholds.max_p99_ms:.2f}ms")
        if deadline_miss is not None and deadline_miss > thresholds.max_deadline_miss_ratio:
            errors.append(
                f"{sid}: deadlineMissRatio={deadline_miss:.4f} > {thresholds.max_deadline_miss_ratio:.4f}"
            )
        if consec is not None and consec > thresholds.max_consecutive_over_budget:
            errors.append(
                f"{sid}: 连续超预算帧 {consec} > {thresholds.max_consecutive_over_budget}"
            )
        if missed_vsync_ratio is not None and missed_vsync_ratio > thresholds.max_missed_vsync_ratio:
            errors.append(
                f"{sid}: estimatedMissedVsyncRatio={missed_vsync_ratio:.4f} > {thresholds.max_missed_vsync_ratio:.4f}"
            )
        if over_50ms is not None and over_50ms > thresholds.max_over_50ms_count:
            errors.append(f"{sid}: 单帧超过 50ms 次数 {over_50ms} > {thresholds.max_over_50ms_count}")

        if sid in baseline_map and p95 is not None:
            base_p95_raw = baseline_map[sid].get("p95Ms", 0.0)
            if isinstance(base_p95_raw, (int, float)) and not isinstance(base_p95_raw, bool):
                base_p95 = float(base_p95_raw)
                if math.isfinite(base_p95) and base_p95 > 0.0:
                    reg = (p95 - base_p95) / base_p95
                    if reg > thresholds.max_p95_regression_ratio:
                        errors.append(
                            f"{sid}: 相对基线 P95 回退 {reg * 100:.2f}% > {thresholds.max_p95_regression_ratio * 100:.1f}% "
                            f"(base={base_p95:.3f}ms, cur={p95:.3f}ms)"
                        )

        # B2-P1-09-R1：主机端从完整原始帧复算，交叉核对 raw↔summary 全部字段并对主机复算值全量重施硬阈值
        if raw_scenarios is not None:
            raw_entry = raw_scenarios.get(sid)
            if raw_entry is None:
                errors.append(f"{sid}: frame-metrics-raw.json 缺少该场景完整原始帧数据")
            else:
                recomp, raw_errs = recompute_scenario_from_raw(sid, raw_entry)
                errors.extend(raw_errs)
                if recomp is not None:
                    # 1. raw ↔ summary 关键口径与统计一致性交叉核对
                    if refresh_hz is not None and abs(recomp["refreshRateHz"] - refresh_hz) > 0.01:
                        errors.append(
                            f"{sid}: 原始帧标称刷新率 ({recomp['refreshRateHz']:.2f}Hz) 与 summary ({refresh_hz:.2f}Hz) 不一致"
                        )
                    if dropped_reports is not None and recomp["droppedMetricReports"] != dropped_reports:
                        errors.append(
                            f"{sid}: 原始帧 droppedMetricReports ({recomp['droppedMetricReports']}) 与 summary ({dropped_reports}) 不一致"
                        )
                    if sample_count is not None and recomp["sampleCount"] != sample_count:
                        errors.append(
                            f"{sid}: 原始帧数量 ({recomp['sampleCount']}) 与 summary sampleCount ({sample_count}) 不一致（疑似截断）"
                        )
                    if p50 is not None and abs(recomp["p50Ms"] - p50) > 0.02:
                        errors.append(f"{sid}: 原始帧复算 P50={recomp['p50Ms']:.3f}ms 与 summary={p50:.3f}ms 不一致")
                    if p95 is not None and abs(recomp["p95Ms"] - p95) > 0.02:
                        errors.append(f"{sid}: 原始帧复算 P95={recomp['p95Ms']:.3f}ms 与 summary={p95:.3f}ms 不一致")
                    if p99 is not None and abs(recomp["p99Ms"] - p99) > 0.02:
                        errors.append(f"{sid}: 原始帧复算 P99={recomp['p99Ms']:.3f}ms 与 summary={p99:.3f}ms 不一致")
                    if effective_hz is not None and abs(recomp["effectiveRefreshRateHz"] - effective_hz) > 0.5:
                        errors.append(
                            f"{sid}: 原始帧复算有效刷新率={recomp['effectiveRefreshRateHz']:.2f}Hz 与 summary={effective_hz:.2f}Hz 不一致"
                        )
                    if deadline_miss is not None and abs(recomp["deadlineMissRatio"] - deadline_miss) > 0.001:
                        errors.append(
                            f"{sid}: 原始帧复算 deadlineMissRatio={recomp['deadlineMissRatio']:.5f} 与 summary={deadline_miss:.5f} 不一致"
                        )
                    if missed_vsyncs is not None and recomp["estimatedMissedVsyncs"] != missed_vsyncs:
                        errors.append(
                            f"{sid}: 原始帧复算 estimatedMissedVsyncs={recomp['estimatedMissedVsyncs']} 与 summary={missed_vsyncs} 不一致"
                        )
                    if missed_vsync_ratio is not None and abs(recomp["estimatedMissedVsyncRatio"] - missed_vsync_ratio) > 0.001:
                        errors.append(
                            f"{sid}: 原始帧复算 estimatedMissedVsyncRatio={recomp['estimatedMissedVsyncRatio']:.5f} 与 summary={missed_vsync_ratio:.5f} 不一致"
                        )
                    if consec is not None and recomp["maxConsecutiveOverBudget"] != consec:
                        errors.append(
                            f"{sid}: 原始帧复算 maxConsecutiveOverBudget={recomp['maxConsecutiveOverBudget']} 与 summary={consec} 不一致"
                        )
                    if over_50ms is not None and recomp["over50msCount"] != over_50ms:
                        errors.append(
                            f"{sid}: 原始帧复算 over50msCount={recomp['over50msCount']} 与 summary={over_50ms} 不一致"
                        )

                    # 2. 对主机独立复算出的全指标重施硬阈值（杜绝小数舍入容差掩盖真实越界）
                    if not (thresholds.min_hz <= recomp["refreshRateHz"] <= thresholds.max_hz):
                        errors.append(
                            f"{sid}: 原始帧标称刷新率异常 {recomp['refreshRateHz']:.2f}Hz（要求 {thresholds.min_hz:.0f}–{thresholds.max_hz:.0f}Hz）"
                        )
                    if not (thresholds.min_hz <= recomp["effectiveRefreshRateHz"] <= thresholds.max_hz):
                        errors.append(
                            f"{sid}: 原始帧复算有效刷新率异常 {recomp['effectiveRefreshRateHz']:.2f}Hz"
                        )
                    if recomp["sampleCount"] < thresholds.min_samples:
                        errors.append(
                            f"{sid}: 原始帧有效样本不足 {recomp['sampleCount']} < {thresholds.min_samples}"
                        )
                    if recomp["droppedMetricReports"] > thresholds.max_dropped_metric_reports:
                        errors.append(
                            f"{sid}: 原始帧 droppedMetricReports={recomp['droppedMetricReports']} > {thresholds.max_dropped_metric_reports}"
                        )
                    if recomp["p50Ms"] > thresholds.max_p50_ms:
                        errors.append(
                            f"{sid}: 原始帧复算 P50={recomp['p50Ms']:.4f}ms > {thresholds.max_p50_ms:.2f}ms"
                        )
                    if recomp["p95Ms"] > thresholds.max_p95_ms:
                        errors.append(
                            f"{sid}: 原始帧复算 P95={recomp['p95Ms']:.4f}ms > {thresholds.max_p95_ms:.2f}ms"
                        )
                    if recomp["p99Ms"] > thresholds.max_p99_ms:
                        errors.append(
                            f"{sid}: 原始帧复算 P99={recomp['p99Ms']:.4f}ms > {thresholds.max_p99_ms:.2f}ms"
                        )
                    if recomp["deadlineMissRatio"] > thresholds.max_deadline_miss_ratio:
                        errors.append(
                            f"{sid}: 原始帧复算 deadlineMissRatio={recomp['deadlineMissRatio']:.5f} > {thresholds.max_deadline_miss_ratio:.4f}"
                        )
                    if recomp["maxConsecutiveOverBudget"] > thresholds.max_consecutive_over_budget:
                        errors.append(
                            f"{sid}: 原始帧复算连续超预算帧 {recomp['maxConsecutiveOverBudget']} > {thresholds.max_consecutive_over_budget}"
                        )
                    if recomp["estimatedMissedVsyncRatio"] > thresholds.max_missed_vsync_ratio:
                        errors.append(
                            f"{sid}: 原始帧复算 estimatedMissedVsyncRatio={recomp['estimatedMissedVsyncRatio']:.5f} > {thresholds.max_missed_vsync_ratio:.4f}"
                        )
                    if recomp["over50msCount"] > thresholds.max_over_50ms_count:
                        errors.append(
                            f"{sid}: 原始帧复算单帧超过 50ms 次数 {recomp['over50msCount']} > {thresholds.max_over_50ms_count}"
                        )
    return errors


def validate_recomposition_report(recomp_data: dict) -> list[str]:
    """校验 compose-recomposition.json 稳态重组审计证据（B2-P1-04 & B2-P1-09）。"""
    errors: list[str] = []
    if not isinstance(recomp_data, dict) or not recomp_data:
        return ["compose-recomposition.json 必须为非空 JSON 对象"]

    checks = (
        ("pageStackFixedContentExtraRecompositions", 0, "PageStack 稳态动画期间固定内容额外重组"),
        ("pageStackFixedContentExtraMeasures", 0, "PageStack 稳态动画期间固定内容额外测量"),
        ("sliderWholePageRecompositions", 0, "Slider 拖拽引发整页复杂子树额外重组"),
        ("insetsListenerReinstallsDuringIme", 0, "IME 动画期间重复安装 Insets 监听"),
    )
    for key, limit, desc in checks:
        val = _require_non_neg_int(recomp_data, key, "recomposition", errors)
        if val is not None and val > limit:
            errors.append(f"{desc}超标：{key}={val} > {limit}")

    # B2-P1-04-R1：主机端严格对齐设备端执行下限（4/10/10/4）与 CardFlow 单次上限及稳态收敛校验
    min_proof_fields = (
        ("pageStackTransitionsSampled", 4, "PageStack 真实转场采样次数"),
        ("sliderDragEventsSampled", 10, "Slider 真实拖拽事件采样次数"),
        ("imeInsetsCallbacksObserved", 10, "IME Insets 真实回调观测次数"),
    )
    for key, min_required, desc in min_proof_fields:
        val = _require_non_neg_int(recomp_data, key, "recomposition", errors)
        if val is not None and val < min_required:
            errors.append(f"{desc}必须 >= {min_required}（实得 {key}={val}）")

    card_flow_mutations = _require_non_neg_int(recomp_data, "cardFlowMutationsTested", "recomposition", errors)
    if card_flow_mutations is not None and card_flow_mutations != 4:
        errors.append(f"CardFlow 真实结构变更测试次数必须 == 4（实得 cardFlowMutationsTested={card_flow_mutations}）")

    max_passes = _require_non_neg_int(recomp_data, "cardFlowMaxPassesPerMutation", "recomposition", errors)
    if max_passes is not None and not (1 <= max_passes <= 6):
        errors.append(
            f"CardFlow 单次变更最大重组轮次必须落在 1..6（实得 cardFlowMaxPassesPerMutation={max_passes}）"
        )

    post_settle = _require_non_neg_int(recomp_data, "cardFlowPostSettleRecompositions", "recomposition", errors)
    if post_settle is not None and post_settle != 0:
        errors.append(
            f"CardFlow 稳态后额外重组必须为 0（实得 cardFlowPostSettleRecompositions={post_settle}）"
        )

    if recomp_data.get("cardFlowConverged") is not True:
        errors.append("CardFlow 结构变化完成后未确认收敛 (cardFlowConverged != true)")

    return errors


def validate_device_report_dir(
    report_dir: pathlib.Path,
    thresholds: Thresholds = Thresholds(),
    baseline_path: pathlib.Path | None = None,
    require_recomposition: bool = True,
    expected_run_id: str | None = None,
    require_perf_build: bool = True,
) -> list[str]:
    errors: list[str] = []
    device_run_id: str | None = None

    try:
        device_info = _load_json(report_dir / "device-info.json", "device-info.json")
        if not isinstance(device_info, dict):
            errors.append("device-info.json 根节点必须为 JSON 对象")
        else:
            if not device_info.get("model"):
                errors.append("device-info.json 缺少设备型号 model")
            # B2-P1-06：正式验收强制要求 buildType == "perf" 且非 debuggable
            if require_perf_build:
                build_type = str(device_info.get("buildType", "")).strip()
                if build_type != "perf":
                    errors.append(
                        f"device-info.json buildType={build_type!r} 非 perf 构建，禁止将 Debug/其他构建报告纳入正式性能验收"
                    )
                if device_info.get("debuggable") is not False:
                    errors.append(
                        f"device-info.json 必须明确提供 debuggable=false（实得 {device_info.get('debuggable')!r}），拒绝非正式 R8 perf 构建"
                    )
            raw_rid = device_info.get("runId")
            if isinstance(raw_rid, str) and raw_rid.strip():
                device_run_id = raw_rid.strip()
            else:
                errors.append("device-info.json 缺少非空 runId 运行批次标识")
            if expected_run_id and device_run_id != expected_run_id:
                errors.append(
                    f"device-info.json runId={device_run_id!r} 与本次运行 expected_run_id={expected_run_id!r} 不一致（疑似残留历史报告）"
                )
    except ValueError as exc:
        errors.append(str(exc))

    # B2-P1-05 & B2-P1-09：强制校验 display-mode.json
    try:
        display_mode = _load_json(report_dir / "display-mode.json", "display-mode.json")
        if not isinstance(display_mode, dict):
            errors.append("display-mode.json 根节点必须为 JSON 对象")
        else:
            dm_hz = _require_finite_float(display_mode, "refreshRateHz", "display-mode", errors, strictly_positive=True)
            if dm_hz is not None and not (thresholds.min_hz <= dm_hz <= thresholds.max_hz):
                errors.append(f"display-mode.json 刷新率异常：{dm_hz:.2f}Hz")
            dm_rid = display_mode.get("runId")
            if device_run_id and dm_rid != device_run_id:
                errors.append(f"display-mode.json runId={dm_rid!r} 与 device-info.json 不一致 ({device_run_id!r})")
    except ValueError as exc:
        errors.append(str(exc))

    raw_data: dict | None = None
    try:
        loaded_raw = _load_json(report_dir / "frame-metrics-raw.json", "frame-metrics-raw.json")
        if not isinstance(loaded_raw, dict):
            errors.append("frame-metrics-raw.json 根节点必须为 JSON 对象")
        else:
            raw_data = loaded_raw
            raw_rid = loaded_raw.get("runId")
            if device_run_id and raw_rid != device_run_id:
                errors.append(f"frame-metrics-raw.json runId={raw_rid!r} 与 device-info.json 不一致 ({device_run_id!r})")
    except ValueError as exc:
        errors.append(str(exc))

    try:
        summary = _load_json(report_dir / "frame-metrics-summary.json", "frame-metrics-summary.json")
        baseline = _load_json(baseline_path, "baseline") if baseline_path else None
        if isinstance(summary, dict):
            sum_rid = summary.get("runId")
            if device_run_id and sum_rid != device_run_id:
                errors.append(
                    f"frame-metrics-summary.json runId={sum_rid!r} 与 device-info.json 不一致 ({device_run_id!r})"
                )
            errors.extend(
                validate_frame_summary(
                    summary,
                    thresholds=thresholds,
                    baseline_data=baseline if isinstance(baseline, dict) else None,
                    raw_data=raw_data,
                )
            )
        else:
            errors.append("frame-metrics-summary.json 根节点非对象")
    except ValueError as exc:
        errors.append(str(exc))

    if require_recomposition:
        try:
            recomp = _load_json(report_dir / "compose-recomposition.json", "compose-recomposition.json")
            if isinstance(recomp, dict):
                rec_rid = recomp.get("runId")
                if device_run_id and rec_rid != device_run_id:
                    errors.append(
                        f"compose-recomposition.json runId={rec_rid!r} 与 device-info.json 不一致 ({device_run_id!r})"
                    )
                errors.extend(validate_recomposition_report(recomp))
            else:
                errors.append("compose-recomposition.json 根节点非对象")
        except ValueError as exc:
            errors.append(str(exc))

    return errors


def main() -> int:
    parser = argparse.ArgumentParser(description="ClearKit 真机 120Hz FrameMetrics 与重组性能门禁校验")
    parser.add_argument("--input", type=pathlib.Path, default=DEFAULT_REPORT_DIR, help="性能证据输出目录")
    parser.add_argument("--baseline", type=pathlib.Path, default=None, help="可选 v2.7.0 同机基线 JSON 路径")
    parser.add_argument("--min-samples", type=int, default=600, help="单场景最低有效帧样本数（正式验收默认 600）")
    parser.add_argument("--expected-run-id", type=str, default=None, help="期望的本次运行 runId 批次标识")
    parser.add_argument("--skip-recomposition", action="store_true", help="跳过 compose-recomposition.json 校验")
    args = parser.parse_args()

    thresholds = Thresholds(min_samples=args.min_samples)
    errors = validate_device_report_dir(
        report_dir=args.input,
        thresholds=thresholds,
        baseline_path=args.baseline,
        require_recomposition=not args.skip_recomposition,
        expected_run_id=args.expected_run_id,
        require_perf_build=True,
    )
    if errors:
        print(f"✗ 真机 120Hz 性能门禁失败（共 {len(errors)} 项违规）：", file=sys.stderr)
        for err in errors:
            print(f"  - {err}", file=sys.stderr)
        return 1

    print(f"✓ 真机 120Hz FrameMetrics 与 Compose 重组门禁通过：{args.input}")
    return 0


if __name__ == "__main__":
    sys.exit(main())

#!/usr/bin/env python3
"""
ClearKit Compose 编译器稳定性与白名单收紧审计门禁（v2.8.0，CK28-09）：
1. 解析 :clearkit-ui Release Compose 编译器报告（*-classes.txt 与 *-composables.csv）；
2. 强制要求：
   - 报告文件存在且非空；
   - Release stable = 100%，unstable = 0，runtime = 0；
   - 全部 5 个历史非稳定目标类（CardFlowRowState / SliderDragTracker / PageStores / PageOwner / CardExpandShapes）均为 stable，
     且严禁出现在 compose_compiler_config.conf 白名单中；
   - compose_compiler_config.conf 严禁包含宽泛通配符（theme.** / motion.** / com.kyant.shapes.**）；
   - 原有 176+ 可重启 Composable 函数保持 100% skippable（0 unskippable）。
"""
from __future__ import annotations

import argparse
import json
import pathlib
import re
import sys

REPO = pathlib.Path(__file__).resolve().parent.parent
DEFAULT_REPORTS_DIR = REPO / "ui" / "compose" / "build" / "compose-reports" / "release"
DEFAULT_CONFIG_FILE = REPO / "ui" / "compose" / "compose_compiler_config.conf"

FORBIDDEN_IN_WHITELIST = (
    "CardFlowRowState",
    "SliderDragTracker",
    "PageStores",
    "PageOwner",
    "CardExpandShapes",
)

FORBIDDEN_WILDCARDS = (
    "io.github.wzgrx.clearkit.ui.theme.**",
    "io.github.wzgrx.clearkit.ui.motion.**",
    "com.kyant.shapes.**",
)

REQUIRED_TARGET_CLASSES = (
    "io.github.wzgrx.clearkit.ui.components.CardFlowRowState",
    "io.github.wzgrx.clearkit.ui.components.SliderDragTracker",
    "io.github.wzgrx.clearkit.ui.shell.PageStores",
    "io.github.wzgrx.clearkit.ui.shell.PageOwner",
    "io.github.wzgrx.clearkit.ui.shell.CardExpandShapes",
)


def parse_classes_report(text: str) -> dict[str, list[str]]:
    stable: list[str] = []
    unstable: list[str] = []
    runtime: list[str] = []
    pat = re.compile(r"^(stable|unstable|runtime)\s+class\s+(\S+)\s*\{")
    for raw in text.splitlines():
        m = pat.match(raw.strip())
        if not m:
            continue
        kind, cls = m.group(1), m.group(2)
        if kind == "stable":
            stable.append(cls)
        elif kind == "unstable":
            unstable.append(cls)
        else:
            runtime.append(cls)
    return {"stable": stable, "unstable": unstable, "runtime": runtime}


def parse_composables_csv(text: str) -> tuple[int, int, list[str]]:
    restartable = 0
    skippable = 0
    unskippable: list[str] = []
    lines = [ln for ln in text.splitlines() if ln.strip()]
    for raw in lines[1:]:
        cols = raw.split(",")
        if len(cols) < 8:
            continue
        pkg = cols[0].strip()
        name = cols[1].strip()
        is_comp = cols[2].strip() == "1"
        is_skip = cols[3].strip() == "1"
        is_rest = cols[4].strip() == "1"
        is_lambda = cols[7].strip() == "1"
        if is_comp and is_rest and not is_lambda:
            restartable += 1
            if is_skip:
                skippable += 1
            else:
                unskippable.append(f"{pkg}.{name}" if pkg else name)
    return restartable, skippable, unskippable


def audit_whitelist_config(config_text: str) -> list[str]:
    errors: list[str] = []
    for idx, raw in enumerate(config_text.splitlines(), 1):
        line = raw.strip()
        if not line or line.startswith("//") or line.startswith("#"):
            continue
        if line in FORBIDDEN_WILDCARDS or line.endswith(".**") or line.endswith(".*"):
            errors.append(f"compose_compiler_config.conf:{idx}: 禁止宽泛通配规则：{line}")
        for forbidden in FORBIDDEN_IN_WHITELIST:
            if line.endswith(f".{forbidden}") or line == forbidden:
                errors.append(f"compose_compiler_config.conf:{idx}: 禁止将 CK28-09 目标类加入白名单：{line}")
    return errors


def evaluate_stability(
    reports_dir: pathlib.Path,
    config_path: pathlib.Path,
    *,
    min_restartable: int = 176,
    min_total_classes: int = 77,
) -> tuple[list[str], dict]:
    errors: list[str] = []
    if not reports_dir.is_dir():
        return [f"缺少 Compose 报告目录：{reports_dir}"], {}

    class_files = sorted(reports_dir.glob("*-classes.txt"))
    csv_files = sorted(reports_dir.glob("*-composables.csv"))
    if not class_files or not csv_files:
        return [f"Compose 报告文件缺失或为空：{reports_dir}"], {}

    all_stable: list[str] = []
    all_unstable: list[str] = []
    all_runtime: list[str] = []
    for f in class_files:
        parsed = parse_classes_report(f.read_text(encoding="utf-8"))
        all_stable.extend(parsed["stable"])
        all_unstable.extend(parsed["unstable"])
        all_runtime.extend(parsed["runtime"])

    restartable = 0
    skippable = 0
    unskippable: list[str] = []
    for f in csv_files:
        r, s, u = parse_composables_csv(f.read_text(encoding="utf-8"))
        restartable += r
        skippable += s
        unskippable.extend(u)

    total_classes = len(all_stable) + len(all_unstable) + len(all_runtime)
    if total_classes == 0:
        errors.append("classes 报告为空（0 个类）")
    if total_classes < min_total_classes:
        errors.append(f"统计类总数低于基线 {min_total_classes}：实得 {total_classes}")
    if all_unstable:
        errors.append(f"存在 {len(all_unstable)} 个 unstable 类：{all_unstable[:10]}")
    if all_runtime:
        errors.append(f"存在 {len(all_runtime)} 个 runtime 未知稳定性类：{all_runtime[:10]}")

    stable_set = set(all_stable)
    for target in REQUIRED_TARGET_CLASSES:
        if target not in stable_set:
            errors.append(f"目标治理类未进入 stable 集合：{target}")

    if restartable < min_restartable:
        errors.append(f"可重启 Composable 数低于基线 {min_restartable}：实得 {restartable}")
    if skippable < restartable:
        errors.append(f"存在不可跳过 Composable（{skippable}/{restartable}）：{unskippable[:10]}")

    if config_path.is_file():
        errors.extend(audit_whitelist_config(config_path.read_text(encoding="utf-8")))
    else:
        errors.append(f"缺少稳定性配置文件：{config_path}")

    summary = {
        "totalClasses": total_classes,
        "stableClasses": len(all_stable),
        "unstableClasses": len(all_unstable),
        "runtimeClasses": len(all_runtime),
        "restartableComposables": restartable,
        "skippableComposables": skippable,
        "unskippableComposables": unskippable,
        "targetClassesVerified": [t for t in REQUIRED_TARGET_CLASSES if t in stable_set],
        "errorCount": len(errors),
        "errors": errors,
    }
    return errors, summary


def main() -> int:
    ap = argparse.ArgumentParser(description="检查 :clearkit-ui Release Compose 编译器稳定性门禁（CK28-09）")
    ap.add_argument("--reports-dir", type=pathlib.Path, default=DEFAULT_REPORTS_DIR)
    ap.add_argument("--config", type=pathlib.Path, default=DEFAULT_CONFIG_FILE)
    ap.add_argument("--json-out", type=pathlib.Path, default=None)
    args = ap.parse_args()

    errors, summary = evaluate_stability(args.reports_dir, args.config)
    if args.json_out is not None:
        args.json_out.parent.mkdir(parents=True, exist_ok=True)
        args.json_out.write_text(json.dumps(summary, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

    if errors:
        print(f"错误：Compose 稳定性门禁未通过（共 {len(errors)} 项）：", file=sys.stderr)
        for e in errors:
            print("  - " + e, file=sys.stderr)
        return 1

    print(
        f"✓ Compose 稳定性门禁通过：stable={summary['stableClasses']}/{summary['totalClasses']} (100.0%, 0 unstable, 0 runtime)，"
        f"skippable={summary['skippableComposables']}/{summary['restartableComposables']} (100.0%)"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())

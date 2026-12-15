#!/usr/bin/env python3
"""CK28-12 公开 API 治理与 @ClearExperimentalApi 追踪单元测试。"""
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


check_api = _load_module("check_api_policy_test_mod", KIT / "tools" / "check_api.py")


class ApiPolicyGovernanceTest(unittest.TestCase):
    def test_extracts_experimental_on_top_level_member_ctor_overload_prop_nested_and_multiline(self):
        src = """
        package demo.view

        @ClearExperimentalApi
        interface NewOwner : java.io.Closeable {
            val isActive: Boolean
            fun update(label: String, fraction: Float): Boolean
            override fun close()
        }

        class Gate {
            @ClearExperimentalApi
            @JvmOverloads
            constructor(id: Int = 0)

            @ClearExperimentalApi
            val state: Int = 1

            @ClearExperimentalApi
            class Nested {
                fun ping(): Boolean = true
            }

            companion object {
                @ClearExperimentalApi
                fun registerHandle(name: String): Int = 0

                @ClearExperimentalApi
                fun registerHandle(name: String, layer: Int): Int = 1
            }
        }

        @OptIn(ClearExperimentalApi::class)
        fun fakeExperimentalCallerOnly(): Int = 0

        @ClearExperimentalApi
        fun topLevelExperimental(): Unit = Unit
        """
        records = check_api.extract_source_api_records(src)
        by_sig = {r.signature: r for r in records}

        # 1. 顶层实验函数
        top = next(r for r in records if "fun topLevelExperimental()" in r.signature)
        self.assertTrue(top.direct_experimental)
        self.assertTrue(top.effective_experimental)

        # 2. 实验接口自身与继承其实验状态的成员
        iface = next(r for r in records if "interface NewOwner" in r.signature)
        prop_active = next(r for r in records if "NewOwner.val isActive" in r.signature)
        fun_update = next(r for r in records if "NewOwner.fun update(" in r.signature)
        self.assertTrue(iface.direct_experimental)
        self.assertFalse(prop_active.direct_experimental)
        self.assertTrue(prop_active.inherited_experimental)
        self.assertTrue(prop_active.effective_experimental)
        self.assertTrue(fun_update.effective_experimental)

        # 3. 构造器、多行注解、属性、嵌套类成员、两个同名重载
        ctor = next(r for r in records if "Gate.constructor(" in r.signature)
        self.assertTrue(ctor.direct_experimental)
        prop_state = next(r for r in records if "Gate.val state" in r.signature)
        self.assertTrue(prop_state.direct_experimental)
        nested_ping = next(r for r in records if "Gate.Nested.fun ping()" in r.signature)
        self.assertTrue(nested_ping.inherited_experimental)
        overloads = [r for r in records if "Gate.Companion.fun registerHandle(" in r.signature]
        self.assertEqual(len(overloads), 2)
        self.assertTrue(all(r.direct_experimental for r in overloads))

        # 4. 仅标 @OptIn 不得被识别为实验声明
        caller_only = next(r for r in records if "fun fakeExperimentalCallerOnly()" in r.signature)
        self.assertFalse(caller_only.effective_experimental)
        self.assertTrue(caller_only.opted_in_only)
        self.assertNotIn("@ClearExperimentalApi", caller_only.signature)

    def test_retroactive_experimental_on_stable_is_breaking(self):
        old = ["demo.view :: fun stableApi(x: Int): Int"]
        new = ["demo.view :: @ClearExperimentalApi fun stableApi(x: Int): Int"]
        breaking, additive = check_api.classify_api_diff(old, new)
        self.assertEqual(len(breaking), 1, f"追溯标实验应判 BREAKING：{breaking}/{additive}")
        self.assertEqual(additive, [])

    def test_policy_gates_reject_violations_and_accept_valid_experimental(self):
        base_src = """
        package demo.view
        fun stableWatchFn(): Int = 1
        fun coreFn(): Int = 2
        """
        base_records = {r.signature: r for r in check_api.extract_source_api_records(base_src)}
        base_sigs = {"clearkit-view": set(base_records.keys())}

        # A. 合法增量实验 API（带 @ClearExperimentalApi 且登记在 policy）
        good_src = base_src + """
        @ClearExperimentalApi
        fun newExpFn(): Int = 3
        """
        good_records = {"clearkit-view": {r.signature: r for r in check_api.extract_source_api_records(good_src)}}
        good_policy = {
            "version": "2.8.0",
            "baselineVersion": "2.7.0",
            "bootstrapExceptions": [],
            "stableWatch": {"clearkit-view": ["stableWatchFn"]},
            "experimental": [
                {
                    "module": "clearkit-view",
                    "symbol": "demo.view.newExpFn",
                    "signature": "demo.view :: @ClearExperimentalApi fun newExpFn(): Int",
                    "since": "2.8.0",
                    "status": "EXPERIMENTAL",
                    "consumers": [],
                    "promotionEvidence": [],
                }
            ],
            "promotions": [],
        }
        errs, _ = check_api.validate_api_policy(good_policy, good_records, base_sigs)
        self.assertEqual(errs, [], errs)

        # B. 负例 1：新增公开 API 仅使用 @OptIn 伪装成实验声明 -> 拦截
        optin_src = base_src + """
        @OptIn(ClearExperimentalApi::class)
        fun sneakyApi(): Int = 3
        """
        optin_records = {"clearkit-view": {r.signature: r for r in check_api.extract_source_api_records(optin_src)}}
        errs_optin, _ = check_api.validate_api_policy(
            {**good_policy, "experimental": []},
            optin_records,
            base_sigs,
        )
        self.assertTrue(any("@OptIn" in e for e in errs_optin), errs_optin)

        # C. 负例 2：STABLE_WATCH 历史零调用符号被追溯标实验 -> 拦截
        retro_src = """
        package demo.view
        @ClearExperimentalApi
        fun stableWatchFn(): Int = 1
        fun coreFn(): Int = 2
        """
        retro_records = {"clearkit-view": {r.signature: r for r in check_api.extract_source_api_records(retro_src)}}
        errs_retro, _ = check_api.validate_api_policy({**good_policy, "experimental": []}, retro_records, base_sigs)
        self.assertTrue(any("STABLE_WATCH" in e for e in errs_retro), errs_retro)

        # D. 负例 3：移除实验标记但无晋升依据 -> 拦截
        promoted_no_ev_src = base_src + "\nfun newExpFn(): Int = 3\n"
        promo_records = {"clearkit-view": {r.signature: r for r in check_api.extract_source_api_records(promoted_no_ev_src)}}
        errs_promo, _ = check_api.validate_api_policy(good_policy, promo_records, base_sigs)
        self.assertTrue(any("晋升依据" in e for e in errs_promo), errs_promo)

        # E. 负例 4：STABLE_WATCH 符号缺失 -> 拦截
        missing_watch_src = "package demo.view\nfun coreFn(): Int = 2\n"
        missing_records = {"clearkit-view": {r.signature: r for r in check_api.extract_source_api_records(missing_watch_src)}}
        errs_missing, _ = check_api.validate_api_policy({**good_policy, "experimental": []}, missing_records, base_sigs)
        self.assertTrue(any("STABLE_WATCH 符号缺失" in e for e in errs_missing), errs_missing)

    def test_b2_p1_01_and_02_baseline_loading_and_retroactive_experimental_bypass_blocked(self):
        # 1. B2-P1-01：真实仓库历史基线必须成功加载且非空
        policy_data = check_api.json.loads(check_api.DEFAULT_POLICY_PATH.read_text(encoding="utf-8"))
        base_sigs, base_errs = check_api.load_policy_baseline_sigs(policy_data, list(check_api.MODULES.keys()))
        self.assertEqual(base_errs, [], base_errs)
        self.assertGreater(len(base_sigs["clearkit-ui"]), 100)
        self.assertGreater(len(base_sigs["clearkit-view"]), 100)

        # 新增未标 @ClearExperimentalApi 的公开 API（且刷新了快照）必须被策略门禁拦截
        base_src = """
        package demo.view
        fun coreStable(): Int = 1
        class StableBox {
            fun ping(): Int = 2
        }
        """
        base_map = {"clearkit-view": {r.signature for r in check_api.extract_source_api_records(base_src)}}
        base_policy = {
            "version": "2.8.0",
            "baselineVersion": "2.7.0",
            "bootstrapExceptions": [],
            "stableWatch": {"clearkit-view": []},
            "experimental": [],
            "promotions": [],
        }
        added_unmarked_src = base_src + "\nfun sneakyNewStableApi(): Int = 9\n"
        added_records = {"clearkit-view": {r.signature: r for r in check_api.extract_source_api_records(added_unmarked_src)}}
        errs_unmarked, _ = check_api.validate_api_policy(base_policy, added_records, base_map)
        self.assertTrue(
            any("新增公开 API 缺少 @ClearExperimentalApi" in e and "sneakyNewStableApi" in e for e in errs_unmarked),
            errs_unmarked,
        )

        # 2. B2-P1-02：历史稳定函数回溯追加 @ClearExperimentalApi 并登记到 experimental，必须仍判失败（堵死绕过漏洞）
        retro_direct_src = """
        package demo.view
        @ClearExperimentalApi
        fun coreStable(): Int = 1
        class StableBox {
            fun ping(): Int = 2
        }
        """
        retro_direct_recs = {"clearkit-view": {r.signature: r for r in check_api.extract_source_api_records(retro_direct_src)}}
        bypass_policy = {
            **base_policy,
            "experimental": [
                {
                    "module": "clearkit-view",
                    "symbol": "demo.view.coreStable",
                    "signature": "demo.view :: @ClearExperimentalApi fun coreStable(): Int",
                    "since": "2.8.0",
                    "status": "EXPERIMENTAL",
                    "consumers": [],
                    "promotionEvidence": [],
                }
            ],
        }
        errs_direct, _ = check_api.validate_api_policy(bypass_policy, retro_direct_recs, base_map)
        self.assertTrue(
            any("历史稳定 API 禁止追溯标记 @ClearExperimentalApi" in e and "coreStable" in e for e in errs_direct),
            errs_direct,
        )

        # 3. B2-P1-02：历史稳定类回溯追加 @ClearExperimentalApi（继承到成员）并全量登记到 experimental，仍必须阻断
        retro_owner_src = """
        package demo.view
        fun coreStable(): Int = 1
        @ClearExperimentalApi
        class StableBox {
            fun ping(): Int = 2
        }
        """
        retro_owner_recs = {"clearkit-view": {r.signature: r for r in check_api.extract_source_api_records(retro_owner_src)}}
        bypass_owner_policy = {
            **base_policy,
            "experimental": [
                {
                    "module": "clearkit-view",
                    "symbol": "demo.view.StableBox",
                    "signature": "demo.view :: @ClearExperimentalApi class StableBox",
                    "since": "2.8.0",
                    "status": "EXPERIMENTAL",
                    "consumers": [],
                    "promotionEvidence": [],
                },
                {
                    "module": "clearkit-view",
                    "symbol": "demo.view.StableBox",
                    "signature": "demo.view :: StableBox.fun ping(): Int",
                    "since": "2.8.0",
                    "status": "EXPERIMENTAL",
                    "consumers": [],
                    "promotionEvidence": [],
                },
            ],
        }
        errs_owner, _ = check_api.validate_api_policy(bypass_owner_policy, retro_owner_recs, base_map)
        self.assertTrue(
            any("StableBox" in e and "禁止追溯标记 @ClearExperimentalApi" in e for e in errs_owner),
            errs_owner,
        )
        self.assertTrue(
            any("StableBox.fun ping" in e and "禁止追溯标记 @ClearExperimentalApi" in e for e in errs_owner),
            errs_owner,
        )

        # 4. 基线缺失/为空必须报错
        errs_empty_base, _ = check_api.validate_api_policy(base_policy, retro_direct_recs, {"clearkit-view": set()})
        self.assertTrue(any("历史基线缺失或为空" in e for e in errs_empty_base), errs_empty_base)

    def test_b2_p1_02_r1_historical_experimental_promotion_cannot_bypass_by_deleting_entry(self):
        # B2-P1-02-R1：历史基线中的实验函数与实验类（含继承成员），若移除 @ClearExperimentalApi 同时删除 policy.experimental 登记，必须仍被阻断
        hist_src = """
        package demo.view
        fun stableKeep(): Int = 1
        @ClearExperimentalApi
        fun histExpFn(): Int = 2
        @ClearExperimentalApi
        class HistExpBox {
            fun ping(): Int = 3
        }
        """
        hist_base_map = {"clearkit-view": {r.signature for r in check_api.extract_source_api_records(hist_src)}}

        # 去掉 @ClearExperimentalApi 且清空 experimental 与 promotions
        unannotated_src = """
        package demo.view
        fun stableKeep(): Int = 1
        fun histExpFn(): Int = 2
        class HistExpBox {
            fun ping(): Int = 3
        }
        """
        cur_recs = {"clearkit-view": {r.signature: r for r in check_api.extract_source_api_records(unannotated_src)}}
        bypass_policy = {
            "version": "2.9.0",
            "baselineVersion": "2.8.0",
            "bootstrapExceptions": [],
            "stableWatch": {"clearkit-view": []},
            "experimental": [],
            "promotions": [],
        }
        errs_bypass, _ = check_api.validate_api_policy(bypass_policy, cur_recs, hist_base_map)
        self.assertTrue(any("histExpFn" in e and "历史实验 API 晋升缺少有效依据" in e for e in errs_bypass), errs_bypass)
        self.assertTrue(any("HistExpBox" in e and "历史实验 API 晋升缺少有效依据" in e for e in errs_bypass), errs_bypass)
        self.assertTrue(any("HistExpBox.fun ping" in e and "历史实验 API 晋升缺少有效依据" in e for e in errs_bypass), errs_bypass)

        # 仅提供 1 条或重复晋升证据 -> 仍阻断
        weak_promo_policy = {
            **bypass_policy,
            "promotions": [
                {
                    "module": "clearkit-view",
                    "signature": "demo.view :: fun histExpFn(): Int",
                    "promotionEvidence": ["consumer-a", "consumer-a"],
                },
            ],
        }
        errs_weak, _ = check_api.validate_api_policy(weak_promo_policy, cur_recs, hist_base_map)
        self.assertTrue(any("histExpFn" in e and "历史实验 API 晋升缺少有效依据" in e for e in errs_weak), errs_weak)

        # 为全部 3 条历史实验声明提供 >=2 条独立非空晋升依据 -> 放行
        valid_promo_policy = {
            **bypass_policy,
            "promotions": [
                {
                    "module": "clearkit-view",
                    "signature": "demo.view :: fun histExpFn(): Int",
                    "promotionEvidence": ["prod-consumer-A", "soak-test-v2.9"],
                },
                {
                    "module": "clearkit-view",
                    "signature": "demo.view :: class HistExpBox",
                    "promotionEvidence": ["prod-consumer-A", "soak-test-v2.9"],
                },
                {
                    "module": "clearkit-view",
                    "signature": "demo.view :: HistExpBox.fun ping(): Int",
                    "promotionEvidence": ["prod-consumer-A", "soak-test-v2.9"],
                },
            ],
        }
        errs_ok, _ = check_api.validate_api_policy(valid_promo_policy, cur_recs, hist_base_map)
        self.assertEqual(errs_ok, [], errs_ok)


if __name__ == "__main__":
    unittest.main()

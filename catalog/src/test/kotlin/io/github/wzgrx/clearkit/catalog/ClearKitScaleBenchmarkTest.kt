package io.github.wzgrx.clearkit.catalog

import android.os.Bundle
import android.os.Parcel
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import io.github.wzgrx.clearkit.ui.components.ClearPinyinMatcher
import io.github.wzgrx.clearkit.ui.components.ClearRuleListEditor
import io.github.wzgrx.clearkit.ui.components.NavRow
import io.github.wzgrx.clearkit.ui.components.Notice
import io.github.wzgrx.clearkit.ui.components.PillButton
import io.github.wzgrx.clearkit.ui.components.RuleEntry
import io.github.wzgrx.clearkit.ui.components.SwitchRow
import io.github.wzgrx.clearkit.ui.components.Tone
import io.github.wzgrx.clearkit.ui.components.parseBatchRules
import io.github.wzgrx.clearkit.ui.components.validateBatchRules
import io.github.wzgrx.clearkit.ui.shell.AdaptiveListDetail
import io.github.wzgrx.clearkit.ui.shell.LazyPageFrame
import io.github.wzgrx.clearkit.ui.shell.PageFrame
import io.github.wzgrx.clearkit.ui.theme.ClearAccent
import io.github.wzgrx.clearkit.ui.theme.ClearTheme
import io.github.wzgrx.clearkit.ui.theme.clearColors
import io.github.wzgrx.clearkit.view.HostPinyinMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.Locale

/**
 * CK-06 WeClear 700 项设置规模性能与真实生产 `SavedState` 体积基准测试套件（v2.7.0）：
 * - 模拟 700 项设置目录（对齐 WeClear 665+ 生产规模）；
 * - 测量连续拼音搜索 P50/P95 延迟，并逐条断言 Compose `ClearPinyinMatcher` 与 View `HostPinyinMatcher` 非零命中与双端一致性；
 * - 明确区分 500 条大批量规则解析/正则校验基准与 60 条规则编辑器 UI 渲染基准；
 * - 测量浅/深色主题连续切换延迟；
 * - 测量 `AdaptiveListDetail` 连续 24 页真实切页（逐页验证实际详情语义节点）与真实 16 项 LRU 淘汰/保留语义；
 * - 从真实宿主 `ComponentActivity.savedStateRegistry` 采集生产 `SavedState` Bundle 并实测 `Parcel` 字节体积上限与重建恢复闭环！
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "zh-rCN-w900dp-h1200dp-xhdpi")
class ClearKitScaleBenchmarkTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private data class SettingItem(
        val id: String,
        val category: String,
        val title: String,
        val summary: String,
        val enabled: Boolean,
    )

    private val catalog700: List<SettingItem> by lazy {
        val categories = listOf(
            "首页净化", "信息流过滤", "开屏与弹窗", "详情页精简", "底栏与导航",
            "搜索与热榜", "直播与短视频", "评论区净化", "链接参数清理", "悬浮球与浮窗",
            "主题与外观", "无障碍与动效", "诊断与日志", "备份与同步",
        )
        val verbs = listOf("隐藏", "去除", "拦截", "精简", "禁用", "折叠", "屏蔽", "自动跳过", "优化", "保护")
        val nouns = listOf(
            "开屏广告", "推荐推广卡片", "直播间红点", "购物悬浮窗", "青少年弹窗",
            "热搜榜单", "评论区置顶广告", "分享追踪参数", "更新提醒横幅", "消息小红点",
        )
        List(700) { idx ->
            val cat = categories[idx % categories.size]
            val verb = verbs[(idx / categories.size) % verbs.size]
            val noun = nouns[(idx / 7) % nouns.size]
            SettingItem(
                id = "setting_%03d".format(Locale.ROOT, idx),
                category = cat,
                title = "$verb$noun #${idx + 1}",
                summary = "$cat · 规则组 ${idx % 25} · 支持拼音首字母与正则匹配",
                enabled = idx % 3 == 0,
            )
        }
    }

    @Test
    fun benchmark700ItemsSearchBatchEditThemeToggleAdaptivePagesAndSavedState() {
        // 1. 700 项设置目录连续拼音搜索 P50 / P95（双端真实命中下界与一致性断言）
        val queries = listOf(
            "k", "kp", "kpgg", "t", "tj", "tjtg", "zb", "zbj", "gw", "gwx",
            "rs", "rsbd", "pl", "plq", "fx", "fxzz", "gx", "gxtx", "xx", "xhd",
            "sy", "syjh", "xxl", "xxlgl", "xq", "xqy", "dl", "dly", "xf", "xfq",
            "zt", "ztywg", "wza", "zd", "zdy", "bf", "bfytb", "广告", "直播", "悬浮球",
        )
        var warmupHits = 0
        repeat(5) {
            for (q in queries) {
                warmupHits += catalog700.count { ClearPinyinMatcher.matches("${it.title} ${it.summary}", q) }
                warmupHits += catalog700.count { HostPinyinMatcher.matches("${it.title} ${it.summary}", q) }
            }
        }
        assertTrue("5 轮双端预热命中总数必须有显著有效命中（实得 $warmupHits）", warmupHits > 10_000)

        val composeSearchSamplesMs = ArrayList<Double>(queries.size)
        val hostSearchSamplesMs = ArrayList<Double>(queries.size)
        var composeTotalHits = 0
        var hostTotalHits = 0
        for (q in queries) {
            val composeMatchedIds = ArrayList<String>()
            val t0 = System.nanoTime()
            for (item in catalog700) {
                if (ClearPinyinMatcher.matches("${item.title} ${item.summary}", q)) {
                    composeMatchedIds.add(item.id)
                }
            }
            val dtComposeMs = (System.nanoTime() - t0) / 1_000_000.0
            composeSearchSamplesMs.add(dtComposeMs)
            composeTotalHits += composeMatchedIds.size

            val hostMatchedIds = ArrayList<String>()
            val t1 = System.nanoTime()
            for (item in catalog700) {
                if (HostPinyinMatcher.matches("${item.title} ${item.summary}", q)) {
                    hostMatchedIds.add(item.id)
                }
            }
            val dtHostMs = (System.nanoTime() - t1) / 1_000_000.0
            hostSearchSamplesMs.add(dtHostMs)
            hostTotalHits += hostMatchedIds.size

            assertTrue("Compose 拼音查询 '$q' 必须命中至少 1 项（实得 ${composeMatchedIds.size}）", composeMatchedIds.isNotEmpty())
            assertTrue("Host View 拼音查询 '$q' 必须命中至少 1 项（实得 ${hostMatchedIds.size}）", hostMatchedIds.isNotEmpty())
            assertEquals("Compose 与 View 拼音查询 '$q' 命中条目集合必须严格一致", composeMatchedIds, hostMatchedIds)
        }
        assertTrue("40 组连续拼音查询在 700 项目录中双端总命中必须 > 2000（compose=$composeTotalHits, host=$hostTotalHits）", composeTotalHits > 2000 && hostTotalHits == composeTotalHits)
        val composeP50 = percentile(composeSearchSamplesMs, 50.0)
        val composeP95 = percentile(composeSearchSamplesMs, 95.0)
        val hostP50 = percentile(hostSearchSamplesMs, 50.0)
        val hostP95 = percentile(hostSearchSamplesMs, 95.0)
        assertTrue("700 项连续拼音搜索 P95 延迟过高：${composeP95}ms", composeP95 < 250.0)
        assertTrue("宿主 700 项连续拼音搜索 P95 延迟过高：${hostP95}ms", hostP95 < 250.0)

        // 2. 500 条大批量规则解析 + 正则校验性能基准（独立于 60 条规则编辑器 UI 渲染基准）
        val rawBatchText = buildString {
            repeat(500) { i ->
                appendLine("^推广_规则_${i}_(广告|营销|活动)\\d+$")
            }
        }
        val batchStart = System.nanoTime()
        val parsedRules = parseBatchRules(rawBatchText)
        val batchError = validateBatchRules(rawBatchText, regexMode = true)
        val batchElapsedMs = (System.nanoTime() - batchStart) / 1_000_000.0
        assertEquals("应准确解析 500 条去重规则", 500, parsedRules.size)
        assertNull("500 条合法正则不应报校验错误", batchError)
        assertTrue("500 条规则批量解析与校验应在 500ms 内完成，实测 ${batchElapsedMs}ms", batchElapsedMs < 500.0)

        // 3. 700 项 LazyPageFrame 渲染 + 浅/深色切换 12 轮 + AdaptiveListDetail 真实 24 页切换与 16 项 LRU 淘汰验证
        var isDark by mutableStateOf(false)
        var activeMode by mutableIntStateOf(0) // 0=700项列表, 1=AdaptiveListDetail, 2=60条规则编辑器, 3=重建恢复态AdaptiveListDetail
        var restoredRegistry by mutableStateOf<SaveableStateRegistry?>(null)

        val tFirstRender = System.nanoTime()
        rule.setContent {
            ClearTheme(
                colors = clearColors(ClearAccent.Teal, dark = isDark),
                reduceMotion = true,
                glass = false,
            ) {
                when (activeMode) {
                    0 -> LazyPageFrame(title = "700 项设置基准", subtitle = "WeClear 规模模拟", back = false) {
                        items(catalog700, key = { it.id }) { item ->
                            SwitchRow(item.title, item.summary, checked = item.enabled, onChange = {})
                        }
                    }
                    1 -> AdaptiveListDetail(
                        id = "scale_adaptive",
                        list = { select ->
                            PageFrame(title = "分类列表", subtitle = "", back = false) {
                                (0 until 24).forEach { i ->
                                    NavRow("分组 $i", value = "$i", onClick = { select("page_$i") })
                                }
                            }
                        },
                        detail = { key, _ ->
                            var readStamp by rememberSaveable { mutableStateOf("unvisited") }
                            PageFrame(title = "详情 $key", subtitle = "", back = false) {
                                Notice("已切换至 $key ($readStamp)", tone = Tone.INFO)
                                PillButton("标记已读", onClick = { readStamp = "read:$key" })
                            }
                        },
                        openFull = {},
                    )
                    2 -> Column(Modifier.fillMaxSize()) {
                        ClearRuleListEditor(
                            title = "批量规则压测（60 条渲染样本）",
                            rules = parsedRules.take(60).mapIndexed { idx, p -> RuleEntry(p, hitCount = idx) },
                            onRulesChange = {},
                        )
                    }
                    else -> {
                        val reg = requireNotNull(restoredRegistry)
                        CompositionLocalProvider(LocalSaveableStateRegistry provides reg) {
                            AdaptiveListDetail(
                                id = "scale_adaptive_restore",
                                list = { select ->
                                    PageFrame(title = "重建恢复列表", subtitle = "", back = false) {
                                        (0 until 20).forEach { i ->
                                            NavRow("恢复分组 $i", value = "$i", onClick = { select("rpage_$i") })
                                        }
                                    }
                                },
                                detail = { key, _ ->
                                    var marker by rememberSaveable { mutableStateOf("fresh") }
                                    PageFrame(title = "恢复详情 $key", subtitle = "", back = false) {
                                        Notice("状态=$key:$marker", tone = Tone.OK)
                                        PillButton("写入恢复标记", onClick = { marker = "saved_$key" })
                                    }
                                },
                                openFull = {},
                            )
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
        val firstRender700Ms = (System.nanoTime() - tFirstRender) / 1_000_000.0

        val themeSamplesMs = ArrayList<Double>(12)
        repeat(12) { step ->
            val ts = System.nanoTime()
            rule.runOnIdle { isDark = (step % 2 == 0) }
            rule.waitForIdle()
            themeSamplesMs.add((System.nanoTime() - ts) / 1_000_000.0)
        }
        val themeP50 = percentile(themeSamplesMs, 50.0)
        val themeP95 = percentile(themeSamplesMs, 95.0)

        // 4. 验证真实 SaveableStateRegistry 重建恢复闭环：切换 18 页触发 LRU 淘汰后 performSave -> 传入新 Registry 重建恢复选中页与保存标记
        val initialReg = SaveableStateRegistry(restoredValues = null, canBeSaved = { true })
        rule.runOnIdle {
            restoredRegistry = initialReg
            activeMode = 3
        }
        rule.waitForIdle()
        for (i in 0 until 18) {
            rule.onNodeWithText("恢复分组 $i").performScrollTo().performClick()
            rule.waitForIdle()
            if (i == 17) {
                rule.onNodeWithText("写入恢复标记").performClick()
                rule.waitForIdle()
                rule.onNodeWithText("状态=rpage_17:saved_rpage_17").assertExists()
            }
        }
        val savedSnapshot = rule.runOnUiThread { initialReg.performSave() }
        assertTrue("生产 SaveableStateRegistry 快照必须非空", savedSnapshot.isNotEmpty())
        // 核验保存快照中的 LRU 列表严格受 16 项上限约束
        val lruLists = savedSnapshot.values.flatten().filterIsInstance<List<*>>().filter { list ->
            list.isNotEmpty() && list.all { it is String && it.startsWith("scale_adaptive_restore:rpage_") }
        }
        assertTrue("生产 SavedState 快照中必须存在 AdaptiveListDetail 的 LRU 键列表", lruLists.isNotEmpty())
        assertEquals("生产保存的 LRU 键列表长度必须精确收敛于 16", 16, lruLists.first().size)

        // 卸载旧树并以保存快照重建全新 SaveableStateRegistry，断言自动恢复至 rpage_17 且保留 saved_rpage_17 标记
        rule.runOnIdle { activeMode = 2 }
        rule.waitForIdle()
        val rebuiltReg = SaveableStateRegistry(restoredValues = savedSnapshot, canBeSaved = { true })
        rule.runOnIdle {
            restoredRegistry = rebuiltReg
            activeMode = 3
        }
        rule.waitForIdle()
        rule.onNodeWithText("恢复详情 rpage_17").assertExists()
        rule.onNodeWithText("状态=rpage_17:saved_rpage_17").assertExists()

        // 5. 明确独立的 60 条规则编辑器 UI 渲染基准
        val tEditorRender = System.nanoTime()
        rule.runOnIdle { activeMode = 2 }
        rule.waitForIdle()
        val ruleEditor60RenderMs = (System.nanoTime() - tEditorRender) / 1_000_000.0
        rule.onNodeWithText("批量规则压测（60 条渲染样本）").assertExists()

        // 6. AdaptiveListDetail 真实 24 次切页：每次必须断言实际详情节点存在，并在 page_0 与 page_20 写入真实 saveable 状态以检验 16 项 LRU 淘汰；
        //    完成后在详情树仍挂载且 16 项 LRU 满载的当下直接采集真实 Activity SavedState（绝不卸载树后再采空态）
        rule.runOnIdle { activeMode = 1 }
        rule.waitForIdle()
        val tAdaptive = System.nanoTime()
        for (i in 0 until 24) {
            rule.onNodeWithText("分组 $i").performScrollTo().performClick()
            rule.waitForIdle()
            rule.onNodeWithText("详情 page_$i").assertExists()
            rule.onNodeWithText("已切换至 page_$i (unvisited)").assertExists()
            if (i == 0 || i == 20) {
                rule.onNodeWithText("标记已读").performClick()
                rule.waitForIdle()
                rule.onNodeWithText("已切换至 page_$i (read:page_$i)").assertExists()
            }
        }
        val adaptive24PagesMs = (System.nanoTime() - tAdaptive) / 1_000_000.0

        // 验证真实生产 LRU（上限 16 项）：page_20 在最近 16 项内应保留状态，page_0 超出 16 项已被真实淘汰重置为 unvisited
        rule.onNodeWithText("分组 20").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("已切换至 page_20 (read:page_20)").assertExists()

        rule.onNodeWithText("分组 0").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("已切换至 page_0 (unvisited)").assertExists()

        // 6b. 直接在 24 页 AdaptiveListDetail 树仍挂载且 16 项 LRU 满载时采集真实宿主 Activity SavedState，
        //     经真实 Parcel 序列化往返断言包含 16 项 LRU 键列表与 read:page_20 状态标记，再检验 64 KiB 体积上限！
        val productionSavedBundle = Bundle()
        rule.runOnUiThread {
            val saveMethod = android.app.Activity::class.java.getDeclaredMethod("performSaveInstanceState", Bundle::class.java)
            saveMethod.isAccessible = true
            saveMethod.invoke(rule.activity, productionSavedBundle)
            Unit
        }
        assertTrue(
            "真实宿主 savedStateRegistry 必须产出非空生产状态 Bundle",
            productionSavedBundle.keySet().isNotEmpty(),
        )
        val parcel = Parcel.obtain()
        val savedStateBytes: Int
        val roundTrippedBundle: Bundle
        try {
            parcel.writeBundle(productionSavedBundle)
            savedStateBytes = parcel.dataSize()
            parcel.setDataPosition(0)
            roundTrippedBundle = requireNotNull(parcel.readBundle(rule.activity.classLoader)) {
                "Parcel 回读生产 SavedState Bundle 失败"
            }
        } finally {
            parcel.recycle()
        }
        val productionLruLists = collectMatchingStringLists(roundTrippedBundle) { list ->
            list.isNotEmpty() && list.all { it.startsWith("scale_adaptive:page_") }
        }
        assertTrue(
            "真实 Activity SavedState Bundle 经 Parcel 往返后必须包含满载后的 AdaptiveListDetail LRU 键列表",
            productionLruLists.isNotEmpty(),
        )
        assertEquals(
            "真实 Activity SavedState Bundle 中的 LRU 键列表必须精确满载为 16 项",
            16,
            productionLruLists.first().size,
        )
        assertTrue(
            "真实 Activity SavedState Bundle 经 Parcel 往返后必须包含已写入的详情状态标记 read:page_20",
            containsBundleString(roundTrippedBundle) { it == "read:page_20" },
        )
        val savedStateBudgetBytes = 65_536 // 64 KiB 上限（远低于 Android 512 KiB Binder 事务红线）
        assertTrue(
            "真实生产 SavedState 序列化体积异常（应落在 128B..64KiB）：actual=${savedStateBytes}B",
            savedStateBytes in 128..savedStateBudgetBytes,
        )

        // 7. 产出结构化 JSON 性能基线报告
        val reportDir = resolveBenchmarkReportDir()
        reportDir.mkdirs()
        val reportFile = File(reportDir, "clearkit-scale-baseline.json")
        val json = """
            {
              "version": "${BuildConfig.VERSION_NAME}",
              "catalogItemCount": ${catalog700.size},
              "pinyinQueryCount": ${queries.size},
              "composePinyinTotalHits": $composeTotalHits,
              "hostPinyinTotalHits": $hostTotalHits,
              "composePinyinSearchP50Ms": ${"%.3f".format(Locale.ROOT, composeP50)},
              "composePinyinSearchP95Ms": ${"%.3f".format(Locale.ROOT, composeP95)},
              "hostPinyinSearchP50Ms": ${"%.3f".format(Locale.ROOT, hostP50)},
              "hostPinyinSearchP95Ms": ${"%.3f".format(Locale.ROOT, hostP95)},
              "batchRule500ParseValidateMs": ${"%.3f".format(Locale.ROOT, batchElapsedMs)},
              "ruleEditor60ItemsRenderMs": ${"%.3f".format(Locale.ROOT, ruleEditor60RenderMs)},
              "firstRender700ItemsMs": ${"%.3f".format(Locale.ROOT, firstRender700Ms)},
              "themeToggleP50Ms": ${"%.3f".format(Locale.ROOT, themeP50)},
              "themeToggleP95Ms": ${"%.3f".format(Locale.ROOT, themeP95)},
              "adaptiveListDetail24SwitchesMs": ${"%.3f".format(Locale.ROOT, adaptive24PagesMs)},
              "adaptiveLruSavedEntries": ${lruLists.first().size},
              "savedStateBytes": $savedStateBytes,
              "savedStateBudgetBytes": $savedStateBudgetBytes
            }
        """.trimIndent() + "\n"
        reportFile.writeText(json, Charsets.UTF_8)
        assertTrue("性能基线 JSON 报告必须写入成功", reportFile.isFile && reportFile.length() > 100)
    }

    private fun percentile(samples: List<Double>, p: Double): Double {
        if (samples.isEmpty()) return 0.0
        val sorted = samples.sorted()
        val idx = ((p / 100.0) * (sorted.size - 1)).toInt().coerceIn(0, sorted.lastIndex)
        return sorted[idx]
    }

    @Suppress("DEPRECATION")
    private fun unwrapParcelableMapHolder(node: Any): List<Any?> {
        if (!node.javaClass.name.contains("ParcelableMapHolder")) return emptyList()
        return node.javaClass.declaredFields.mapNotNull { field ->
            try {
                field.isAccessible = true
                field.get(node)
            } catch (_: Exception) {
                null
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun containsBundleString(value: Any?, predicate: (String) -> Boolean): Boolean = when (value) {
        null -> false
        is CharSequence -> predicate(value.toString())
        is androidx.compose.runtime.State<*> -> containsBundleString(value.value, predicate)
        is Bundle -> value.keySet().any { k -> predicate(k) || containsBundleString(value.get(k), predicate) }
        is Iterable<*> -> value.any { containsBundleString(it, predicate) }
        is Array<*> -> value.any { containsBundleString(it, predicate) }
        is Map<*, *> -> value.entries.any { (k, v) -> containsBundleString(k, predicate) || containsBundleString(v, predicate) }
        else -> unwrapParcelableMapHolder(value).any { containsBundleString(it, predicate) }
    }

    @Suppress("DEPRECATION")
    private fun collectMatchingStringLists(
        value: Any?,
        predicate: (List<String>) -> Boolean,
    ): List<List<String>> {
        val result = ArrayList<List<String>>()
        fun walk(node: Any?) {
            when (node) {
                null -> Unit
                is Bundle -> node.keySet().forEach { k -> walk(node.get(k)) }
                is List<*> -> {
                    val strings = node.mapNotNull { it as? String }
                    if (strings.size == node.size && predicate(strings)) {
                        result.add(strings)
                    }
                    node.forEach(::walk)
                }
                is Iterable<*> -> node.forEach(::walk)
                is Array<*> -> node.forEach(::walk)
                is Map<*, *> -> node.values.forEach(::walk)
                else -> unwrapParcelableMapHolder(node).forEach(::walk)
            }
        }
        walk(value)
        return result
    }

    private fun resolveBenchmarkReportDir(): File {
        val prop = System.getProperty("clearkit.projectDir")
        val base = if (!prop.isNullOrBlank()) File(prop) else listOf(File("catalog"), File(".")).first { File(it, "src/test").isDirectory }
        return File(base, "build/reports/benchmarks")
    }
}

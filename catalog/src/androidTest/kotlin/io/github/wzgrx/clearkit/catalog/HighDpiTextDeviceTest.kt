package io.github.wzgrx.clearkit.catalog

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.wzgrx.clearkit.ui.components.ClearSearchField
import io.github.wzgrx.clearkit.ui.components.EntryCard
import io.github.wzgrx.clearkit.ui.components.ExpandableCard
import io.github.wzgrx.clearkit.ui.components.HeroBentoTile
import io.github.wzgrx.clearkit.ui.components.HeroCard
import io.github.wzgrx.clearkit.ui.components.HeroStatStrip
import io.github.wzgrx.clearkit.ui.components.SearchBar
import io.github.wzgrx.clearkit.ui.icons.ClearIcons
import io.github.wzgrx.clearkit.ui.theme.ClearAccent
import io.github.wzgrx.clearkit.ui.theme.ClearHue
import io.github.wzgrx.clearkit.ui.theme.ClearTheme
import io.github.wzgrx.clearkit.ui.theme.clearColors
import io.github.wzgrx.clearkit.view.ClearExperimentalApi
import io.github.wzgrx.clearkit.view.HostToast
import io.github.wzgrx.clearkit.view.ViewAccent
import io.github.wzgrx.clearkit.view.clearViewColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * CK28-13 真机高 DPI 与 1.5x 大字号文字零省略零截断测量测试（Compose TextLayoutResult + View Layout.getEllipsisCount）。
 */
@OptIn(ClearExperimentalApi::class)
@RunWith(AndroidJUnit4::class)
class HighDpiTextDeviceTest {
    companion object {
        @BeforeClass
        @JvmStatic
        fun allowHostActivityLaunch() {
            DeviceTestEnvironment.ensureHostActivityLaunchAllowed()
        }
    }

    @get:Rule
    val composeRule = createAndroidComposeRule<DeviceTestHostActivity>()

    @Test
    fun composeAdaptiveCardsAndSearchHaveZeroVisualOverflowOnRealDeviceAt1_5xFontScale() {
        composeRule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = 1.5f)) {
                ClearTheme(colors = clearColors(ClearAccent.Teal, dark = false)) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            HeroBentoTile(
                                label = "今日拦截总计",
                                value = "12,480",
                                unit = "次请求",
                                detail = "高 DPI 真机完整展示",
                                modifier = Modifier.weight(1f),
                            )
                            HeroBentoTile(
                                label = "规则命中率",
                                value = "99.4",
                                unit = "%",
                                detail = "零歧义自动匹配",
                                modifier = Modifier.weight(1f),
                            )
                        }
                        HeroStatStrip(
                            title = "宿主适配进度概览",
                            stat = "491 / 491",
                            detail = "全部符号校验通过且缓存命中低于 12ms",
                        )
                        EntryCard(
                            icon = ClearIcons.Shield,
                            title = "核心规则入口卡片",
                            subtitle = "真机 1.5x 大字号下多行自然折行不省略",
                            onClick = {},
                        )
                        Box(Modifier.width(260.dp)) {
                            ExpandableCard(
                                title = "高级过滤与正则策略",
                                subtitle = "徽章与副标题自动重排不挤压主标题",
                                badge = "已启用 12 项",
                                icon = ClearIcons.Regex,
                                hue = ClearHue.TEAL,
                                expanded = false,
                                onExpandedChange = {},
                            ) {}
                        }
                        HeroCard(
                            status = "ClearKit 引擎已激活",
                            action = "立即查看诊断",
                            onAction = {},
                            line = "v2.8.0 · 真机高 DPI 多行版本信息完整显示",
                        )
                        SearchBar(hint = "搜索全部 665 项净化规则或拼音首字母…", onClick = {})
                        ClearSearchField(value = "", onValueChange = {}, placeholder = "输入关键词或拼音检索…")
                    }
                }
            }
        }
        composeRule.waitForIdle()

        val root = composeRule.onRoot().fetchSemanticsNode()
        val overflows = ArrayList<String>()
        var checkedTexts = 0
        fun walk(node: SemanticsNode) {
            val action = node.config.getOrNull(SemanticsActions.GetTextLayoutResult)
            if (action != null) {
                val results = ArrayList<TextLayoutResult>()
                if (action.action?.invoke(results) == true) {
                    for (r in results) {
                        checkedTexts++
                        val ellipsized = (0 until r.lineCount).any { line -> r.isLineEllipsized(line) }
                        val maxLineW = (0 until r.lineCount).maxOfOrNull { line -> r.getLineRight(line) - r.getLineLeft(line) } ?: 0f
                        val realHeightOverflow = r.didOverflowHeight && (r.multiParagraph.height - r.size.height > 2f)
                        val realWidthOverflow = maxLineW - r.size.width > 2f
                        if (ellipsized || realHeightOverflow || realWidthOverflow) {
                            overflows += "「${r.layoutInput.text.text}」(lines=${r.lineCount}, maxLines=${r.layoutInput.maxLines}, ellipsis=$ellipsized, lineW=$maxLineW, boxW=${r.size.width})"
                        }
                    }
                }
            }
            node.children.forEach(::walk)
        }
        walk(root)
        assertTrue("真机至少应校验 10 个 TextLayoutResult，实得 $checkedTexts", checkedTexts >= 10)
        if (overflows.isNotEmpty()) {
            DeviceTestEnvironment.saveFailureScreenshot("high_dpi_overflow")
        }
        assertTrue("真机高 DPI 1.5x 下存在文字省略或溢出：${overflows.joinToString(", ")}", overflows.isEmpty())
    }

    @Test
    fun hostToastProgressCapsuleHasZeroEllipsisOnRealDevice() {
        val colors = clearViewColors(ViewAccent.Teal, dark = false)
        var owner: io.github.wzgrx.clearkit.view.ProgressTokenOwner? = null
        composeRule.activityRule.scenario.onActivity { act ->
            owner = HostToast.openProgress(act, colors, "正在校验宿主高版本 491 项核心符号映射关系", 0.65f)
        }
        var labelView: TextView? = null
        assertTrue("进度胶囊应渲染并完成真实文字排版", DeviceTestEnvironment.waitUntil {
            composeRule.activityRule.scenario.onActivity { act ->
                labelView = findTextView(act.window.decorView, "491 项核心符号")
            }
            labelView?.layout != null
        })
        val tv = labelView!!
        val layout = tv.layout
        assertNotNull(layout)
        var totalEllipsis = 0
        for (line in 0 until layout.lineCount) {
            totalEllipsis += layout.getEllipsisCount(line)
        }
        assertEquals("真机 HostToast 进度胶囊标签不得被截断省略", 0, totalEllipsis)
        assertTrue("HostToast 胶囊测量宽高必须大于 0", tv.width > 0 && tv.height > 0)
        owner?.close()
    }

    private fun findTextView(root: View, snippet: String): TextView? {
        if (root is TextView && root.text?.toString()?.contains(snippet) == true) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                findTextView(root.getChildAt(i), snippet)?.let { return it }
            }
        }
        return null
    }
}

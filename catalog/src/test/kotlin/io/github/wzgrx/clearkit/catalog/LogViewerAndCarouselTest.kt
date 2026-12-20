package io.github.wzgrx.clearkit.catalog

import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import io.github.wzgrx.clearkit.ui.ClearExperimentalApi
import io.github.wzgrx.clearkit.ui.components.ClearCodeBlock
import io.github.wzgrx.clearkit.ui.components.ClearLogMaintenance
import io.github.wzgrx.clearkit.ui.components.ClearLogViewer
import io.github.wzgrx.clearkit.ui.components.HeroCarousel
import io.github.wzgrx.clearkit.ui.components.HeroCarouselPage
import io.github.wzgrx.clearkit.ui.components.Text
import io.github.wzgrx.clearkit.ui.theme.ClearAccent
import io.github.wzgrx.clearkit.ui.theme.ClearTheme
import io.github.wzgrx.clearkit.ui.theme.clearColors
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w320dp-h720dp-xxhdpi")
class LogViewerAndCarouselTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun clipboardLookupFailureSkipsSuccessAndAllowsRetry() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var deny = true
        var attempts = 0
        val restricted = object : ContextWrapper(context) {
            override fun getSystemService(name: String): Any? {
                if (name == Context.CLIPBOARD_SERVICE) {
                    attempts++
                    if (deny) throw SecurityException()
                }
                return super.getSystemService(name)
            }
        }
        val copies = mutableListOf<String>()
        rule.setContent {
            ClearTheme(clearColors(ClearAccent.Teal, dark = false)) {
                CompositionLocalProvider(LocalContext provides restricted) {
                    ClearLogViewer(listOf("日志"), onCopy = { copies.add(it) })
                }
            }
        }
        rule.onNodeWithText("复制").performClick()
        rule.onNodeWithText("已复制").assertDoesNotExist()
        rule.runOnIdle {
            assertEquals(1, attempts)
            assertEquals(0, copies.size)
            deny = false
        }
        rule.onNodeWithText("复制").performClick()
        rule.runOnIdle { assertEquals(listOf("日志"), copies) }
    }

    @Test
    fun clipboardLimitPreservesExactLengthAndDoesNotSplitSurrogatePairs() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val clipboard = requireNotNull(context.getSystemService(ClipboardManager::class.java))
        val prefix = "首行\n".padEnd(256 * 1024 - 1, '行')
        var code by mutableStateOf(prefix + "尾")
        var callbackText: String? = null
        rule.setContent {
            ClearTheme(clearColors(ClearAccent.Teal, dark = false)) {
                // 只排版首行，复制路径仍会收到完整正文。
                ClearCodeBlock(code = code, maxLines = 1, onCopy = { callbackText = it })
            }
        }
        fun checkCopy(expected: String) {
            rule.onNodeWithText("复制").performClick()
            rule.runOnIdle {
                assertEquals(expected, requireNotNull(clipboard.primaryClip).getItemAt(0).text.toString())
                assertEquals(code, callbackText)
            }
        }
        checkCopy(code)
        rule.runOnIdle { code = prefix + "📋尾部" }
        checkCopy(prefix + "\n…(已截断至剪贴板安全上限)")
        rule.runOnIdle { code = prefix + "甲乙" }
        checkCopy(prefix + "甲\n…(已截断至剪贴板安全上限)")
    }

    @Test
    @Config(shadows = [OversizedClipboard::class])
    fun binderRejectionDoesNotReportComposeCopySuccess() {
        rule.setContent {
            ClearTheme(clearColors(ClearAccent.Teal, dark = false)) {
                ClearLogViewer(listOf("日志"), onCopy = { error("失败时误报成功") })
            }
        }
        rule.onNodeWithText("复制").performClick()
        rule.onNodeWithText("复制").assertIsDisplayed()
    }

    @OptIn(ClearExperimentalApi::class)
    @Test
    @Config(fontScale = 1.5f)
    fun narrowHeaderSupportsCopyExportAndClearIndependently() {
        val actions = mutableListOf<String>()
        rule.setContent {
            ClearTheme(clearColors(ClearAccent.Teal, dark = false)) {
                ClearLogViewer(
                    lines = listOf("甲", "乙"),
                    onCopy = { actions.add(it) },
                    maintenance = ClearLogMaintenance(
                        storageBadge = "3.5 MB",
                        clearLabel = "  清理日志  ",
                        onClear = { actions.add("清理") },
                        exportLabel = "  导出文件  ",
                        onExport = { actions.add("导出") },
                    ),
                )
            }
        }
        rule.onNodeWithText("3.5 MB").assertIsDisplayed()
        rule.onNodeWithText("自动换行").performClick()
        rule.onNodeWithText("横向滚动").assertIsDisplayed()
        rule.onNodeWithText("复制").performClick()
        rule.onNodeWithText("导出文件").assertIsDisplayed().performClick()
        rule.onNodeWithText("清理日志").assertIsDisplayed().performClick()
        rule.runOnIdle { assertEquals(listOf("甲\n乙", "导出", "清理"), actions) }
    }

    @OptIn(ClearExperimentalApi::class)
    @Test
    fun blankLabelsProvideNamedClearAndHideExport() {
        var clears = 0
        rule.setContent {
            ClearTheme(clearColors(ClearAccent.Teal, dark = false)) {
                ClearLogViewer(
                    lines = listOf("日志"),
                    allowWrapToggle = false,
                    copyable = false,
                    maintenance = ClearLogMaintenance(
                        clearLabel = " \t\n　",
                        onClear = { clears++ },
                        exportLabel = "  \t",
                        onExport = { error("空白导出按钮不应触发") },
                    ),
                )
            }
        }
        rule.onAllNodes(hasClickAction()).assertCountEquals(1)
        rule.onNodeWithText("清空").assertIsDisplayed().performClick()
        rule.runOnIdle { assertEquals(1, clears) }
    }

    @OptIn(ClearExperimentalApi::class)
    @Test
    fun emptyLogEnablesClearOnlyWhenStorageRemains() {
        var storage by mutableStateOf(" ")
        var clears = 0
        rule.setContent {
            ClearTheme(clearColors(ClearAccent.Teal, dark = false)) {
                ClearLogViewer(
                    lines = emptyList(),
                    maintenance = ClearLogMaintenance(
                        storageBadge = storage,
                        onClear = { clears++ },
                        exportLabel = "导出",
                    ),
                )
            }
        }
        rule.onNodeWithText("清空").assertIsNotEnabled()
        rule.onNodeWithText("导出").assertDoesNotExist()
        rule.onNodeWithText("复制").assertDoesNotExist()
        rule.runOnIdle { storage = "1 MB" }
        rule.onNodeWithText("清空").performClick()
        rule.runOnIdle { assertEquals(1, clears) }
    }

    @Test
    fun shrinkingPagesReanchorsPagerAndHandlesEmptyList() {
        val pages = mutableStateListOf<HeroCarouselPage>()
        fun page(name: String) = HeroCarouselPage(title = name) { Text("内容$name") }
        pages.addAll(listOf(page("甲"), page("乙"), page("丙"), page("丁")))
        rule.setContent {
            ClearTheme(clearColors(ClearAccent.Teal, dark = false), reduceMotion = true) {
                HeroCarousel(pages = pages, autoRotateMillis = 0L)
            }
        }
        rule.onNodeWithContentDescription("第 4 页，丁").performClick()
        rule.onNodeWithText("内容丁").assertIsDisplayed()
        rule.runOnIdle { pages.removeRange(2, 4) }
        rule.onNodeWithText("2 / 2 · 乙").assertIsDisplayed()
        rule.onNodeWithContentDescription("第 2 页，乙").assertIsSelected()
        rule.onNodeWithText("内容乙").assertIsDisplayed()
        rule.runOnIdle { pages.removeAt(1) }
        rule.onNodeWithText("内容甲").assertIsDisplayed()
        rule.runOnIdle { pages.clear() }
        rule.onNodeWithText("内容甲").assertDoesNotExist()
        rule.runOnIdle { pages.add(page("新")) }
        rule.onNodeWithText("内容新").assertIsDisplayed()
    }
}

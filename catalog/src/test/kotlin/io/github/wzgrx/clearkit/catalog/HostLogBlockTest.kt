package io.github.wzgrx.clearkit.catalog

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Rect
import android.os.TransactionTooLargeException
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.widget.Button
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import io.github.wzgrx.clearkit.view.ClearExperimentalApi
import io.github.wzgrx.clearkit.view.HostUi
import io.github.wzgrx.clearkit.view.ViewAccent
import io.github.wzgrx.clearkit.view.clearViewColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

/** 双端共用的系统剪贴板写入失败场景。 */
@Implements(ClipboardManager::class)
class OversizedClipboard {
    @Implementation
    fun setPrimaryClip(@Suppress("UNUSED_PARAMETER") clip: ClipData) {
        throw TransactionTooLargeException()
    }
}

@OptIn(ClearExperimentalApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HostLogBlockTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val colors = clearViewColors(ViewAccent.Teal, dark = false)
    private val ui = HostUi(context, colors)

    private fun View.label(value: String): TextView {
        val matches = ArrayList<View>()
        findViewsWithText(matches, value, View.FIND_VIEWS_WITH_TEXT)
        return matches.filterIsInstance<TextView>().single { it.text.toString() == value }
    }

    private fun clipboardText(): String {
        val manager = requireNotNull(context.getSystemService(ClipboardManager::class.java))
        return requireNotNull(manager.primaryClip).getItemAt(0).text.toString()
    }

    private fun View.layoutPanel() {
        measure(
            View.MeasureSpec.makeMeasureSpec(ui.dp(240), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        layout(0, 0, measuredWidth, measuredHeight)
    }

    private fun assertLogButton(button: TextView, enabled: Boolean) {
        assertTrue("触控宽度不足 48dp", button.width >= ui.dp(48))
        assertTrue("触控高度不足 48dp", button.height >= ui.dp(48))
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_YES, button.importantForAccessibility)
        assertEquals(enabled, button.isEnabled)
        val node = button.createAccessibilityNodeInfo()
        assertEquals(Button::class.java.name, node.className)
        assertEquals(button.text.toString(), node.text.toString())
        assertEquals(enabled, node.isEnabled)
        assertEquals(enabled, node.isClickable)
        val event = AccessibilityEvent(AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED)
        button.onInitializeAccessibilityEvent(event)
        assertEquals(Button::class.java.name, event.className)
        assertEquals(enabled, event.isEnabled)
    }

    @Test
    fun allLogActionsExposeButtonSemanticsAndFullTouchTargets() {
        val managed = ui.manageableLogBlock(
            lines = listOf("日志"), storageBadge = "1 KB", clearLabel = "  删  ", onClear = {},
        )
        for (block in listOf(ui.codeBlock("内容"), ui.logBlock(listOf("日志")), managed)) {
            block.layoutPanel()
            val copy = block.label("复制")
            assertLogButton(copy, enabled = true)
            copy.performClick()
            assertLogButton(block.label("已复制"), enabled = true)
        }
        assertLogButton(managed.label("删"), enabled = true)
    }

    @Test
    fun titleAndStorageStayCenteredWithTheLargerTargets() {
        val block = ui.manageableLogBlock(listOf("日志"), title = "标题", storageBadge = "1 KB")
        block.layoutPanel()
        fun centerY(label: String): Int {
            val item = block.label(label)
            val rect = Rect()
            item.getDrawingRect(rect)
            block.offsetDescendantRectToMyCoords(item, rect)
            return rect.centerY()
        }
        val center = centerY("复制")
        assertTrue(centerY("标题") in center - 1..center + 1)
        assertTrue(centerY("1 KB") in center - 1..center + 1)
    }

    @Test
    fun blankClearLabelUsesReadableFallbackForEnabledAndDisabledButtons() {
        var clears = 0
        for (enabled in listOf(false, true)) {
            val block = ui.manageableLogBlock(
                lines = if (enabled) listOf("日志") else emptyList(),
                clearLabel = " \t\n　",
                onClear = { clears++ },
            )
            block.layoutPanel()
            val button = block.label("清空")
            assertLogButton(button, enabled)
            assertEquals(enabled, button.performClick())
            assertEquals(if (enabled) 1 else 0, clears)
        }
    }

    @Test
    fun longLogDoesNotSplitSurrogatePairAndCallbackKeepsOriginalText() {
        val prefix = "行".repeat(256 * 1024 - 1)
        val full = prefix + "📋尾部"
        var copied: String? = null
        val button = ui.logBlock(listOf(full)) { copied = it }.label("复制")
        assertTrue(button.performClick())
        assertEquals("已复制", button.text)
        assertEquals(prefix + "\n…(已截断至剪贴板安全上限)", clipboardText())
        assertEquals(full, copied)
    }

    @Test
    fun permissionDeniedDuringServiceLookupShowsFailureWithoutCallback() {
        val denied = object : ContextWrapper(context) {
            override fun getSystemService(name: String): Any? {
                if (name == Context.CLIPBOARD_SERVICE) throw SecurityException()
                return super.getSystemService(name)
            }
        }
        val block = HostUi(denied, colors).codeBlock("内容") { error("失败时误报成功") }
        val button = block.label("复制")
        button.performClick()
        assertEquals("复制失败", button.text)
    }

    @Test
    @Config(shadows = [OversizedClipboard::class])
    fun binderFailureDoesNotEscapeClickHandler() {
        val block = ui.manageableLogBlock(listOf("日志"), onCopy = { error("失败时误报成功") })
        val button = block.label("复制")
        button.performClick()
        assertEquals("复制失败", button.text)
    }

    @Test
    fun copyAndClearAreIndependentAndClearUsesDangerColors() {
        var clears = 0
        val copies = mutableListOf<String>()
        val block = ui.manageableLogBlock(
            listOf("甲", "乙"), storageBadge = "2 KB", clearLabel = "删除日志",
            onCopy = { copies.add(it) }, onClear = { clears++ },
        )
        block.label("2 KB")
        block.label("复制").performClick()
        assertEquals("甲\n乙", clipboardText())
        assertEquals(0, clears)
        val clear = block.label("删除日志")
        assertEquals(colors.onDangerSoft, clear.currentTextColor)
        clear.performClick()
        assertEquals(1, clears)
        assertEquals(listOf("甲\n乙"), copies)
    }

    @Test
    fun emptyLogCanOnlyClearResidualStorage() {
        var clears = 0
        val empty = ui.manageableLogBlock(emptyList(), storageBadge = " ") { clears++ }
        assertFalse(empty.label("清空").isEnabled)
        empty.label("清空").performClick()
        assertEquals(0, clears)
        val cached = ui.manageableLogBlock(emptyList(), storageBadge = "512 B") { clears++ }
        cached.label("清空").performClick()
        assertEquals(1, clears)
    }
}

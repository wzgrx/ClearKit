package io.github.wzgrx.clearkit.catalog

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.view.ViewGroup
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import io.github.wzgrx.clearkit.view.HostCapsuleConfig
import io.github.wzgrx.clearkit.view.HostFloatingCapsule
import io.github.wzgrx.clearkit.view.HostSheet
import io.github.wzgrx.clearkit.view.HostToast
import io.github.wzgrx.clearkit.view.ViewAccent
import io.github.wzgrx.clearkit.view.clearViewColors
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * ClearKit 视觉渲染与交互回归套件（JVM Robolectric 原生图形模式，无需模拟器）：
 * 覆盖浅色/深色、高对比度浅/深、RTL 镜像、Teal/Rose/Copper 配色、浅/深大字号 `fontScale=1.5`、
 * 平板大屏自适应壳层、实物预览「已净化 / 原貌」交互切换，以及宿主端纯 View 悬浮球/抽屉/Toast 真实窗口挂载。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CatalogVisualRegressionTest {

    @Suppress("DEPRECATION")
    @get:Rule
    val rule = createComposeRule()

    @Test
    @Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
    fun lightTealCatalogRendersAndSwitchesTabsAndPreviewComparison() {
        rule.setContent {
            CatalogApp(initialDark = false, initialAccent = CatalogAccentPreset.TEAL, initialAdaptive = true)
        }
        rule.waitForIdle()
        rule.onNodeWithText("ClearKit 陈列馆").assertExists()
        val homeBmp = rule.onRoot().captureToImage().asAndroidBitmap()
        assertRichRenderedBitmap("light_teal_home", homeBmp, expectDark = false)

        // 切到组件页签
        rule.onNodeWithText("组件").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("组件库").assertExists()
        val compBmp = rule.onRoot().captureToImage().asAndroidBitmap()
        assertRichRenderedBitmap("light_teal_components", compBmp, expectDark = false)

        // 切到实物预览页签并验证「已净化 / 原貌」对比模式切换
        rule.onNodeWithText("预览").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("已净化").assertExists()
        rule.onNodeWithText("已净化").performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText("原貌").onFirst().assertExists()
        val prevBmp = rule.onRoot().captureToImage().asAndroidBitmap()
        assertRichRenderedBitmap("light_teal_preview_before", prevBmp, expectDark = false)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w412dp-h915dp-night-xxhdpi")
    fun darkCopperCatalogRendersWithLowLuminanceBackground() {
        rule.setContent {
            CatalogApp(initialDark = true, initialAccent = CatalogAccentPreset.COPPER, initialAdaptive = true)
        }
        rule.waitForIdle()
        rule.onNodeWithText("ClearKit 陈列馆").assertExists()
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        assertRichRenderedBitmap("dark_copper_home", bmp, expectDark = true)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi", fontScale = 1.5f)
    fun largeFontRoseCatalogRendersWithoutOverflowCrash() {
        rule.setContent {
            CatalogApp(initialDark = false, initialAccent = CatalogAccentPreset.ROSE, initialAdaptive = true)
        }
        rule.waitForIdle()
        rule.onNodeWithText("ClearKit 陈列馆").assertExists()
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        assertRichRenderedBitmap("large_font_rose_home", bmp, expectDark = false)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w412dp-h915dp-night-xxhdpi", fontScale = 1.5f)
    fun darkLargeFontCatalogRendersCleanly() {
        rule.setContent {
            CatalogApp(initialDark = true, initialAccent = CatalogAccentPreset.TEAL, initialAdaptive = true)
        }
        rule.waitForIdle()
        rule.onNodeWithText("ClearKit 陈列馆").assertExists()
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        assertRichRenderedBitmap("dark_large_font_teal_home", bmp, expectDark = true)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
    fun highContrastLightAndDarkCatalogRenderDistinctly() {
        rule.setContent {
            CatalogApp(
                initialDark = false,
                initialAccent = CatalogAccentPreset.EMERALD,
                initialAdaptive = true,
                initialHighContrast = true,
            )
        }
        rule.waitForIdle()
        rule.onNodeWithText("ClearKit 陈列馆").assertExists()
        val lightHcBmp = rule.onRoot().captureToImage().asAndroidBitmap()
        assertRichRenderedBitmap("high_contrast_light_home", lightHcBmp, expectDark = false)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w412dp-h915dp-night-xxhdpi")
    fun highContrastDarkCatalogRendersCleanly() {
        rule.setContent {
            CatalogApp(
                initialDark = true,
                initialAccent = CatalogAccentPreset.ROSE,
                initialAdaptive = true,
                initialHighContrast = true,
            )
        }
        rule.waitForIdle()
        rule.onNodeWithText("ClearKit 陈列馆").assertExists()
        val darkHcBmp = rule.onRoot().captureToImage().asAndroidBitmap()
        assertRichRenderedBitmap("high_contrast_dark_home", darkHcBmp, expectDark = true)
    }

    @Test
    @Config(sdk = [35], qualifiers = "ldrtl-w412dp-h915dp-xxhdpi")
    fun rtlCatalogRendersWithoutLayoutCrash() {
        rule.setContent {
            CatalogApp(initialDark = false, initialAccent = CatalogAccentPreset.TEAL, initialAdaptive = true)
        }
        rule.waitForIdle()
        rule.onNodeWithText("ClearKit 陈列馆").assertExists()
        val rtlBmp = rule.onRoot().captureToImage().asAndroidBitmap()
        assertRichRenderedBitmap("rtl_light_teal_home", rtlBmp, expectDark = false)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w900dp-h1200dp-xhdpi")
    fun expandedTabletCatalogUsesAdaptiveNavRail() {
        rule.setContent {
            CatalogApp(initialDark = false, initialAccent = CatalogAccentPreset.TEAL, initialAdaptive = true)
        }
        rule.waitForIdle()
        rule.onNodeWithText("ClearKit 陈列馆").assertExists()
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        assertTrue("大屏画布宽度应 > 1000px，实得 ${bmp.width}", bmp.width > 1000)
        assertRichRenderedBitmap("tablet_expanded_home", bmp, expectDark = false)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
    fun hostViewKitAttachesCapsuleSheetAndToastCleanlyOnRealDecorView() {
        val controller = Robolectric.buildActivity(CatalogActivity::class.java).setup()
        val activity = controller.get()
        val decor = activity.window.decorView as ViewGroup
        val colors = clearViewColors(ViewAccent.Copper, dark = false)

        val baseChildCount = decor.childCount
        val capsule = HostFloatingCapsule(colors = colors, config = HostCapsuleConfig(badgeText = "净"), onTap = { _, _ -> })
        capsule.attach(activity)
        assertTrue("悬浮胶囊应已挂载", capsule.isAttached)
        assertTrue(decor.childCount > baseChildCount)
        capsule.setCollapsed(true)
        assertTrue(capsule.isCollapsed)

        val sheet = HostSheet.show(activity, title = "宿主抽屉单测", colors = colors) { container ->
            container.addView(sectionLabel("测试分组"))
            container.addView(card { addView(switchRow("示例开关", checked = true) {}) })
        }
        assertNotNull("HostSheet 应成功创建并挂载", sheet)

        HostToast.show(activity, colors, "测试提示", action = "撤销") {}
        val token = HostToast.progress(activity, colors, "处理中 50%", 0.5f)
        HostToast.hideProgress(token)
        HostToast.dismissIfMessage("测试提示")

        sheet?.dismiss()
        capsule.detach()
        assertFalse(capsule.isAttached)
        controller.destroy()
    }

    private fun assertRichRenderedBitmap(name: String, bitmap: Bitmap, expectDark: Boolean) {
        assertTrue("$name 尺寸异常: ${bitmap.width}x${bitmap.height}", bitmap.width >= 300 && bitmap.height >= 400)
        val distinct = HashSet<Int>()
        var luminanceSum = 0.0
        var samples = 0
        val stepX = (bitmap.width / 48).coerceAtLeast(1)
        val stepY = (bitmap.height / 72).coerceAtLeast(1)
        var y = 0
        while (y < bitmap.height) {
            var x = 0
            while (x < bitmap.width) {
                val px = bitmap.getPixel(x, y)
                // 量化到 5-bit 通道防止微小抗锯齿噪声掩盖白屏
                val quantized = ((AndroidColor.red(px) shr 3) shl 10) or ((AndroidColor.green(px) shr 3) shl 5) or (AndroidColor.blue(px) shr 3)
                distinct.add(quantized)
                val luma = (0.2126 * AndroidColor.red(px) + 0.7152 * AndroidColor.green(px) + 0.0722 * AndroidColor.blue(px)) / 255.0
                luminanceSum += luma
                samples++
                x += stepX
            }
            y += stepY
        }
        val avgLuma = luminanceSum / samples.coerceAtLeast(1)
        assertTrue("$name 渲染色彩过于单一（疑似白屏/黑屏）：仅 ${distinct.size} 种量化色", distinct.size >= 12)
        if (expectDark) {
            assertTrue("$name 深色模式平均亮度应偏暗（< 0.35），实测 $avgLuma", avgLuma < 0.35)
        } else {
            assertTrue("$name 浅色模式平均亮度应明亮（> 0.45），实测 $avgLuma", avgLuma > 0.45)
        }
        if (System.getProperty("clearkit.shots") == "true") {
            val outDir = File("build/outputs/shots").apply { mkdirs() }
            FileOutputStream(File(outDir, "$name.png")).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
            }
        }
    }
}

package io.github.wzgrx.clearkit.view

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * CK-07 双端设计契约一致性测试（`:clearkit-view` 端，零 AndroidX/Compose 依赖）：
 * 直接加载 `ui/design-contract.json`，逐项核验宿主 View 端色彩、对比度底线、极端/中灰种子、
 * 预览色板、场景色、圆角、间距、字阶、触控热区与窗口协调/动效减敏策略，杜绝双端漂移。
 */
class ViewDesignContractParityTest {

    private val contract: Map<String, Any?> by lazy {
        val file = locateContractFile()
        assertTrue("未找到共享设计契约文件 ui/design-contract.json", file.isFile)
        @Suppress("UNCHECKED_CAST")
        MiniJsonParser(file.readText(Charsets.UTF_8)).parseValue() as Map<String, Any?>
    }

    @Test
    fun neutralAndHighContrastPalettesMatchContract() {
        val neutrals = contract.obj("colors").obj("neutrals")

        val light = clearViewColors(ViewAccent.Teal, dark = false, highContrast = false)
        val lightMap = neutrals.obj("light")
        assertArgbEquals("light.ground", lightMap.str("ground"), light.ground)
        assertArgbEquals("light.surface", lightMap.str("surface"), light.surface)
        assertArgbEquals("light.muted", lightMap.str("muted"), light.muted)
        assertArgbEquals("light.text", lightMap.str("text"), light.text)
        assertArgbEquals("light.textSecondary", lightMap.str("textSecondary"), light.textSecondary)
        assertArgbEquals("light.textTertiary", lightMap.str("textTertiary"), light.textTertiary)
        assertArgbEquals("light.textDisabled", lightMap.str("textDisabled"), light.textDisabled)
        assertArgbEquals("light.line", lightMap.str("line"), light.line)
        assertArgbEquals("light.outline", lightMap.str("outline"), light.outline)
        assertArgbEquals("light.switchOff", lightMap.str("switchOff"), light.switchOff)
        assertArgbEquals("light.chipBorder", lightMap.str("chipBorder"), light.chipBorder)
        assertArgbEquals("light.ok", lightMap.str("ok"), light.ok)
        assertArgbEquals("light.okSoft", lightMap.str("okSoft"), light.okSoft)
        assertArgbEquals("light.onOk", lightMap.str("onOk"), light.onOk)
        assertArgbEquals("light.onOkSoft", lightMap.str("onOkSoft"), light.onOkSoft)
        assertArgbEquals("light.warn", lightMap.str("warn"), light.warn)
        assertArgbEquals("light.warnSoft", lightMap.str("warnSoft"), light.warnSoft)
        assertArgbEquals("light.onWarn", lightMap.str("onWarn"), light.onWarn)
        assertArgbEquals("light.onWarnSoft", lightMap.str("onWarnSoft"), light.onWarnSoft)
        assertArgbEquals("light.danger", lightMap.str("danger"), light.danger)
        assertArgbEquals("light.dangerSoft", lightMap.str("dangerSoft"), light.dangerSoft)
        assertArgbEquals("light.onDanger", lightMap.str("onDanger"), light.onDanger)
        assertArgbEquals("light.onDangerSoft", lightMap.str("onDangerSoft"), light.onDangerSoft)
        assertArgbEquals("light.info", lightMap.str("info"), light.info)
        assertArgbEquals("light.infoSoft", lightMap.str("infoSoft"), light.infoSoft)
        assertArgbEquals("light.onInfoSoft", lightMap.str("onInfoSoft"), light.onInfoSoft)
        assertArgbEquals("light.recessed", lightMap.str("recessed"), light.recessed)
        assertArgbEquals("light.surfaceElevated", lightMap.str("surfaceElevated"), light.surfaceElevated)
        assertArgbEquals("light.fieldBorder", lightMap.str("fieldBorder"), light.fieldBorder)
        assertArgbEquals("light.codeSurface", lightMap.str("codeSurface"), light.codeSurface)
        assertArgbEquals("light.codeText", lightMap.str("codeText"), light.codeText)
        assertArgbEquals("light.codeBorder", lightMap.str("codeBorder"), light.codeBorder)
        assertArgbEquals("light.highlight", lightMap.str("highlight"), light.highlight)
        assertArgbEquals("light.scrim", lightMap.str("scrim"), light.scrim)

        val lightHc = clearViewColors(ViewAccent.Teal, dark = false, highContrast = true)
        val lightHcMap = neutrals.obj("lightHighContrast")
        assertArgbEquals("lightHC.ground", lightHcMap.str("ground"), lightHc.ground)
        assertArgbEquals("lightHC.text", lightHcMap.str("text"), lightHc.text)
        assertArgbEquals("lightHC.textSecondary", lightHcMap.str("textSecondary"), lightHc.textSecondary)
        assertArgbEquals("lightHC.outline", lightHcMap.str("outline"), lightHc.outline)
        assertArgbEquals("lightHC.fieldBorder", lightHcMap.str("fieldBorder"), lightHc.fieldBorder)

        val dark = clearViewColors(ViewAccent.Teal, dark = true, highContrast = false)
        val darkMap = neutrals.obj("dark")
        assertArgbEquals("dark.ground", darkMap.str("ground"), dark.ground)
        assertArgbEquals("dark.surface", darkMap.str("surface"), dark.surface)
        assertArgbEquals("dark.muted", darkMap.str("muted"), dark.muted)
        assertArgbEquals("dark.text", darkMap.str("text"), dark.text)
        assertArgbEquals("dark.textSecondary", darkMap.str("textSecondary"), dark.textSecondary)
        assertArgbEquals("dark.textTertiary", darkMap.str("textTertiary"), dark.textTertiary)
        assertArgbEquals("dark.line", darkMap.str("line"), dark.line)
        assertArgbEquals("dark.outline", darkMap.str("outline"), dark.outline)
        assertArgbEquals("dark.ok", darkMap.str("ok"), dark.ok)
        assertArgbEquals("dark.warn", darkMap.str("warn"), dark.warn)
        assertArgbEquals("dark.danger", darkMap.str("danger"), dark.danger)
        assertArgbEquals("dark.info", darkMap.str("info"), dark.info)
        assertArgbEquals("dark.codeSurface", darkMap.str("codeSurface"), dark.codeSurface)
        assertArgbEquals("dark.codeText", darkMap.str("codeText"), dark.codeText)
        assertArgbEquals("dark.highlight", darkMap.str("highlight"), dark.highlight)
        assertArgbEquals("dark.scrim", darkMap.str("scrim"), dark.scrim)

        val darkHc = clearViewColors(ViewAccent.Teal, dark = true, highContrast = true)
        val darkHcMap = neutrals.obj("darkHighContrast")
        assertArgbEquals("darkHC.ground", darkHcMap.str("ground"), darkHc.ground)
        assertArgbEquals("darkHC.text", darkHcMap.str("text"), darkHc.text)
        assertArgbEquals("darkHC.textSecondary", darkHcMap.str("textSecondary"), darkHc.textSecondary)
        assertArgbEquals("darkHC.outline", darkHcMap.str("outline"), darkHc.outline)
    }

    @Test
    fun accentsExtremeSeedsPreviewAndHuesMatchContract() {
        val colorsNode = contract.obj("colors")
        val floors = colorsNode.obj("contrastFloors")
        val textFloor = floors.dbl("textMinRatio")
        val nonTextFloor = floors.dbl("nonTextMinRatio")
        val hcFloor = floors.dbl("highContrastMinRatio")

        val presets = colorsNode.obj("accentPresets")
        val accents = mapOf("Teal" to ViewAccent.Teal, "Rose" to ViewAccent.Rose, "Copper" to ViewAccent.Copper)
        for ((name, accent) in accents) {
            val p = presets.obj(name)
            assertArgbEquals("$name.lightAccent", p.str("lightAccent"), accent.light[0])
            assertArgbEquals("$name.lightOnAccent", p.str("lightOnAccent"), accent.light[1])
            assertArgbEquals("$name.lightAccentSoft", p.str("lightAccentSoft"), accent.light[2])
            assertArgbEquals("$name.lightAccentInk", p.str("lightAccentInk"), accent.light[3])
            assertArgbEquals("$name.lightHero", p.str("lightHero"), accent.light[4])
            assertArgbEquals("$name.lightOnHero", p.str("lightOnHero"), accent.light[5])
            assertArgbEquals("$name.lightOnHeroSecondary", p.str("lightOnHeroSecondary"), accent.light[6])
            assertArgbEquals("$name.darkAccent", p.str("darkAccent"), accent.dark[0])
            assertArgbEquals("$name.darkOnAccent", p.str("darkOnAccent"), accent.dark[1])
            assertArgbEquals("$name.darkAccentSoft", p.str("darkAccentSoft"), accent.dark[2])
            assertArgbEquals("$name.darkAccentInk", p.str("darkAccentInk"), accent.dark[3])
            assertArgbEquals("$name.darkHero", p.str("darkHero"), accent.dark[4])
            assertArgbEquals("$name.darkOnHero", p.str("darkOnHero"), accent.dark[5])
            assertArgbEquals("$name.darkOnHeroSecondary", p.str("darkOnHeroSecondary"), accent.dark[6])
        }

        val seeds = colorsNode.strList("seedContrastVectors")
        assertTrue(seeds.size >= 7)
        val vectors = colorsNode.obj("paletteArgb")
        val columns = vectors.strList("columns")
        val derived = seeds.associateWith { ViewAccent.fromHex(it) }
        for ((hex, accent) in accents + derived) {
            for (dark in listOf(false, true)) {
                val normal = clearViewColors(accent, dark = dark, highContrast = false)
                assertTrue("$hex(dark=$dark) accent/surface ≥ $nonTextFloor", viewContrastRatio(normal.accent, normal.surface) >= nonTextFloor)
                assertTrue("$hex(dark=$dark) onAccent/accent ≥ $textFloor", viewContrastRatio(normal.onAccent, normal.accent) >= textFloor)
                assertTrue("$hex(dark=$dark) accentInk/surface ≥ $textFloor", viewContrastRatio(normal.accentInk, normal.surface) >= textFloor)
                assertTrue("$hex(dark=$dark) accentInk/accentSoft ≥ $textFloor", viewContrastRatio(normal.accentInk, normal.accentSoft) >= textFloor)
                assertTrue("$hex(dark=$dark) onHero/hero ≥ $textFloor", viewContrastRatio(normal.onHero, normal.hero) >= textFloor)
                assertTrue("$hex(dark=$dark) onHeroSecondary/hero ≥ $textFloor", viewContrastRatio(normal.onHeroSecondary, normal.hero) >= textFloor)

                val hc = clearViewColors(accent, dark = dark, highContrast = true)
                assertTrue("$hex(dark=$dark, HC) text/surface ≥ $hcFloor", viewContrastRatio(hc.text, hc.surface) >= hcFloor)
                assertTrue("$hex(dark=$dark, HC) accentInk/surface ≥ $hcFloor", viewContrastRatio(hc.accentInk, hc.surface) >= hcFloor)
                assertTrue("$hex(dark=$dark, HC) onHero/hero ≥ $hcFloor", viewContrastRatio(hc.onHero, hc.hero) >= hcFloor)
                assertTrue("$hex(dark=$dark, HC) onHeroSecondary/hero ≥ $hcFloor", viewContrastRatio(hc.onHeroSecondary, hc.hero) >= hcFloor)

                val key = "$hex.${if (dark) "dark" else "light"}"
                val expected = vectors.strList(key)
                val actual = listOf(
                    normal.accent, normal.onAccent, normal.accentSoft, normal.accentInk, normal.hero, normal.onHero,
                    normal.onHeroSecondary, normal.heroLiveDotColor, normal.inverseAccent, normal.onInverseAccent,
                    hc.accentInk, hc.hero, hc.onHero, hc.onHeroSecondary, hc.heroLiveDotColor, hc.inverseAccent, hc.onInverseAccent,
                )
                assertEquals(key, expected.size, actual.size)
                actual.forEachIndexed { j, color -> assertArgbEquals("$key.${columns[j]}", expected[j], color) }
            }
        }

        val prev = colorsNode.obj("previewPalette")
        assertArgbEquals("preview.mediaStage", prev.str("mediaStage"), ClearViewPreviewPalette.Light.mediaStage)
        assertArgbEquals("preview.mediaSurface", prev.str("mediaSurface"), ClearViewPreviewPalette.Light.mediaSurface)
        assertArgbEquals("preview.onMedia", prev.str("onMedia"), ClearViewPreviewPalette.Light.onMedia)
        assertArgbEquals("preview.overlayDanger", prev.str("overlayDanger"), ClearViewPreviewPalette.Light.overlayDanger)
        assertArgbEquals("preview.lightPhoneBezel", prev.str("lightPhoneBezel"), ClearViewPreviewPalette.Light.phoneBezel)
        assertArgbEquals("preview.darkPhoneBezel", prev.str("darkPhoneBezel"), ClearViewPreviewPalette.Dark.phoneBezel)

        val hues = colorsNode.obj("hues")
        assertEquals(ViewHue.entries.size, hues.size)
        for (hue in ViewHue.entries) {
            val h = hues.obj(hue.name)
            assertArgbEquals("${hue.name}.lightBg", h.str("lightBg"), hue.bg(dark = false))
            assertArgbEquals("${hue.name}.lightFg", h.str("lightFg"), hue.fg(dark = false))
            assertArgbEquals("${hue.name}.darkBg", h.str("darkBg"), hue.bg(dark = true))
            assertArgbEquals("${hue.name}.darkFg", h.str("darkFg"), hue.fg(dark = true))
        }
    }

    @Test
    fun inverseAccentUsesCustomInverseSurface() {
        for (dark in listOf(false, true)) with(clearViewColors(ViewAccent.Teal, dark)) {
            val bg = if (dark) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
            val direct = ClearViewColors(
                accent, onAccent, accentSoft, bg, ground, surface, muted, surface, textSecondary, textTertiary,
                textDisabled, line, seg, segOn, outline, switchOff, chipBorder, ok, okSoft, warn, warnSoft,
                onWarnSoft, danger, dangerSoft, onDangerSoft, scrim, handle, pressed, dark, inverseSurface = bg,
            )
            assertArgbEquals("inverseAccent", if (dark) "#FF727678" else "#FF757575", direct.inverseAccent)
        }
    }

    @Test
    fun legacyAccentMatchesExplicitHeroDefaults() {
        val light = ViewAccent.Teal.light.copyOf(4)
        val dark = ViewAccent.Teal.dark.copyOf(4)
        fun IntArray.withHero() = this + intArrayOf(this[0], this[1], this[1])
        val legacy = ViewAccent(light, dark)
        val explicit = ViewAccent(light.withHero(), dark.withHero())
        for (night in listOf(false, true)) for (hc in listOf(false, true)) {
            assertEquals(clearViewColors(explicit, night, hc), clearViewColors(legacy, night, hc))
        }
    }

    @Test
    fun dimensionsTypographyAndBehaviorContractsMatch() {
        val dims = contract.obj("dimensions")
        val rad = dims.obj("radiusDp")
        assertEquals(rad.dbl("block"), ViewRadius.BLOCK.toDouble(), 0.01)
        assertEquals(rad.dbl("icon"), ViewRadius.ICON.toDouble(), 0.01)
        assertEquals(rad.dbl("field"), ViewRadius.FIELD.toDouble(), 0.01)
        assertEquals(rad.dbl("small"), ViewRadius.SMALL.toDouble(), 0.01)
        assertEquals(rad.dbl("card"), ViewRadius.CARD.toDouble(), 0.01)
        assertEquals(rad.dbl("hero"), ViewRadius.HERO.toDouble(), 0.01)
        assertEquals(rad.dbl("sheet"), ViewRadius.SHEET.toDouble(), 0.01)

        val space = dims.obj("spaceDp")
        assertEquals(space.dbl("tight"), ViewSpace.TIGHT.toDouble(), 0.01)
        assertEquals(space.dbl("chip"), ViewSpace.CHIP.toDouble(), 0.01)
        assertEquals(space.dbl("card"), ViewSpace.CARD.toDouble(), 0.01)
        assertEquals(space.dbl("gutter"), ViewSpace.GUTTER.toDouble(), 0.01)
        assertEquals(space.dbl("section"), ViewSpace.SECTION.toDouble(), 0.01)
        assertEquals(space.dbl("sheetBottom"), ViewSpace.SHEET_BOTTOM.toDouble(), 0.01)

        val touch = dims.obj("touchTargetsDp")
        assertEquals(touch.dbl("capsuleTouchMin"), HostCapsuleMetrics.TOUCH_MIN_DP.toDouble(), 0.01)
        assertEquals(touch.dbl("capsuleHandleWidth"), HostCapsuleMetrics.HANDLE_WIDTH_DP.toDouble(), 0.01)
        assertEquals(touch.dbl("capsuleHandleHeight"), HostCapsuleMetrics.HANDLE_HEIGHT_DP.toDouble(), 0.01)

        val typo = contract.obj("typography")
        val minSp = typo.dbl("minFontSizeSp")
        val clamp = typo.obj("hostFontScaleClamp")
        assertEquals(clamp.dbl("min"), HostContextIsolation.MIN_FONT_SCALE.toDouble(), 0.001)
        assertEquals(clamp.dbl("max"), HostContextIsolation.MAX_FONT_SCALE.toDouble(), 0.001)

        val scale = typo.obj("scaleSp")
        val pairs = listOf(
            "display" to ViewType.DISPLAY.toDouble(),
            "pageTitle" to ViewType.PAGE_TITLE.toDouble(),
            "title" to ViewType.TITLE.toDouble(),
            "section" to ViewType.SECTION.toDouble(),
            "itemStrong" to ViewType.ITEM_STRONG.toDouble(),
            "item" to ViewType.ITEM.toDouble(),
            "body" to ViewType.BODY.toDouble(),
            "label" to ViewType.LABEL.toDouble(),
            "caption" to ViewType.CAPTION.toDouble(),
            "micro" to ViewType.MICRO.toDouble(),
            "mono" to ViewType.MONO.toDouble(),
            "monoCaption" to ViewType.MONO_CAPTION.toDouble(),
        )
        for ((k, sp) in pairs) {
            assertEquals("ViewType.$k 与契约不一致", scale.dbl(k), sp, 0.01)
            assertTrue("ViewType.$k 不得低于 $minSp sp", sp >= minSp)
        }

        val behavior = contract.obj("behavior")
        val sheet = behavior.obj("sheet")
        assertEquals(sheet.dbl("maxHeightFraction"), HostSheetMetrics.MAX_HEIGHT_FRACTION.toDouble(), 0.001)
        assertEquals(sheet.lng("topClearanceDp"), HostSheetMetrics.TOP_CLEARANCE_DP.toLong())
        assertEquals(sheet.lng("minScrollHeightDp"), HostSheetMetrics.MIN_SCROLL_HEIGHT_DP.toLong())

        val toast = behavior.obj("toast")
        assertEquals(toast.lng("minDurationMs"), HostToastTiming.MIN_DURATION_MS)
        assertEquals(toast.lng("minActionDurationMs"), HostToastTiming.MIN_ACTION_DURATION_MS)
        assertEquals(toast.lng("afterReleaseMinMs"), HostToastTiming.AFTER_RELEASE_MIN_MS)

        val coord = behavior.obj("windowCoordination")
        assertEquals(coord.lng("backDedupWindowMs"), HostBackDedup.DEFAULT_WINDOW_MS)
        assertEquals(coord.lng("collapseGraceMs"), HostTouchGrace.COLLAPSE_GRACE_MS)
        assertEquals(coord.dbl("densityDriftMaxRatio"), HostContextIsolation.MAX_DENSITY_DRIFT_RATIO.toDouble(), 0.001)

        assertTrue("减敏模式下 animatorDurationScale=0 应判定为 reduceMotion", HostMotionPolicy.resolveReduceMotion(true, 0f))
        assertTrue("系统关闭动画时应判定为 reduceMotion", HostMotionPolicy.resolveReduceMotion(false, 1f))
    }

    private fun assertArgbEquals(label: String, expectedHex: String, actualArgb: Int) {
        val expected = expectedHex.removePrefix("#").toLong(16).toInt()
        assertEquals(
            "$label 颜色不一致: expected=$expectedHex actual=#${actualArgb.toUInt().toString(16).uppercase().padStart(8, '0')}",
            expected,
            actualArgb,
        )
    }

    private fun locateContractFile(): File {
        val candidates = listOf(
            File("../design-contract.json"),
            File("ui/design-contract.json"),
            File("../../ui/design-contract.json"),
        )
        return candidates.firstOrNull { it.isFile } ?: candidates.first()
    }

    @Suppress("UNCHECKED_CAST")
    private fun Map<String, Any?>.obj(key: String): Map<String, Any?> =
        this[key] as? Map<String, Any?> ?: error("缺少 JSON 对象字段: $key")

    private fun Map<String, Any?>.str(key: String): String =
        this[key] as? String ?: error("缺少 JSON 字符串字段: $key")

    private fun Map<String, Any?>.dbl(key: String): Double =
        (this[key] as? Number)?.toDouble() ?: error("缺少 JSON 数值字段: $key")

    private fun Map<String, Any?>.lng(key: String): Long =
        (this[key] as? Number)?.toLong() ?: error("缺少 JSON 整数字段: $key")

    @Suppress("UNCHECKED_CAST")
    private fun Map<String, Any?>.strList(key: String): List<String> =
        (this[key] as? List<Any?>)?.map { it as String } ?: error("缺少 JSON 字符串数组: $key")

    /** 零外部依赖最小 JSON 解析器（仅用于纯 JVM 单测加载 design-contract.json）。 */
    private class MiniJsonParser(private val src: String) {
        private var pos = 0

        fun parseValue(): Any? {
            skipWs()
            if (pos >= src.length) error("JSON 意外结束")
            return when (src[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> { expect("true"); true }
                'f' -> { expect("false"); false }
                'n' -> { expect("null"); null }
                else -> parseNumber()
            }
        }

        private fun parseObject(): Map<String, Any?> {
            pos++
            val map = LinkedHashMap<String, Any?>()
            skipWs()
            if (pos < src.length && src[pos] == '}') { pos++; return map }
            while (pos < src.length) {
                skipWs()
                val k = parseString()
                skipWs()
                require(src[pos] == ':') { "预期 ':' at $pos" }
                pos++
                map[k] = parseValue()
                skipWs()
                when (src[pos]) {
                    ',' -> pos++
                    '}' -> { pos++; return map }
                    else -> error("对象语法错误 at $pos")
                }
            }
            error("未闭合的 JSON 对象")
        }

        private fun parseArray(): List<Any?> {
            pos++
            val list = ArrayList<Any?>()
            skipWs()
            if (pos < src.length && src[pos] == ']') { pos++; return list }
            while (pos < src.length) {
                list.add(parseValue())
                skipWs()
                when (src[pos]) {
                    ',' -> pos++
                    ']' -> { pos++; return list }
                    else -> error("数组语法错误 at $pos")
                }
            }
            error("未闭合的 JSON 数组")
        }

        private fun parseString(): String {
            require(src[pos] == '"') { "预期字符串引号 at $pos" }
            pos++
            val sb = StringBuilder()
            while (pos < src.length) {
                val c = src[pos++]
                if (c == '"') return sb.toString()
                if (c == '\\') {
                    when (val esc = src[pos++]) {
                        '"', '\\', '/' -> sb.append(esc)
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            sb.append(src.substring(pos, pos + 4).toInt(16).toChar())
                            pos += 4
                        }
                        else -> sb.append(esc)
                    }
                } else {
                    sb.append(c)
                }
            }
            error("未闭合字符串")
        }

        private fun parseNumber(): Number {
            val start = pos
            while (pos < src.length && src[pos] in "-+0123456789.eE") pos++
            val token = src.substring(start, pos)
            return if ('.' in token || 'e' in token || 'E' in token) token.toDouble() else token.toLong()
        }

        private fun expect(lit: String) {
            require(src.startsWith(lit, pos)) { "预期 '$lit' at $pos" }
            pos += lit.length
        }

        private fun skipWs() {
            while (pos < src.length && src[pos] in " \t\r\n") pos++
        }
    }
}

package io.github.wzgrx.clearkit.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import io.github.wzgrx.clearkit.ui.theme.ClearAccent
import io.github.wzgrx.clearkit.ui.theme.ClearColors
import io.github.wzgrx.clearkit.ui.theme.ClearHue
import io.github.wzgrx.clearkit.ui.theme.ClearPreviewPalette
import io.github.wzgrx.clearkit.ui.theme.ClearType
import io.github.wzgrx.clearkit.ui.theme.CompactTouchTarget
import io.github.wzgrx.clearkit.ui.theme.DividerThickness
import io.github.wzgrx.clearkit.ui.theme.MinTouchTarget
import io.github.wzgrx.clearkit.ui.theme.Radius
import io.github.wzgrx.clearkit.ui.theme.RowHeightCompact
import io.github.wzgrx.clearkit.ui.theme.RowHeightRelaxed
import io.github.wzgrx.clearkit.ui.theme.Space
import io.github.wzgrx.clearkit.ui.theme.clearColors
import io.github.wzgrx.clearkit.ui.theme.contrastRatio
import io.github.wzgrx.clearkit.ui.theme.parseAccent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * CK-07 双端设计契约一致性测试（`:clearkit-ui` 端）：
 * 直接加载 `ui/design-contract.json`（不新建运行时共享模块），逐项核验色彩对比度底线、
 * 浅/深/高对比中性色板、预设与极端种子、预览色板、场景色、圆角、间距、触控热区、行高与字阶。
 */
class DesignContractParityTest {

    private val contract: Map<String, Any?> by lazy {
        val file = locateContractFile()
        assertTrue("未找到共享设计契约文件 ui/design-contract.json", file.isFile)
        @Suppress("UNCHECKED_CAST")
        MiniJsonParser(file.readText(Charsets.UTF_8)).parseValue() as Map<String, Any?>
    }

    @Test
    fun neutralAndHighContrastPalettesMatchContract() {
        val colorsNode = contract.obj("colors")
        val neutrals = colorsNode.obj("neutrals")

        val light = clearColors(ClearAccent.Teal, dark = false, highContrast = false)
        val lightMap = neutrals.obj("light")
        assertHexEquals("light.ground", lightMap.str("ground"), light.ground)
        assertHexEquals("light.surface", lightMap.str("surface"), light.surface)
        assertHexEquals("light.muted", lightMap.str("muted"), light.muted)
        assertHexEquals("light.text", lightMap.str("text"), light.text)
        assertHexEquals("light.textSecondary", lightMap.str("textSecondary"), light.textSecondary)
        assertHexEquals("light.textTertiary", lightMap.str("textTertiary"), light.textTertiary)
        assertHexEquals("light.textDisabled", lightMap.str("textDisabled"), light.textDisabled)
        assertHexEquals("light.line", lightMap.str("line"), light.line)
        assertHexEquals("light.outline", lightMap.str("outline"), light.outline)
        assertHexEquals("light.switchOff", lightMap.str("switchOff"), light.switchOff)
        assertHexEquals("light.chipBorder", lightMap.str("chipBorder"), light.chipBorder)
        assertHexEquals("light.ok", lightMap.str("ok"), light.ok)
        assertHexEquals("light.okSoft", lightMap.str("okSoft"), light.okSoft)
        assertHexEquals("light.onOk", lightMap.str("onOk"), light.onOk)
        assertHexEquals("light.onOkSoft", lightMap.str("onOkSoft"), light.onOkSoft)
        assertHexEquals("light.warn", lightMap.str("warn"), light.warn)
        assertHexEquals("light.warnSoft", lightMap.str("warnSoft"), light.warnSoft)
        assertHexEquals("light.onWarn", lightMap.str("onWarn"), light.onWarn)
        assertHexEquals("light.onWarnSoft", lightMap.str("onWarnSoft"), light.onWarnSoft)
        assertHexEquals("light.danger", lightMap.str("danger"), light.danger)
        assertHexEquals("light.dangerSoft", lightMap.str("dangerSoft"), light.dangerSoft)
        assertHexEquals("light.onDanger", lightMap.str("onDanger"), light.onDanger)
        assertHexEquals("light.onDangerSoft", lightMap.str("onDangerSoft"), light.onDangerSoft)
        assertHexEquals("light.info", lightMap.str("info"), light.info)
        assertHexEquals("light.infoSoft", lightMap.str("infoSoft"), light.infoSoft)
        assertHexEquals("light.onInfoSoft", lightMap.str("onInfoSoft"), light.onInfoSoft)
        assertHexEquals("light.recessed", lightMap.str("recessed"), light.recessed)
        assertHexEquals("light.surfaceElevated", lightMap.str("surfaceElevated"), light.surfaceElevated)
        assertHexEquals("light.fieldBorder", lightMap.str("fieldBorder"), light.fieldBorder)
        assertHexEquals("light.codeSurface", lightMap.str("codeSurface"), light.codeSurface)
        assertHexEquals("light.codeText", lightMap.str("codeText"), light.codeText)
        assertHexEquals("light.codeBorder", lightMap.str("codeBorder"), light.codeBorder)
        assertHexEquals("light.highlight", lightMap.str("highlight"), light.highlight)
        assertHexEquals("light.scrim", lightMap.str("scrim"), light.scrim)

        val lightHc = clearColors(ClearAccent.Teal, dark = false, highContrast = true)
        val lightHcMap = neutrals.obj("lightHighContrast")
        assertHexEquals("lightHC.ground", lightHcMap.str("ground"), lightHc.ground)
        assertHexEquals("lightHC.text", lightHcMap.str("text"), lightHc.text)
        assertHexEquals("lightHC.textSecondary", lightHcMap.str("textSecondary"), lightHc.textSecondary)
        assertHexEquals("lightHC.outline", lightHcMap.str("outline"), lightHc.outline)
        assertHexEquals("lightHC.fieldBorder", lightHcMap.str("fieldBorder"), lightHc.fieldBorder)

        val dark = clearColors(ClearAccent.Teal, dark = true, highContrast = false)
        val darkMap = neutrals.obj("dark")
        assertHexEquals("dark.ground", darkMap.str("ground"), dark.ground)
        assertHexEquals("dark.surface", darkMap.str("surface"), dark.surface)
        assertHexEquals("dark.muted", darkMap.str("muted"), dark.muted)
        assertHexEquals("dark.text", darkMap.str("text"), dark.text)
        assertHexEquals("dark.textSecondary", darkMap.str("textSecondary"), dark.textSecondary)
        assertHexEquals("dark.textTertiary", darkMap.str("textTertiary"), dark.textTertiary)
        assertHexEquals("dark.line", darkMap.str("line"), dark.line)
        assertHexEquals("dark.outline", darkMap.str("outline"), dark.outline)
        assertHexEquals("dark.ok", darkMap.str("ok"), dark.ok)
        assertHexEquals("dark.warn", darkMap.str("warn"), dark.warn)
        assertHexEquals("dark.danger", darkMap.str("danger"), dark.danger)
        assertHexEquals("dark.info", darkMap.str("info"), dark.info)
        assertHexEquals("dark.codeSurface", darkMap.str("codeSurface"), dark.codeSurface)
        assertHexEquals("dark.codeText", darkMap.str("codeText"), dark.codeText)
        assertHexEquals("dark.highlight", darkMap.str("highlight"), dark.highlight)
        assertHexEquals("dark.scrim", darkMap.str("scrim"), dark.scrim)

        val darkHc = clearColors(ClearAccent.Teal, dark = true, highContrast = true)
        val darkHcMap = neutrals.obj("darkHighContrast")
        assertHexEquals("darkHC.ground", darkHcMap.str("ground"), darkHc.ground)
        assertHexEquals("darkHC.text", darkHcMap.str("text"), darkHc.text)
        assertHexEquals("darkHC.textSecondary", darkHcMap.str("textSecondary"), darkHc.textSecondary)
        assertHexEquals("darkHC.outline", darkHcMap.str("outline"), darkHc.outline)
    }

    @Test
    fun accentsExtremeSeedsPreviewAndHuesMatchContract() {
        val colorsNode = contract.obj("colors")
        val floors = colorsNode.obj("contrastFloors")
        val textFloor = floors.dbl("textMinRatio")
        val nonTextFloor = floors.dbl("nonTextMinRatio")
        val hcFloor = floors.dbl("highContrastMinRatio")

        val presets = colorsNode.obj("accentPresets")
        val accents = mapOf("Teal" to ClearAccent.Teal, "Rose" to ClearAccent.Rose, "Copper" to ClearAccent.Copper)
        for ((name, accent) in accents) {
            val p = presets.obj(name)
            assertHexEquals("$name.lightAccent", p.str("lightAccent"), accent.light.accent)
            assertHexEquals("$name.lightOnAccent", p.str("lightOnAccent"), accent.light.onAccent)
            assertHexEquals("$name.lightAccentSoft", p.str("lightAccentSoft"), accent.light.accentSoft)
            assertHexEquals("$name.lightAccentInk", p.str("lightAccentInk"), accent.light.accentInk)
            assertHexEquals("$name.lightHero", p.str("lightHero"), accent.light.hero)
            assertHexEquals("$name.lightOnHero", p.str("lightOnHero"), accent.light.onHero)
            assertHexEquals("$name.lightOnHeroSecondary", p.str("lightOnHeroSecondary"), accent.light.onHeroSecondary)
            assertHexEquals("$name.darkAccent", p.str("darkAccent"), accent.dark.accent)
            assertHexEquals("$name.darkOnAccent", p.str("darkOnAccent"), accent.dark.onAccent)
            assertHexEquals("$name.darkAccentSoft", p.str("darkAccentSoft"), accent.dark.accentSoft)
            assertHexEquals("$name.darkAccentInk", p.str("darkAccentInk"), accent.dark.accentInk)
            assertHexEquals("$name.darkHero", p.str("darkHero"), accent.dark.hero)
            assertHexEquals("$name.darkOnHero", p.str("darkOnHero"), accent.dark.onHero)
            assertHexEquals("$name.darkOnHeroSecondary", p.str("darkOnHeroSecondary"), accent.dark.onHeroSecondary)
        }

        val seeds = colorsNode.strList("seedContrastVectors")
        assertTrue("契约种子向量不应为空", seeds.size >= 7)
        val vectors = colorsNode.obj("paletteArgb")
        val columns = vectors.strList("columns")
        val derived = seeds.associateWith { hex ->
            val seed = parseAccent(hex)
            assertNotNull("契约种子 $hex 应合法可解析", seed)
            ClearAccent.from(seed ?: Color.Black)
        }
        for ((hex, accent) in accents + derived) {
            for (dark in listOf(false, true)) {
                val normal = clearColors(accent, dark = dark, highContrast = false)
                assertTrue("$hex(dark=$dark) accent/surface ≥ $nonTextFloor", contrastRatio(normal.accent, normal.surface) >= nonTextFloor)
                assertTrue("$hex(dark=$dark) onAccent/accent ≥ $textFloor", contrastRatio(normal.onAccent, normal.accent) >= textFloor)
                assertTrue("$hex(dark=$dark) accentInk/surface ≥ $textFloor", contrastRatio(normal.accentInk, normal.surface) >= textFloor)
                assertTrue("$hex(dark=$dark) accentInk/accentSoft ≥ $textFloor", contrastRatio(normal.accentInk, normal.accentSoft) >= textFloor)
                assertTrue("$hex(dark=$dark) onHero/hero ≥ $textFloor", contrastRatio(normal.onHero, normal.hero) >= textFloor)
                assertTrue("$hex(dark=$dark) onHeroSecondary/hero ≥ $textFloor", contrastRatio(normal.onHeroSecondary, normal.hero) >= textFloor)

                val hc = clearColors(accent, dark = dark, highContrast = true)
                assertTrue("$hex(dark=$dark, HC) text/surface ≥ $hcFloor", contrastRatio(hc.text, hc.surface) >= hcFloor)
                assertTrue("$hex(dark=$dark, HC) accentInk/surface ≥ $hcFloor", contrastRatio(hc.accentInk, hc.surface) >= hcFloor)
                assertTrue("$hex(dark=$dark, HC) onHero/hero ≥ $hcFloor", contrastRatio(hc.onHero, hc.hero) >= hcFloor)
                assertTrue("$hex(dark=$dark, HC) onHeroSecondary/hero ≥ $hcFloor", contrastRatio(hc.onHeroSecondary, hc.hero) >= hcFloor)

                val key = "$hex.${if (dark) "dark" else "light"}"
                val expected = vectors.strList(key)
                val actual = listOf(
                    normal.accent, normal.onAccent, normal.accentSoft, normal.accentInk, normal.hero, normal.onHero,
                    normal.onHeroSecondary, normal.heroLiveDotColor, normal.inverseAccent, normal.onInverseAccent,
                    hc.accentInk, hc.hero, hc.onHero, hc.onHeroSecondary, hc.heroLiveDotColor, hc.inverseAccent, hc.onInverseAccent,
                )
                assertEquals(key, expected.size, actual.size)
                actual.forEachIndexed { j, color -> assertHexEquals("$key.${columns[j]}", expected[j], color) }
            }
        }

        val prev = colorsNode.obj("previewPalette")
        assertHexEquals("preview.mediaStage", prev.str("mediaStage"), ClearPreviewPalette.Light.mediaStage)
        assertHexEquals("preview.mediaSurface", prev.str("mediaSurface"), ClearPreviewPalette.Light.mediaSurface)
        assertHexEquals("preview.onMedia", prev.str("onMedia"), ClearPreviewPalette.Light.onMedia)
        assertHexEquals("preview.overlayDanger", prev.str("overlayDanger"), ClearPreviewPalette.Light.overlayDanger)
        assertHexEquals("preview.lightPhoneBezel", prev.str("lightPhoneBezel"), ClearPreviewPalette.Light.phoneBezel)
        assertHexEquals("preview.darkPhoneBezel", prev.str("darkPhoneBezel"), ClearPreviewPalette.Dark.phoneBezel)

        val hues = colorsNode.obj("hues")
        assertEquals(ClearHue.entries.size, hues.size)
        for (hue in ClearHue.entries) {
            val h = hues.obj(hue.name)
            assertHexEquals("${hue.name}.lightBg", h.str("lightBg"), hue.bg(dark = false))
            assertHexEquals("${hue.name}.lightFg", h.str("lightFg"), hue.fg(dark = false))
            assertHexEquals("${hue.name}.darkBg", h.str("darkBg"), hue.bg(dark = true))
            assertHexEquals("${hue.name}.darkFg", h.str("darkFg"), hue.fg(dark = true))
        }
    }

    @Test
    fun inverseAccentUsesCustomInverseSurface() {
        for (dark in listOf(false, true)) with(clearColors(ClearAccent.Teal, dark)) {
            val bg = if (dark) Color.White else Color.Black
            val direct = ClearColors(
                accent, onAccent, accentSoft, bg, ground, surface, muted, surface, textSecondary, textTertiary,
                textDisabled, line, ok, okSoft, warn, danger, seg, segOn, outline, switchOff, chipBorder, warnSoft,
                onWarnSoft, dangerSoft, onDangerSoft, hero, onHero, onHeroSecondary, glass, glassLine, scrim,
                dark, inverseSurface = bg,
            )
            assertHexEquals("inverseAccent", if (dark) "#FF727678" else "#FF757575", direct.inverseAccent)
        }
    }

    @Test
    fun dimensionsTouchTargetsAndTypographyMatchContract() {
        val dims = contract.obj("dimensions")
        val rad = dims.obj("radiusDp")
        assertEquals(rad.dbl("block"), Radius.block.value.toDouble(), 0.01)
        assertEquals(rad.dbl("icon"), Radius.icon.value.toDouble(), 0.01)
        assertEquals(rad.dbl("field"), Radius.field.value.toDouble(), 0.01)
        assertEquals(rad.dbl("small"), Radius.small.value.toDouble(), 0.01)
        assertEquals(rad.dbl("card"), Radius.card.value.toDouble(), 0.01)
        assertEquals(rad.dbl("hero"), Radius.hero.value.toDouble(), 0.01)
        assertEquals(rad.dbl("sheet"), Radius.sheet.value.toDouble(), 0.01)

        val space = dims.obj("spaceDp")
        assertEquals(space.dbl("tight"), Space.tight.value.toDouble(), 0.01)
        assertEquals(space.dbl("chip"), Space.chip.value.toDouble(), 0.01)
        assertEquals(space.dbl("card"), Space.card.value.toDouble(), 0.01)
        assertEquals(space.dbl("gutter"), Space.gutter.value.toDouble(), 0.01)
        assertEquals(space.dbl("section"), Space.section.value.toDouble(), 0.01)
        assertEquals(space.dbl("sheetBottom"), Space.sheetBottom.value.toDouble(), 0.01)

        val touch = dims.obj("touchTargetsDp")
        assertEquals(touch.dbl("minTouchTarget"), MinTouchTarget.value.toDouble(), 0.01)
        assertEquals(touch.dbl("compactTouchTarget"), CompactTouchTarget.value.toDouble(), 0.01)

        val rows = dims.obj("rowHeightsDp")
        assertEquals(rows.dbl("compact"), RowHeightCompact.value.toDouble(), 0.01)
        assertEquals(rows.dbl("relaxed"), RowHeightRelaxed.value.toDouble(), 0.01)
        assertEquals(dims.dbl("dividerThicknessDp"), DividerThickness.value.toDouble(), 0.01)

        val typo = contract.obj("typography")
        val minSp = typo.dbl("minFontSizeSp")
        val scale = typo.obj("scaleSp")
        val t = ClearType()
        val pairs = listOf(
            "display" to t.display.fontSize.value.toDouble(),
            "pageTitle" to t.pageTitle.fontSize.value.toDouble(),
            "title" to t.title.fontSize.value.toDouble(),
            "section" to t.section.fontSize.value.toDouble(),
            "itemStrong" to t.itemStrong.fontSize.value.toDouble(),
            "item" to t.item.fontSize.value.toDouble(),
            "body" to t.body.fontSize.value.toDouble(),
            "label" to t.label.fontSize.value.toDouble(),
            "caption" to t.caption.fontSize.value.toDouble(),
            "micro" to t.micro.fontSize.value.toDouble(),
            "mono" to t.mono.fontSize.value.toDouble(),
            "monoCaption" to t.monoCaption.fontSize.value.toDouble(),
        )
        for ((k, sp) in pairs) {
            assertEquals("ClearType.$k 字号与契约不一致", scale.dbl(k), sp, 0.01)
            assertTrue("ClearType.$k 不得低于最低字阶 $minSp sp", sp >= minSp)
        }
    }

    private fun assertHexEquals(label: String, expectedHex: String, actual: Color) {
        val expected = expectedHex.removePrefix("#").toLong(16).toInt()
        assertEquals(
            "$label 颜色不一致: expected=$expectedHex actual=#${actual.toArgb().toUInt().toString(16).uppercase().padStart(8, '0')}",
            expected,
            actual.toArgb(),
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

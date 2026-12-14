package io.github.wzgrx.clearkit.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.wzgrx.clearkit.ui.icons.ClearIcons
import io.github.wzgrx.clearkit.ui.motion.ClearHaptic
import io.github.wzgrx.clearkit.ui.theme.Clear
import io.github.wzgrx.clearkit.ui.theme.ClearAccent
import io.github.wzgrx.clearkit.ui.theme.MinTouchTarget
import io.github.wzgrx.clearkit.ui.theme.bestOnColor
import io.github.wzgrx.clearkit.ui.theme.parseAccent

/** 预设强调色块项（v2.5.0）。 */
@Immutable
data class ColorSwatch(
    val label: String,
    val hex: String,
)

/** ClearKit 家族推荐强调色板预设（覆盖青绿、玫红、暖铜及常用高对比品牌色）。 */
val DefaultAccentSwatches: List<ColorSwatch> = listOf(
    ColorSwatch("青绿", "#0B6E69"),
    ColorSwatch("玫红", "#D6336C"),
    ColorSwatch("暖铜", "#A95728"),
    ColorSwatch("翠绿", "#07C160"),
    ColorSwatch("湛蓝", "#1677FF"),
    ColorSwatch("靛紫", "#7C3AED"),
    ColorSwatch("琥珀", "#D97706"),
    ColorSwatch("石墨", "#475569"),
)

private val HEX_6_PATTERN = Regex("^[0-9a-fA-F]{6}$")
private val HEX_8_PATTERN = Regex("^[0-9a-fA-F]{8}$")

/**
 * 规范化十六进制颜色文本（纯函数，可 JVM 单测）：
 * - 去除首尾空白与可选 `#`，严格拒绝正负号与非法字符；
 * - [allowAlpha] 为 false 时仅接受 6 位 `RRGGBB`（返回 `#RRGGBB` 大写）；
 * - [allowAlpha] 为 true 时同时接受 6 位 `RRGGBB` 与 8 位 `AARRGGBB`。
 */
fun normalizeHexColor(raw: String, allowAlpha: Boolean = false): String? {
    val clean = raw.trim().removePrefix("#")
    val valid = HEX_6_PATTERN.matches(clean) || (allowAlpha && HEX_8_PATTERN.matches(clean))
    if (!valid) return null
    return "#${clean.uppercase()}"
}

/**
 * 将十六进制颜色串按 [allowAlpha] 策略规整为完整 8 位 `#AARRGGBB` 比较键（纯函数，可 JVM 单测）：
 * 6 位不透明色补齐 `FF` 前缀，确保 `#0B6E69` 与 `#FF0B6E69` 等价，同时严格区分 `#800B6E69` 等不同 Alpha 色块。
 */
internal fun canonicalHexForMatch(raw: String, allowAlpha: Boolean): String? {
    val norm = normalizeHexColor(raw, allowAlpha = allowAlpha) ?: return null
    return if (norm.length == 7) "#FF${norm.removePrefix("#")}" else norm
}

/**
 * 按 [allowAlpha] 策略规范化色块输出值（纯函数，可 JVM 单测）：
 * - `allowAlpha = false` 时仅接受 6 位不透明色并输出 `#RRGGBB`，杜绝自定义 8 位色块触发输入校验失败；
 * - `allowAlpha = true` 时同时接受 6/8 位色块并统一输出完整 8 位 `#AARRGGBB`。
 */
internal fun normalizeSwatchOutput(raw: String, allowAlpha: Boolean): String? {
    val norm = normalizeHexColor(raw, allowAlpha = allowAlpha) ?: return null
    return if (allowAlpha && norm.length == 7) "#FF${norm.removePrefix("#")}" else norm
}

/** 将已通过 [normalizeHexColor] 校验的颜色串解析为带真实 Alpha 的 [Color]，供色块渲染与对比度计算使用。 */
internal fun parseSwatchColor(normalizedHex: String): Color? {
    val clean = normalizedHex.removePrefix("#")
    val value = clean.toLongOrNull(16) ?: return null
    return when (clean.length) {
        6 -> Color(0xFF000000L or value)
        8 -> Color(value)
        else -> null
    }
}

/**
 * 预设色块单选网格（v2.5.0）：
 * 38dp 圆形色块外包 48dp 无障碍触控热区，完整提供 `Role.RadioButton` / `selected` 语义与高对比度选中环；
 * 输入选中值、色块过滤与输出格式统一遵循 [includeAlphaPrefix] 所代表的 Alpha 策略，按完整规范化色值判定选中。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ClearColorSwatchGrid(
    swatches: List<ColorSwatch>,
    selectedHex: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    includeAlphaPrefix: Boolean = false,
) {
    val c = Clear.colors
    val haptics = Clear.haptics
    val allowAlpha = includeAlphaPrefix
    val selectedCanonical = canonicalHexForMatch(selectedHex, allowAlpha = allowAlpha)
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        swatches.forEach { swatch ->
            val swatchNorm = normalizeHexColor(swatch.hex, allowAlpha = allowAlpha) ?: return@forEach
            val swatchCanonical = canonicalHexForMatch(swatchNorm, allowAlpha = allowAlpha) ?: return@forEach
            val outHex = normalizeSwatchOutput(swatchNorm, allowAlpha = allowAlpha) ?: return@forEach
            val parsedColor = parseSwatchColor(swatchNorm) ?: return@forEach
            val isSelected = selectedCanonical != null && selectedCanonical == swatchCanonical
            val checkTint = bestOnColor(parsedColor.compositeOver(c.surface))
            Box(
                modifier = Modifier
                    .size(MinTouchTarget)
                    .clip(CircleShape)
                    .semantics {
                        contentDescription = "${swatch.label} $swatchNorm"
                        selected = isSelected
                    }
                    .selectable(
                        selected = isSelected,
                        role = Role.RadioButton,
                        onClick = {
                            haptics.perform(ClearHaptic.TICK)
                            onSelect(outHex)
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(if (isSelected) 42.dp else 38.dp)
                        .clip(CircleShape)
                        .then(
                            if (isSelected) {
                                Modifier.border(2.dp, c.text, CircleShape).padding(3.dp)
                            } else {
                                Modifier
                            },
                        )
                        .clip(CircleShape)
                        .background(parsedColor)
                        .border(0.75.dp, c.line, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isSelected) {
                        Icon(
                            imageVector = ClearIcons.Check,
                            contentDescription = null,
                            tint = checkTint,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * 组合式强调色选择器（v2.5.0）：
 * 整合 [ClearColorSwatchGrid] 预设色块、[ClearCompactField] 实时 Hex 校验输入与动态派生 [ClearAccent.from] 对比度预览胶囊。
 */
@Composable
fun ClearColorPicker(
    valueHex: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    swatches: List<ColorSwatch> = DefaultAccentSwatches,
    allowAlpha: Boolean = false,
    allowEmptyDefault: Boolean = true,
    defaultAccent: ClearAccent = ClearAccent.Teal,
    previewText: String = "预览：开关、按钮和选中项将采用此颜色",
    fieldLabel: String = "自定义十六进制色值",
    fieldPlaceholder: String = if (allowAlpha) "#AARRGGBB 或 #RRGGBB" else "#RRGGBB",
) {
    val c = Clear.colors
    val trimmed = valueHex.trim()
    val normalized = normalizeHexColor(trimmed, allowAlpha = allowAlpha)
    val parsedColor = normalized?.let(::parseAccent)
    val showError = when {
        trimmed.isEmpty() -> !allowEmptyDefault
        else -> parsedColor == null
    }
    val errorText = when {
        !showError -> null
        trimmed.isEmpty() -> "请输入颜色代码"
        allowAlpha -> "格式应为 #RRGGBB 或 #AARRGGBB（例如 #0B6E69）"
        else -> "格式应为 6 位十六进制色值（例如 #0B6E69）"
    }
    val derivedAccent = parsedColor?.let(ClearAccent::from) ?: defaultAccent
    val previewSet = if (c.isDark) derivedAccent.dark else derivedAccent.light

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (swatches.isNotEmpty()) {
            ClearColorSwatchGrid(
                swatches = swatches,
                selectedHex = normalized ?: "",
                onSelect = onValueChange,
                includeAlphaPrefix = allowAlpha,
            )
        }
        ClearCompactField(
            value = valueHex,
            onValueChange = onValueChange,
            label = fieldLabel,
            placeholder = fieldPlaceholder,
            monospace = true,
            isError = showError,
            supportingText = errorText,
        )
        // 实时对比度预览胶囊：直接采用 ClearAccent.from 自动推导的高对比底色与前景色
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(Clear.shapes.pill)
                .background(previewSet.accentSoft)
                .border(0.75.dp, previewSet.accent.copy(alpha = 0.35f), Clear.shapes.pill)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .clip(Clear.shapes.pill)
                    .background(previewSet.accent)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = normalized ?: "默认色",
                    style = Clear.type.monoCaption,
                    fontWeight = FontWeight.Bold,
                    color = previewSet.onAccent,
                    maxLines = 1,
                )
            }
            Text(
                text = previewText,
                style = Clear.type.caption,
                fontWeight = FontWeight.Medium,
                color = previewSet.accentInk,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

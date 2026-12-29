package io.github.wzgrx.clearkit.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedCornerStyle
import com.kyant.shapes.RoundedRectangle
import com.kyant.shapes.RoundedRectangularShape
import com.kyant.shapes.UnevenRoundedRectangle

/**
 * 净界家族 G² 连续曲率圆角系统（基于 `kyant-shapes` `RoundedCornerStyle.Continuous`）：
 * 相比普通 `RoundedCornerShape` 的圆弧切线突变，连续曲率在直边与圆角过渡处更顺滑（HyperOS / iOS 风格），
 * 且直接复用已引入的 `kyant-shapes`，零额外依赖、也可无缝传给 `Modifier.liquidGlass(...)`。
 */
@Immutable
data class ClearShapeTokens(
    val style: RoundedCornerStyle = RoundedCornerStyle.Continuous,
) {
    val block: RoundedRectangularShape = RoundedRectangle(Radius.block, style)
    val icon: RoundedRectangularShape = RoundedRectangle(Radius.icon, style)
    val field: RoundedRectangularShape = RoundedRectangle(Radius.field, style)
    val small: RoundedRectangularShape = RoundedRectangle(Radius.small, style)
    val card: RoundedRectangularShape = RoundedRectangle(Radius.card, style)
    val hero: RoundedRectangularShape = RoundedRectangle(Radius.hero, style)
    val sheet: RoundedRectangularShape = UnevenRoundedRectangle(
        topStart = Radius.sheet,
        topEnd = Radius.sheet,
        bottomEnd = 0.dp,
        bottomStart = 0.dp,
        style = style,
    )
    val dialog: RoundedRectangularShape = RoundedRectangle(Radius.hero, style)
    val pill: RoundedRectangularShape = Capsule(style)
    val segmentTop: RoundedRectangularShape = UnevenRoundedRectangle(
        topStart = CardRadius,
        topEnd = CardRadius,
        bottomEnd = 0.dp,
        bottomStart = 0.dp,
        style = style,
    )
    val segmentBottom: RoundedRectangularShape = UnevenRoundedRectangle(
        topStart = 0.dp,
        topEnd = 0.dp,
        bottomEnd = CardRadius,
        bottomStart = CardRadius,
        style = style,
    )
    val segmentMiddle: RoundedRectangularShape = RoundedRectangle(0.dp, style)
    val r4: RoundedRectangularShape = RoundedRectangle(4.dp, style)
    val r6: RoundedRectangularShape = RoundedRectangle(6.dp, style)
    val r7: RoundedRectangularShape = RoundedRectangle(7.dp, style)
    val r9: RoundedRectangularShape = RoundedRectangle(9.dp, style)
    val r10: RoundedRectangularShape = RoundedRectangle(10.dp, style)
    val r13: RoundedRectangularShape = RoundedRectangle(13.dp, style)
    private val rTile32: RoundedRectangularShape = RoundedRectangle(32.dp * 0.31f, style)
    private val rTile36: RoundedRectangularShape = RoundedRectangle(36.dp * 0.31f, style)
    private val rTile40: RoundedRectangularShape = RoundedRectangle(40.dp * 0.31f, style)
    private val r28: RoundedRectangularShape = RoundedRectangle(Radius.sheet, style)

    /** 任意圆角半径的连续曲率矩形（高频标准半径命中预分配单例，零重组分配）。 */
    fun rounded(radius: Dp): RoundedRectangularShape = when (radius) {
        0.dp -> segmentMiddle
        4.dp -> r4
        6.dp -> r6
        7.dp -> r7
        Radius.block -> block
        9.dp -> r9
        32.dp * 0.31f -> rTile32
        10.dp -> r10
        36.dp * 0.31f -> rTile36
        Radius.icon -> icon
        40.dp * 0.31f -> rTile40
        13.dp -> r13
        Radius.field -> field
        Radius.small -> small
        Radius.card -> card
        Radius.hero -> hero
        Radius.sheet -> r28
        else -> RoundedRectangle(radius, style)
    }

    /** 四角独立的连续曲率矩形。 */
    fun uneven(
        topStart: Dp = 0.dp,
        topEnd: Dp = 0.dp,
        bottomEnd: Dp = 0.dp,
        bottomStart: Dp = 0.dp,
    ): RoundedRectangularShape = UnevenRoundedRectangle(topStart, topEnd, bottomEnd, bottomStart, style)

    /** 卡片拼接段的圆角形状（全部预分配常量，零重组分配）。 */
    fun cardSegment(top: Boolean, bottom: Boolean): RoundedRectangularShape = when {
        top && bottom -> card
        top -> segmentTop
        bottom -> segmentBottom
        else -> segmentMiddle
    }
}

/** 快捷常量入口：无需进入组合也能引用与 [Clear.shapes] 一致的默认连续曲率圆角。 */
val ClearShapes = ClearShapeTokens()

val LocalClearShapes = staticCompositionLocalOf { ClearShapes }

package io.github.wzgrx.clearkit.ui.preview

import android.annotation.SuppressLint
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.wzgrx.clearkit.ui.components.CardRow
import io.github.wzgrx.clearkit.ui.components.LocalHorizontalGutter
import io.github.wzgrx.clearkit.ui.components.LocalInCard
import io.github.wzgrx.clearkit.ui.components.Text
import io.github.wzgrx.clearkit.ui.components.lightCardHairline
import io.github.wzgrx.clearkit.ui.motion.ClearHaptic
import io.github.wzgrx.clearkit.ui.motion.ClearMotion
import io.github.wzgrx.clearkit.ui.theme.CardPadding
import io.github.wzgrx.clearkit.ui.theme.Clear

/** 实物预览块的表现语义。 */
@Immutable
enum class PreviewEffect {
    /** 开启后在原页面里隐藏/去除（划掉或消隐）。 */
    HIDE,
    /** 开启后向原页面新增入口/功能。 */
    ADD,
    /** 开启后展示额外标记（例如“已跳过”“自动展开”）。 */
    MARK,
    /** 数值或文本配置块，改动过默认值后以强调浅底提示。 */
    VALUE,
    /** 纯陪衬上下文（不可点击，帮助用户识别所处位置）。 */
    CONTEXT,
}

/** 实物预览中的单个可交互图块/热点声明。 */
@Immutable
data class PreviewHotspot(
    val key: String,
    val label: String,
    val active: Boolean = false,
    val effect: PreviewEffect = PreviewEffect.HIDE,
    val mark: String? = null,
    val hintWhenOff: Boolean = false,
    val overlay: Boolean = false,
    val tappable: Boolean = effect != PreviewEffect.CONTEXT,
)

/**
 * 实物预览控制器（纯状态机，可 JVM 单测）：
 * - 管理「净化后 / 净化前」对比切换；
 * - 管理联动闪烁目标集合与脉冲序号，配合 [LivePreviewCanvas] 的单卡级 `Animatable` 在绘制期渲染高亮光环。
 */
@Stable
class LivePreviewController(initialBeforePurify: Boolean = false) {
    var showBeforePurify by mutableStateOf(initialBeforePurify)
        private set

    var pulsedKeys by mutableStateOf<Set<String>>(emptySet())
        private set

    var pulseNonce by mutableIntStateOf(0)
        private set

    fun setComparison(beforePurify: Boolean) {
        showBeforePurify = beforePurify
    }

    fun toggleComparison() {
        showBeforePurify = !showBeforePurify
    }

    fun pulse(key: String) {
        pulsedKeys = setOf(key)
        pulseNonce++
    }

    fun pulseAll(keys: Collection<String>) {
        if (keys.isEmpty()) return
        pulsedKeys = keys.toSet()
        pulseNonce++
    }

    fun clearPulse() {
        pulsedKeys = emptySet()
    }
}

@Composable
fun rememberLivePreviewController(initialBeforePurify: Boolean = false): LivePreviewController =
    remember(initialBeforePurify) { LivePreviewController(initialBeforePurify) }

/** [LivePreviewCanvas] 内部提供的绘制作用域：共享单个脉冲动画，零逐块动画分配。 */
@Stable
class LivePreviewScope internal constructor(
    val controller: LivePreviewController,
    private val pulseAlphaProvider: () -> Float,
) {
    val showBeforePurify: Boolean get() = controller.showBeforePurify

    fun isPulsed(key: String): Boolean = key in controller.pulsedKeys

    fun pulseAlpha(): Float = pulseAlphaProvider()

    /** 绘制期脉冲光环：不触发重组，仅在绘制层读透明度。 */
    @SuppressLint("ComposableModifierFactory")
    @Composable
    fun Modifier.previewPulseRing(key: String, corner: Dp = 8.dp): Modifier {
        val hit = isPulsed(key)
        if (!hit) return this
        val accent = Clear.colors.accent
        return this.drawBehind {
            val alpha = pulseAlphaProvider()
            if (alpha > 0.01f) {
                val r = corner.toPx()
                drawRoundRect(
                    color = accent.copy(alpha = alpha),
                    cornerRadius = CornerRadius(r, r),
                    style = Stroke(width = 2.dp.toPx()),
                )
            }
        }
    }
}

/**
 * 净界统一实物预览画布（规范 v2）：
 * - 单卡级 `Animatable(0f)` 驱动全部联动闪烁，消除单卡 30~60 块逐块动画造成的掉帧；
 * - 内置「净化后 / 净化前」对比切换胶囊，可直观对比开启规则前后的宿主界面差异；
 * - 既可放在 [CardRow] 流中，也可设置 `inCardFlow = false` 独立展示。
 */
@Composable
fun LivePreviewCanvas(
    title: String,
    modifier: Modifier = Modifier,
    note: String? = null,
    modifiedCount: Int = 0,
    idleHint: String = "点块改 · 长按看说明",
    divider: Boolean = false,
    inCardFlow: Boolean = true,
    showComparisonToggle: Boolean = true,
    controller: LivePreviewController = rememberLivePreviewController(),
    pulseDurationMs: Int = ClearMotion.PULSE,
    content: @Composable LivePreviewScope.() -> Unit,
) {
    val pulseAlpha = remember { Animatable(0f) }
    val reduce = Clear.reduceMotion
    LaunchedEffect(controller.pulseNonce) {
        if (controller.pulseNonce == 0 || controller.pulsedKeys.isEmpty()) return@LaunchedEffect
        if (reduce) {
            pulseAlpha.snapTo(0.85f)
            kotlinx.coroutines.delay(240L)
            pulseAlpha.snapTo(0f)
        } else {
            pulseAlpha.snapTo(1f)
            pulseAlpha.animateTo(0f, tween(durationMillis = pulseDurationMs))
        }
        controller.clearPulse()
    }

    val scope = remember(controller, pulseAlpha) { LivePreviewScope(controller) { pulseAlpha.value } }
    val body: @Composable () -> Unit = {
        val c = Clear.colors
        val frameShape = Clear.shapes.icon
        Column(modifier.fillMaxWidth().padding(horizontal = CardPadding, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = Clear.type.itemStrong, color = c.text)
                if (!note.isNullOrEmpty()) {
                    Text(
                        " · $note",
                        style = Clear.type.caption,
                        color = c.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                if (showComparisonToggle && modifiedCount > 0) {
                    PreviewDiffToggle(
                        beforePurify = controller.showBeforePurify,
                        onToggle = { controller.toggleComparison() },
                    )
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    text = if (modifiedCount == 0) idleHint else "改了 $modifiedCount 处",
                    style = Clear.type.caption,
                    color = if (modifiedCount > 0) c.accentInk else c.textSecondary,
                    maxLines = 1,
                )
            }
            Spacer(Modifier.height(6.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(frameShape)
                    .background(c.ground)
                    .border(1.dp, c.line, frameShape)
                    .padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                scope.content()
            }
        }
    }

    if (inCardFlow) {
        CardRow(divider) { body() }
    } else if (LocalInCard.current) {
        body()
    } else {
        val c = Clear.colors
        val shape = Clear.shapes.card
        Column(
            Modifier
                .padding(horizontal = LocalHorizontalGutter.current)
                .fillMaxWidth()
                .clip(shape)
                .background(c.surface)
                .lightCardHairline(shape, c.line, c.isDark),
        ) {
            CompositionLocalProvider(LocalInCard provides true, LocalHorizontalGutter provides 0.dp) {
                body()
            }
        }
    }
}

/** 净化前 / 净化后对比切换胶囊。 */
@Composable
fun PreviewDiffToggle(
    beforePurify: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Clear.colors
    val haptics = Clear.haptics
    val pill = Clear.shapes.pill
    Box(
        modifier = modifier
            .clip(pill)
            .background(if (beforePurify) c.warnSoft else c.accentSoft)
            .clickable(role = Role.Switch, onClickLabel = if (beforePurify) "切回净化后视图" else "预览净化前原貌") {
                haptics.perform(ClearHaptic.TICK)
                onToggle()
            }
            .padding(horizontal = 8.dp, vertical = 2.dp),
    ) {
        Text(
            text = if (beforePurify) "原貌" else "已净化",
            style = Clear.type.caption,
            fontWeight = FontWeight.Bold,
            color = if (beforePurify) c.onWarnSoft else c.accentInk,
            maxLines = 1,
        )
    }
}

/** 实物预览中的深色媒体舞台（播放器 / 图片预览 / 直播画面等）。 */
@Composable
fun LivePreviewScope.PreviewMediaStage(
    title: String,
    modifier: Modifier = Modifier,
    key: String = "media:$title",
    content: @Composable ColumnScope.() -> Unit = {},
) {
    val shape = Clear.shapes.rounded(10.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color(0xFF1A1B1E))
            .previewPulseRing(key, corner = 10.dp)
            .heightIn(min = 54.dp)
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(title, style = Clear.type.caption, color = Color(0xCCFFFFFF))
        content()
    }
}

/** 实物预览中的分组块（可整块隐藏或包含多个热点芯片）。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LivePreviewScope.PreviewSectionBox(
    title: String,
    key: String,
    modifier: Modifier = Modifier,
    hidden: Boolean = false,
    onToggleHide: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val c = Clear.colors
    val haptics = Clear.haptics
    val effectiveHidden = hidden && !showBeforePurify
    val shape = Clear.shapes.rounded(10.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (effectiveHidden) c.seg else c.surface)
            .border(1.dp, if (hidden && showBeforePurify) c.warn else c.line, shape)
            .previewPulseRing(key, corner = 10.dp)
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        if (title.isNotEmpty() || onToggleHide != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = Clear.type.caption,
                    fontWeight = FontWeight.Medium,
                    color = if (effectiveHidden) c.textDisabled else c.textSecondary,
                    textDecoration = if (effectiveHidden) TextDecoration.LineThrough else null,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (onToggleHide != null) {
                    Text(
                        text = when {
                            hidden && showBeforePurify -> "原存在（已配置隐藏）"
                            hidden -> "整块已隐藏 · 恢复"
                            else -> "整块隐藏"
                        },
                        style = Clear.type.caption,
                        color = if (hidden && showBeforePurify) c.onWarnSoft else c.accentInk,
                        modifier = Modifier
                            .clip(Clear.shapes.rounded(6.dp))
                            .clickable(role = Role.Switch) {
                                haptics.perform(if (!hidden) ClearHaptic.TOGGLE_ON else ClearHaptic.TOGGLE_OFF)
                                controller.pulse(key)
                                onToggleHide()
                            }
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                    )
                }
            }
        }
        if (!effectiveHidden) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier.padding(top = 4.dp),
            ) {
                content()
            }
        }
    }
}

/** 实物预览中的可交互图块芯片：支持点击切换、长按看详情、脉冲高亮与「净化前原貌」透视高亮。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LivePreviewScope.PreviewHotspotChip(
    hotspot: PreviewHotspot,
    modifier: Modifier = Modifier,
    onTap: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
) {
    val c = Clear.colors
    val haptics = Clear.haptics
    val overlay = hotspot.overlay
    val isContext = hotspot.effect == PreviewEffect.CONTEXT || !hotspot.tappable
    val revealedInBefore = showBeforePurify && hotspot.active && hotspot.effect == PreviewEffect.HIDE
    val struck = hotspot.active && hotspot.effect == PreviewEffect.HIDE && !showBeforePurify
    val added = hotspot.effect == PreviewEffect.ADD
    val valued = hotspot.effect == PreviewEffect.VALUE && hotspot.active

    val corner = if (overlay) 6.dp else 7.dp
    val shape = Clear.shapes.rounded(corner)

    val bg = when {
        isContext && overlay -> Color(0x1AFFFFFF)
        isContext -> c.muted
        revealedInBefore -> c.warnSoft
        overlay && struck -> Color(0x33FFFFFF)
        overlay -> Color(0x40FFFFFF)
        struck -> c.seg
        added && hotspot.active -> c.accentSoft
        valued && !overlay -> c.accentSoft
        else -> c.surface
    }
    val fg = when {
        isContext -> if (overlay) Color(0x99FFFFFF) else c.textSecondary
        revealedInBefore -> c.onWarnSoft
        overlay -> if (struck) Color(0x80FFFFFF) else Color.White
        struck || (added && !hotspot.active) -> c.textDisabled
        added || valued -> c.accentInk
        else -> c.text
    }
    val borderColor = when {
        isContext -> Color.Transparent
        revealedInBefore -> c.warn
        added && !hotspot.active -> c.chipBorder
        struck -> c.chipBorder
        overlay -> Color.Transparent
        else -> c.line
    }

    val dashedReveal = if (revealedInBefore) {
        Modifier.drawWithCache {
            val r = corner.toPx()
            val cr = CornerRadius(r, r)
            val stroke = Stroke(
                width = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 4f), 0f),
            )
            onDrawBehind {
                drawRoundRect(
                    color = c.warn,
                    cornerRadius = cr,
                    style = stroke,
                )
            }
        }
    } else {
        Modifier.border(1.dp, borderColor, shape)
    }

    Row(
        modifier = modifier
            .clip(shape)
            .background(bg)
            .then(dashedReveal)
            .previewPulseRing(hotspot.key, corner = corner)
            .then(
                if (!isContext && (onTap != null || onLongPress != null)) {
                    Modifier.combinedClickable(
                        role = Role.Checkbox,
                        onLongClick = {
                            haptics.perform(ClearHaptic.LONG_PRESS)
                            onLongPress?.invoke()
                        },
                        onClick = {
                            haptics.perform(if (!hotspot.active) ClearHaptic.TOGGLE_ON else ClearHaptic.TOGGLE_OFF)
                            controller.pulse(hotspot.key)
                            onTap?.invoke()
                        },
                    )
                } else {
                    Modifier
                },
            )
            .semantics {
                if (!isContext) {
                    stateDescription = when {
                        revealedInBefore -> "净化前可见（已配置隐藏）"
                        hotspot.active && hotspot.effect == PreviewEffect.HIDE -> "已隐藏"
                        hotspot.active -> "已开"
                        else -> "未改"
                    }
                }
            }
            .heightIn(min = if (overlay) 26.dp else 30.dp)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = if (added && !hotspot.active) "+ ${hotspot.label}" else hotspot.label,
            style = Clear.type.caption,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textDecoration = if (struck) TextDecoration.LineThrough else null,
        )
        if (struck) {
            Spacer(Modifier.width(4.dp))
            Text("✕", style = Clear.type.caption, color = if (overlay) Color(0xFFFFB4AB) else c.danger)
        } else if (revealedInBefore) {
            Spacer(Modifier.width(4.dp))
            Text("待去除", style = Clear.type.caption, fontWeight = FontWeight.Bold, color = c.onWarnSoft)
        }
        val markText = hotspot.mark
        if (hotspot.active && hotspot.effect == PreviewEffect.MARK && markText != null) {
            Spacer(Modifier.width(4.dp))
            Text(
                markText,
                style = Clear.type.caption,
                color = c.accentInk,
                modifier = Modifier
                    .clip(Clear.shapes.rounded(4.dp))
                    .background(c.accentSoft)
                    .padding(horizontal = 4.dp),
            )
        } else if (!hotspot.active && hotspot.effect == PreviewEffect.MARK && markText != null && hotspot.hintWhenOff) {
            Text(
                " · $markText",
                style = Clear.type.caption,
                color = if (overlay) Color(0x80FFFFFF) else c.textDisabled,
                maxLines = 1,
            )
        }
    }
}

/** 预览卡底部的图例说明行。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PreviewLegendRow(items: List<Pair<String, Color>>, modifier: Modifier = Modifier) {
    if (items.isEmpty()) return
    FlowRow(
        modifier = modifier.fillMaxWidth().padding(top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items.forEach { (label, dotColor) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(Modifier.width(7.dp).height(7.dp).clip(Clear.shapes.pill).background(dotColor))
                Text(label, style = Clear.type.caption, color = Clear.colors.textTertiary)
            }
        }
    }
}

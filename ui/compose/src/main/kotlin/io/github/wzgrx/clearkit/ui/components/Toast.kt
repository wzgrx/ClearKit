package io.github.wzgrx.clearkit.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.wzgrx.clearkit.ui.icons.ClearIcons
import io.github.wzgrx.clearkit.ui.motion.ClearHaptic
import io.github.wzgrx.clearkit.ui.theme.Clear
import io.github.wzgrx.clearkit.ui.theme.PageGutter
import kotlinx.coroutines.delay

/** 一条页面级悬浮提示的数据载荷。 */
@Immutable
data class ClearToastItem(
    val id: Long,
    val message: String,
    val detail: String? = null,
    val tone: Tone = Tone.INFO,
    val actionLabel: String? = null,
    val durationMs: Long = 3200L,
    val onAction: (() -> Unit)? = null,
)

/**
 * 页面级悬浮提示队列状态（纯 Kotlin 状态机，可 JVM 单测）：
 * - 相邻重复文案自动去重（刷新定时不叠加）；
 * - 最多排队展示，支持单条替换、撤销动作或按文案精准撤回。
 */
@Stable
class ClearToastState {
    private var nextId = 1L
    private val queue = ArrayDeque<ClearToastItem>()

    var current by mutableStateOf<ClearToastItem?>(null)
        private set

    val pendingCount: Int get() = queue.size

    fun show(
        message: String,
        detail: String? = null,
        tone: Tone = Tone.INFO,
        actionLabel: String? = null,
        durationMs: Long = if (actionLabel != null) 4500L else 3200L,
        replaceCurrent: Boolean = false,
        onAction: (() -> Unit)? = null,
    ): Long {
        val active = current
        if (!replaceCurrent && active != null && active.message == message && active.detail == detail && active.actionLabel == actionLabel) {
            return active.id
        }
        val item = ClearToastItem(
            id = nextId++,
            message = message,
            detail = detail,
            tone = tone,
            actionLabel = actionLabel,
            durationMs = durationMs.coerceAtLeast(800L),
            onAction = onAction,
        )
        if (replaceCurrent || active == null) {
            current = item
        } else {
            if (queue.lastOrNull()?.let { it.message == message && it.detail == detail } != true) {
                queue.addLast(item)
            }
        }
        return item.id
    }

    fun dismiss(id: Long? = null) {
        val active = current ?: return
        if (id != null && active.id != id) {
            queue.removeAll { it.id == id }
            return
        }
        current = if (queue.isEmpty()) null else queue.removeFirst()
    }

    fun dismissIfMessage(message: String) {
        queue.removeAll { it.message == message }
        if (current?.message == message) {
            dismiss(current?.id)
        }
    }

    fun clear() {
        queue.clear()
        current = null
    }
}

val LocalClearToast = staticCompositionLocalOf<ClearToastState?> { null }

@Composable
fun rememberClearToastState(): ClearToastState = remember { ClearToastState() }

/**
 * 悬浮提示宿主：自动挂在页面底部（让开底栏与系统导航条），按住提示时暂停自动消失，松手后延续显示。
 */
@Composable
fun ClearToastHost(
    state: ClearToastState,
    modifier: Modifier = Modifier,
    bottomPadding: Dp = 16.dp,
) {
    val item = state.current
    var holding by remember(item?.id) { mutableStateOf(false) }

    LaunchedEffect(item?.id, holding) {
        val current = item ?: return@LaunchedEffect
        if (holding) return@LaunchedEffect
        delay(current.durationMs)
        state.dismiss(current.id)
    }

    val reduce = Clear.reduceMotion
    Box(
        modifier = modifier
            .fillMaxWidth()
            .imePadding()
            .padding(horizontal = PageGutter)
            .padding(bottom = bottomPadding),
        contentAlignment = Alignment.BottomCenter,
    ) {
        AnimatedVisibility(
            visible = item != null,
            enter = if (reduce) fadeIn() else fadeIn() + slideInVertically { it / 2 },
            exit = if (reduce) fadeOut() else fadeOut() + slideOutVertically { it / 2 },
        ) {
            item?.let { toast ->
                FloatingUndoBar(
                    message = toast.message,
                    detail = toast.detail,
                    tone = toast.tone,
                    actionLabel = toast.actionLabel,
                    onAction = {
                        toast.onAction?.invoke()
                        state.dismiss(toast.id)
                    },
                    modifier = Modifier.pointerInput(toast.id) {
                        detectTapGestures(
                            onPress = {
                                holding = true
                                tryAwaitRelease()
                                holding = false
                            },
                        )
                    },
                )
            }
        }
    }
}

/** 独立可复用的浮动提示 / 撤销胶囊条。 */
@Composable
fun FloatingUndoBar(
    message: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
    tone: Tone = Tone.INFO,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val c = Clear.colors
    val haptics = Clear.haptics
    val shape = Clear.shapes.small
    val (bg, fg, accent) = when (tone) {
        Tone.INFO -> Triple(c.inverseSurface, c.onInverseSurface, c.inverseAccent)
        Tone.OK -> Triple(c.okSoft, c.onOkSoft, c.ok)
        Tone.WARN -> Triple(c.warnSoft, c.onWarnSoft, c.warn)
        Tone.DANGER -> Triple(c.dangerSoft, c.onDangerSoft, c.danger)
    }
    val icon = when (tone) {
        Tone.OK -> ClearIcons.Check
        Tone.WARN -> ClearIcons.Alert
        Tone.DANGER -> ClearIcons.Alert
        Tone.INFO -> ClearIcons.Info
    }
    Row(
        modifier = modifier
            .widthIn(max = 460.dp)
            .fillMaxWidth()
            .clip(shape)
            .background(bg)
            .border(0.5.dp, c.line.copy(alpha = 0.4f), shape)
            .padding(start = 14.dp, end = if (actionLabel != null) 10.dp else 14.dp, top = 11.dp, bottom = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, contentDescription = null, tint = if (tone == Tone.INFO) accent else fg, modifier = Modifier.size(18.dp))
        Column(Modifier.weight(1f)) {
            Text(message, style = Clear.type.body, fontWeight = FontWeight.SemiBold, color = fg, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!detail.isNullOrEmpty()) {
                Text(detail, style = Clear.type.caption, color = fg.copy(alpha = 0.78f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (actionLabel != null && onAction != null) {
            Box(
                Modifier
                    .heightIn(min = 36.dp)
                    .clip(Clear.shapes.pill)
                    .background(fg.copy(alpha = 0.14f))
                    .clickable(role = Role.Button) {
                        haptics.perform(ClearHaptic.CONFIRM)
                        onAction()
                    }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(actionLabel, style = Clear.type.label, fontWeight = FontWeight.Bold, color = if (tone == Tone.INFO) accent else fg, maxLines = 1)
            }
        }
    }
}

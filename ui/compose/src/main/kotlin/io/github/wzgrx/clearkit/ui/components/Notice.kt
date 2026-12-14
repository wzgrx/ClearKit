package io.github.wzgrx.clearkit.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.wzgrx.clearkit.ui.icons.ClearIcons
import io.github.wzgrx.clearkit.ui.theme.Clear
import io.github.wzgrx.clearkit.ui.theme.CompactTouchTarget
import io.github.wzgrx.clearkit.ui.theme.Space

/**
 * 提示条：按语气上色的圆角块，说明当前状态或下一步；可带一个动作。
 * [title] 有值时是“粗体一句 + 下面说明”的两行式（规范 v1 的提示条），否则一行。
 * v2.2.0 读取 [LocalHorizontalGutter] 彻底消除 `ClearSheet(cardWrap = false)` / `Card` 内 32dp 双倍边距，
 * 并将 `Tone.OK` 统一为语义绿 `okSoft` / `onOkSoft`；
 * v2.6.0 补齐无障碍语气语义与 `LiveRegionMode`、44dp 舒适按钮热区、大字自动换行以及 `CardFlow` 首尾圆角参与。
 */
@Composable
fun Notice(text: String, tone: Tone = Tone.INFO, action: String? = null, title: String? = null, onAction: (() -> Unit)? = null) {
    // 分组标题下面紧跟的提示放进那张卡片里；其它地方按容器水平边距排布
    val nested = LocalInCard.current
    val gutter = LocalHorizontalGutter.current
    if (nested) {
        NoticeBody(text, tone, action, title, onAction, Modifier.padding(vertical = 6.dp))
        return
    }
    val flow = LocalCardFlow.current
    val rev = flow.structureVersion
    val rowState = remember(flow) { CardFlowRowState(initialDivider = true, enteredAfterSeal = flow.isPassSealed(rev)) }
    val inCard = remember(flow, rev) { flow.open }
    if (inCard) {
        val top = remember(flow, rev) { flow.nextTop(divider = true, version = rev) }
        SideEffect {
            rowState.commitSideEffect(flow, rev, divider = true)
        }
        DisposableEffect(flow) {
            onDispose { flow.invalidateStructure() }
        }
        CardSegment(top = top, bottom = false) {
            Box(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) { NoticeBody(text, tone, action, title, onAction) }
        }
        return
    }
    NoticeBody(text, tone, action, title, onAction, Modifier.padding(horizontal = gutter).padding(bottom = Space.card))
}

@Composable
private fun NoticeBody(text: String, tone: Tone, action: String?, title: String?, onAction: (() -> Unit)?, modifier: Modifier = Modifier) {
    val c = Clear.colors
    val fontScale = LocalDensity.current.fontScale
    val (bg, fg, strong) = when (tone) {
        Tone.INFO -> Triple(c.muted, c.textSecondary, c.accent)
        Tone.OK -> Triple(c.okSoft, c.onOkSoft, c.ok)
        Tone.WARN -> Triple(c.warnSoft, c.onWarnSoft, c.warn)
        Tone.DANGER -> Triple(c.dangerSoft, c.onDangerSoft, c.danger)
    }
    val toneLabel = when (tone) {
        Tone.INFO -> "提示"
        Tone.OK -> "正常"
        Tone.WARN -> "警告"
        Tone.DANGER -> "危险"
    }
    val onStrong = when (tone) {
        Tone.WARN -> c.onWarn
        Tone.DANGER -> c.onDanger
        Tone.OK -> c.onOk
        Tone.INFO -> c.onAccent
    }
    val icon = when (tone) {
        Tone.WARN -> ClearIcons.Restart.takeIf {
            text.contains("重启") || text.contains("重开") || text.contains("重啟") || text.contains("重開")
        } ?: ClearIcons.Alert
        Tone.DANGER -> ClearIcons.Alert
        Tone.OK -> ClearIcons.Check
        Tone.INFO -> ClearIcons.Info
    }
    val hasAction = action != null && onAction != null
    val stackAction = hasAction && (fontScale >= 1.5f || action.length > 6)

    val containerMod = modifier
        .fillMaxWidth()
        .clip(Clear.shapes.small)
        .background(bg)
        .heightIn(min = 52.dp)
        .semantics(mergeDescendants = false) {
            stateDescription = toneLabel
            if (tone == Tone.WARN || tone == Tone.DANGER) {
                liveRegion = LiveRegionMode.Polite
            }
        }
        .padding(start = 14.dp, end = if (hasAction && !stackAction) 8.dp else 14.dp, top = 6.dp, bottom = 6.dp)

    if (stackAction) {
        Column(containerMod, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                    if (title != null) Text(title, style = Clear.type.body, fontWeight = FontWeight.Bold, color = fg)
                    Text(text, style = if (title != null) Clear.type.caption else Clear.type.body, color = fg)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                PillButton(
                    text = action,
                    onClick = onAction,
                    style = PillStyle.Custom(strong, onStrong),
                    height = CompactTouchTarget,
                )
            }
            Spacer(Modifier.height(2.dp))
        }
        return
    }

    Row(
        containerMod,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            if (title != null) Text(title, style = Clear.type.body, fontWeight = FontWeight.Bold, color = fg)
            Text(text, style = if (title != null) Clear.type.caption else Clear.type.body, color = fg)
        }
        if (action != null && onAction != null) {
            Spacer(Modifier.width(8.dp))
            PillButton(
                text = action,
                onClick = onAction,
                modifier = Modifier.widthIn(max = 156.dp),
                style = PillStyle.Custom(strong, onStrong),
                height = CompactTouchTarget,
            )
        }
    }
}

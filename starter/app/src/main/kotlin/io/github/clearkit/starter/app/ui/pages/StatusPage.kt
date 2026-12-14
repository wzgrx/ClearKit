package io.github.clearkit.starter.app.ui.pages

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.clearkit.starter.app.ModuleApp
import io.github.clearkit.starter.app.data.HostControl
import io.github.clearkit.starter.app.ui.PageScaffold
import io.github.clearkit.starter.model.HostBuild
import io.github.clearkit.starter.model.bridge.FeatureStatus
import io.github.clearkit.starter.model.bridge.FeatureStatus.State
import io.github.clearkit.starter.model.settings.Settings
import io.github.wzgrx.clearkit.ui.components.CardRow
import io.github.wzgrx.clearkit.ui.components.CloseCard
import io.github.wzgrx.clearkit.ui.components.FilterPills
import io.github.wzgrx.clearkit.ui.components.IconButton
import io.github.wzgrx.clearkit.ui.components.MetricTile
import io.github.wzgrx.clearkit.ui.components.NavRow
import io.github.wzgrx.clearkit.ui.components.Notice
import io.github.wzgrx.clearkit.ui.components.SectionLabel
import io.github.wzgrx.clearkit.ui.components.Segmented
import io.github.wzgrx.clearkit.ui.components.SwitchRow
import io.github.wzgrx.clearkit.ui.components.Text
import io.github.wzgrx.clearkit.ui.components.Tone
import io.github.wzgrx.clearkit.ui.icons.ClearIcons
import io.github.wzgrx.clearkit.ui.shell.LocalNavigator
import io.github.wzgrx.clearkit.ui.theme.CardPadding
import io.github.wzgrx.clearkit.ui.theme.Clear
import io.github.wzgrx.clearkit.ui.theme.PageGutter
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val STATUS_TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("M月d日 HH:mm", Locale.CHINA)

private val STATE_ORDER = listOf(
    State.FAILED,
    State.CRASH_DISABLED,
    State.RESTART_PENDING,
    State.ACTIVE,
    State.OBSERVING,
    State.SAFE_MODE_OFF,
    State.UNAVAILABLE,
    State.OFF,
)

private fun isActiveGroup(state: State): Boolean = state == State.ACTIVE || state == State.RESTART_PENDING
private fun isSkippedGroup(state: State): Boolean = state == State.UNAVAILABLE || state == State.SAFE_MODE_OFF || state == State.OBSERVING
private fun isFailedGroup(state: State): Boolean = state == State.FAILED || state == State.CRASH_DISABLED
private fun isOffGroup(state: State): Boolean = state == State.OFF

@Composable
private fun stateLabel(s: State): Pair<String, Color> {
    val c = Clear.colors
    return when (s) {
        State.ACTIVE -> "生效" to c.ok
        State.OFF -> "未开" to c.textSecondary
        State.OBSERVING -> "观察中" to c.warn
        State.SAFE_MODE_OFF -> "安全模式暂停" to c.warn
        State.UNAVAILABLE -> "跳过" to c.textSecondary
        State.FAILED -> "出错" to c.danger
        State.CRASH_DISABLED -> "崩溃后停用" to c.danger
        State.RESTART_PENDING -> "重开后生效" to c.warn
    }
}

/** 功能运行情况：按客户端包名记忆选中项，筛选计数与列表展示使用完全一致的谓词。 */
@Composable
fun StatusPage() {
    val app = ModuleApp.instance
    val nav = LocalNavigator.current
    val all by collect(app.status.all)
    val hosts = all.toSortedMap().entries.toList()
    var selectedPkg by rememberSaveable { mutableStateOf<String?>(null) }
    var filter by rememberSaveable { mutableIntStateOf(0) }
    val selectedIndex = hosts.indexOfFirst { it.key == selectedPkg }.let { if (it >= 0) it else 0 }
    val current = hosts.getOrNull(selectedIndex)?.value
    val at = current?.let { STATUS_TIME_FMT.format(Instant.ofEpochMilli(it.reportedAt).atZone(ZoneId.systemDefault())) }
    PageScaffold(
        "功能运行情况",
        at?.let { "上次报告 $it · 模块 ${current.moduleVersion}" } ?: "【宿主】里各功能是否生效",
        actions = { IconButton(ClearIcons.Doc, "诊断中心", { nav.open("diagnostics") }) },
    ) {
        if (hosts.isEmpty()) {
            Notice("还没收到【宿主】的报告。启用模块后打开一次【宿主】，这里就会显示各功能的状态。")
        } else {
            if (hosts.size > 1) {
                Segmented(
                    hosts.map { (pkg, s) -> "${HostBuild.channelOf(pkg)?.label ?: pkg} ${s.hostVersionName}" },
                    selectedIndex,
                    Modifier.padding(bottom = 12.dp),
                ) { idx ->
                    selectedPkg = hosts.getOrNull(idx)?.key
                    filter = 0
                }
            }
            val features = current?.features.orEmpty()
            val pending = features.filter { it.state == State.RESTART_PENDING }
            if (pending.isNotEmpty()) {
                val context = LocalContext.current
                val scope = rememberCoroutineScope()
                Notice(
                    "重开【宿主】后 ${pending.size} 项生效：" + pending.take(5).joinToString("、") { it.title } + if (pending.size > 5) " 等" else "",
                    Tone.WARN,
                    "立即重开",
                ) {
                    val restartAt = System.currentTimeMillis()
                    current?.hostPackage?.let { pkg ->
                        scope.launch {
                            if (HostControl.restart(context, pkg)) app.settings.clearPendingRestartBefore(restartAt)
                        }
                    }
                }
            }
            val ok = features.count { isActiveGroup(it.state) }
            val bad = features.count { isFailedGroup(it.state) }
            val skipped = features.count { isSkippedGroup(it.state) }
            val off = features.count { isOffGroup(it.state) }
            CloseCard()
            Row(Modifier.padding(horizontal = PageGutter).padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetricTile(label = "生效", value = "$ok", valueColor = Clear.colors.ok, modifier = Modifier.weight(1f))
                MetricTile(label = "失败", value = "$bad", valueColor = if (bad > 0) Clear.colors.danger else Clear.colors.text, modifier = Modifier.weight(1f))
                MetricTile(label = "跳过", value = "$skipped", valueColor = Clear.colors.text, modifier = Modifier.weight(1f))
            }
            FilterPills(listOf("全部 ${features.size}", "生效 $ok", "跳过 $skipped", "失败 $bad", "未开 $off"), filter) { filter = it }
            Spacer(Modifier.height(8.dp))
            val shown = features.filter { f ->
                when (filter) {
                    1 -> isActiveGroup(f.state)
                    2 -> isSkippedGroup(f.state)
                    3 -> isFailedGroup(f.state)
                    4 -> isOffGroup(f.state)
                    else -> true
                }
            }.sortedBy { f -> STATE_ORDER.indexOf(f.state) }
            key(current?.hostPackage, filter, shown.size) {
                if (shown.isEmpty()) Notice("这一类没有功能")
                shown.forEachIndexed { i, f -> FeatureRow(f, divider = i < shown.lastIndex) }
            }
        }
        SectionLabel("崩溃保护")
        SwitchRow(Settings.Module.autoDisableCrashing.title, Settings.Module.autoDisableCrashing.summary, boolSetting(Settings.Module.autoDisableCrashing)) {
            app.settings.set(Settings.Module.autoDisableCrashing, it)
        }
        NavRow("重新启用崩溃停用的功能", "清掉崩溃记录，下次打开【宿主】再试", "重新启用", divider = false) {
            app.settings.update(Settings.Module.crashResetToken) { it + 1 }
        }
    }
}

@Composable
private fun FeatureRow(f: FeatureStatus, divider: Boolean) {
    val (label, color) = stateLabel(f.state)
    CardRow(divider) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = CardPadding, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(color))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(f.title, style = Clear.type.item, color = Clear.colors.text)
                if (!f.detail.isNullOrBlank()) Text(f.detail.orEmpty(), style = Clear.type.caption, color = Clear.colors.textSecondary)
            }
            Spacer(Modifier.width(8.dp))
            Text(label, style = Clear.type.caption, fontWeight = FontWeight.Medium, color = color)
        }
    }
}

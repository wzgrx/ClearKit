package io.github.clearkit.starter.app.ui.pages

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.clearkit.starter.BuildConfig
import io.github.clearkit.starter.app.ModuleApp
import io.github.clearkit.starter.app.data.ChangeJournal
import io.github.clearkit.starter.app.data.HostControl
import io.github.clearkit.starter.app.data.ModuleService
import io.github.clearkit.starter.app.ui.PageScaffold
import io.github.clearkit.starter.model.Impact
import io.github.clearkit.starter.model.bridge.FeatureStatus
import io.github.clearkit.starter.model.bridge.RuntimeStatus
import io.github.clearkit.starter.model.config.ConfigDocument
import io.github.clearkit.starter.model.settings.BoolSetting
import io.github.clearkit.starter.model.settings.ConfigScope
import io.github.clearkit.starter.model.settings.FeatureCatalog
import io.github.clearkit.starter.model.settings.Settings
import io.github.wzgrx.clearkit.ui.components.BlockHeading
import io.github.wzgrx.clearkit.ui.components.ClearProblemHeroCard
import io.github.wzgrx.clearkit.ui.components.CloseCard
import io.github.wzgrx.clearkit.ui.components.EmptyState
import io.github.wzgrx.clearkit.ui.components.HeroCard
import io.github.wzgrx.clearkit.ui.components.HeroNumber
import io.github.wzgrx.clearkit.ui.components.IconButton
import io.github.wzgrx.clearkit.ui.components.ListRow
import io.github.wzgrx.clearkit.ui.components.LocalClearToast
import io.github.wzgrx.clearkit.ui.components.Notice
import io.github.wzgrx.clearkit.ui.components.SectionLabel
import io.github.wzgrx.clearkit.ui.components.Text
import io.github.wzgrx.clearkit.ui.components.TileGrid
import io.github.wzgrx.clearkit.ui.components.ToggleTile
import io.github.wzgrx.clearkit.ui.components.Tone
import io.github.wzgrx.clearkit.ui.components.UndoRow
import io.github.wzgrx.clearkit.ui.components.ValueRow
import io.github.wzgrx.clearkit.ui.icons.ClearIcons
import io.github.wzgrx.clearkit.ui.shell.LocalNavigator
import io.github.wzgrx.clearkit.ui.theme.Clear
import io.github.wzgrx.clearkit.ui.theme.ClearHue
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.WeekFields

/** 首页：模块状态和这周的效果、待重开、常用开关、最近改动（全量委托 ClearKit v2.6 组件）。 */
@Composable
fun HomePage() {
    val app = ModuleApp.instance
    val nav = LocalNavigator.current
    val pending by collect(app.settings.pendingRestart)
    val values by collect(app.settings.values)
    val changes by collect(app.journal.changes)
    val module by collect(ModuleService.state)
    val reports by collect(app.status.all)
    val subtitle = BuildConfig.VERSION_NAME + when {
        module is ModuleService.State.Active -> " · 模块已启用"
        module == ModuleService.State.Connecting -> " · 正在连接"
        patchedRecently(reports.values) -> " · 免根权限模式"
        else -> " · 模块未启用"
    }
    PageScaffold(
        "【模块】",
        subtitle,
        back = false,
        actions = { IconButton(ClearIcons.Search, "搜索设置", { nav.open("search") }, filled = true) },
    ) {
        StatusHero()
        if (pending.isNotEmpty()) RestartNotice()
        Heading("常用开关", "编辑") { nav.open("quick") }
        QuickToggles(values)
        val recent = changes.take(3)
        if (recent.isNotEmpty()) {
            Heading("最近改动", "全部") { nav.open("changes") }
            key(recent) { recent.forEachIndexed { i, c -> ChangeRow(c, divider = i < recent.lastIndex) } }
        }
    }
}

/** 免 Root 加载（LSPatch / NPatch 修补的【宿主】）。 */
fun patchedRecently(reports: Collection<RuntimeStatus>): Boolean =
    reports.any { !it.remoteSettings && System.currentTimeMillis() - it.reportedAt < 3 * 86_400_000L }

/** 卡片外的区块标题：直接委托 `BlockHeading`。 */
@Composable
fun Heading(text: String, action: String? = null, onAction: (() -> Unit)? = null) {
    BlockHeading(text = text, action = action, onAction = onAction)
}

private data class Week(val hidden: Long)

/** 年 × 100 + ISO 周数。 */
internal fun weekId(millis: Long = System.currentTimeMillis()): Int {
    val d = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()
    val wf = WeekFields.ISO
    return d.get(wf.weekBasedYear()) * 100 + d.get(wf.weekOfWeekBasedYear())
}

private fun week(totals: Map<String, Long>): Week {
    val p = "w${weekId(System.currentTimeMillis())}."
    return Week(totals["$p${Impact.CARD}"] ?: 0L)
}

/** 首页状态卡：按当前已安装客户端及匹配版本号过滤报告，杜绝卸载或升级后残留过期异常提示。 */
@Composable
private fun StatusHero() {
    val app = ModuleApp.instance
    val nav = LocalNavigator.current
    val c = Clear.colors
    val module by collect(ModuleService.state)
    val hosts by collect(app.hostAdapter.statuses)
    val reports by collect(app.status.all)
    val stats by collect(app.stats.stats)
    val values by collect(app.settings.values)
    val installed = hosts.values.filter { it.installed }
    val activeReports = installed.mapNotNull { h ->
        reports[h.packageName]?.takeIf { it.hostVersionCode == h.versionCode }
    }
    val pendingRestart = activeReports.firstOrNull { it.report?.restart?.isNotEmpty() == true }
    val safe = (values[Settings.Module.safeMode.key] as? Boolean) == true || activeReports.any { it.safeMode }
    val failed = activeReports.flatMap { r -> r.features.filter { it.state == FeatureStatus.State.FAILED || it.state == FeatureStatus.State.CRASH_DISABLED } }
    CloseCard()
    val patched = module is ModuleService.State.NotActive && patchedRecently(reports.values)
    when {
        module is ModuleService.State.NotActive && !patched -> ClearProblemHeroCard(
            tone = Tone.INFO,
            label = "模块没有启用",
            title = "在 LSPosed 里启用后才会生效",
            body = "勾选【宿主】，然后重开【宿主】。没有根权限时可以用 LSPatch / NPatch 修补【宿主】并加载本模块，打开一次后这里会显示免根权限模式。",
            action = "怎么启用",
            onAction = { nav.open("status") },
        )
        module is ModuleService.State.Connecting -> ClearProblemHeroCard(
            tone = Tone.INFO,
            label = "正在连接",
            title = "正在等 LSPosed 送来模块服务",
            body = "一般一两秒；一直这样就重开一次【模块】。",
        )
        installed.isEmpty() -> ClearProblemHeroCard(
            tone = Tone.INFO,
            label = "没有找到【宿主】",
            title = "装好【宿主】后回到这里",
            body = "安装【宿主】客户端后，模块会自动识别版本并完成适配。",
        )
        safe -> ClearProblemHeroCard(
            tone = Tone.DANGER,
            label = "安全模式",
            title = "只保留净化类功能，其它已暂停",
            body = "排查完问题后在“模块设置”里关掉安全模式。",
            action = "模块设置",
            onAction = { nav.open("module") },
        )
        installed.any { !it.ready } -> ClearProblemHeroCard(
            tone = Tone.WARN,
            label = "需要适配",
            title = installed.filter { !it.ready }.joinToString("、") { "${it.channel?.label ?: it.packageName} ${it.versionName}" } + " 还没适配好",
            body = "打开一次【宿主】会自动适配；也可以在这里手动开始。",
            action = "去适配",
            onAction = { nav.open("adapt") },
        )
        pendingRestart != null -> {
            val names = pendingRestart.report?.restart.orEmpty()
            val context = LocalContext.current
            val scope = rememberCoroutineScope()
            ClearProblemHeroCard(
                tone = Tone.WARN,
                label = "待重开",
                title = "重开【宿主】后 ${names.size} 项生效",
                body = names.take(4).joinToString("、") + if (names.size > 4) " 等" else "",
                action = "立即重开",
                onAction = {
                    val restartAt = System.currentTimeMillis()
                    scope.launch {
                        if (HostControl.restart(context, pendingRestart.hostPackage)) {
                            app.settings.clearPendingRestartBefore(restartAt)
                        }
                    }
                },
            )
        }
        activeReports.any { it.report?.unavailable?.isNotEmpty() == true } -> {
            val issues = activeReports.flatMap { it.report?.unavailable.orEmpty() }
            ClearProblemHeroCard(
                tone = Tone.WARN,
                label = "这一版有功能用不了",
                title = "${issues.size} 项用不了，其余正常",
                body = issues.take(3).joinToString("、") { it.title } + if (issues.size > 3) " 等" else "",
                action = "看是哪些",
                onAction = { nav.open("adapt") },
            )
        }
        failed.isNotEmpty() -> ClearProblemHeroCard(
            tone = Tone.WARN,
            label = "部分功能没生效",
            title = "${failed.size} 项没生效，其余正常",
            body = failed.take(3).joinToString("、") { it.title } + if (failed.size > 3) " 等" else "",
            action = "看是哪些",
            onAction = { nav.open("status") },
        )
        else -> {
            val w = week(stats?.totals.orEmpty())
            HeroCard(status = "一切正常", action = "诊断", onAction = { nav.open("status") }) {
                if (w.hidden > 0L) {
                    HeroNumber("这周帮你挡下", "%,d".format(w.hidden), "条广告和不想看的内容")
                } else {
                    val active = activeReports.sumOf { r -> r.features.count { it.state == FeatureStatus.State.ACTIVE } }
                    if (activeReports.isEmpty()) {
                        Text("模块已就绪", style = Clear.type.title, color = c.onHero)
                        Text("打开一次【宿主】，这里会显示生效的功能，用一阵后还会显示这周帮你挡下了多少", style = Clear.type.caption, color = c.onHeroSecondary)
                    } else {
                        HeroNumber(null, "$active", "项功能正在生效")
                        Text("用一阵【宿主】后，这里会显示这周帮你挡下了多少", style = Clear.type.caption, color = c.onHeroSecondary)
                    }
                }
                Row(Modifier.padding(end = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    installed.forEach { h ->
                        val r = reports[h.packageName]?.takeIf { it.hostVersionCode == h.versionCode }
                        val n = r?.features?.count { it.state == FeatureStatus.State.ACTIVE }
                        Column(
                            Modifier
                                .weight(1f)
                                .clip(Clear.shapes.field)
                                .background(c.onHero.copy(alpha = if (c.isDark) 0.08f else 0.14f))
                                .clickable(role = Role.Button) { nav.open("adapt") }
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                        ) {
                            Text("${h.channel?.label ?: h.packageName} ${h.versionName}", style = Clear.type.caption, color = c.onHeroSecondary, maxLines = 1)
                            Text(if (n != null) "$n 项生效" else "已适配", style = Clear.type.body, fontWeight = FontWeight.Medium, color = c.onHero)
                        }
                    }
                }
            }
        }
    }
}

/** 常用开关：直接委托 ClearKit `TileGrid` + `ToggleTile`。 */
@Composable
private fun QuickToggles(values: Map<String, Any?>) {
    val app = ModuleApp.instance
    @Suppress("UNCHECKED_CAST")
    val keys = (values[Settings.Module.quickToggles.key] as? Set<String>) ?: Settings.Module.quickToggles.default
    val items = Settings.all.filter { it.key in keys }.filterIsInstance<BoolSetting>()
    if (items.isEmpty()) {
        Notice("还没有常用开关，点“编辑”挑几个放在这里", Tone.INFO)
        return
    }
    TileGrid(items = items, columns = 2) { s, mod ->
        val on = (values[s.key] as? Boolean) ?: s.default
        ToggleTile(
            icon = ClearIcons.Gear,
            hue = if (on) ClearHue.TEAL else ClearHue.GRAY,
            title = s.title,
            subtitle = if (on) "已开启" else "已关闭",
            checked = on,
            modifier = mod,
            onClick = { app.settings.set(s, !on) },
        )
    }
}

/** 一条改动的说明（含分层前缀，便于识别改动属于哪一层）。 */
fun describeChange(ch: ChangeJournal.Change): String {
    val s = Settings.byKey(ch.key) ?: return ch.key
    val layerPrefix = ch.layer?.let { "[${ConfigScope.label(it)}] " }.orEmpty()
    val body = when {
        s is BoolSetting -> (if (ch.after == true) "打开 · " else "关闭 · ") + s.title
        ch.after is Set<*> || ch.before is Set<*> -> {
            val a = (ch.after as? Set<*>)?.size ?: 0
            val b = (ch.before as? Set<*>)?.size ?: 0
            s.title + if (a >= b) " +${a - b}" else " −${b - a}"
        }
        ch.after == null -> "恢复默认 · ${s.title}"
        else -> "${s.title} → ${ConfigDocument.describe(s, ch.after).take(16)}"
    }
    return layerPrefix + body
}

/** 相对时间：刚刚、N 分钟前、今天 21:40、10月18日。 */
fun relativeTime(at: Long, now: Long = System.currentTimeMillis()): String {
    val d = now - at
    if (d < 60_000) return "刚刚"
    if (d < 3_600_000) return "${d / 60_000} 分钟前"
    val z = ZoneId.systemDefault()
    val t = Instant.ofEpochMilli(at).atZone(z)
    val today = Instant.ofEpochMilli(now).atZone(z).toLocalDate()
    return when (t.toLocalDate()) {
        today -> "今天 %02d:%02d".format(t.hour, t.minute)
        today.minusDays(1) -> "昨天 %02d:%02d".format(t.hour, t.minute)
        else -> "${t.monthValue}月${t.dayOfMonth}日"
    }
}

/** 最近改动的一行：直接委托 `UndoRow`；旧版缺层信息的历史条不提供误撤销，已覆盖条目给出轻提示。 */
@Composable
fun ChangeRow(ch: ChangeJournal.Change, divider: Boolean) {
    val app = ModuleApp.instance
    val toast = LocalClearToast.current
    val context = LocalContext.current
    if (!ch.canUndo) {
        ValueRow(describeChange(ch), "旧版记录不含分层信息，仅展示", relativeTime(ch.at), divider = divider)
        return
    }
    UndoRow(
        title = describeChange(ch),
        time = relativeTime(ch.at),
        divider = divider,
        onUndo = {
            val ok = app.journal.undo(ch, app.settings)
            if (!ok) {
                val msg = "这项设置已被后续改动覆盖，无法撤销"
                toast?.show(msg, tone = Tone.WARN) ?: Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            }
        },
    )
}

/** 全部最近改动。 */
@Composable
fun ChangesPage() {
    val app = ModuleApp.instance
    val changes by collect(app.journal.changes)
    PageScaffold("最近改动", "最多保留 ${ChangeJournal.KEEP} 条；撤销会把原层的这一项改回去") {
        if (changes.isEmpty()) EmptyState("还没有改动", "在【模块】或【宿主】里改过的设置会记在这里")
        key(changes) { changes.forEachIndexed { i, c -> ChangeRow(c, divider = i < changes.lastIndex) } }
    }
}

/** 编辑常用开关：从全部开关里挑，最多 8 个（带完整 Checkbox 勾选状态语义）。 */
@Composable
fun QuickEditPage() {
    val app = ModuleApp.instance
    val values by collect(app.settings.values)
    @Suppress("UNCHECKED_CAST")
    val keys = (values[Settings.Module.quickToggles.key] as? Set<String>) ?: Settings.Module.quickToggles.default
    PageScaffold("编辑常用开关", "已选 ${keys.size} / 8，按设置顺序排在首页") {
        FeatureCatalog.pages.forEach { page ->
            val bools = page.group.all.filterIsInstance<BoolSetting>()
            if (bools.isEmpty()) return@forEach
            SectionLabel(page.title)
            bools.forEachIndexed { i, s ->
                val chosen = s.key in keys
                ListRow(
                    title = s.title,
                    summary = s.summary,
                    divider = i < bools.lastIndex,
                    enabled = chosen || keys.size < 8,
                    onClick = { app.settings.update(Settings.Module.quickToggles) { if (s.key in it) it - s.key else it + s.key } },
                    role = Role.Checkbox,
                    toggleableState = if (chosen) ToggleableState.On else ToggleableState.Off,
                ) {
                    if (chosen) Icon(ClearIcons.Check, contentDescription = null, tint = Clear.colors.accent, modifier = Modifier.size(22.dp))
                }
            }
        }
    }
}

/** 改了要重启【宿主】才生效的设置时的提示条。 */
@Composable
fun RestartNotice() {
    val app = ModuleApp.instance
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val toast = LocalClearToast.current
    val pending by collect(app.settings.pendingRestart)
    Notice("${pending.size} 项改动重开【宿主】后生效", Tone.WARN, "重开") {
        val pkg = app.status.status.value?.hostPackage ?: HostControl.installed(context).firstOrNull()?.packageName ?: return@Notice
        val restartAt = System.currentTimeMillis()
        scope.launch {
            if (HostControl.restart(context, pkg)) {
                app.settings.clearPendingRestartBefore(restartAt)
            } else {
                val msg = "在应用信息里点“强行停止”，再打开【宿主】，改动就会生效"
                toast?.show(msg, tone = Tone.INFO) ?: Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            }
        }
    }
}

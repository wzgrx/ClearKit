package io.github.clearkit.starter.app.ui.pages

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.clearkit.starter.app.ModuleApp
import io.github.clearkit.starter.app.data.HostControl
import io.github.clearkit.starter.app.ui.PageScaffold
import io.github.clearkit.starter.app.ui.components.LocalDiagramKeys
import io.github.clearkit.starter.app.ui.components.PagePreviewCard
import io.github.clearkit.starter.app.ui.components.SettingChips
import io.github.clearkit.starter.app.ui.components.SettingChoice
import io.github.clearkit.starter.app.ui.components.SettingInt
import io.github.clearkit.starter.app.ui.components.SettingText
import io.github.clearkit.starter.app.ui.components.SettingToggle
import io.github.clearkit.starter.app.ui.components.inDiagram
import io.github.clearkit.starter.model.settings.BoolSetting
import io.github.clearkit.starter.model.settings.ChoiceSetting
import io.github.clearkit.starter.model.settings.FeatureCatalog
import io.github.clearkit.starter.model.settings.IntSetting
import io.github.clearkit.starter.model.settings.Setting
import io.github.clearkit.starter.model.settings.SettingPages
import io.github.clearkit.starter.model.settings.StringSetSetting
import io.github.clearkit.starter.model.settings.StringSetting
import io.github.wzgrx.clearkit.ui.components.CardFlow
import io.github.wzgrx.clearkit.ui.components.CardRow
import io.github.wzgrx.clearkit.ui.components.ClearRestartBar
import io.github.wzgrx.clearkit.ui.components.CloseCard
import io.github.wzgrx.clearkit.ui.components.HueTile
import io.github.wzgrx.clearkit.ui.components.IconButton
import io.github.wzgrx.clearkit.ui.components.LocalCardFlow
import io.github.wzgrx.clearkit.ui.components.NavRow
import io.github.wzgrx.clearkit.ui.components.Notice
import io.github.wzgrx.clearkit.ui.components.Text
import io.github.wzgrx.clearkit.ui.components.ValueRow
import io.github.wzgrx.clearkit.ui.icons.ClearIcons
import io.github.wzgrx.clearkit.ui.shell.LocalNavigator
import io.github.wzgrx.clearkit.ui.theme.CardPadding
import io.github.wzgrx.clearkit.ui.theme.Clear
import io.github.wzgrx.clearkit.ui.theme.ClearHue
import io.github.wzgrx.clearkit.ui.theme.PageGutter
import kotlinx.coroutines.launch

/** 按类型给一项设置配控件（开关、单选、数字、多选、文字）。新类型的设置在这里加一行。 */
@Composable
fun SettingControl(s: Setting<*>, divider: Boolean = true) = when (s) {
    is BoolSetting -> SettingToggle(s, divider)
    is ChoiceSetting -> SettingChoice(s, divider)
    is IntSetting -> SettingInt(s, divider)
    is StringSetSetting -> SettingChips(s, divider)
    is StringSetting -> SettingText(s, divider)
    else -> ValueRow(s.title, s.summary, "", divider)
}

/** 示意图里点不能直接切换的块、或长按任何块时弹出的编辑：这一项的完整控件。 */
@Composable
fun SettingEditor(s: Setting<*>) {
    CompositionLocalProvider(
        LocalDiagramKeys provides emptySet(),
        LocalCardFlow provides remember { CardFlow() },
    ) {
        SettingControl(s, divider = false)
        CloseCard()
    }
}

/** 一项设置算不算“开着”：开关看真假，多选看有没有选，其它看是不是改过默认值。 */
fun isOn(s: Setting<*>, value: Any?): Boolean = when (s) {
    is BoolSetting -> (value as? Boolean ?: s.default) == true
    is StringSetSetting -> (value as? Set<*>)?.isNotEmpty() == true
    else -> value != null && value != s.default
}

/** 一页（[FeatureCatalog.Page]）里开着几项、共几项。 */
fun countOn(page: FeatureCatalog.Page, values: Map<String, Any?>): Pair<Int, Int> {
    val all = page.group.all.filter { it.key !in SettingPages.INTERNAL }
    return all.count { isOn(it, values[it.key]) } to all.size
}

/** 每页的图标：按路由配，直接引用 `ClearIcons`。 */
private fun iconOf(route: String) = when (route) {
    "cleanup" -> ClearIcons.AdOff
    "misc" -> ClearIcons.Wrench
    else -> ClearIcons.Gear
}

/** “功能”页签：搜索入口 + 功能目录（[FeatureCatalog.pages]）一页一行，再加模块自己的设置。 */
@Composable
fun FeaturesPage() {
    val app = ModuleApp.instance
    val nav = LocalNavigator.current
    val values by collect(app.settings.values)
    val pages = FeatureCatalog.pages
    val on = pages.sumOf { countOn(it, values).first }
    val total = pages.sumOf { countOn(it, values).second }
    PageScaffold("功能", "共 $total 项 · 已开 $on 项", back = false) {
        SearchField { nav.open("search") }
        GroupHeading("功能")
        pages.forEachIndexed { i, p ->
            val (n, t) = countOn(p, values)
            PageRow(p.title, p.summary, iconOf(p.route), n, t, divider = i < pages.lastIndex) { nav.open(p.route) }
        }
        GroupHeading("模块")
        NavRow("模块设置", "主开关、安全模式、提示、日志", divider = true) { nav.open("module") }
        NavRow("外观", "深浅色、动画", divider = false) { nav.open("appearance") }
    }
}

/** 一页功能（按设置分组自动生成）。 */
@Composable
fun FeaturePage(route: String) {
    val app = ModuleApp.instance
    val nav = LocalNavigator.current
    val values by collect(app.settings.values)
    val pending by collect(app.settings.pendingRestart)
    val page = FeatureCatalog.byRoute(route) ?: run { FeaturesPage(); return }
    val (on, total) = countOn(page, values)
    PageScaffold(
        page.title, "已开 $on 项 · 共 $total 项",
        actions = { IconButton(ClearIcons.Search, "搜索设置", { nav.open("search") }) },
        bottom = if (pending.isNotEmpty()) ({ RestartBar(pending.size) }) else null,
    ) {
        PagePreviewCard(route, divider = true)
        CloseCard()
        val rows = page.group.all.filter { it.key !in SettingPages.INTERNAL && !inDiagram(it.key) }
        rows.forEachIndexed { i, s -> SettingControl(s, divider = i < rows.lastIndex) }
        if (rows.isEmpty()) Notice("这一页的设置都在上面的示意图里：点块改，长按看说明。切到“列表”能看全部。")
    }
}

/** 场景页上方的大分组标题（卡片外）。 */
@Composable
fun GroupHeading(text: String) {
    CloseCard()
    Text(
        text,
        style = Clear.type.label,
        color = Clear.colors.textSecondary,
        modifier = Modifier.padding(start = PageGutter + 4.dp, end = PageGutter, top = 12.dp, bottom = 8.dp),
    )
}

/** 搜索入口胶囊：点一下进搜索页（采用 G² 胶囊圆角）。 */
@Composable
fun SearchField(hint: String = "搜索全部设置，支持拼音首字母", onClick: () -> Unit) {
    val c = Clear.colors
    Row(
        Modifier
            .padding(horizontal = PageGutter)
            .padding(bottom = 4.dp)
            .fillMaxWidth()
            .height(48.dp)
            .clip(Clear.shapes.pill)
            .background(c.surface)
            .clickable(role = Role.Button, onClickLabel = "搜索设置", onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(ClearIcons.Search, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(hint, style = Clear.type.body, color = c.textSecondary)
    }
}

@Composable
private fun PageRow(title: String, summary: String, icon: ImageVector, on: Int, total: Int, divider: Boolean, onClick: () -> Unit) {
    val c = Clear.colors
    CardRow(divider) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 56.dp).padding(horizontal = CardPadding, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HueTile(icon, ClearHue.TEAL, 36.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = Clear.type.item, color = c.text)
                Text(summary, style = Clear.type.caption, color = c.textSecondary, maxLines = 1)
            }
            Spacer(Modifier.width(8.dp))
            Text(
                "$on/$total",
                style = Clear.type.caption,
                fontWeight = FontWeight.Medium,
                color = if (on > 0) c.accentInk else c.textSecondary,
                modifier = Modifier.clip(Clear.shapes.block).background(if (on > 0) c.accentSoft else c.muted).padding(horizontal = 7.dp, vertical = 2.dp),
            )
        }
    }
}

/** 底部待重启提示条：直接委托 ClearKit v2.6 `ClearRestartBar`。 */
@Composable
fun RestartBar(count: Int) {
    val app = ModuleApp.instance
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    ClearRestartBar(
        count = count,
        hostName = "【宿主】",
        onRestart = {
            val pkg = app.status.status.value?.hostPackage ?: HostControl.installed(context).firstOrNull()?.packageName ?: return@ClearRestartBar
            val restartAt = System.currentTimeMillis()
            scope.launch {
                if (HostControl.restart(context, pkg)) app.settings.clearPendingRestartBefore(restartAt)
                else Toast.makeText(context, "在应用信息里点“强行停止”，再打开【宿主】，改动就会生效", Toast.LENGTH_LONG).show()
            }
        },
        modifier = Modifier.padding(horizontal = PageGutter, vertical = 8.dp),
    )
}

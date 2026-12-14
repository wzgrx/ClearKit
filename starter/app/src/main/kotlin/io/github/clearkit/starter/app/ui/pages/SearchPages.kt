package io.github.clearkit.starter.app.ui.pages

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import io.github.clearkit.starter.app.ModuleApp
import io.github.clearkit.starter.app.ui.PageScaffold
import io.github.clearkit.starter.model.config.ConfigDocument
import io.github.clearkit.starter.model.settings.BoolSetting
import io.github.clearkit.starter.model.settings.ConfigScope
import io.github.clearkit.starter.model.settings.FeatureCatalog
import io.github.clearkit.starter.model.settings.SettingPages
import io.github.clearkit.starter.model.settings.Settings
import io.github.wzgrx.clearkit.ui.components.CardFlow
import io.github.wzgrx.clearkit.ui.components.ClearPinyinMatcher
import io.github.wzgrx.clearkit.ui.components.CloseCard
import io.github.wzgrx.clearkit.ui.components.EmptyState
import io.github.wzgrx.clearkit.ui.components.FilterPill
import io.github.wzgrx.clearkit.ui.components.FilterPills
import io.github.wzgrx.clearkit.ui.components.IconButton
import io.github.wzgrx.clearkit.ui.components.LocalCardFlow
import io.github.wzgrx.clearkit.ui.components.NavRow
import io.github.wzgrx.clearkit.ui.components.Notice
import io.github.wzgrx.clearkit.ui.components.SectionLabel
import io.github.wzgrx.clearkit.ui.components.SwitchRow
import io.github.wzgrx.clearkit.ui.components.Text
import io.github.wzgrx.clearkit.ui.components.Tone
import io.github.wzgrx.clearkit.ui.components.ValueRow
import io.github.wzgrx.clearkit.ui.icons.ClearIcons
import io.github.wzgrx.clearkit.ui.shell.LocalNavigator
import io.github.wzgrx.clearkit.ui.theme.Clear
import io.github.wzgrx.clearkit.ui.theme.PageGutter

private val INTERNAL get() = SettingPages.INTERNAL

internal fun routeOf(key: String): String? = SettingPages.routeOf(key)

private val ROUTE_TITLES get() = SettingPages.TITLES

private fun groupLabel(key: String) = SettingPages.groupLabel(key)

/** 判断 [q] 是否匹配 [text]（直接委托 ClearKit 线程安全拼音匹配器 [ClearPinyinMatcher]）。 */
internal fun matches(text: String, q: String): Boolean = ClearPinyinMatcher.matches(text, q)

/** 搜索设置：按名字、说明、设置键与拼音首字母搜索，结果按页面分组；关键词或筛选变化时自动回到顶部。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsSearchPage() {
    val app = ModuleApp.instance
    val nav = LocalNavigator.current
    val values by collect(app.settings.values)
    val prefs = remember { app.getSharedPreferences("search_history", Context.MODE_PRIVATE) }
    var history by remember { mutableStateOf(prefs.getString("q", "").orEmpty().split('\n').filter { it.isNotBlank() }) }
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableIntStateOf(0) }
    var limit by remember { mutableIntStateOf(60) }
    val scrollState = rememberScrollState()
    fun keep(q: String) {
        val t = q.trim()
        if (t.length < 2) return
        history = (listOf(t) + history.filter { it != t }).take(8)
        prefs.edit { putString("q", history.joinToString("\n")) }
    }
    val candidates = remember { Settings.all.filter { it.key !in INTERNAL && !it.comingSoon } }
    val q = query.trim()
    LaunchedEffect(q, filter) { scrollState.scrollTo(0) }
    val base = candidates.filter { s -> q.isEmpty() || matches(s.title, q) || s.summary.orEmpty().contains(q, true) || s.key.contains(q, true) }
    val onCount = base.count { isOn(it, values[it.key]) }
    val restartCount = base.count { it.needsRestart }
    val results = when (filter) {
        1 -> base.filter { isOn(it, values[it.key]) }
        2 -> base.filter { it.needsRestart }
        else -> base
    }
    val c = Clear.colors
    Column(Modifier.fillMaxSize().background(c.ground)) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(start = 4.dp, end = PageGutter, top = 4.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(ClearIcons.Back, "返回", { keep(query); nav.back() })
            val focus = remember { FocusRequester() }
            BasicTextField(
                value = query,
                onValueChange = { query = it; limit = 60 },
                singleLine = true,
                textStyle = Clear.type.item.copy(color = c.text),
                cursorBrush = SolidColor(c.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { keep(query) }),
                modifier = Modifier.weight(1f).focusRequester(focus),
                decorationBox = { inner ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .clip(Clear.shapes.pill)
                            .background(c.surface)
                            .border(2.dp, c.accent, Clear.shapes.pill)
                            .padding(start = 16.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.weight(1f)) {
                            if (query.isEmpty()) Text("搜索设置，支持拼音首字母", style = Clear.type.item, color = c.textSecondary)
                            inner()
                        }
                        if (query.isNotEmpty()) IconButton(ClearIcons.Close, "清空", { query = "" }, tint = c.textSecondary)
                    }
                },
            )
            LaunchedEffect(Unit) {
                try {
                    focus.requestFocus()
                } catch (_: RuntimeException) {
                    // 单测无焦点宿主环境下忽略
                }
            }
        }
        FilterPills(listOf("全部 ${base.size}", "开着的 $onCount", "需重开的 $restartCount"), filter) { filter = it }
        CompositionLocalProvider(LocalCardFlow provides remember { CardFlow() }) {
            Column(Modifier.weight(1f).verticalScroll(scrollState).padding(top = 8.dp).navigationBarsPadding()) {
                if (q.isEmpty() && history.isNotEmpty() && filter == 0) {
                    Heading("最近搜索", "清空") { history = emptyList(); prefs.edit { remove("q") } }
                    FlowRow(
                        Modifier.padding(horizontal = PageGutter).padding(bottom = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) { history.forEach { h -> FilterPill(h, false) { query = h } } }
                }
                if (results.isEmpty()) {
                    EmptyState(
                        title = if (q.isEmpty()) "没有符合的设置" else "没找到“$q”",
                        detail = "换个说法试试，比如“广告”“提示”；也可以用拼音首字母",
                        action = "去功能页逛逛",
                        onAction = { nav.back() },
                    )
                }
                val shown = results.take(limit)
                key(q, filter, limit) {
                    val order = FeatureCatalog.pages.map { it.title }
                    shown.groupBy { groupLabel(it.key) }.entries
                        .sortedBy { e -> order.indexOf(e.key).let { if (it < 0) order.size else it } }
                        .forEach { (title, list) ->
                            CloseCard()
                            Row(
                                Modifier.padding(start = PageGutter + 4.dp, top = 6.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(title, style = Clear.type.body, color = c.text)
                                Text("  ${list.size} 项", style = Clear.type.caption, color = c.textSecondary)
                            }
                            list.forEachIndexed { i, s ->
                                val where = routeOf(s.key)?.let { ROUTE_TITLES[it] } ?: groupLabel(s.key)
                                val last = i == list.lastIndex
                                if (s is BoolSetting) {
                                    SwitchRow(
                                        s.title,
                                        where,
                                        (values[s.key] as? Boolean) ?: s.default,
                                        divider = !last,
                                        badge = if (s.needsRestart) "重开生效" else null,
                                    ) { v -> keep(query); app.settings.set(s, v) }
                                } else {
                                    NavRow(
                                        s.title,
                                        where,
                                        if (values[s.key] == null) null else ConfigDocument.describe(s, values[s.key]).take(12),
                                        divider = !last,
                                    ) {
                                        keep(query)
                                        nav.open(routeOf(s.key) ?: "setting?key=${s.key}")
                                    }
                                }
                            }
                        }
                }
                if (results.size > limit) {
                    CloseCard()
                    NavRow("再显示 ${minOf(60, results.size - limit)} 项", null, divider = false) { limit += 60 }
                }
                CloseCard()
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

/** 功能说明：用途、当前值、默认值、生效时机、旧版对应、分层覆盖、所在页面。 */
@Composable
fun SettingDetailPage(route: String) {
    val app = ModuleApp.instance
    val nav = LocalNavigator.current
    val values by collect(app.settings.values)
    val key = routeParam(route, "key").orEmpty()
    val s = Settings.byKey(key)
    PageScaffold("功能说明", s?.let { groupLabel(it.key) } ?: "设置") {
        if (s == null) { Notice("没有这项设置：$key", Tone.WARN); return@PageScaffold }
        SectionLabel("这项功能")
        ValueRow(s.title, s.summary ?: "没有更多说明", "")
        ValueRow("当前值", if (values[s.key] == null) "没改过" else "改过", ConfigDocument.describe(s, values[s.key]))
        ValueRow("默认值", null, ConfigDocument.describe(s, s.default))
        if (s.comingSoon) Notice("这项还没接入（即将支持）：设置先保留，现在改了不会生效。", Tone.WARN)
        SectionLabel("生效与来源")
        ValueRow("生效时机", null, if (s.needsRestart) "重开【宿主】" else "立即")
        ValueRow("数据影响", "只改这项设置，不清数据，不自动联网", "")
        ValueRow("设置键", s.legacyKey?.let { "旧版：${it.substringAfterLast('&')}" }, s.key)
        val stored = remember(values) { app.settings.stored() }
        ConfigScope.LAYERS.drop(1).forEach { (l, label) ->
            stored[ConfigScope.key(l, s.key)]?.let { ValueRow("$label 覆盖", null, ConfigDocument.describe(s, it)) }
        }
        routeOf(s.key)?.let { dest ->
            NavRow("去所在设置页", ROUTE_TITLES[dest], "打开", divider = false) { nav.open(dest) }
        }
    }
}

package io.github.clearkit.starter.hook.ui

import android.app.Activity
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import io.github.clearkit.starter.model.preview.PagePreviews
import io.github.clearkit.starter.model.settings.BoolSetting
import io.github.clearkit.starter.model.settings.ChoiceSetting
import io.github.clearkit.starter.model.settings.FeatureCatalog
import io.github.clearkit.starter.model.settings.FloatSetting
import io.github.clearkit.starter.model.settings.IntSetting
import io.github.clearkit.starter.model.settings.Setting
import io.github.clearkit.starter.model.settings.SettingChoices
import io.github.clearkit.starter.model.settings.SettingPages
import io.github.clearkit.starter.model.settings.SettingWrite
import io.github.clearkit.starter.model.settings.Settings
import io.github.clearkit.starter.model.settings.StringSetSetting
import io.github.clearkit.starter.model.settings.StringSetting
import io.github.clearkit.starter.model.settings.TextFormat
import io.github.wzgrx.clearkit.view.ClearViewColors
import io.github.wzgrx.clearkit.view.HostDialog
import io.github.wzgrx.clearkit.view.HostNavController
import io.github.wzgrx.clearkit.view.HostNavPage
import io.github.wzgrx.clearkit.view.HostNavPanel
import io.github.wzgrx.clearkit.view.HostPinyinMatcher
import io.github.wzgrx.clearkit.view.HostPreviewBlock
import io.github.wzgrx.clearkit.view.HostPreviewEffect
import io.github.wzgrx.clearkit.view.HostPreviewPage
import io.github.wzgrx.clearkit.view.HostPreviewStyle
import io.github.wzgrx.clearkit.view.HostPreviewView
import io.github.wzgrx.clearkit.view.HostToast
import io.github.wzgrx.clearkit.view.HostToastTone
import io.github.wzgrx.clearkit.view.HostUi
import io.github.wzgrx.clearkit.view.ViewType

/** 【宿主】里的设置窗要用的读写（运行时实现：经桥接交给 App 校验写入，见 hook/features 的 HostSettingsSheet）。 */
interface SettingsStore {
    /** 本进程现在的值（含默认值）。 */
    fun value(setting: Setting<*>): Any

    /** 写一项；[value] 为 null 时恢复默认。[done] 在主线程回调：null = 成功，否则是原因。 */
    fun write(setting: Setting<*>, value: Any?, done: (String?) -> Unit)

    /** 一次批量写多项（示意图联动等场景）；默认顺序回退到 [write]，宿主实现可一次经桥接原子提交。 */
    fun writeBatch(values: Map<Setting<*>, Any>, reset: Collection<Setting<*>> = emptyList(), done: (String?) -> Unit) {
        val entries = values.entries.map { it.key to it.value as Any? } + reset.map { it to null }
        if (entries.isEmpty()) {
            done(null)
            return
        }
        var idx = 0
        fun next() {
            if (idx >= entries.size) {
                done(null)
                return
            }
            val (s, v) = entries[idx++]
            write(s, v) { err ->
                if (err != null) done(err) else next()
            }
        }
        next()
    }

    /** 这次运行里改过、要重开【宿主】才生效的键。 */
    val pendingRestart: Set<String>

    fun restart(activity: Activity)

    /** 打开【模块】 App 的某一页（null = 首页）。 */
    fun openApp(activity: Activity, route: String?)

    /** 目录型多选/单选当前可选项目（值 → 名称）；尚未采集到目录时返回 null。 */
    fun choices(setting: Setting<*>): List<Pair<String, String>>? = null

    /** 过滤页样例结论说明；无样例返回 null。 */
    fun sampleNote(route: String): String? = null
}

/**
 * 【宿主】里的设置面板（基于 ClearKit `:clearkit-view` 的 [HostNavPanel]、[HostUi]、[HostDialog]、[HostPreviewView] 与 [HostPinyinMatcher]）：
 * 支持顶部行内拼音搜索、实物交互示意图直接改设置、多类控件编辑与底部“重开生效” Sticky Footer。
 */
class SettingsSheet(
    private val activity: Activity,
    private val store: SettingsStore,
    private val scene: String? = null,
) {
    private val colors: ClearViewColors = HostTheme.colors(activity)
    private var currentSceneIdx: Int = 0
    private var listAll: Boolean = false

    private val visibleSettings: List<Setting<*>> = Settings.all.filter { s ->
        s.key !in SettingPages.INTERNAL && s.key.substringBefore('.') !in APP_ONLY
    }

    private data class Area(val title: String, val route: String)
    private data class Scene(val id: String, val title: String, val areas: List<Area>)

    private val scenes: List<Scene> by lazy {
        val covered = FeatureCatalog.pages.map { it.route }.toSet()
        val rest = visibleSettings.filter { SettingPages.routeOf(it.key) !in covered }
            .groupBy { SettingPages.routeOf(it.key) ?: it.key.substringBefore('.') }
            .map { (route, list) -> Area(SettingPages.pageTitle(list.first().key), route) }
        FeatureCatalog.pages.map { Scene(it.route, it.title, listOf(Area(it.title, it.route))) } +
            listOfNotNull(Scene("other", "其他", rest).takeIf { rest.isNotEmpty() })
    }

    private fun settingsIn(area: Area): List<Setting<*>> = visibleSettings.filter { s ->
        SettingPages.routeOf(s.key) == area.route ||
            (SettingPages.routeOf(s.key) == null && s.key.substringBefore('.') == area.route)
    }

    fun show() {
        val initial = scene ?: lastScene
        currentSceneIdx = scenes.indexOfFirst { it.id == initial }.coerceAtLeast(0)
        val rootPage = object : HostNavPage {
            override val route: String = "host_settings_root"
            override val title: String = "【模块】"
            override val subtitle: String = "在这里改，不用跳出去"
            override val searchable: Boolean = true
            override val searchHint: String = "搜索设置（支持拼音首字母）…"

            override fun HostUi.render(container: LinearLayout, query: String, nav: HostNavController) {
                syncRestartFooter(nav)
                val trimmed = query.trim()
                if (trimmed.isNotEmpty()) {
                    renderSearchResults(this, container, trimmed, nav)
                    return
                }
                val contentHost = LinearLayout(viewContext).apply { orientation = LinearLayout.VERTICAL }
                fun renderCurrentScene() {
                    contentHost.removeAllViews()
                    renderSceneContent(this, contentHost, nav, ::renderCurrentScene)
                    syncRestartFooter(nav)
                }
                if (scenes.size > 1) {
                    container.addView(
                        chipRow(scenes.map { it.title }, currentSceneIdx) { nextIdx ->
                            currentSceneIdx = nextIdx
                            renderCurrentScene()
                        },
                        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                            bottomMargin = dp(8)
                        },
                    )
                }
                container.addView(contentHost, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                renderCurrentScene()
            }
        }
        HostNavPanel.show(
            activity = activity,
            rootPage = rootPage,
            colors = colors,
            asBottomSheet = true,
        )
    }

    private fun renderSceneContent(
        ui: HostUi,
        host: LinearLayout,
        nav: HostNavController,
        onRefresh: () -> Unit,
    ) {
        val activeScene = scenes.getOrNull(currentSceneIdx) ?: return
        lastScene = activeScene.id
        for (area in activeScene.areas) {
            val preview = PagePreviews.byRoute(area.route)
            val covered = if (listAll) emptySet() else preview?.let { PagePreviews.operable(it) }.orEmpty()
            val list = settingsIn(area).filterNot { it.key in covered }
            if (list.isEmpty() && preview == null) continue

            host.addView(
                ui.sectionHeader(area.title, actionLabel = "在【模块】中打开") {
                    store.openApp(activity, area.route)
                    nav.dismiss()
                },
            )
            val rows = ArrayList<View>()
            if (preview != null) {
                rows.add(buildPreviewRow(ui, preview, nav))
            }
            store.sampleNote(area.route)?.let { note ->
                rows.add(
                    ui.text(note, ViewType.LABEL, colors.textSecondary).apply {
                        setPadding(ui.dp(16), ui.dp(10), ui.dp(16), ui.dp(10))
                    },
                )
            }
            list.forEach { s -> rows.add(buildSettingControl(ui, s, null, nav, onRefresh)) }
            val folded = if (preview == null) 0 else settingsIn(area).count { it.key in covered }
            if (preview != null && (folded > 0 || listAll)) {
                rows.add(
                    ui.actionRow(
                        title = if (listAll) "收起示意图里已有的项" else "展开示意图里隐藏的 $folded 项设置",
                    ) {
                        listAll = !listAll
                        onRefresh()
                    },
                )
            }
            host.addView(
                ui.card(rows),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = ui.dp(12)
                },
            )
        }
        host.addView(
            ui.text("这里的改动和【模块】里是同一份设置；标着“需重开生效”的项改完要重开【宿主】。", ViewType.CAPTION, colors.textTertiary).apply {
                setPadding(ui.dp(4), ui.dp(4), ui.dp(4), ui.dp(8))
            },
        )
    }

    private fun renderSearchResults(
        ui: HostUi,
        host: LinearLayout,
        query: String,
        nav: HostNavController,
    ) {
        val hits = visibleSettings.filter { s ->
            HostPinyinMatcher.matches(s.title, query) ||
                s.summary.orEmpty().contains(query, ignoreCase = true) ||
                SettingPages.pageTitle(s.key).contains(query, ignoreCase = true)
        }
        if (hits.isEmpty()) {
            host.addView(ui.emptyState("没找到“$query”", "换个说法试试，或输入拼音首字母"))
            return
        }
        val grouped = hits.take(MAX_RESULTS).groupBy { SettingPages.pageTitle(it.key) }
        val resultsHost = LinearLayout(ui.viewContext).apply { orientation = LinearLayout.VERTICAL }
        fun redrawResults() {
            resultsHost.removeAllViews()
            grouped.forEach { (pageTitle, list) ->
                resultsHost.addView(ui.sectionLabel("$pageTitle · ${list.size} 项"))
                val rows = list.map { s -> buildSettingControl(ui, s, pageTitle, nav, ::redrawResults) }
                resultsHost.addView(
                    ui.card(rows),
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = ui.dp(12)
                    },
                )
            }
            if (hits.size > MAX_RESULTS) {
                resultsHost.addView(ui.text("只显示前 $MAX_RESULTS 项，换个更具体的词", ViewType.CAPTION, colors.textSecondary))
            }
            syncRestartFooter(nav)
        }
        host.addView(resultsHost, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        redrawResults()
    }

    private fun buildPreviewRow(ui: HostUi, page: PagePreviews.Page, nav: HostNavController): View {
        val previewView = HostPreviewView(ui.viewContext, colors).apply {
            setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10))
        }
        fun refreshPreview() {
            val values = page.settings.associate { it.key to store.value(it) }
            val (hostPage, index) = convertPreviewPage(page, values)
            previewView.render(hostPage, onTapBlock = { tapped ->
                val block = index[tapped.id] ?: return@render
                val latest = page.settings.associate { it.key to store.value(it) }
                val changes = PagePreviews.step(block, latest).toMap()
                writeAll(changes, nav) { refreshPreview() }
            })
        }
        refreshPreview()
        return previewView
    }

    private fun buildSettingControl(
        ui: HostUi,
        s: Setting<*>,
        where: String?,
        nav: HostNavController,
        onRefresh: () -> Unit,
    ): View {
        if (s.comingSoon) {
            return ui.actionRow(
                title = s.title,
                summary = listOfNotNull(where, "即将支持：设置已保留，功能还没做好").joinToString(" · "),
                enabled = false,
            ) {}
        }
        val summary = summaryOf(s, where)
        return when (s) {
            is BoolSetting -> {
                var handleRef: io.github.wzgrx.clearkit.view.ToggleRow? = null
                val handle = ui.toggleRow(
                    title = s.title,
                    summary = summary,
                    checked = (store.value(s) as? Boolean) ?: s.default,
                    badge = if (s.needsRestart) "重开" else null,
                ) { next ->
                    save(s, next, nav) { ok ->
                        if (!ok) handleRef?.setChecked(!next, animate = false)
                    }
                }
                handleRef = handle
                handle.view
            }

            is ChoiceSetting -> {
                val curId = (store.value(s) as? String) ?: s.default
                val curIdx = s.options.indexOfFirst { it.id == curId }.coerceAtLeast(0)
                if (s.options.size <= 3 && s.options.sumOf { it.label.length } <= 14) {
                    labeledBlock(ui, s.title, summary, ui.segmented(s.options.map { it.label }, curIdx) { i ->
                        save(s, s.options[i].id, nav) { ok -> if (!ok) onRefresh() }
                    })
                } else {
                    ui.actionRow(
                        title = s.title,
                        summary = summary,
                        value = s.options.getOrNull(curIdx)?.label.orEmpty(),
                    ) {
                        HostDialog.singleChoice(
                            activity = activity,
                            title = s.title,
                            options = s.options.map { it.label },
                            selectedIndex = curIdx,
                            colors = colors,
                            subtitle = summary,
                        ) { picked ->
                            save(s, s.options[picked].id, nav) { ok -> if (ok) onRefresh() }
                        }
                    }
                }
            }

            is IntSetting -> {
                val cur = (store.value(s) as? Int) ?: s.default
                val label = if (s.unit.isEmpty()) "$cur" else "$cur ${s.unit}"
                ui.actionRow(title = s.title, summary = summary, value = label) {
                    HostDialog.numberInput(
                        activity = activity,
                        title = s.title,
                        colors = colors,
                        initial = cur,
                        min = s.range.first,
                        max = s.range.last,
                        unit = s.unit,
                        subtitle = summary,
                        resetLabel = "恢复默认",
                        defaultValue = s.default,
                    ) { next ->
                        save(s, next, nav) { ok -> if (ok) onRefresh() }
                    }
                }
            }

            is FloatSetting -> {
                val cur = (store.value(s) as? Float) ?: s.default
                if (s.presets.isEmpty()) {
                    ui.actionRow(title = s.title, summary = summary, value = "$cur") {
                        store.openApp(activity, SettingPages.routeOf(s.key))
                        nav.dismiss()
                    }
                } else {
                    val idx = s.presets.indexOfFirst { it == cur }.coerceAtLeast(0)
                    labeledBlock(ui, s.title, summary, ui.chipRow(s.presets.map { "$it" }, idx) { i ->
                        save(s, s.presets[i], nav) { ok -> if (!ok) onRefresh() }
                    })
                }
            }

            is StringSetSetting -> buildStringSetControl(ui, s, summary, nav, onRefresh)
            is StringSetting -> buildStringControl(ui, s, summary, nav, onRefresh)
        }
    }

    private fun buildStringSetControl(
        ui: HostUi,
        s: StringSetSetting,
        summary: String?,
        nav: HostNavController,
        onRefresh: () -> Unit,
    ): View {
        val current = (store.value(s) as? Set<*>)?.map { it.toString() }?.toMutableSet() ?: s.default.toMutableSet()
        val fixedOrCatalog = when {
            s.choices.isNotEmpty() -> s.choices.map { it.id to it.label }
            s.key in SettingChoices.CATALOG_SETS -> store.choices(s).orEmpty()
            else -> emptyList()
        }
        if (fixedOrCatalog.isNotEmpty()) {
            if (SettingChoices.isHideSet(s)) {
                val row = LinearLayout(ui.viewContext).apply { orientation = LinearLayout.HORIZONTAL }
                val chips = fixedOrCatalog.map { (id, label) ->
                    ui.hideChip(label, hidden = id in current) { hidden ->
                        val latest = (store.value(s) as? Set<*>)?.map { it.toString() }?.toSet() ?: s.default
                        val candidate = if (hidden) latest + id else latest - id
                        save(s, candidate, nav) { ok -> if (!ok) onRefresh() }
                    }
                }
                chips.forEachIndexed { idx, chip ->
                    row.addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        if (idx < chips.lastIndex) marginEnd = ui.dp(6)
                    })
                }
                val hScroll = android.widget.HorizontalScrollView(ui.viewContext).apply {
                    isHorizontalScrollBarEnabled = false
                    addView(row)
                }
                return labeledBlock(ui, s.title, listOfNotNull(summary, "点一下隐藏，再点恢复").joinToString(" · "), hScroll)
            }
            val visibleIds = fixedOrCatalog.map { it.first }.toSet()
            val selectedIndices = fixedOrCatalog.indices.filter { fixedOrCatalog[it].first in current }.toSet()
            return ui.actionRow(title = s.title, summary = summary, value = "已选 ${current.size} 项") {
                HostDialog.multiChoice(
                    activity = activity,
                    title = s.title,
                    options = fixedOrCatalog.map { it.second },
                    selectedIndices = selectedIndices,
                    colors = colors,
                    subtitle = summary,
                ) { nextIndices ->
                    // 提交可见目录的增删差量，保留存储里当前目录暂时缺失的历史 ID
                    val latest = (store.value(s) as? Set<*>)?.map { it.toString() }?.toSet() ?: s.default
                    val preserved = latest - visibleIds
                    val picked = nextIndices.mapNotNull { fixedOrCatalog.getOrNull(it)?.first }.toSet()
                    save(s, preserved + picked, nav) { ok -> if (ok) onRefresh() }
                }
            }
        }
        val sorted = current.sorted()
        return ui.actionRow(
            title = s.title,
            summary = listOfNotNull(summary, "一行一项").joinToString(" · "),
            value = if (sorted.isEmpty()) "空" else "${sorted.size} 项",
        ) {
            HostDialog.textInput(
                activity = activity,
                title = s.title,
                colors = colors,
                initial = sorted.joinToString("\n"),
                hint = "每行一项",
                subtitle = summary,
                singleLine = false,
            ) { raw ->
                val next = raw.lines().map { it.trim() }.filter { it.isNotEmpty() }.toSet()
                save(s, next, nav) { ok -> if (ok) onRefresh() }
            }
        }
    }

    private fun buildStringControl(
        ui: HostUi,
        s: StringSetting,
        summary: String?,
        nav: HostNavController,
        onRefresh: () -> Unit,
    ): View {
        val current = (store.value(s) as? String) ?: s.default
        if (s.format == TextFormat.SECRET) {
            return ui.actionRow(
                title = s.title,
                summary = summary,
                value = if (current.isEmpty()) "未设置" else "已设置",
            ) {
                store.openApp(activity, SettingPages.routeOf(s.key))
                nav.dismiss()
            }
        }
        if (s.key in SettingChoices.CATALOG_SINGLE) {
            val entries = listOf("" to "不选") + store.choices(s).orEmpty()
            val curIdx = entries.indexOfFirst { it.first == current }.coerceAtLeast(0)
            return ui.actionRow(title = s.title, summary = summary, value = entries.getOrNull(curIdx)?.second.orEmpty()) {
                HostDialog.singleChoice(
                    activity = activity,
                    title = s.title,
                    options = entries.map { it.second },
                    selectedIndex = curIdx,
                    colors = colors,
                    subtitle = summary,
                ) { idx ->
                    save(s, entries[idx].first, nav) { ok -> if (ok) onRefresh() }
                }
            }
        }
        val display = if (current.isEmpty()) "默认" else current.take(18)
        return ui.actionRow(title = s.title, summary = summary, value = display) {
            HostDialog.textInput(
                activity = activity,
                title = s.title,
                colors = colors,
                initial = current,
                hint = if (s.format == TextFormat.COLOR) "#RRGGBB 或 AARRGGBB" else "输入内容",
                subtitle = summary,
                resetLabel = "恢复默认",
                defaultValue = s.default,
                validate = { raw ->
                    (SettingWrite.checkText(s.format, raw.trim()) as? SettingWrite.Result.Bad)?.reason
                },
            ) { raw ->
                save(s, raw.trim(), nav) { ok -> if (ok) onRefresh() }
            }
        }
    }

    private fun labeledBlock(ui: HostUi, title: String, summary: String?, content: View): LinearLayout =
        LinearLayout(ui.viewContext).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(16), ui.dp(10), ui.dp(16), ui.dp(10))
            addView(ui.text(title, ViewType.ITEM, colors.text, bold = false, maxLines = 1))
            if (!summary.isNullOrBlank()) {
                addView(ui.text(summary, ViewType.CAPTION, colors.textSecondary, maxLines = 2).apply {
                    setPadding(0, ui.dp(2), 0, 0)
                })
            }
            addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = ui.dp(8)
            })
        }

    private fun summaryOf(s: Setting<*>, where: String?): String? {
        val parts = listOfNotNull(where, s.summary, if (s.needsRestart) "需重开生效" else null)
        return parts.joinToString(" · ").ifEmpty { null }
    }

    private fun save(s: Setting<*>, value: Any?, nav: HostNavController, after: (Boolean) -> Unit = {}) {
        store.write(s, value) { error ->
            if (error != null) {
                HostToast.show(activity, colors, "没改成：${s.title}", error, tone = HostToastTone.DANGER)
            }
            syncRestartFooter(nav)
            after(error == null)
        }
    }

    private fun writeAll(changes: Map<Setting<*>, Any>, nav: HostNavController, done: () -> Unit) {
        if (changes.isEmpty()) return
        store.writeBatch(changes) { error ->
            if (error != null) {
                HostToast.show(activity, colors, "没改成", error, tone = HostToastTone.DANGER)
            }
            syncRestartFooter(nav)
            done()
        }
    }

    private fun syncRestartFooter(nav: HostNavController) {
        val count = store.pendingRestart.size
        if (count <= 0) {
            nav.setFooter(null)
            return
        }
        nav.setFooter { bar ->
            val row = LinearLayout(viewContext).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(
                    text("$count 项改动重开【宿主】后生效", ViewType.LABEL, colors.text, bold = true, maxLines = 1),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(10) },
                )
                addView(
                    pillButton("立即重开", primary = true) {
                        nav.dismiss()
                        store.restart(activity)
                    },
                )
            }
            bar.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }

    companion object {
        private val APP_ONLY = setOf("appearance", "scope")
        private const val MAX_RESULTS = 40
        private var lastScene: String? = null

        /** 将模板业务模型 [PagePreviews.Page] 转换为 `:clearkit-view` 纯 View 模型 [HostPreviewPage]（纯函数，JVM 可单测）。 */
        internal fun convertPreviewPage(
            page: PagePreviews.Page,
            values: Map<String, Any?>,
        ): Pair<HostPreviewPage, Map<String, PagePreviews.Block>> {
            val lookup = LinkedHashMap<String, PagePreviews.Block>()
            fun convertBlock(b: PagePreviews.Block, path: String): HostPreviewBlock {
                lookup[path] = b
                val style = when (b.style) {
                    PagePreviews.Style.PLAIN -> HostPreviewStyle.PLAIN
                    PagePreviews.Style.MEDIA -> HostPreviewStyle.MEDIA
                    PagePreviews.Style.OVERLAY -> HostPreviewStyle.OVERLAY
                    PagePreviews.Style.ROW -> HostPreviewStyle.ROW
                    PagePreviews.Style.GROUP -> HostPreviewStyle.GROUP
                    PagePreviews.Style.TABS -> HostPreviewStyle.TABS
                }
                val effect = if (b.bind == null) {
                    HostPreviewEffect.CONTEXT
                } else {
                    when (b.effect) {
                        PagePreviews.Effect.HIDE -> HostPreviewEffect.HIDE
                        PagePreviews.Effect.MARK -> HostPreviewEffect.MARK
                        PagePreviews.Effect.ADD -> HostPreviewEffect.ADD
                        PagePreviews.Effect.VALUE -> HostPreviewEffect.VALUE
                    }
                }
                val active = b.bind?.let { PagePreviews.active(it, values) } ?: false
                val changed = PagePreviews.changed(b, values)
                val children = b.children.mapIndexed { idx, child -> convertBlock(child, "$path/$idx") }
                return HostPreviewBlock(
                    id = path,
                    label = PagePreviews.label(b, values),
                    style = style,
                    effect = effect,
                    active = active,
                    changed = changed,
                    mark = b.mark,
                    tappable = PagePreviews.tappable(b),
                    children = children,
                )
            }
            val blocks = page.blocks.mapIndexed { idx, b -> convertBlock(b, idx.toString()) }
            val (changedCount, _) = PagePreviews.count(page, values)
            return HostPreviewPage(
                title = "${page.title} · 示意图",
                note = page.note ?: "点块改，再点恢复",
                changedCount = changedCount,
                blocks = blocks,
            ) to lookup
        }
    }
}

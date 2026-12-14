package io.github.clearkit.starter.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import io.github.clearkit.starter.app.ModuleApp
import io.github.clearkit.starter.app.ui.pages.boolSetting
import io.github.clearkit.starter.app.ui.pages.collect
import io.github.clearkit.starter.app.ui.pages.weekId
import io.github.clearkit.starter.model.preview.PagePreviews
import io.github.clearkit.starter.model.settings.BoolSetting
import io.github.clearkit.starter.model.settings.ChoiceSetting
import io.github.clearkit.starter.model.settings.IntSetting
import io.github.clearkit.starter.model.settings.SettingChoices
import io.github.clearkit.starter.model.settings.SettingWrite
import io.github.clearkit.starter.model.settings.StringSetSetting
import io.github.clearkit.starter.model.settings.StringSetting
import io.github.clearkit.starter.model.settings.TextFormat
import io.github.wzgrx.clearkit.ui.components.CardRow
import io.github.wzgrx.clearkit.ui.components.ClearChip
import io.github.wzgrx.clearkit.ui.components.ClearColorSwatchGrid
import io.github.wzgrx.clearkit.ui.components.ClearHideTiles
import io.github.wzgrx.clearkit.ui.components.ClearOrderChipPicker
import io.github.wzgrx.clearkit.ui.components.ClearSheet
import io.github.wzgrx.clearkit.ui.components.ClearTextField
import io.github.wzgrx.clearkit.ui.components.ColorSwatch
import io.github.wzgrx.clearkit.ui.components.HideTileOption
import io.github.wzgrx.clearkit.ui.components.OrderOption
import io.github.wzgrx.clearkit.ui.components.PickerRow
import io.github.wzgrx.clearkit.ui.components.SheetOption
import io.github.wzgrx.clearkit.ui.components.SwitchRow
import io.github.wzgrx.clearkit.ui.components.Text
import io.github.wzgrx.clearkit.ui.theme.CardPadding
import io.github.wzgrx.clearkit.ui.theme.Clear
import io.github.wzgrx.clearkit.ui.theme.PageGutter
import kotlin.math.roundToInt

/** 这周某个开关起作用的次数（【宿主】按周记的 `ev.<设置键>`，保留 Long 避免大计数截断）。 */
@Composable
fun evidenceCount(key: String): Long {
    val stats by collect(ModuleApp.instance.stats.stats)
    return stats?.totals?.get("w${weekId()}.ev.$key") ?: 0L
}

/** 开关设置：直接绑定 ClearKit `SwitchRow`，自动附带本周生效证据与重启徽章。 */
@Composable
fun SettingToggle(setting: BoolSetting, divider: Boolean = true) {
    if (inDiagram(setting.key)) return
    val on = boolSetting(setting)
    val n = if (on) evidenceCount(setting.key) else 0L
    val summary = if (n > 0L) listOfNotNull("这周起作用 $n 次", setting.summary).joinToString(" · ") else setting.summary
    SwitchRow(
        title = setting.title,
        summary = summary,
        checked = on,
        divider = divider,
        enabled = !setting.comingSoon,
        badge = when {
            setting.comingSoon -> "即将支持"
            setting.needsRestart -> "重开生效"
            else -> null
        },
    ) { ModuleApp.instance.settings.set(setting, it) }
}

/** 多选设置：自动区分“点选隐藏”（委托 `ClearHideTiles`）与普通多选抽屉（委托 `ClearSheet` + `SheetOption`）。 */
@Composable
fun SettingChips(setting: StringSetSetting, divider: Boolean = true) {
    if (inDiagram(setting.key)) return
    val app = ModuleApp.instance
    val values by collect(app.settings.values)
    @Suppress("UNCHECKED_CAST")
    val selected = (values[setting.key] as? Set<String>) ?: setting.default
    val options = remember(setting) { setting.choices.map { it.id to it.label } }
    val hideOptions = remember(setting) { setting.choices.map { HideTileOption(it.id, it.label) } }
    val badge = when {
        setting.comingSoon -> "即将支持"
        setting.needsRestart -> "重开生效"
        else -> null
    }
    val inPreview = remember(setting.key) { PagePreviews.PAGES.any { pg -> pg.binds.any { it.setting.key == setting.key } } }
    if (inPreview) {
        var open by remember { mutableStateOf(false) }
        val n = options.count { it.first in selected }
        PickerRow(setting.title, "在上面的示意图里点也能改", if (n == 0) "都显示" else "隐藏 $n 项", divider, badge) { open = true }
        if (open) {
            ClearSheet(setting.title, setting.summary, onDismiss = { open = false }) {
                ClearHideTiles(
                    title = "点一下隐藏",
                    options = hideOptions,
                    hiddenIds = selected,
                    onToggle = { id -> app.settings.update(setting) { if (id in it) it - id else it + id } },
                    onRestoreAll = { app.settings.update(setting) { cur -> cur - options.map { it.first }.toSet() } },
                    divider = false,
                )
            }
        }
        return
    }
    if (SettingChoices.isHideSet(setting)) {
        ClearHideTiles(
            title = setting.title,
            summary = setting.summary,
            options = hideOptions,
            hiddenIds = selected,
            divider = divider,
            badge = badge,
            onToggle = { id -> app.settings.update(setting) { if (id in it) it - id else it + id } },
            onRestoreAll = { app.settings.update(setting) { cur -> cur - options.map { it.first }.toSet() } },
        )
        return
    }
    MultiPickerRow(setting.title, setting.summary, options, selected, divider, badge) { id ->
        app.settings.update(setting) { if (id in it) it - id else it + id }
    }
}

/** 普通多选行：委托 `PickerRow` + `ClearSheet` + `SheetOption`。 */
@Composable
fun MultiPickerRow(
    title: String,
    summary: String?,
    options: List<Pair<String, String>>,
    selected: Set<String>,
    divider: Boolean,
    badge: String? = null,
    onToggle: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val picked = options.filter { it.first in selected }
    val value = when {
        picked.isEmpty() -> "未选"
        picked.size <= 2 -> picked.joinToString("、") { it.second }
        else -> "已选 ${picked.size} 项"
    }
    PickerRow(title, summary, value, divider, badge) { open = true }
    if (open) {
        ClearSheet(title, summary, onDismiss = { open = false }) {
            options.forEach { (id, label) ->
                SheetOption(label, id in selected, multi = true) { onToggle(id) }
            }
        }
    }
}

/** 按真实目录选择要隐藏的项目（自动保留不在目录里的旧选项防丢）。 */
@Composable
fun SettingIdChips(
    setting: StringSetSetting,
    entries: List<Pair<String, String>>?,
    divider: Boolean = true,
    locked: Set<String> = emptySet(),
) {
    val app = ModuleApp.instance
    val values by collect(app.settings.values)
    @Suppress("UNCHECKED_CAST")
    val selected = (values[setting.key] as? Set<String>) ?: setting.default
    val missing = selected.filter { id -> entries?.none { it.first == id } ?: false }
    val all = entries.orEmpty() + missing.mapIndexed { i, id -> id to "已不在目录里的旧选项 ${i + 1}" }
    ClearHideTiles(
        title = setting.title,
        summary = if (entries == null) "还没有目录：打开一次【宿主】，这里就会列出它的真实项目" else setting.summary,
        options = all.map { (id, label) -> HideTileOption(id, label, locked = id in locked) },
        hiddenIds = selected,
        divider = divider,
        badge = if (setting.needsRestart) "重开生效" else null,
        onToggle = { id -> app.settings.update(setting) { if (id in it) it - id else it + id } },
        onRestoreAll = { app.settings.update(setting) { cur -> cur - all.map { it.first }.toSet() } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SettingChipsLayout(
    title: String,
    summary: String?,
    options: List<Pair<String, String>>,
    selected: Set<String>,
    divider: Boolean,
    onToggle: (String) -> Unit,
) {
    val c = Clear.colors
    CardRow(divider) {
        Column(Modifier.padding(horizontal = CardPadding, vertical = 12.dp)) {
            Text(title, style = Clear.type.item, color = c.text)
            summary?.let {
                Spacer(Modifier.height(4.dp))
                Text(it, style = Clear.type.caption, color = c.textSecondary)
            }
            if (options.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    options.forEach { (id, label) ->
                        ClearChip(label, id in selected) { onToggle(id) }
                    }
                }
            }
        }
    }
}

/** 排序设置（逗号分隔的 id）：直接委托 ClearKit `ClearOrderChipPicker`。 */
@Composable
fun SettingOrder(setting: StringSetting, options: List<Pair<String, String>>, divider: Boolean = true) {
    val app = ModuleApp.instance
    val values by collect(app.settings.values)
    val saved = (values[setting.key] as? String) ?: setting.default
    val order = saved.split(',').map { it.trim() }.filter { id -> options.any { it.first == id } }.distinct()
    ClearOrderChipPicker(
        title = setting.title,
        summary = setting.summary,
        options = options.map { (id, label) -> OrderOption(id, label) },
        selectedOrder = order,
        onOrderChange = { next -> app.settings.set(setting, next.joinToString(",")) },
        divider = divider,
    )
}

/** 文字设置：支持预设色板、常用值芯片与实时格式校验；切换分层或恢复配置时自动同步外部值。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingText(setting: StringSetting, divider: Boolean = true) {
    if (inDiagram(setting.key)) return
    val app = ModuleApp.instance
    val values by collect(app.settings.values)
    val saved = (values[setting.key] as? String) ?: setting.default
    val layer = app.settings.editingLayer
    var text by remember(setting.key, layer) { mutableStateOf(saved) }
    var lastSynced by remember(setting.key, layer) { mutableStateOf(saved) }
    var error by remember(setting.key, layer) { mutableStateOf<String?>(null) }
    LaunchedEffect(saved, layer) {
        if (saved != lastSynced) {
            lastSynced = saved
            if (text != saved) {
                text = saved
                error = null
            }
        }
    }
    val c = Clear.colors
    CardRow(divider) {
        Column(Modifier.padding(horizontal = CardPadding, vertical = 12.dp)) {
            Text(setting.title, style = Clear.type.item, color = c.text)
            setting.summary?.let {
                Spacer(Modifier.height(4.dp))
                Text(it, style = Clear.type.caption, color = c.textSecondary)
            }
            Spacer(Modifier.height(8.dp))
            if (setting.format == TextFormat.COLOR) {
                val swatches = remember { SettingChoices.PALETTE.map { (name, hex) -> ColorSwatch(name, "#$hex") } }
                val eightDigits = setting.default.length == 8 || setting.default.isEmpty()
                ClearColorSwatchGrid(
                    swatches = swatches,
                    selectedHex = saved,
                    includeAlphaPrefix = eightDigits,
                    onSelect = { picked ->
                        val stored = picked.removePrefix("#")
                        text = stored
                        lastSynced = stored
                        error = null
                        app.settings.set(setting, stored)
                    },
                )
                Spacer(Modifier.height(8.dp))
            }
            if (setting.presets.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    setting.presets.forEach { o ->
                        ClearChip(o.label, saved == o.id) {
                            text = o.id
                            lastSynced = o.id
                            error = null
                            app.settings.set(setting, o.id)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            ClearTextField(
                value = text,
                label = when {
                    setting.format == TextFormat.COLOR -> ({ Text("别的颜色（色值）") })
                    setting.format == TextFormat.TIME_WINDOW && setting.presets.isNotEmpty() -> ({ Text("别的时段（如 22:00-07:00）") })
                    setting.presets.isNotEmpty() -> ({ Text("自己写") })
                    else -> null
                },
                onValueChange = { v ->
                    text = v
                    when (val r = SettingWrite.checkText(setting.format, v.trim())) {
                        is SettingWrite.Result.Ok -> {
                            error = null
                            val valid = r.value as String
                            lastSynced = valid
                            app.settings.set(setting, valid)
                        }
                        is SettingWrite.Result.Bad -> error = r.reason
                    }
                },
                singleLine = true,
                visualTransformation = if (setting.format == TextFormat.SECRET) {
                    PasswordVisualTransformation()
                } else {
                    VisualTransformation.None
                },
                isError = error != null,
                supportingText = error?.let { e -> { Text(e) } },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** 从真实目录单选一项。 */
@Composable
fun SettingIdChoice(setting: StringSetting, entries: List<Pair<String, String>>?, divider: Boolean = true) {
    val app = ModuleApp.instance
    val values by collect(app.settings.values)
    val selected = (values[setting.key] as? String) ?: setting.default
    val options = listOf("" to "不选") + entries.orEmpty() +
        listOfNotNull(selected.takeIf { it.isNotEmpty() && entries?.none { e -> e.first == it } != false }?.let { it to "已不在目录里的旧选项" })
    var open by remember { mutableStateOf(false) }
    val summary = if (entries == null) "还没有目录：打开一次【宿主】，这里就会列出它的真实项目" else setting.summary
    PickerRow(setting.title, summary, options.firstOrNull { it.first == selected }?.second ?: "不选", divider, enabled = entries != null || selected.isNotEmpty()) { open = true }
    if (open) {
        ClearSheet(setting.title, summary, onDismiss = { open = false }) {
            options.forEach { (id, label) ->
                SheetOption(label, id == selected, multi = false) {
                    app.settings.set(setting, id)
                    open = false
                }
            }
        }
    }
}

/** 解析倍速输入文本为百分比整数，严格拦断 `NaN` / `Infinity` / 溢出，防止 `roundToInt()` 崩溃。 */
internal fun parseSpeedPercent(raw: String): Int? {
    val cleaned = raw.trim().removeSuffix("x").removeSuffix("X").removeSuffix("倍").trim()
    val d = cleaned.toDoubleOrNull() ?: return null
    if (!d.isFinite()) return null
    val scaled = d * 100.0
    if (!scaled.isFinite() || scaled < Int.MIN_VALUE.toDouble() || scaled > Int.MAX_VALUE.toDouble()) return null
    return scaled.roundToInt()
}

/** 倍速设置：按倍数输入并存为百分比；拦截非有限值并随分层/外部变化自动同步。 */
@Composable
fun SettingSpeed(setting: IntSetting, allowEmpty: Boolean = false, divider: Boolean = true) {
    if (inDiagram(setting.key)) return
    val app = ModuleApp.instance
    val values by collect(app.settings.values)
    val saved = (values[setting.key] as? Int) ?: setting.default
    val layer = app.settings.editingLayer
    fun show(p: Int) = if (p == 0 && allowEmpty) "" else (p / 100.0).toString().removeSuffix(".0")
    val formatted = show(saved)
    var text by remember(setting.key, layer) { mutableStateOf(formatted) }
    var lastSynced by remember(setting.key, layer) { mutableStateOf(formatted) }
    var error by remember(setting.key, layer) { mutableStateOf<String?>(null) }
    LaunchedEffect(formatted, layer) {
        if (formatted != lastSynced) {
            lastSynced = formatted
            if (text != formatted) {
                text = formatted
                error = null
            }
        }
    }
    val lo = maxOf(setting.range.first, 10)
    val hi = setting.range.last
    val c = Clear.colors
    CardRow(divider) {
        Column(Modifier.padding(horizontal = CardPadding, vertical = 12.dp)) {
            Text(setting.title, style = Clear.type.item, color = c.text)
            setting.summary?.let {
                Spacer(Modifier.height(4.dp))
                Text(it, style = Clear.type.caption, color = c.textSecondary)
            }
            Spacer(Modifier.height(8.dp))
            ClearTextField(
                value = text,
                onValueChange = { v ->
                    text = v
                    val t = v.trim().removeSuffix("x").removeSuffix("X").removeSuffix("倍").trim()
                    if (t.isEmpty() && allowEmpty) {
                        error = null
                        lastSynced = ""
                        app.settings.set(setting, 0)
                        return@ClearTextField
                    }
                    val p = parseSpeedPercent(v)
                    error = when {
                        p == null -> "请输入倍数，例如 1.25"
                        p < lo || p > hi -> "范围 ${lo / 100.0}–${hi / 100.0} 倍"
                        else -> null
                    }
                    if (error == null && p != null) {
                        lastSynced = show(p)
                        app.settings.set(setting, p)
                    }
                },
                singleLine = true,
                isError = error != null,
                suffix = { Text("倍") },
                placeholder = if (allowEmpty) ({ Text("跟随【宿主】") }) else null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                supportingText = error?.let { e -> { Text(e) } },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** 单选设置：委托 `PickerRow` + `ClearSheet` + `SheetOption`。 */
@Composable
fun SettingChoice(setting: ChoiceSetting, divider: Boolean = true) {
    if (inDiagram(setting.key)) return
    val app = ModuleApp.instance
    val values by collect(app.settings.values)
    val selected = (values[setting.key] as? String) ?: setting.default
    var open by remember { mutableStateOf(false) }
    val badge = when {
        setting.comingSoon -> "即将支持"
        setting.needsRestart -> "重开生效"
        else -> null
    }
    PickerRow(setting.title, setting.summary, setting.options.firstOrNull { it.id == selected }?.label ?: selected, divider, badge, enabled = !setting.comingSoon) { open = true }
    if (open) {
        ClearSheet(setting.title, setting.summary, onDismiss = { open = false }) {
            setting.options.forEach { o ->
                SheetOption(o.label, o.id == selected, multi = false) {
                    app.settings.set(setting, o.id)
                    open = false
                }
            }
        }
    }
}

/** 整数设置：点开 `ClearSheet` 编辑，外部变化时自动同步草稿。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingInt(setting: IntSetting, divider: Boolean = true) {
    if (inDiagram(setting.key)) return
    val app = ModuleApp.instance
    val values by collect(app.settings.values)
    val saved = (values[setting.key] as? Int) ?: setting.default
    var open by remember { mutableStateOf(false) }
    val badge = when {
        setting.comingSoon -> "即将支持"
        setting.needsRestart -> "重开生效"
        else -> null
    }
    PickerRow(setting.title, setting.summary, "$saved ${setting.unit}".trim(), divider, badge, enabled = !setting.comingSoon) { open = true }
    if (open) {
        val rangeHint = "范围 ${setting.range.first}–${if (setting.range.last == Int.MAX_VALUE) "不限" else setting.range.last}"
        ClearSheet(setting.title, listOfNotNull(setting.summary, rangeHint).joinToString(" · "), onDismiss = { open = false }) {
            var text by remember(setting.key, open) { mutableStateOf(saved.toString()) }
            var lastSynced by remember(setting.key, open) { mutableIntStateOf(saved) }
            var error by remember(setting.key, open) { mutableStateOf<String?>(null) }
            LaunchedEffect(saved) {
                if (saved != lastSynced) {
                    lastSynced = saved
                    text = saved.toString()
                    error = null
                }
            }
            Column(Modifier.padding(horizontal = CardPadding, vertical = 12.dp)) {
                ClearTextField(
                    value = text,
                    onValueChange = { v ->
                        text = v
                        val n = v.trim().toIntOrNull()
                        error = when {
                            n == null -> "请输入整数"
                            n !in setting.range -> "范围 ${setting.range.first}–${setting.range.last}"
                            else -> null
                        }
                        if (error == null && n != null) {
                            lastSynced = n
                            app.settings.set(setting, n)
                        }
                    },
                    singleLine = true,
                    isError = error != null,
                    suffix = { Text(setting.unit) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    supportingText = error?.let { e -> { Text(e) } },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (setting.presets.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        setting.presets.forEach { v ->
                            ClearChip("$v ${setting.unit}".trim(), error == null && v == saved) {
                                text = v.toString()
                                lastSynced = v
                                error = null
                                app.settings.set(setting, v)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 不存设置的单选芯片行。 */
@Composable
fun ChipsPicker(title: String, options: List<Pair<String, String>>, selected: Set<String>, onPick: (String) -> Unit) =
    SettingChipsLayout(title, null, options, selected, true, onPick)

/** 不存设置的数字输入框。 */
@Composable
fun PlainNumberField(label: String, value: String, onChange: (String) -> Unit) {
    ClearTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        label = { Text(label) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth().padding(horizontal = PageGutter, vertical = 6.dp),
    )
}

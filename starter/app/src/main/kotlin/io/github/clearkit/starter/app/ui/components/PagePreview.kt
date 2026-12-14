package io.github.clearkit.starter.app.ui.components

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import io.github.clearkit.starter.app.ModuleApp
import io.github.clearkit.starter.app.ui.pages.SettingEditor
import io.github.clearkit.starter.app.ui.pages.collect
import io.github.clearkit.starter.model.preview.PagePreviews
import io.github.clearkit.starter.model.preview.PagePreviews.Block
import io.github.clearkit.starter.model.preview.PagePreviews.Effect
import io.github.clearkit.starter.model.preview.PagePreviews.Style
import io.github.clearkit.starter.model.settings.Setting
import io.github.wzgrx.clearkit.ui.components.ClearSheet
import io.github.wzgrx.clearkit.ui.components.Segmented
import io.github.wzgrx.clearkit.ui.preview.LivePreviewCanvas
import io.github.wzgrx.clearkit.ui.preview.LivePreviewScope
import io.github.wzgrx.clearkit.ui.preview.PreviewEffect
import io.github.wzgrx.clearkit.ui.preview.PreviewHotspot
import io.github.wzgrx.clearkit.ui.preview.PreviewHotspotChip
import io.github.wzgrx.clearkit.ui.preview.PreviewMediaStage
import io.github.wzgrx.clearkit.ui.preview.PreviewSectionBox
import io.github.wzgrx.clearkit.ui.preview.rememberLivePreviewController

/** 示意图视图里已经画出来的设置（列表里不再重复）；列表视图时为空。 */
val LocalDiagramKeys = compositionLocalOf { emptySet<String>() }

/** 当前视图里这一项是不是只在示意图里显示（列表行直接不出）。 */
@Composable
fun inDiagram(key: String): Boolean = key in LocalDiagramKeys.current

/** 示意图 / 列表视图模式：全局一个选择，持久保存在本机。 */
object PreviewMode {
    private val prefs by lazy { ModuleApp.instance.getSharedPreferences("ui", Context.MODE_PRIVATE) }
    var list by mutableStateOf(readInitial())
        private set

    private fun readInitial(): Boolean = try {
        prefs.getBoolean("listMode", false)
    } catch (_: RuntimeException) {
        false
    }

    fun set(list: Boolean) {
        this.list = list
        try {
            prefs.edit { putBoolean("listMode", list) }
        } catch (_: RuntimeException) {
            // 预览或单测沙盒环境下忽略落盘异常
        }
    }
}

/** 页头下面的“示意图 / 列表”切换（`Segmented` 已内置水平边距，避免双边距）。 */
@Composable
fun PreviewModeSwitch() {
    Segmented(
        items = listOf("示意图", "列表"),
        selected = if (PreviewMode.list) 1 else 0,
        modifier = Modifier.padding(bottom = 6.dp).fillMaxWidth(),
        height = 32.dp,
    ) { PreviewMode.set(it == 1) }
}

/**
 * 实物预览卡：直接复用 ClearKit v2.6 [LivePreviewCanvas] 引擎，
 * 支持「净化前 / 净化后」对比与单卡绘制期脉冲高亮；点选修改在 `SettingsStore.atomically` 内按实时值计算。
 */
@Composable
fun PagePreviewCard(route: String, divider: Boolean = false) {
    val page = PagePreviews.byRoute(route) ?: return
    val app = ModuleApp.instance
    val values by collect(app.settings.values)
    val controller = rememberLivePreviewController()
    var last by remember { mutableStateOf(values) }
    LaunchedEffect(values) {
        val changed = page.binds.filter {
            PagePreviews.active(it, values) != PagePreviews.active(it, last) ||
                values[it.setting.key] != last[it.setting.key]
        }.map(::bindId)
        last = values
        if (changed.isNotEmpty()) controller.pulseAll(changed)
    }
    val (on, _) = PagePreviews.count(page, values)
    var editing by remember { mutableStateOf<Setting<*>?>(null) }

    LivePreviewCanvas(
        title = page.title,
        note = page.note,
        modifiedCount = on,
        divider = divider,
        inCardFlow = true,
        controller = controller,
    ) {
        page.blocks.forEach { b ->
            RenderBlock(
                b = b,
                values = values,
                onTap = { block ->
                    if (PagePreviews.tappable(block)) {
                        app.settings.atomically {
                            val live = this.values.value
                            PagePreviews.step(block, live)
                                .takeIf { it.isNotEmpty() }
                                ?.let { setAll(*it.toTypedArray()) }
                        }
                    } else {
                        editing = block.bind?.setting
                    }
                },
                onHold = { block -> editing = block.bind?.setting },
            )
        }
    }
    editing?.let { st ->
        ClearSheet(title = page.title, onDismiss = { editing = null }) {
            SettingEditor(st)
        }
    }
}

private fun bindId(b: PagePreviews.Bind) = b.setting.key + "#" + b.option

private fun mapEffect(b: Block): PreviewEffect = when {
    b.bind == null -> PreviewEffect.CONTEXT
    b.effect == Effect.HIDE -> PreviewEffect.HIDE
    b.effect == Effect.ADD -> PreviewEffect.ADD
    b.effect == Effect.MARK -> PreviewEffect.MARK
    else -> PreviewEffect.VALUE
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LivePreviewScope.RenderBlock(
    b: Block,
    values: Map<String, Any?>,
    onTap: (Block) -> Unit,
    onHold: (Block) -> Unit,
) {
    val key = b.bind?.let(::bindId) ?: "ctx:${b.label}:${b.style}"
    val on = b.bind?.let { PagePreviews.active(it, values) } ?: false
    when (b.style) {
        Style.ROW -> FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            b.children.forEach { child -> RenderBlock(child, values, onTap, onHold) }
        }
        Style.MEDIA -> PreviewMediaStage(title = b.label, key = key) {
            if (b.children.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    b.children.forEach { child -> RenderBlock(child, values, onTap, onHold) }
                }
            }
        }
        Style.GROUP, Style.TABS -> {
            val groupOff = on && b.effect == Effect.HIDE
            PreviewSectionBox(
                title = b.label,
                key = key,
                hidden = groupOff,
                onToggleHide = b.bind?.let { { onTap(b) } },
            ) {
                b.children.forEach { child -> RenderBlock(child, values, onTap, onHold) }
            }
        }
        Style.PLAIN, Style.OVERLAY -> {
            val isValueChanged = b.effect == Effect.VALUE && PagePreviews.changed(b, values)
            PreviewHotspotChip(
                hotspot = PreviewHotspot(
                    key = key,
                    label = PagePreviews.label(b, values),
                    active = if (b.effect == Effect.VALUE) isValueChanged else on,
                    effect = mapEffect(b),
                    mark = b.mark,
                    hintWhenOff = PagePreviews.hintWhenOff(b),
                    overlay = b.style == Style.OVERLAY,
                    tappable = b.bind != null,
                ),
                onTap = b.bind?.let { { onTap(b) } },
                onLongPress = b.bind?.let { { onHold(b) } },
            )
        }
    }
}

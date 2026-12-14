package io.github.wzgrx.clearkit.view

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/** 宿主纯 View 交互示意图的块呈现形态（v2.5.0，与 Compose `PreviewBlockStyle` 1:1 对齐）。 */
enum class HostPreviewStyle {
    ROW,
    GROUP,
    TABS,
    KEYBOARD,
    LIST,
    MEDIA,
    PLAIN,
    OVERLAY,
}

/** 宿主纯 View 交互示意图的块效果语义（v2.5.0，与 Compose `PreviewEffect` 1:1 对齐）。 */
enum class HostPreviewEffect {
    HIDE,
    ADD,
    VALUE,
    MARK,
    CONTEXT,
}

/** 宿主纯 View 交互示意图中的单个图块节点（零业务设置依赖，可嵌套表达宿主页面结构）。 */
data class HostPreviewBlock(
    val id: String,
    val label: String,
    val style: HostPreviewStyle = HostPreviewStyle.PLAIN,
    val effect: HostPreviewEffect = HostPreviewEffect.HIDE,
    val active: Boolean = false,
    val changed: Boolean = false,
    val valueLabel: String? = null,
    val mark: String? = null,
    val tappable: Boolean = effect != HostPreviewEffect.CONTEXT,
    val children: List<HostPreviewBlock> = emptyList(),
)

/** 宿主纯 View 交互示意图整页描述模型。 */
data class HostPreviewPage(
    val title: String,
    val note: String? = null,
    val changedCount: Int = 0,
    val blocks: List<HostPreviewBlock>,
)

/** 单个预览图块解析后的纯颜色与视觉状态快照（100% JVM 可单测）。 */
data class HostPreviewBlockVisual(
    val backgroundColor: Int,
    val borderColor: Int,
    val textColor: Int,
    val secondaryTextColor: Int,
    val strikeThrough: Boolean,
    val badgeText: String?,
    val badgeBgColor: Int,
    val badgeTextColor: Int,
)

/**
 * 宿主端实物预览块视觉样式纯函数映射器（v2.5.0，100% JVM 可单测）：
 * 全部色值统一消费 [ClearViewColors] 与 [ClearViewPreviewPalette]，零硬编码色值。
 */
object HostPreviewStyleMapper {
    fun resolve(block: HostPreviewBlock, colors: ClearViewColors): HostPreviewBlockVisual {
        val p = colors.preview
        val isContext = block.effect == HostPreviewEffect.CONTEXT || !block.tappable
        val struck = block.active && block.effect == HostPreviewEffect.HIDE
        val added = block.effect == HostPreviewEffect.ADD
        val valued = block.effect == HostPreviewEffect.VALUE && (block.changed || block.active)
        val marked = block.effect == HostPreviewEffect.MARK && block.active
        val markText = block.mark?.takeIf { it.isNotBlank() }
        val valText = block.valueLabel?.takeIf { it.isNotBlank() }

        return when (block.style) {
            HostPreviewStyle.MEDIA -> HostPreviewBlockVisual(
                backgroundColor = p.mediaStage,
                borderColor = 0,
                textColor = p.onMedia,
                secondaryTextColor = p.onMediaSecondary,
                strikeThrough = struck,
                badgeText = when {
                    struck -> "已隐藏"
                    marked && markText != null -> markText
                    valText != null -> valText
                    else -> null
                },
                badgeBgColor = if (struck) p.overlayChipStruck else p.overlayChip,
                badgeTextColor = if (struck) p.overlayDanger else p.onMedia,
            )

            HostPreviewStyle.OVERLAY -> HostPreviewBlockVisual(
                backgroundColor = when {
                    isContext -> p.overlayChipContext
                    struck -> p.overlayChipStruck
                    else -> p.overlayChip
                },
                borderColor = 0,
                textColor = when {
                    isContext -> p.onOverlayContext
                    struck -> p.onMediaMuted
                    else -> p.onMedia
                },
                secondaryTextColor = p.onMediaSecondary,
                strikeThrough = struck,
                badgeText = when {
                    struck -> "✕"
                    marked && markText != null -> markText
                    valText != null -> valText
                    else -> null
                },
                badgeBgColor = when {
                    struck -> 0
                    marked || valued -> colors.accentSoft
                    else -> p.overlayChip
                },
                badgeTextColor = when {
                    struck -> p.overlayDanger
                    marked || valued -> colors.accentInk
                    else -> p.onMedia
                },
            )

            HostPreviewStyle.GROUP,
            HostPreviewStyle.TABS,
            HostPreviewStyle.KEYBOARD,
            HostPreviewStyle.LIST,
            -> if (struck) {
                HostPreviewBlockVisual(
                    backgroundColor = colors.seg,
                    borderColor = colors.chipBorder,
                    textColor = colors.textDisabled,
                    secondaryTextColor = colors.textTertiary,
                    strikeThrough = true,
                    badgeText = "整块已隐藏",
                    badgeBgColor = colors.muted,
                    badgeTextColor = colors.accentInk,
                )
            } else {
                val containerBg = when (block.style) {
                    HostPreviewStyle.TABS, HostPreviewStyle.KEYBOARD -> colors.recessed
                    else -> colors.surface
                }
                HostPreviewBlockVisual(
                    backgroundColor = containerBg,
                    borderColor = colors.line,
                    textColor = colors.text,
                    secondaryTextColor = colors.textSecondary,
                    strikeThrough = false,
                    badgeText = when {
                        marked && markText != null -> markText
                        valText != null -> valText
                        else -> null
                    },
                    badgeBgColor = if (block.active || block.changed) colors.accentSoft else colors.muted,
                    badgeTextColor = if (block.active || block.changed) colors.accentInk else colors.textSecondary,
                )
            }

            HostPreviewStyle.ROW -> HostPreviewBlockVisual(
                backgroundColor = colors.surface,
                borderColor = colors.line,
                textColor = if (struck) colors.textDisabled else colors.text,
                secondaryTextColor = colors.textSecondary,
                strikeThrough = struck,
                badgeText = when {
                    struck -> "✕"
                    marked && markText != null -> markText
                    valText != null -> valText
                    else -> null
                },
                badgeBgColor = if (struck) colors.dangerSoft else colors.accentSoft,
                badgeTextColor = if (struck) colors.danger else colors.accentInk,
            )

            HostPreviewStyle.PLAIN -> HostPreviewBlockVisual(
                backgroundColor = when {
                    isContext -> colors.muted
                    struck -> colors.seg
                    (added && block.active) || valued || marked -> colors.accentSoft
                    else -> colors.surface
                },
                borderColor = when {
                    isContext -> 0
                    struck || (added && !block.active) -> colors.chipBorder
                    (added && block.active) || valued || marked -> colors.accent
                    else -> colors.line
                },
                textColor = when {
                    isContext -> colors.textSecondary
                    struck || (added && !block.active) -> colors.textDisabled
                    added || valued || marked -> colors.accentInk
                    else -> colors.text
                },
                secondaryTextColor = colors.textSecondary,
                strikeThrough = struck,
                badgeText = when {
                    struck -> "✕"
                    marked && markText != null -> markText
                    valText != null -> valText
                    else -> null
                },
                badgeBgColor = when {
                    struck -> 0
                    marked || valued -> colors.accentSoft
                    else -> colors.muted
                },
                badgeTextColor = when {
                    struck -> colors.danger
                    marked || valued -> colors.accentInk
                    else -> colors.textSecondary
                },
            )
        }
    }
}

/**
 * 宿主进程零依赖纯 View 拟真手机壳交互示意图组件（v2.5.0，零 Compose / 零 AndroidX / 零 `R.*`）：
 * - 所有配色消费 [ClearViewColors] 与 [ClearViewPreviewPalette]，全部尺寸经 [HostUi] 防宿主 AutoSize 污染；
 * - 内置拟真手机壳（`phoneBezel` + `9:41` 顶栏 + `homeIndicator` 底条）、深色 `MEDIA` 舞台与 `OVERLAY` 芯片；
 * - 支持 `GROUP` / `TABS` / `KEYBOARD` / `LIST` 整块折叠隐藏态、删除线 + `✕` 标记、G² 平滑圆角与 TalkBack 无障碍描述。
 */
@SuppressLint("ViewConstructor")
class HostPreviewView(
    context: Context,
    colors: ClearViewColors,
) : LinearLayout(context) {
    private var currentColors: ClearViewColors = colors
    private var ui: HostUi = HostUi(context, colors)
    private var lastPage: HostPreviewPage? = null
    private var lastOnTap: (HostPreviewBlock) -> Unit = {}
    private var lastOnLongPress: ((HostPreviewBlock) -> Unit)? = null

    init {
        orientation = VERTICAL
    }

    /** 运行时热更新配色并重绘当前已渲染示意图（浅深主题或强调色切换免重建实例）。 */
    fun updateColors(newColors: ClearViewColors) {
        currentColors = newColors
        ui = HostUi(context, newColors)
        val page = lastPage ?: return
        render(page, lastOnTap, lastOnLongPress)
    }

    /** 渲染完整页面示意图，支持点击切换与长按查看说明。 */
    @JvmOverloads
    fun render(
        page: HostPreviewPage,
        onTapBlock: (HostPreviewBlock) -> Unit = {},
        onLongPressBlock: ((HostPreviewBlock) -> Unit)? = null,
    ) {
        lastPage = page
        lastOnTap = onTapBlock
        lastOnLongPress = onLongPressBlock
        removeAllViews()

        val c = currentColors
        val p = c.preview

        // 顶部标题与修改计数胶囊
        val titleBar = LinearLayout(ui.viewContext).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ui.dp(2), ui.dp(2), ui.dp(2), ui.dp(8))
            val titleCol = LinearLayout(ui.viewContext).apply {
                orientation = VERTICAL
                addView(ui.text(page.title, ViewType.ITEM, c.text, bold = true, maxLines = 1))
                if (!page.note.isNullOrBlank()) {
                    addView(
                        ui.text(page.note, ViewType.CAPTION, c.textSecondary, maxLines = 2).apply {
                            setPadding(0, ui.dp(2), 0, 0)
                        },
                    )
                }
            }
            addView(titleCol, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = ui.dp(8)
            })
            val statusText = if (page.changedCount > 0) "已改 ${page.changedCount} 处" else "点块改 · 再点恢复"
            val statusBg = if (page.changedCount > 0) c.accentSoft else c.muted
            val statusFg = if (page.changedCount > 0) c.accentInk else c.textSecondary
            val statusPill = ui.text(statusText, ViewType.MICRO, statusFg, bold = true, maxLines = 1).apply {
                background = ui.rounded(statusBg, 999f)
                setPadding(ui.dp(9), ui.dp(4), ui.dp(9), ui.dp(4))
            }
            addView(statusPill)
        }
        addView(titleBar, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // 拟真手机壳外框
        val phoneFrame = LinearLayout(ui.viewContext).apply {
            orientation = VERTICAL
            background = ui.smoothRounded(c.ground, ViewRadius.HERO, p.phoneBezel, 1.5f)
            clipToOutline = true
        }

        // 状态栏（9:41 + 信号/电量微缩指示）
        val statusBar = LinearLayout(ui.viewContext).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ui.dp(16), ui.dp(6), ui.dp(16), ui.dp(5))
            addView(
                ui.text("9:41", ViewType.MICRO, c.textSecondary, bold = true, maxLines = 1),
                LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            val signal = View(ui.viewContext).apply {
                background = ui.rounded(withAlpha(c.textTertiary, 0x8C), 999f)
            }
            val battery = View(ui.viewContext).apply {
                background = ui.rounded(withAlpha(c.textSecondary, 0xB3), 2f)
            }
            addView(signal, LayoutParams(ui.dp(10), ui.dp(5)).apply { marginEnd = ui.dp(4) })
            addView(battery, LayoutParams(ui.dp(14), ui.dp(6)))
        }
        phoneFrame.addView(statusBar, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // 屏幕视口内容区
        val viewport = LinearLayout(ui.viewContext).apply {
            orientation = VERTICAL
            setPadding(ui.dp(8), ui.dp(2), ui.dp(8), ui.dp(6))
        }
        page.blocks.forEachIndexed { idx, block ->
            val blockView = buildBlock(block, insideMedia = false, onTapBlock, onLongPressBlock)
            viewport.addView(
                blockView,
                LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    if (idx < page.blocks.lastIndex) bottomMargin = ui.dp(6)
                },
            )
        }
        phoneFrame.addView(viewport, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // 底部 Home Indicator
        val indicatorBox = FrameLayout(ui.viewContext).apply {
            setPadding(0, ui.dp(4), 0, ui.dp(7))
            addView(
                View(ui.viewContext).apply {
                    background = ui.rounded(p.homeIndicator, 999f)
                },
                FrameLayout.LayoutParams(ui.dp(92), ui.dp(4), Gravity.CENTER),
            )
        }
        phoneFrame.addView(indicatorBox, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        addView(phoneFrame, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun buildBlock(
        block: HostPreviewBlock,
        insideMedia: Boolean,
        onTapBlock: (HostPreviewBlock) -> Unit,
        onLongPressBlock: ((HostPreviewBlock) -> Unit)?,
    ): View = when (block.style) {
        HostPreviewStyle.ROW -> buildRowBlock(block, insideMedia, onTapBlock, onLongPressBlock)
        HostPreviewStyle.MEDIA -> buildMediaBlock(block, onTapBlock, onLongPressBlock)
        HostPreviewStyle.GROUP, HostPreviewStyle.TABS -> buildSectionBlock(block, onTapBlock, onLongPressBlock)
        HostPreviewStyle.KEYBOARD -> buildKeyboardBlock(block, onTapBlock, onLongPressBlock)
        HostPreviewStyle.LIST -> buildListBlock(block, onTapBlock, onLongPressBlock)
        HostPreviewStyle.OVERLAY -> buildChipBlock(block, forceOverlay = true, onTapBlock, onLongPressBlock)
        HostPreviewStyle.PLAIN -> buildChipBlock(block, forceOverlay = insideMedia, onTapBlock, onLongPressBlock)
    }

    private fun buildRowBlock(
        block: HostPreviewBlock,
        insideMedia: Boolean,
        onTapBlock: (HostPreviewBlock) -> Unit,
        onLongPressBlock: ((HostPreviewBlock) -> Unit)?,
    ): View {
        val flow = PreviewFlowLayout(ui.viewContext, ui.dp(5), ui.dp(5))
        block.children.forEach { child ->
            flow.addView(buildBlock(child, insideMedia, onTapBlock, onLongPressBlock))
        }
        if (block.label.isBlank()) {
            bindBlockInteraction(flow, block, onTapBlock, onLongPressBlock)
            return flow
        }
        val visual = HostPreviewStyleMapper.resolve(block, currentColors)
        return LinearLayout(ui.viewContext).apply {
            orientation = VERTICAL
            background = ui.smoothRounded(visual.backgroundColor, 10f, visual.borderColor.takeIf { it != 0 }, 0.75f)
            clipToOutline = true
            setPadding(ui.dp(8), ui.dp(6), ui.dp(8), ui.dp(7))
            val headRow = LinearLayout(ui.viewContext).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(
                    ui.text(block.label, ViewType.CAPTION, visual.secondaryTextColor, bold = true, maxLines = 1).apply {
                        if (visual.strikeThrough) paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
                    },
                    LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                )
                if (visual.badgeText != null) {
                    addView(buildMiniBadge(visual.badgeText, visual.badgeBgColor, visual.badgeTextColor))
                }
            }
            addView(headRow, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            if (block.children.isNotEmpty()) {
                addView(flow, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = ui.dp(5)
                })
            }
            bindBlockInteraction(this, block, onTapBlock, onLongPressBlock)
        }
    }

    private fun buildMediaBlock(
        block: HostPreviewBlock,
        onTapBlock: (HostPreviewBlock) -> Unit,
        onLongPressBlock: ((HostPreviewBlock) -> Unit)?,
    ): View {
        val visual = HostPreviewStyleMapper.resolve(block, currentColors)
        return LinearLayout(ui.viewContext).apply {
            orientation = VERTICAL
            background = ui.smoothRounded(visual.backgroundColor, 10f)
            clipToOutline = true
            minimumHeight = ui.dp(56)
            setPadding(ui.dp(9), ui.dp(8), ui.dp(9), ui.dp(9))
            val headRow = LinearLayout(ui.viewContext).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(
                    ui.text(block.label, ViewType.CAPTION, visual.secondaryTextColor, bold = true, maxLines = 1).apply {
                        if (visual.strikeThrough) paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
                    },
                    LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                )
                if (visual.badgeText != null) {
                    addView(buildMiniBadge(visual.badgeText, visual.badgeBgColor, visual.badgeTextColor))
                }
            }
            addView(headRow, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            if (!visual.strikeThrough && block.children.isNotEmpty()) {
                val flow = PreviewFlowLayout(ui.viewContext, ui.dp(5), ui.dp(5))
                block.children.forEach { child ->
                    // 透传原始业务节点，仅由 buildChipBlock 按 insideMedia=true 应用 OVERLAY 视觉映射，确保回调始终收到原始模型
                    flow.addView(buildBlock(child, insideMedia = true, onTapBlock, onLongPressBlock))
                }
                addView(flow, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = ui.dp(6)
                })
            }
            bindBlockInteraction(this, block, onTapBlock, onLongPressBlock)
        }
    }

    private fun buildSectionBlock(
        block: HostPreviewBlock,
        onTapBlock: (HostPreviewBlock) -> Unit,
        onLongPressBlock: ((HostPreviewBlock) -> Unit)?,
    ): View {
        val visual = HostPreviewStyleMapper.resolve(block, currentColors)
        val collapsedHidden = visual.strikeThrough
        return LinearLayout(ui.viewContext).apply {
            orientation = VERTICAL
            background = ui.smoothRounded(visual.backgroundColor, 10f, visual.borderColor.takeIf { it != 0 }, 0.75f)
            clipToOutline = true
            setPadding(ui.dp(8), ui.dp(6), ui.dp(8), ui.dp(8))
            addView(buildContainerHeader(block, visual, collapsedHidden, onTapBlock, onLongPressBlock))
            if (!collapsedHidden && block.children.isNotEmpty()) {
                val flow = PreviewFlowLayout(ui.viewContext, ui.dp(5), ui.dp(5))
                block.children.forEach { child ->
                    flow.addView(buildBlock(child, insideMedia = false, onTapBlock, onLongPressBlock))
                }
                addView(flow, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = ui.dp(5)
                })
            }
        }
    }

    private fun buildKeyboardBlock(
        block: HostPreviewBlock,
        onTapBlock: (HostPreviewBlock) -> Unit,
        onLongPressBlock: ((HostPreviewBlock) -> Unit)?,
    ): View {
        val visual = HostPreviewStyleMapper.resolve(block, currentColors)
        val collapsedHidden = visual.strikeThrough
        val c = currentColors
        return LinearLayout(ui.viewContext).apply {
            orientation = VERTICAL
            background = ui.smoothRounded(visual.backgroundColor, 10f, visual.borderColor.takeIf { it != 0 }, 0.75f)
            clipToOutline = true
            setPadding(ui.dp(8), ui.dp(6), ui.dp(8), ui.dp(8))
            addView(buildContainerHeader(block, visual, collapsedHidden, onTapBlock, onLongPressBlock))
            if (!collapsedHidden) {
                if (block.children.isNotEmpty()) {
                    val flow = PreviewFlowLayout(ui.viewContext, ui.dp(5), ui.dp(5))
                    block.children.forEach { child ->
                        flow.addView(buildBlock(child, insideMedia = false, onTapBlock, onLongPressBlock))
                    }
                    addView(flow, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        topMargin = ui.dp(5)
                    })
                }
                val keysCol = LinearLayout(ui.viewContext).apply {
                    orientation = VERTICAL
                }
                val keyRows = intArrayOf(10, 9, 7)
                keyRows.forEachIndexed { rowIdx, count ->
                    val row = LinearLayout(ui.viewContext).apply { orientation = HORIZONTAL }
                    repeat(count) { idx ->
                        row.addView(
                            View(ui.viewContext).apply {
                                background = ui.rounded(c.surface, 4f, c.line, 0.5f)
                            },
                            LayoutParams(0, ui.dp(14), 1f).apply {
                                if (idx < count - 1) marginEnd = ui.dp(3)
                            },
                        )
                    }
                    keysCol.addView(
                        row,
                        LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                            if (rowIdx > 0) topMargin = ui.dp(4)
                        },
                    )
                }
                val spaceRow = LinearLayout(ui.viewContext).apply {
                    orientation = HORIZONTAL
                    addView(
                        View(ui.viewContext).apply { background = ui.rounded(c.muted, 4f) },
                        LayoutParams(0, ui.dp(14), 1.2f).apply { marginEnd = ui.dp(4) },
                    )
                    addView(
                        View(ui.viewContext).apply { background = ui.rounded(c.surface, 4f, c.line, 0.5f) },
                        LayoutParams(0, ui.dp(14), 4f).apply { marginEnd = ui.dp(4) },
                    )
                    addView(
                        View(ui.viewContext).apply { background = ui.rounded(c.accentSoft, 4f) },
                        LayoutParams(0, ui.dp(14), 1.5f),
                    )
                }
                keysCol.addView(spaceRow, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = ui.dp(4)
                })
                addView(keysCol, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = ui.dp(6)
                })
            }
        }
    }

    private fun buildListBlock(
        block: HostPreviewBlock,
        onTapBlock: (HostPreviewBlock) -> Unit,
        onLongPressBlock: ((HostPreviewBlock) -> Unit)?,
    ): View {
        val visual = HostPreviewStyleMapper.resolve(block, currentColors)
        val collapsedHidden = visual.strikeThrough
        return LinearLayout(ui.viewContext).apply {
            orientation = VERTICAL
            background = ui.smoothRounded(visual.backgroundColor, 10f, visual.borderColor.takeIf { it != 0 }, 0.75f)
            clipToOutline = true
            setPadding(ui.dp(8), ui.dp(6), ui.dp(8), ui.dp(8))
            addView(buildContainerHeader(block, visual, collapsedHidden, onTapBlock, onLongPressBlock))
            if (!collapsedHidden && block.children.isNotEmpty()) {
                block.children.forEachIndexed { idx, child ->
                    val rowView = buildListItemRow(child, onTapBlock, onLongPressBlock)
                    addView(
                        rowView,
                        LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                            topMargin = if (idx == 0) ui.dp(5) else ui.dp(4)
                        },
                    )
                }
            }
        }
    }

    private fun buildListItemRow(
        block: HostPreviewBlock,
        onTapBlock: (HostPreviewBlock) -> Unit,
        onLongPressBlock: ((HostPreviewBlock) -> Unit)?,
    ): View {
        val visual = HostPreviewStyleMapper.resolve(block, currentColors)
        return LinearLayout(ui.viewContext).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = ui.dp(32)
            background = ui.smoothRounded(visual.backgroundColor, 7f, visual.borderColor.takeIf { it != 0 }, 0.75f)
            clipToOutline = true
            setPadding(ui.dp(8), ui.dp(5), ui.dp(8), ui.dp(5))
            val dot = View(ui.viewContext).apply {
                background = ui.rounded(withAlpha(visual.textColor, 0x33), 999f)
            }
            addView(dot, LayoutParams(ui.dp(12), ui.dp(12)).apply { marginEnd = ui.dp(7) })
            val displayText = formatBlockLabel(block)
            val labelTv = ui.text(displayText, ViewType.CAPTION, visual.textColor, bold = block.active && !visual.strikeThrough, maxLines = 1).apply {
                if (visual.strikeThrough) paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
            }
            addView(labelTv, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val trailing = visual.badgeText
            if (trailing != null) {
                addView(
                    buildMiniBadge(trailing, visual.badgeBgColor, visual.badgeTextColor),
                    LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        marginStart = ui.dp(6)
                    },
                )
            }
            bindBlockInteraction(this, block, onTapBlock, onLongPressBlock)
        }
    }

    private fun buildContainerHeader(
        block: HostPreviewBlock,
        visual: HostPreviewBlockVisual,
        collapsedHidden: Boolean,
        onTapBlock: (HostPreviewBlock) -> Unit,
        onLongPressBlock: ((HostPreviewBlock) -> Unit)?,
    ): LinearLayout = LinearLayout(ui.viewContext).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val titleTv = ui.text(block.label, ViewType.CAPTION, if (collapsedHidden) visual.textColor else visual.secondaryTextColor, bold = true, maxLines = 1).apply {
            if (collapsedHidden) paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
        }
        addView(titleTv, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val canToggleWhole = block.tappable && block.effect != HostPreviewEffect.CONTEXT
        if (canToggleWhole) {
            val actionLabel = when {
                collapsedHidden -> "已隐藏 · 恢复"
                block.effect == HostPreviewEffect.HIDE -> "整块隐藏"
                visual.badgeText != null -> visual.badgeText
                else -> "切换"
            }
            val toggleBtn = ui.text(actionLabel, ViewType.MICRO, currentColors.accentInk, bold = true, maxLines = 1).apply {
                setPadding(ui.dp(6), ui.dp(3), ui.dp(6), ui.dp(3))
                background = ui.rounded(if (collapsedHidden) currentColors.muted else currentColors.accentSoft, 6f)
                bindBlockInteraction(this, block, onTapBlock, onLongPressBlock)
            }
            addView(toggleBtn, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = ui.dp(6)
            })
        } else if (visual.badgeText != null) {
            addView(
                buildMiniBadge(visual.badgeText, visual.badgeBgColor, visual.badgeTextColor),
                LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginStart = ui.dp(6)
                },
            )
        }
    }

    private fun buildChipBlock(
        block: HostPreviewBlock,
        forceOverlay: Boolean,
        onTapBlock: (HostPreviewBlock) -> Unit,
        onLongPressBlock: ((HostPreviewBlock) -> Unit)?,
    ): View {
        val effective = if (forceOverlay && block.style != HostPreviewStyle.OVERLAY) {
            block.copy(style = HostPreviewStyle.OVERLAY)
        } else {
            block
        }
        val visual = HostPreviewStyleMapper.resolve(effective, currentColors)
        val overlay = effective.style == HostPreviewStyle.OVERLAY
        val cornerDp = if (overlay) 6f else 7f
        val chip = LinearLayout(ui.viewContext).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = ui.dp(if (overlay) 26 else 30)
            background = ui.smoothRounded(visual.backgroundColor, cornerDp, visual.borderColor.takeIf { it != 0 }, 0.75f)
            clipToOutline = true
            setPadding(ui.dp(8), ui.dp(4), ui.dp(8), ui.dp(4))
        }
        val labelTv = ui.text(
            value = formatBlockLabel(effective),
            sp = ViewType.CAPTION,
            color = visual.textColor,
            bold = effective.active && !visual.strikeThrough && effective.effect != HostPreviewEffect.CONTEXT,
            maxLines = 1,
        ).apply {
            ellipsize = TextUtils.TruncateAt.END
            if (visual.strikeThrough) {
                paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
            }
        }
        chip.addView(labelTv)

        val badge = visual.badgeText
        if (badge != null && (badge != effective.valueLabel || !effective.label.contains(badge))) {
            if (badge == "✕") {
                val crossTv = ui.text("✕", ViewType.CAPTION, visual.badgeTextColor, bold = true, maxLines = 1).apply {
                    setPadding(ui.dp(4), 0, 0, 0)
                }
                chip.addView(crossTv)
            } else {
                chip.addView(
                    buildMiniBadge(badge, visual.badgeBgColor, visual.badgeTextColor),
                    LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        marginStart = ui.dp(4)
                    },
                )
            }
        }
        bindBlockInteraction(chip, block, onTapBlock, onLongPressBlock)
        return chip
    }

    private fun buildMiniBadge(text: String, bgColor: Int, textColor: Int): TextView =
        ui.text(text, ViewType.MICRO, textColor, bold = true, maxLines = 1).apply {
            typeface = Typeface.DEFAULT_BOLD
            if (bgColor != 0) {
                background = ui.rounded(bgColor, 4f)
                setPadding(ui.dp(5), ui.dp(1), ui.dp(5), ui.dp(1))
            }
        }

    private fun formatBlockLabel(block: HostPreviewBlock): String {
        val base = when {
            block.effect == HostPreviewEffect.ADD && !block.active -> "+ ${block.label}"
            else -> block.label
        }
        val valLabel = block.valueLabel?.takeIf { it.isNotBlank() }
        return if (valLabel != null && !base.contains(valLabel)) "$base · $valLabel" else base
    }

    private fun bindBlockInteraction(
        target: View,
        block: HostPreviewBlock,
        onTapBlock: (HostPreviewBlock) -> Unit,
        onLongPressBlock: ((HostPreviewBlock) -> Unit)?,
    ) {
        val interactive = block.tappable && block.effect != HostPreviewEffect.CONTEXT
        target.contentDescription = buildAccessibilityDescription(block)
        if (!interactive) {
            target.isClickable = false
            target.isFocusable = false
            return
        }
        target.isClickable = true
        target.isFocusable = true
        target.isSelected = block.active
        target.accessibilityDelegate = ui.checkableDelegate(CheckBox::class.java.name) { block.active }
        target.setOnClickListener { v ->
            val haptic = when (block.effect) {
                HostPreviewEffect.VALUE -> HostHaptic.TICK
                else -> if (!block.active) HostHaptic.TOGGLE_ON else HostHaptic.TOGGLE_OFF
            }
            HostHaptics.perform(v, haptic)
            onTapBlock(block)
        }
        if (onLongPressBlock != null) {
            target.setOnLongClickListener { v ->
                HostHaptics.perform(v, HostHaptic.LONG_PRESS)
                onLongPressBlock(block)
                true
            }
        }
    }

    private fun buildAccessibilityDescription(block: HostPreviewBlock): String {
        val stateText = when {
            block.effect == HostPreviewEffect.CONTEXT || !block.tappable -> "页面示意元素"
            block.effect == HostPreviewEffect.HIDE && block.active -> "已隐藏，点击恢复"
            block.effect == HostPreviewEffect.HIDE -> "正常显示，点击隐藏"
            block.effect == HostPreviewEffect.ADD && block.active -> "已新增，点击关闭"
            block.effect == HostPreviewEffect.ADD -> "未新增，点击开启"
            block.effect == HostPreviewEffect.VALUE && !block.valueLabel.isNullOrBlank() -> "当前 ${block.valueLabel}，点击切换"
            block.active && !block.mark.isNullOrBlank() -> "已开启，${block.mark}"
            block.active -> "已开启"
            else -> "未开启"
        }
        return if (block.label.isBlank()) stateText else "${block.label}，$stateText"
    }

    private fun withAlpha(argb: Int, alpha: Int): Int =
        (argb and 0x00FFFFFF) or ((alpha and 0xFF) shl 24)

    private class PreviewFlowLayout(
        context: Context,
        private val hGapPx: Int,
        private val vGapPx: Int,
    ) : ViewGroup(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val maxW = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) {
                Int.MAX_VALUE
            } else {
                MeasureSpec.getSize(widthMeasureSpec)
            }
            val availW = (maxW - paddingLeft - paddingRight).coerceAtLeast(0)
            var lineW = 0
            var lineH = 0
            var totalH = paddingTop + paddingBottom
            var measuredW = 0
            for (i in 0 until childCount) {
                val child = getChildAt(i)
                if (child.visibility == View.GONE) continue
                val childWidthSpec = if (maxW == Int.MAX_VALUE) {
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
                } else {
                    MeasureSpec.makeMeasureSpec(availW, MeasureSpec.AT_MOST)
                }
                child.measure(childWidthSpec, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
                val cw = child.measuredWidth
                val ch = child.measuredHeight
                if (lineW > 0 && lineW + hGapPx + cw > availW) {
                    totalH += lineH + vGapPx
                    measuredW = maxOf(measuredW, lineW)
                    lineW = cw
                    lineH = ch
                } else {
                    lineW = if (lineW == 0) cw else lineW + hGapPx + cw
                    lineH = maxOf(lineH, ch)
                }
            }
            if (lineH > 0) {
                totalH += lineH
                measuredW = maxOf(measuredW, lineW)
            }
            setMeasuredDimension(
                resolveSize(measuredW + paddingLeft + paddingRight, widthMeasureSpec),
                resolveSize(totalH, heightMeasureSpec),
            )
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val availW = (r - l - paddingLeft - paddingRight).coerceAtLeast(0)
            val isRtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
            var x = 0
            var y = paddingTop
            var lineH = 0
            for (i in 0 until childCount) {
                val child = getChildAt(i)
                if (child.visibility == View.GONE) continue
                val cw = child.measuredWidth
                val ch = child.measuredHeight
                if (x > 0 && x + cw > availW) {
                    x = 0
                    y += lineH + vGapPx
                    lineH = 0
                }
                val childLeft = if (isRtl) {
                    (r - l - paddingRight - x - cw).coerceAtLeast(paddingLeft)
                } else {
                    paddingLeft + x
                }
                child.layout(childLeft, y, childLeft + cw, y + ch)
                x += cw + hGapPx
                lineH = maxOf(lineH, ch)
            }
        }
    }
}

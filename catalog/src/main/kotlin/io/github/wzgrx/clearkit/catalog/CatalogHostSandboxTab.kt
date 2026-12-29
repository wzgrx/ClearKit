package io.github.wzgrx.clearkit.catalog

import android.app.Activity
import android.view.Gravity
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.wzgrx.clearkit.ui.components.Card
import io.github.wzgrx.clearkit.ui.components.CardSurface
import io.github.wzgrx.clearkit.ui.components.ClearCardGroup
import io.github.wzgrx.clearkit.ui.components.LocalClearToast
import io.github.wzgrx.clearkit.ui.components.NavRow
import io.github.wzgrx.clearkit.ui.components.SwitchRow
import io.github.wzgrx.clearkit.ui.components.Text
import io.github.wzgrx.clearkit.ui.icons.ClearIcons
import io.github.wzgrx.clearkit.ui.shell.LazyPageFrame
import io.github.wzgrx.clearkit.ui.theme.Clear
import io.github.wzgrx.clearkit.view.ClearExperimentalApi
import io.github.wzgrx.clearkit.view.ClearViewColors
import io.github.wzgrx.clearkit.view.HostAdaptCard
import io.github.wzgrx.clearkit.view.HostAdaptCardMode
import io.github.wzgrx.clearkit.view.HostAdaptCardState
import io.github.wzgrx.clearkit.view.HostAsyncTask
import io.github.wzgrx.clearkit.view.HostAsyncTaskRunner
import io.github.wzgrx.clearkit.view.HostCapsuleConfig
import io.github.wzgrx.clearkit.view.HostCapsuleSize
import io.github.wzgrx.clearkit.view.HostDialog
import io.github.wzgrx.clearkit.view.HostFloatingCapsule
import io.github.wzgrx.clearkit.view.HostFloatingPanel
import io.github.wzgrx.clearkit.view.HostFloatingPanelConfig
import io.github.wzgrx.clearkit.view.HostIcon
import io.github.wzgrx.clearkit.view.HostNavController
import io.github.wzgrx.clearkit.view.HostNavPage
import io.github.wzgrx.clearkit.view.HostNavPanel
import io.github.wzgrx.clearkit.view.HostPickerOption
import io.github.wzgrx.clearkit.view.HostPreviewBlock
import io.github.wzgrx.clearkit.view.HostPreviewEffect
import io.github.wzgrx.clearkit.view.HostPreviewPage
import io.github.wzgrx.clearkit.view.HostPreviewStyle
import io.github.wzgrx.clearkit.view.HostPreviewView
import io.github.wzgrx.clearkit.view.HostSheet
import io.github.wzgrx.clearkit.view.HostToast
import io.github.wzgrx.clearkit.view.HostToastTone
import io.github.wzgrx.clearkit.view.HostToolColumnMode
import io.github.wzgrx.clearkit.view.HostToolItem
import io.github.wzgrx.clearkit.view.HostToolPanel
import io.github.wzgrx.clearkit.view.HostToolPanelConfig
import io.github.wzgrx.clearkit.view.HostTouchBox
import io.github.wzgrx.clearkit.view.HostUi
import io.github.wzgrx.clearkit.view.ProgressToken
import io.github.wzgrx.clearkit.view.ViewHue
import io.github.wzgrx.clearkit.view.clearViewColors
import java.util.concurrent.Executors

@Composable
internal fun HostViewCatalogTab(
    activity: Activity?,
    preset: CatalogAccentPreset,
    dark: Boolean,
    highContrast: Boolean,
    onBindCapsule: (HostFloatingCapsule?) -> Unit,
) {
    val toast = LocalClearToast.current
    val hostColors = remember(preset, dark, highContrast) { clearViewColors(preset.view, dark = dark, highContrast = highContrast) }
    var capsuleOn by remember { mutableStateOf(false) }
    var blurSheet by remember { mutableStateOf(true) }
    var latestProgressToken by remember { mutableStateOf<ProgressToken?>(null) }
    var adaptCardRef by remember { mutableStateOf<HostAdaptCard?>(null) }
    var hostHideSplash by remember { mutableStateOf(true) }
    var hostHideFeedAd by remember { mutableStateOf(true) }
    var hostAddSave by remember { mutableStateOf(false) }

    LazyPageFrame(
        title = "宿主 View 套件",
        subtitle = ":clearkit-view $APP_VERSION_TAG 零 Compose / 零资源依赖",
        back = false,
    ) {
        item(key = "host_icons_strip") {
            CardSurface(applyGutter = true, modifier = Modifier.padding(bottom = 12.dp)) {
                Text("纯 Canvas 矢量图标（HostIcons · 零字体豆腐块）", style = Clear.type.itemStrong, color = Clear.colors.text)
                Spacer(Modifier.height(8.dp))
                AndroidView(
                    modifier = Modifier.fillMaxWidth(),
                    factory = { ctx ->
                        HorizontalScrollView(ctx).apply {
                            isHorizontalScrollBarEnabled = false
                        }
                    },
                    update = { hsv ->
                        hsv.removeAllViews()
                        val ui = HostUi(hsv.context, hostColors)
                        val row = LinearLayout(ui.viewContext).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                        }
                        HostIcon.entries.forEachIndexed { idx, ic ->
                            val badge = LinearLayout(ui.viewContext).apply {
                                orientation = LinearLayout.VERTICAL
                                gravity = Gravity.CENTER
                                background = ui.smoothRounded(hostColors.recessed, 10f)
                                setPadding(ui.dp(10), ui.dp(8), ui.dp(10), ui.dp(8))
                                addView(ui.icon(ic, tintColor = hostColors.accentInk, sizeDp = 18))
                            }
                            row.addView(
                                badge,
                                LinearLayout.LayoutParams(
                                    LinearLayout.LayoutParams.WRAP_CONTENT,
                                    LinearLayout.LayoutParams.WRAP_CONTENT,
                                ).apply {
                                    if (idx > 0) marginStart = ui.dp(6)
                                },
                            )
                        }
                        hsv.addView(row)
                    },
                )
            }
        }
        item(key = "host_preview_view") {
            CardSurface(applyGutter = true, modifier = Modifier.padding(bottom = 12.dp)) {
                Text("纯 View 实物预览组件（HostPreviewView · 零 Compose）", style = Clear.type.itemStrong, color = Clear.colors.text)
                Spacer(Modifier.height(8.dp))
                val changedCount = listOf(hostHideSplash, hostHideFeedAd, hostAddSave).count { it }
                AndroidView(
                    modifier = Modifier.fillMaxWidth(),
                    factory = { ctx -> HostPreviewView(ctx, hostColors) },
                    update = { view ->
                        view.updateColors(hostColors)
                        view.render(
                            page = HostPreviewPage(
                                title = "宿主首页示意图",
                                note = "直接消费 ClearViewPreviewPalette，点击图块实时切换",
                                changedCount = changedCount,
                                blocks = listOf(
                                    HostPreviewBlock(
                                        id = "stage",
                                        label = "焦点媒体区",
                                        style = HostPreviewStyle.MEDIA,
                                        effect = HostPreviewEffect.CONTEXT,
                                        children = listOf(
                                            HostPreviewBlock(
                                                id = "splash",
                                                label = "开屏广告",
                                                style = HostPreviewStyle.OVERLAY,
                                                effect = HostPreviewEffect.HIDE,
                                                active = hostHideSplash,
                                            ),
                                            HostPreviewBlock(
                                                id = "save",
                                                label = "保存原图",
                                                style = HostPreviewStyle.OVERLAY,
                                                effect = HostPreviewEffect.ADD,
                                                active = hostAddSave,
                                            ),
                                        ),
                                    ),
                                    HostPreviewBlock(
                                        id = "feed_group",
                                        label = "信息流",
                                        style = HostPreviewStyle.GROUP,
                                        effect = HostPreviewEffect.CONTEXT,
                                        children = listOf(
                                            HostPreviewBlock(
                                                id = "ctx",
                                                label = "正文内容",
                                                effect = HostPreviewEffect.CONTEXT,
                                            ),
                                            HostPreviewBlock(
                                                id = "feed_ad",
                                                label = "推广横幅",
                                                effect = HostPreviewEffect.HIDE,
                                                active = hostHideFeedAd,
                                            ),
                                        ),
                                    ),
                                ),
                            ),
                            onTapBlock = { block ->
                                when (block.id) {
                                    "splash" -> hostHideSplash = !hostHideSplash
                                    "feed_ad" -> hostHideFeedAd = !hostHideFeedAd
                                    "save" -> hostAddSave = !hostAddSave
                                }
                            },
                        )
                    },
                )
            }
        }
        item(key = "host_controls") {
            ClearCardGroup(title = "在当前窗口实时体验宿主纯 View 组件") {
                item {
                    SwitchRow(
                        title = "挂载免权限悬浮胶囊（HostFloatingCapsule）",
                        summary = "支持底部拖藏暂隐、撤销 Toast、IME 避让与 2×2 圆点图标",
                        checked = capsuleOn,
                        onChange = { next ->
                            capsuleOn = next
                            val act = activity
                            if (next && act != null) {
                                val cap = HostFloatingCapsule(
                                    colors = hostColors,
                                    config = HostCapsuleConfig(
                                        badgeText = "净",
                                        size = HostCapsuleSize.MEDIUM,
                                        showGridDotsIcon = true,
                                        enableDragToHide = true,
                                        activeIndicator = true,
                                    ),
                                    onTap = { anchor, onRight ->
                                        openSampleToolPanel(act, anchor, onRight, hostColors)
                                    },
                                    onLongPress = {
                                        HostToast.show(act, hostColors, "已触发悬浮胶囊长按快捷动作")
                                    },
                                )
                                cap.attach(act)
                                onBindCapsule(cap)
                            } else {
                                onBindCapsule(null)
                            }
                        },
                    )
                }
                item { SwitchRow("抽屉开启 Android 12+ 背景虚化", checked = blurSheet, onChange = { blurSheet = it }) }
                item {
                    NavRow("拉起宿主可拖拽抽屉（HostSheet）", value = "G² 圆角", icon = ClearIcons.Layers) {
                        val act = activity
                        if (act != null) openSampleHostSheet(act, hostColors, blurSheet)
                        else toast?.show("需在真机 Activity 中体验宿主 View 浮层")
                    }
                }
                item {
                    NavRow("打开拼音可搜选择器（HostSheet.picker）", value = "ICU 拼音", icon = ClearIcons.Search) {
                        val act = activity
                        if (act != null) {
                            HostSheet.picker(
                                activity = act,
                                title = "宿主端拼音搜索选择",
                                options = listOf(
                                    HostPickerOption("ad", "信息流广告拦截", "支持拼音首字母 xxl", keywords = "feed ad"),
                                    HostPickerOption("splash", "开屏极速跳过", "支持拼音首字母 kp", keywords = "splash"),
                                    HostPickerOption("watermark", "无水印原图保存", "支持拼音首字母 wsy", keywords = "download"),
                                ),
                                selectedValue = "ad",
                                colors = hostColors,
                            ) { selected ->
                                HostToast.show(act, hostColors, "已选中：$selected", tone = HostToastTone.OK)
                            }
                        } else {
                            toast?.show("需在真机 Activity 中体验宿主 View 浮层")
                        }
                    }
                }
                item {
                    NavRow("打开锚定工具面板（HostToolPanel）", value = "自动列数", icon = ClearIcons.Grid) {
                        val act = activity
                        if (act != null) {
                            openSampleToolPanel(act, HostTouchBox(700f, 520f, 820f, 640f), true, hostColors)
                        } else {
                            toast?.show("需在真机 Activity 中体验宿主 View 浮层")
                        }
                    }
                }
                item {
                    NavRow("打开多页导航宿主面板（HostNavPanel）", value = "路由栈", icon = ClearIcons.Menu) {
                        val act = activity
                        if (act != null) openSampleNavPanel(act, hostColors)
                        else toast?.show("需在真机 Activity 中体验宿主 View 浮层")
                    }
                }
                item {
                    NavRow("展示跨页适配顶卡（HostAdaptCard）", value = "可上滑收折", icon = ClearIcons.Refresh) {
                        val act = activity
                        if (act != null) {
                            val card = adaptCardRef ?: HostAdaptCard(hostColors).also { adaptCardRef = it }
                            card.show(
                                activity = act,
                                state = HostAdaptCardState(
                                    mode = HostAdaptCardMode.ADAPTING,
                                    title = "宿主版本本机适配中",
                                    subtitle = "支持上滑收折为边沿小胶囊，切页自动跟随",
                                    statusBadge = "适配中",
                                    tone = HostToastTone.INFO,
                                    progress = 0.68f,
                                    counterLeft = "已验证 17/25",
                                    counterRight = "68%",
                                    primaryActionLabel = "收折胶囊",
                                    onPrimaryAction = { card.collapseToEdgePill(act, "适配 68%") },
                                    secondaryActionLabel = "关闭",
                                    onSecondaryAction = { card.dismiss() },
                                    collapsedPillLabel = "适配 68%",
                                ),
                            )
                        } else {
                            toast?.show("需在真机 Activity 中体验宿主 View 浮层")
                        }
                    }
                }
                item {
                    NavRow("打开数值输入校验弹窗（HostDialog.numberInput）", value = "区间校验", icon = ClearIcons.Shield) {
                        val act = activity
                        if (act != null) {
                            HostDialog.numberInput(
                                activity = act,
                                title = "悬浮球不透明度",
                                colors = hostColors,
                                initial = 88,
                                min = 30,
                                max = 100,
                                unit = "%",
                                subtitle = "内置无灰泥窗口、恢复默认与范围错误提示",
                                resetLabel = "恢复默认",
                                defaultValue = 90,
                            ) { v ->
                                HostToast.show(act, hostColors, "已设置不透明度：$v%", tone = HostToastTone.OK)
                            }
                        } else {
                            toast?.show("需在真机 Activity 中体验宿主 View 浮层")
                        }
                    }
                }
                item {
                    NavRow("打开可拖可缩放悬浮面板（HostFloatingPanel）", value = "360° 拖拽", icon = ClearIcons.FloatingBall) {
                        val act = activity
                        if (act != null) {
                            HostFloatingPanel.show(
                                activity = act,
                                colors = hostColors,
                                config = HostFloatingPanelConfig(title = "宿主悬浮工具窗", subtitle = "拖顶栏移动 · 拖底角缩放"),
                            ) { body ->
                                body.addView(metricRow(listOf(metricTile("命中", "491"), metricTile("耗时", "248ms"))))
                                body.addView(flowChipGroup(listOf("正则", "广告", "G²圆角", "无灰泥"), selectedIndices = setOf(0, 2)) { _, _ -> })
                            }
                        } else {
                            toast?.show("需在真机 Activity 中体验宿主 View 浮层")
                        }
                    }
                }
                item {
                    NavRow("弹出宿主提示条（HostToast）", value = "叠层感知", icon = ClearIcons.Bell) {
                        val act = activity
                        if (act != null) {
                            HostToast.show(act, hostColors, "已拦截 1 条宿主开屏请求", detail = "自动挂到最顶层叠窗 · 按住暂停", action = "撤销") {}
                        }
                    }
                }
                item {
                    NavRow("展示宿主顶部进度胶囊（ProgressToken）", value = "72%", icon = ClearIcons.Refresh) {
                        val act = activity
                        if (act != null) {
                            val token = HostToast.progress(
                                activity = act,
                                colors = hostColors,
                                label = "宿主本机适配 18/25（点按隐藏）",
                                fraction = 0.72f,
                                token = latestProgressToken,
                            ) {
                                HostToast.hideProgress(latestProgressToken)
                            }
                            latestProgressToken = token
                        }
                    }
                }
                item {
                    NavRow("悬浮窗实测沙盒（v2.8.0 异步任务 + 进度所有权）", value = "真机沙盒", icon = ClearIcons.Terminal) {
                        val act = activity
                        if (act != null) {
                            launchV28FloatingSandbox(act, hostColors)
                        } else {
                            toast?.show("需在真机 Activity 中打开悬浮窗实测沙盒")
                        }
                    }
                }
            }
        }
        item(key = "host_info") {
            Card {
                Text("为什么独立维护 :clearkit-view？", style = Clear.type.itemStrong, color = Clear.colors.text)
                Spacer(Modifier.height(6.dp))
                Text(
                    "LSPosed 模块运行在宿主进程内时，无法安全初始化 Compose 运行时或读取模块 R 资源。ClearKit $APP_VERSION_TAG 将宿主上下文防污染、动效与模糊降级、纯 Canvas 矢量图标、分层触摸闸门、多窗口叠层栈、锚定工具面板、多页导航面板与跨页适配顶卡全部沉淀为纯代码 View，一套设计同时覆盖 App 端与宿主端。",
                    style = Clear.type.body,
                    color = Clear.colors.textSecondary,
                )
            }
        }
    }
}

private fun openSampleToolPanel(
    activity: Activity,
    anchor: HostTouchBox,
    anchorOnRight: Boolean,
    colors: ClearViewColors,
) {
    HostToolPanel.show(
        activity = activity,
        anchor = anchor,
        anchorOnRight = anchorOnRight,
        colors = colors,
        config = HostToolPanelConfig(
            title = "宿主快捷工具箱",
            subtitle = "自动列数重排 · 拖底角缩放",
            columnMode = HostToolColumnMode.AUTO,
        ),
        items = listOf(
            HostToolItem.QuickSwitch("ad", "去开屏广告", checked = true, badge = "生效") { on ->
                HostToast.show(activity, colors, if (on) "已开启去开屏" else "已关闭去开屏")
            },
            HostToolItem.QuickSwitch("feed", "净化推荐流", checked = false) { on ->
                HostToast.show(activity, colors, if (on) "已开启推荐流净化" else "已关闭推荐流净化")
            },
            HostToolItem.Action("copy", "复制当前诊断", icon = HostIcon.Copy) {
                HostToast.show(activity, colors, "已复制诊断信息", tone = HostToastTone.OK)
            },
            HostToolItem.Action(
                id = "locked_act",
                title = "高级调试开关",
                icon = HostIcon.Lock,
                enabled = false,
                disabledReason = "需先在主应用开启实验模式",
            ) {},
        ),
        onFooterPrimary = { openSampleNavPanel(activity, colors) },
    )
}

private fun openSampleNavPanel(activity: Activity, colors: ClearViewColors) {
    val detailPage = object : HostNavPage {
        override val route: String = "detail"
        override val title: String = "过滤规则明细"
        override val subtitle: String = "支持 API 34+ 预测性跟手返回与内建对话层"
        override val searchable: Boolean = true
        override val searchHint: String = "搜索过滤规则…"

        override fun HostUi.render(container: LinearLayout, query: String, nav: HostNavController) {
            val rules = listOf("开屏广告过滤", "推荐横幅净化", "摇一摇防误触", "隐私追踪拦截")
                .filter { query.isBlank() || it.contains(query, ignoreCase = true) }
            container.addView(
                card(
                    rules.map { rule ->
                        switchRow(rule, checked = true) {}
                    },
                ),
            )
            nav.setFooter { footerBox ->
                footerBox.addView(
                    pillButton("内建确认弹窗", primary = true) {
                        nav.showConfirmDialog(
                            title = "重置本页规则？",
                            message = "面板内建对话层不脱离宿主导航栈。",
                            danger = true,
                        ) {
                            HostToast.show(activity, colors, "已重置本页规则", tone = HostToastTone.OK)
                        }
                    },
                )
            }
        }
    }

    val rootPage = object : HostNavPage {
        override val route: String = "root"
        override val title: String = "宿主多页导航面板"
        override val subtitle: String = "HostNavPanel · 视差转场 + 滚动位置记忆"

        override fun HostUi.render(container: LinearLayout, query: String, nav: HostNavController) {
            nav.setFooter(null)
            container.addView(
                card(
                    listOf(
                        actionRow("进入过滤规则明细", summary = "体验前进视差与返回滚动记忆", value = "4 条") {
                            nav.push(detailPage)
                        },
                        toggleRow("夜间自动跟随宿主", summary = "演示 ToggleRow 可控句柄", checked = colors.dark) {}.view,
                    ),
                ),
            )
        }
    }

    HostNavPanel.show(activity = activity, rootPage = rootPage, colors = colors)
}

private fun openSampleHostSheet(activity: Activity, colors: ClearViewColors, blur: Boolean) {
    var sheetRef: HostSheet? = null
    sheetRef = HostSheet.show(
        activity = activity,
        title = "宿主内快速净化面板",
        subtitle = "纯 View $APP_VERSION_TAG · G² 圆角 + 滚动顶线",
        colors = colors,
        blurBackdrop = blur,
    ) { container ->
        container.addView(sectionHeader("快捷控制", actionLabel = "更多") { HostToast.show(activity, colors, "点按了分组动作") })
        container.addView(searchBar(hint = "筛选宿主功能…") {})
        container.addView(
            card(
                listOf(
                    switchRow("去除信息流广告卡片", "修改立即在宿主生效", checked = true, badge = "推荐", changed = true) {},
                    sliderRow("悬浮球不透明度", min = 30, max = 100, value = 88, format = { "$it%" }) {},
                    actionRow("关闭当前面板", value = "点击或下拉", valueTone = HostToastTone.OK) { sheetRef?.dismiss() },
                ),
            ),
        )
        container.addView(hueBadge("ViewHue 场景标签", ViewHue.TEAL))
        container.addView(codeBlock("status=OK, mode=G2, dim=clean, ver=$APP_VERSION", title = "诊断快照"))
    }
}

@OptIn(ClearExperimentalApi::class)
private fun launchV28FloatingSandbox(activity: Activity, colors: ClearViewColors) {
    val sandboxPool = Executors.newSingleThreadExecutor()
    var activeTask: HostAsyncTask? = null
    HostSheet.show(
        activity = activity,
        title = "ClearKit v2.8.0 悬浮窗与异步实测沙盒",
        subtitle = "真机验证 ProgressTokenOwner · HostAsyncTaskRunner · Dialog 叠加",
        colors = colors,
        onDismiss = {
            activeTask?.cancel(true)
            sandboxPool.shutdownNow()
        },
    ) { container ->
        container.addView(
            card(
                listOf(
                    actionRow("运行 3 秒异步进度任务（HostAsyncTaskRunner）", value = "可中途取消") {
                        activeTask?.cancel(true)
                        activeTask = HostAsyncTaskRunner.submit(
                            activity = activity,
                            executor = sandboxPool,
                            colors = colors,
                            label = "正在同步宿主规则 0%",
                            timeoutMs = 10_000L,
                            work = { scope ->
                                for (step in 1..10) {
                                    scope.throwIfCancelled()
                                    Thread.sleep(250L)
                                    scope.reportProgress("正在同步宿主规则 ${step * 10}%", step / 10f)
                                }
                                "已完成 10/10 项规则校验"
                            },
                            onSuccess = { msg -> HostToast.show(activity, colors, msg, tone = HostToastTone.OK) },
                            onFailure = { err -> HostToast.show(activity, colors, "任务结束：${err.message ?: err.javaClass.simpleName}", tone = HostToastTone.WARN) },
                        )
                    },
                    actionRow("立即取消当前异步任务", value = "验证胶囊回收") {
                        activeTask?.cancel(true)
                    },
                    actionRow("叠加输入弹窗测试 IME 与限高", value = "HostDialog") {
                        HostDialog.textInput(
                            activity = activity,
                            title = "沙盒 IME 与限高实测",
                            colors = colors,
                            initial = "ClearKit v2.8.0 真机沙盒",
                            subtitle = "弹出软键盘验证输入框与按钮不被遮挡",
                        ) { value ->
                            HostToast.show(activity, colors, "已提交：$value", tone = HostToastTone.OK)
                        }
                    },
                ),
            ),
        )
    }
}

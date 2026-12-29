package io.github.wzgrx.clearkit.catalog

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.wzgrx.clearkit.ui.components.CardSurface
import io.github.wzgrx.clearkit.ui.components.ClearBeforeAfterCard
import io.github.wzgrx.clearkit.ui.components.ClearDiffHighlightCard
import io.github.wzgrx.clearkit.ui.components.ClearEvidenceBarCard
import io.github.wzgrx.clearkit.ui.components.ClearTimelineCard
import io.github.wzgrx.clearkit.ui.components.DiffTextSegment
import io.github.wzgrx.clearkit.ui.components.EvidenceBarItem
import io.github.wzgrx.clearkit.ui.components.SectionLabel
import io.github.wzgrx.clearkit.ui.components.SwitchRow
import io.github.wzgrx.clearkit.ui.components.Text
import io.github.wzgrx.clearkit.ui.components.TimelineStep
import io.github.wzgrx.clearkit.ui.preview.CapsulePreviewShape
import io.github.wzgrx.clearkit.ui.preview.ClearCapsulePreviewBox
import io.github.wzgrx.clearkit.ui.preview.LivePreviewCanvas
import io.github.wzgrx.clearkit.ui.preview.PhonePreviewFrame
import io.github.wzgrx.clearkit.ui.preview.PreviewCompareMode
import io.github.wzgrx.clearkit.ui.preview.PreviewCompareModeBar
import io.github.wzgrx.clearkit.ui.preview.PreviewControlBar
import io.github.wzgrx.clearkit.ui.preview.PreviewEffect
import io.github.wzgrx.clearkit.ui.preview.PreviewEvidenceGrid
import io.github.wzgrx.clearkit.ui.preview.PreviewEvidenceItem
import io.github.wzgrx.clearkit.ui.preview.PreviewHotspot
import io.github.wzgrx.clearkit.ui.preview.PreviewHotspotChip
import io.github.wzgrx.clearkit.ui.preview.PreviewMediaStage
import io.github.wzgrx.clearkit.ui.preview.PreviewSectionBox
import io.github.wzgrx.clearkit.ui.preview.PreviewStageFrame
import io.github.wzgrx.clearkit.ui.preview.clearPreviewHotspot
import io.github.wzgrx.clearkit.ui.preview.rememberLivePreviewController
import io.github.wzgrx.clearkit.ui.preview.rememberPreviewPulseState
import io.github.wzgrx.clearkit.ui.shell.AdaptiveTwoPane
import io.github.wzgrx.clearkit.ui.shell.ClearWindowSizeClass
import io.github.wzgrx.clearkit.ui.shell.LazyCardGroup
import io.github.wzgrx.clearkit.ui.shell.LazyPageFrame
import io.github.wzgrx.clearkit.ui.shell.LocalWindowSizeClass
import io.github.wzgrx.clearkit.ui.theme.Clear

@Composable
internal fun PreviewCatalogTab() {
    val controller = rememberLivePreviewController()
    var compareMode by rememberSaveable { mutableStateOf(PreviewCompareMode.DRAFT) }
    var hideSplash by remember { mutableStateOf(true) }
    var hideBanner by remember { mutableStateOf(true) }
    var hideRecommendGroup by remember { mutableStateOf(false) }
    var addDownload by remember { mutableStateOf(true) }
    val modified = listOf(hideSplash, hideBanner, hideRecommendGroup, addDownload).count { it }

    val previewBlock: @Composable () -> Unit = {
        LivePreviewCanvas(
            title = "示例宿主首页",
            note = "点图块即切换 · 可切原貌对比",
            modifiedCount = modified,
            controller = controller,
            inCardFlow = false,
        ) {
            PreviewMediaStage(title = "顶部焦点横幅", key = "stage") {
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    PreviewHotspotChip(
                        PreviewHotspot("splash", "开屏横幅广告", active = hideSplash, effect = PreviewEffect.HIDE, overlay = true),
                        onTap = { hideSplash = !hideSplash },
                    )
                    PreviewHotspotChip(
                        PreviewHotspot("dl", "无水印保存", active = addDownload, effect = PreviewEffect.ADD, overlay = true),
                        onTap = { addDownload = !addDownload },
                    )
                }
            }
            PreviewSectionBox(
                title = "推荐信息流区块",
                key = "rec_group",
                hidden = hideRecommendGroup,
                onToggleHide = { hideRecommendGroup = !hideRecommendGroup },
            ) {
                PreviewHotspotChip(PreviewHotspot("ctx", "正文卡片", effect = PreviewEffect.CONTEXT))
                PreviewHotspotChip(
                    PreviewHotspot("banner", "推广横条", active = hideBanner, effect = PreviewEffect.HIDE),
                    onTap = { hideBanner = !hideBanner },
                )
                PreviewHotspotChip(
                    PreviewHotspot("mark", "防跳转", active = true, effect = PreviewEffect.MARK, mark = "已拦截摇一摇"),
                    onTap = { controller.pulse("mark") },
                )
            }
        }
    }

    val controlsBlock: @Composable () -> Unit = {
        LazyCardGroup {
            SectionLabel("联动配置（改开关即闪烁对应图块）")
            SwitchRow("去除开屏横幅广告", checked = hideSplash, onChange = {
                hideSplash = it
                controller.pulse("splash")
            })
            SwitchRow("隐藏信息流推广横条", checked = hideBanner, onChange = {
                hideBanner = it
                controller.pulse("banner")
            })
            SwitchRow("整块隐藏推荐区块", checked = hideRecommendGroup, onChange = {
                hideRecommendGroup = it
                controller.pulse("rec_group")
            })
            SwitchRow("新增无水印保存入口", checked = addDownload, divider = false, onChange = {
                addDownload = it
                controller.pulse("dl")
            })
        }
    }

    val pulseAlpha = rememberPreviewPulseState(controller)
    LazyPageFrame(
        title = "实物预览引擎",
        subtitle = "SchematicKit + LivePreviewCanvas v2 三态对比与拟真机框",
        back = false,
    ) {
        item(key = "schematic_bar") {
            PreviewControlBar(
                enabledCount = modified,
                totalCount = 4,
                showBefore = controller.showBeforePurify,
                onShowBeforeChange = { controller.setComparison(it) },
                modifier = Modifier.padding(bottom = 10.dp),
            )
        }
        item(key = "adaptive_preview") {
            val isWide = LocalWindowSizeClass.current == ClearWindowSizeClass.EXPANDED
            AdaptiveTwoPane(
                primary = {
                    Column(Modifier.fillMaxWidth()) {
                        previewBlock()
                        Spacer(Modifier.height(12.dp))
                        CardSurface(applyGutter = true) {
                            Text("三态对比 + PhonePreviewFrame 拟真机框", style = Clear.type.itemStrong, color = Clear.colors.text)
                            Spacer(Modifier.height(8.dp))
                            PreviewCompareModeBar(selected = compareMode, onSelect = { compareMode = it })
                            Spacer(Modifier.height(10.dp))
                            PhonePreviewFrame(
                                hostTitle = "示例宿主",
                                hostSubtitle = "当前模式：${compareMode.label}",
                            ) {
                                Text(
                                    text = when (compareMode) {
                                        PreviewCompareMode.ORIGINAL -> "原始信息流（含开屏与推广横条）"
                                        PreviewCompareMode.SAVED -> "已保存规则：隐藏开屏 + 去水印"
                                        PreviewCompareMode.DRAFT -> "草稿预览：实时修改 $modified 处"
                                    },
                                    style = Clear.type.caption,
                                    color = Clear.colors.textSecondary,
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        PreviewEvidenceGrid(
                            items = listOf(
                                PreviewEvidenceItem("开屏广告拦截", "已命中", "近 24h 跳过 14 次", healthy = true, badge = "Hook"),
                                PreviewEvidenceItem("宿主版本校验", "已适配", "DexAdapt 491/491", healthy = true, badge = APP_VERSION_TAG),
                            ),
                        )
                        Spacer(Modifier.height(12.dp))
                        ClearDiffHighlightCard(
                            title = "链接追踪参数净化（ClearDiffHighlightCard）",
                            segments = listOf(
                                DiffTextSegment("https://example.invalid/item/1024"),
                                DiffTextSegment("?spm_id_from=333.1007&vd_source=9f2a", removed = true),
                            ),
                            active = !controller.showBeforePurify,
                            caption = "原貌：包含追踪参数",
                            activeCaption = "已剥离 2 项追踪参数，保留干净短链",
                        )
                        Spacer(Modifier.height(10.dp))
                        ClearBeforeAfterCard(
                            title = "净化前后对照（ClearBeforeAfterCard）",
                            beforeText = "分享给你一个内容 https://example.invalid/s/abc?utm_source=app",
                            afterText = "https://example.invalid/item/1024",
                            active = !controller.showBeforePurify,
                            caption = "点击顶部对比开关可切换原貌视图",
                            activeCaption = "自动去冗余口令并保留纯净链接",
                        )
                        Spacer(Modifier.height(10.dp))
                        ClearEvidenceBarCard(
                            title = "近 7 日生效证据（ClearEvidenceBarCard）",
                            totalLabel = "共 162 次",
                            items = listOf(
                                EvidenceBarItem("开屏广告跳过", 68),
                                EvidenceBarItem("信息流推广过滤", 54),
                                EvidenceBarItem("追踪参数清理", 40),
                            ),
                        )
                        Spacer(Modifier.height(10.dp))
                        ClearTimelineCard(
                            title = "宿主适配与净化链路（ClearTimelineCard）",
                            steps = listOf(
                                TimelineStep("捕获宿主版本", "校验 Split APK 摘要并读取本地缓存", badge = "完成"),
                                TimelineStep("注入净化规则", "应用当前已启用的 $modified 项页面规则", emphasized = true, badge = "当前"),
                                TimelineStep("记录脱敏统计", "按类别累加本地生效次数，不记录账号", badge = "本地"),
                            ),
                        )
                        Spacer(Modifier.height(10.dp))
                        CardSurface(applyGutter = true) {
                            Text("悬浮胶囊交互沙盒（ClearCapsulePreviewBox）", style = Clear.type.itemStrong, color = Clear.colors.text)
                            Spacer(Modifier.height(8.dp))
                            ClearCapsulePreviewBox(
                                shape = CapsulePreviewShape.CIRCLE,
                                snapToEdge = true,
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        PreviewStageFrame(
                            title = "SchematicKit G² 热区示例",
                            subtitle = "点击热区切换 · 脉冲光环严丝合缝贴合 G² 边界",
                            activeCount = modified,
                            totalCount = 4,
                            showBefore = controller.showBeforePurify,
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp)
                                    .clearPreviewHotspot(
                                        key = "splash",
                                        controller = controller,
                                        pulseAlphaProvider = pulseAlpha,
                                        configured = hideSplash,
                                        effect = PreviewEffect.HIDE,
                                        onTap = { hideSplash = !hideSplash },
                                    )
                                    .padding(10.dp),
                            ) {
                                Text(
                                    text = if (hideSplash && !controller.showBeforePurify) "开屏横幅（已屏蔽 · 点按恢复）" else "开屏横幅（点按屏蔽）",
                                    style = Clear.type.body,
                                    color = Clear.colors.text,
                                )
                            }
                        }
                        if (!isWide) {
                            controlsBlock()
                        }
                    }
                },
                secondary = { controlsBlock() },
            )
        }
    }
}

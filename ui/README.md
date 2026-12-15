# ClearKit UI：净界家族双端共用界面库（`:clearkit-ui` & `:clearkit-view`）

统一设计 v2 落到代码的部分：App 端基于 120Hz Jetpack Compose（`:clearkit-ui`），宿主进程内基于零依赖纯代码 Android View（`:clearkit-view`），一套配色、圆角、动效与交互语言贯穿双端。

---

## 1. 三种接入方式

### 方式 A：并排源码直连（家族模块默认，零发版等待）
ClearKit 与业务仓库并排放（`~/projects/clear-kit`、`~/projects/<模块>`），在业务模块的 `settings.gradle.kts` 加入：

```kotlin
include(":clearkit-ui", ":clearkit-view")
project(":clearkit-ui").projectDir = file("../clear-kit/ui/compose")
project(":clearkit-view").projectDir = file("../clear-kit/ui/view")
```

### 方式 B：Gradle 复合构建（`includeBuild`）
```kotlin
includeBuild("../clear-kit")
```
```kotlin
implementation("io.github.wzgrx.clearkit:clearkit-ui")
implementation("io.github.wzgrx.clearkit:clearkit-view")
```

### 方式 C：本地 / 私有 Maven 制品（支持 `:clearkit-bom`）
在 ClearKit 根目录执行 `./gradlew publishToMavenLocal`，业务模块即可通过 BOM 统一对齐版本引入（含 sources jar）：

```kotlin
implementation(platform("io.github.wzgrx.clearkit:clearkit-bom:2.8.0"))
implementation("io.github.wzgrx.clearkit:clearkit-ui")
implementation("io.github.wzgrx.clearkit:clearkit-view")
```

> 使用方式 A 时，版本跟随业务模块自己的 `gradle/libs.versions.toml`：`plugins`（`android-library`、`kotlin-compose`）；`versions`（`compileSdk`、`compileSdkMinor`、`buildTools`、`minSdk`）；`libraries`（`androidx-compose-bom`、`androidx-compose-ui`、`androidx-compose-foundation`、`androidx-compose-material3`、`androidx-activity-compose`、`androidx-lifecycle-runtime-compose`、`androidx-lifecycle-viewmodel-compose`、`backdrop`、`kyant-shapes`、`junit`）。

---

## 2. App 端（Compose）：`io.github.wzgrx.clearkit.ui`

| 包 | 核心 API |
|---|---|
| `theme` | `ClearColors`（暖纸浅色 `#F6F6F3` / 近黑深色 `#0E0F10`、含 `onInverseAccent` / `highlight` / `heroLiveDotColor` / `ClearPreviewPalette` 与 `highContrast` 高对比度模式）、`ClearAccent`（极端种子非文字 ≥ 3:1 & 文字 ≥ 4.5:1）、`bestOnColor`、`contrastRatio`、`parseAccent`、`ClearType`、`ClearHue`、`ClearShapes` / `ClearShapeTokens`、`ClearTheme(type, motion)`、`rememberSystemUiEffects`、`rememberSystemReduceMotion`、`Clear.colors/type/shapes/motion/haptics/compact/reduceMotion/lowPower/glass` |
| `motion` | `ClearMotionScheme`（`Standard` / `Expressive` 双轨 Spatial/Effects 弹簧）与 `LocalClearMotion`、`RubberBandOverscroll`（含世代防抖）、`Modifier.pinchZoom`、`ClearHaptics`、`PressIndication` / `StaticPressIndication`、`liquidGlass` / `headerGlass`（`Modifier.Node` 零重组） |
| `icons` | `ClearIcons`：90+ 枚 24×24、2px 圆头统一线条图标（方向性图标自动 `autoMirror = true` 支持 RTL） |
| `components` | 声明式与卡片流（`ClearCardGroup`、`LazyListScope.clearCardItems(pullUpGap)`、`CardSurface`、`ClearDivider`、`LazyCardRow`、`MetricTile`、`StackedMetricBar`、`ClearCompactField`）；高频业务与编辑（`ClearPinyinMatcher`、`ClearConfirmHost` / `LocalClearConfirm`、`ClearRestartBar`、`ClearHideTiles`、`ClearColorPicker` / `ClearColorSwatchGrid`、`ClearOrderChipPicker` / `ClearReorderableActionCard`、`ClearSecureTextField`、`ClearTextField(TextFieldState)`、`ClearEditDialog` / `ClearOptionDialog` / `ClearNumberDialog`、`ClearRuleListEditor`、`ClearConfigDiffPreview`）；首页与证据（`ClearProblemHeroCard`、`HeroCarousel` / `ClearHeroRankTile` / `ClearHeroBarTile`、`ClearDiffHighlightCard`、`ClearBeforeAfterCard`、`ClearEvidenceBarCard`、`ClearTimelineCard`）；诊断与日志（`ClearLogViewer`、`ClearIncidentCard`、`ClearLogFilterBar`、`SeverityBadge`、`StatusDot`、`ClearCodeBlock`、`ClearLogRow`、`ClearStackTraceCard`）；抽屉/弹窗/提示（`ClearLazySheet`、`ClearSheet(confirmDismiss, scrollable, paneTitle)`、`ClearEditSheet`、`ClearConfirmSheet`、`ClearDialog`、`InputDialog`、`ClearToastHost`（退场快照 + `LiveRegionMode`））；列表/交互（`SwitchRow`/`NavRow`/`ListRow`/`CheckboxRow`/`SliderRow`/`ClearSlider`/`ClearStepper`/`Segmented`/`SplitButton`/`PillButton(loading)`/`ClearSearchablePicker`/`ClearMultiSearchablePicker`/`ClearChipGroup` 等） |
| `preview` | `LivePreviewCanvas` v2（`PreviewCompareMode` `ORIGINAL/SAVED/DRAFT` 三态对比、`PhonePreviewFrame`、`PreviewEvidenceGrid`、`KEYBOARD`/`LIST` 样式、`Modifier.Node` 零重组脉冲与 `PreviewPagerStage(horizontalMode)` 横滑/全景切换）、`ClearCapsulePreviewBox`（悬浮胶囊拖拽/贴边沙盒）与 `SchematicKit` 全套 |
| `shell` | `ClearShell`（`rememberSaveable` 路由栈 + `ClearShellController` + `toastState` + `singleEntryRoute` + `onExit` + `doubleBackToExitText` + `deferGlassMs` + `bottomDock` + `floatingOverlay` + `maxMediumContentWidth` + 内置 `ClearConfirmHost`）、`LocalActiveTabKey` / `LocalTabVisible` / `LocalTabReselect` / `LocalBottomOverlayInset` / `BindScrollBackdropBudget`、`AdaptiveListDetail`、`LocalFoldingPosture`、`CollapsingPageHeader`、`Navigator`（`popUpTo`/`popWithResult`/`consumeResult`/`consumeResultTyped`）、`PageStack`（防穿透 + 有符号预测返回） |

---

## 3. 实物预览引擎（`LivePreviewCanvas`）

```kotlin
val controller = rememberLivePreviewController()

LivePreviewCanvas(
    title = "宿主首页",
    note = "点图块即改 · 可切原貌对比",
    modifiedCount = modifiedCount,
    controller = controller,
) {
    PreviewMediaStage(title = "焦点横幅") {
        PreviewHotspotChip(
            PreviewHotspot("splash", "开屏广告", active = hideSplash, effect = PreviewEffect.HIDE, overlay = true),
            onTap = { hideSplash = !hideSplash },
        )
    }
    PreviewSectionBox(title = "推荐信息流", key = "feed", hidden = hideFeed, onToggleHide = { hideFeed = !hideFeed }) {
        PreviewHotspotChip(PreviewHotspot("banner", "推广横条", active = hideBanner), onTap = { hideBanner = !hideBanner })
    }
}
```

- 单卡仅维护一个 `Animatable(0f)`，所有热点在绘制期通过 `previewPulseRing` 渲染脉冲光环，零逐块动画开销；
- 顶部自动提供「已净化 / 原貌」对比切换胶囊，点击即可透视已被规则去除的原广告区块。

---

## 4. 宿主端（View）：`io.github.wzgrx.clearkit.view`

详细文档与安全纪律见 [../docs/12-host-view-kit.md](../docs/12-host-view-kit.md)，外部 10 分钟接入指南与兼容矩阵见 [../docs/13-consumer-integration.md](../docs/13-consumer-integration.md)，双端共享设计契约见 [design-contract.json](design-contract.json)，公开 API 稳定性分级与实验期生命周期见 [../docs/api-stability.md](../docs/api-stability.md) · [../docs/api-lifecycle.md](../docs/api-lifecycle.md)。核心能力（v2.8.0）：
- **异步任务、进度所有权与自动清理触摸句柄（`@ClearExperimentalApi`）**：统一非协程执行器 `HostAsyncTaskRunner`（`HostAsyncTask` / `HostTaskScope`）、进度所有权 `ProgressTokenOwner`（`HostToast.openProgress`）与 `HostTouchGate.registerHandle()` / `observeHandle()` 自动解包 `Closeable` 句柄，彻底闭环多窗口所有权、取消中断、手势吞尾与生命周期防泄漏。
- **配色 1:1 对齐、抗宿主污染与动效策略**：`clearViewColors(..., highContrast)`、`ViewAccent.from(seedArgb)`（含极端种子对比度保护）、`ClearViewPreviewPalette`、`HostContextIsolation`（Theme 隔离 + 抗 `AndroidAutoSize` + `viewContext` 百倍加速）、`HostMotionPolicy`（动效减敏 + 模糊动态降级）、`HostIcons` / `HostVectorDrawable` / `HostIconView`（24×24 纯 Canvas 矢量图标）、`HostBackDispatcherCompat`（API 33–36 返回分发）、`HostOverlayStack` + `HostTouchGate` + `HostDecorLayers`、`HostPinyinMatcher`、`HostWallpaperPalette`。
- **生产级宿主浮层与导航容器**：`HostFloatingCapsule`（拖藏+撤销/IME 避让/2×2 图标/`raise()`/TalkBack `ACTION_HIDE`）、`HostFloatingLifecycleTracker` / `HostFloatingColdStart` / `HostPageDelivery`、`HostFloatingPositionStore`（跨进程 `FileChannel.lock` 原子持久化）、锚定 `HostToolPanel`（1/2/3/auto 列重排 + 双角缩放 + Sticky Footer）、多页可导航 `HostNavPanel`（路由栈 + 视差转场 + 行内搜索 + `PanelDialogLayer` + `HostMenuScrollView`）、跨 Activity 顶卡 `HostAdaptCard`、纯 View 交互示意图 `HostPreviewView`。
- **加固基础弹层与全套控件**：防键盘高度卡死的 `HostDialog`（含 `singleChoice`/`multiChoice`/`textInput`/`numberInput`/`threeAction`/`dismissOwned`）、带 `ProgressToken` 所有权令牌的 `HostToast`、防连点含拼音搜索 `HostSheet.picker`/`multiPicker`、API 30+ `HostInsets.installImeAnimation` 与升级版 `HostUi`（`card(rows)`、`ToggleRow`、`compactTarget`、`hideChip`、`HostProgressBarView`、`HostPagedSlice` + `pagerBar`、API 36 无障碍代理、RTL `switchThumb` 与原地更新芯片组）。

---

## 5. 可视化陈列馆、单测、视觉回归、稳定性与 ABI/API 守护

```bash
# 安装独立陈列馆 App 到真机
./gradlew :catalog:installDebug

# 运行全套单测 + Robolectric 视觉回归 + Release Lint(0 问题) + Compose 稳定性 + 二进制 ABI + API/文档门禁 + MavenLocal 发布
bash scripts/verify.sh

# 运行独立外部 Maven 消费者兼容性验证（Compose BOM / Pure View 零依赖 / Release R8）
python3 tools/verify_external_consumers.py

# 显式录制像素黄金图基线（默认严格校验模式绝不自动覆盖）
./gradlew :catalog:testDebugUnitTest --tests "*.CatalogGoldenScreenshotTest" -Pclearkit.recordGoldens=true

# 有意变更公开 Kotlin API 或二进制 ABI 后刷新基线
python3 tools/check_api.py --update
./gradlew updateBinaryAbi
```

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
implementation(platform("io.github.wzgrx.clearkit:clearkit-bom:2.3.0"))
implementation("io.github.wzgrx.clearkit:clearkit-ui")
implementation("io.github.wzgrx.clearkit:clearkit-view")
```

> 使用方式 A 时，版本跟随业务模块自己的 `gradle/libs.versions.toml`：`plugins`（`android-library`、`kotlin-compose`）；`versions`（`compileSdk`、`compileSdkMinor`、`buildTools`、`minSdk`）；`libraries`（`androidx-compose-bom`、`androidx-compose-ui`、`androidx-compose-foundation`、`androidx-compose-material3`、`androidx-activity-compose`、`androidx-lifecycle-runtime-compose`、`androidx-lifecycle-viewmodel-compose`、`backdrop`、`kyant-shapes`、`junit`）。

---

## 2. App 端（Compose）：`io.github.wzgrx.clearkit.ui`

| 包 | 核心 API |
|---|---|
| `theme` | `ClearColors`（暖纸浅色 `#F6F6F3` / 近黑深色 `#0E0F10`、含 `onOk` / `info` / `infoSoft` / `onInfoSoft` / `codeSurface` / `codeText` / `codeBorder` 与 `highContrast` 高对比度模式）、`ClearAccent`（`Teal` / `Rose` / `Copper` / `from(seed)`，WCAG AA ≥ 4.5:1）、`bestOnColor`、`contrastRatio`、`parseAccent`、`ClearType`（含 `micro`、`mono`、`monoCaption` 与 `display` 等宽数字 `tnum`）、`ClearHue` 九色相、`ClearShapes` / `ClearShapeTokens`（G² 连续曲率圆角 + 常用尺寸预缓存）、`Radius`、`Space`、`ClearTheme`、`Clear.colors/type/shapes/haptics/compact/reduceMotion/lowPower/glass` |
| `motion` | `RubberBandOverscroll` / `Rubber`（120Hz 速度契约修正版）、`ClearHaptics` / `ClearHaptic` / `LocalClearHaptics`（Android 14+ 分级线性马达触觉）、`PressIndication`、`liquidGlass` / `headerGlass` / `LocalClearLowPower` / `Glass` / `LocalGlassBackdrop`、`ClearMotion`、`ClearSprings` |
| `icons` | `ClearIcons`：90+ 枚 24×24、2px 圆头统一线条图标（含悬浮球、正则、传感器、调试、代码、导入导出、终端、雷达、扫码、数据库等） |
| `components` | 声明式与卡片流（`ClearCardGroup`、`LazyListScope.clearCardItems` / `clearCardItemsIndexed`、`CardSurface`、`ClearDivider`、`LazyCardRow`、`MetricTile`、`StackedMetricBar`、`ClearCompactField`、`CardFlow`、`CardRow`、`CardSegment`、`InCard`、`CloseCard`、`SectionLabel`、`GroupLabel`、`Card`、`SummaryCard`、`PageSummary`、`EntryCard`、`CountChip`）；诊断与状态（`SeverityLevel`、`SeverityBadge`、`StatusDot`、`ClearCodeBlock`、`ClearLogRow`、`ClearStackTraceCard`）；边界态与步进器（`EmptyStateCard`、`ErrorStateCard`、`SummaryBannerCard`、`BannerActionPill`、`ClearStepper`、`ClearLinearProgress`、`ProgressRow`）；检索与多选（`ClearSearchField`、`ClearSearchablePicker`、`ClearMultiSearchablePicker`、`ClearChipGroup`、`ClearSingleChipGroup`）；列表与输入（`ListRow`、`NavRow`、`SwitchRow`、`CheckboxRow`、`SliderRow`、`ClearSlider`（支持 `0f..1f` 浮点步进与预设）、`PickerRow`、`ValueRow`、`CategoryRow`、`UndoRow`、`ClearSwitch`、`ClearTextField`、`Segmented`、`FilterPill(s)`、`ClearChip`、`SearchBar`）；高级交互与反馈（`ExpandableCard`、`ClearDropdown`、`SplitButton`、`FloatingActionBar`、`ClearPullToRefresh`、`ClearShimmer` / `SkeletonRow`、`ClearDialog` / `ConfirmDialog` / `InputDialog`、`ClearToastHost` / `ClearToastState` / `FloatingUndoBar` / `LocalClearToast`、`ClearSheet`、`ClearEditSheet`、`ClearConfirmSheet`、`Notice`、`PillButton`、`BottomActions`、`IconButton`、`LoadingState`、`EmptyState`、`ErrorState`）；首页与媒体（`BlockHeading`、`HeroCard`、`HeroCarousel` 全套、`TileGrid`、`ToggleTile`、`QuickGrid`、`ProgressBar`、`ProgressCard`、`CoverCard`、`MasonryColumns`、`ThumbRow`） |
| `preview` | `LivePreviewCanvas`、`LivePreviewController` / `rememberLivePreviewController`、`LivePreviewScope`、`PreviewHotspot`、`PreviewHotspotChip`、`PreviewMediaStage`、`PreviewSectionBox`、`PreviewDiffToggle`、`PreviewLegendRow`；v2.3 `SchematicKit`：`rememberPreviewPulseState`、`Modifier.clearPreviewHotspot`、`PreviewControlBar`、`PreviewSceneTabs`、`PreviewStageFrame`、`PreviewPagerStage`、`PreviewCompactCard` |
| `shell` | `ClearShell`（支持 `adaptive = true` 大屏自适应 + 内置 `LocalClearToast`）、`ClearWindowSizeClass` / `LocalWindowSizeClass`、`GlassNavRail`、`AdaptiveTwoPane`、`PageStack`、`PageMotion`、`CardOrigin`、`PageHeader`（滚动渐进 `headerGlass`）、`PageFrame`、`LazyPageFrame` / `LazyCardGroup` / `ScrollPageFrame`、`ScrollBackdropBudget`、`GlassTabBar` / `ShellTab`、`Navigator`、`UnsavedGuard`（基于 `ClearConfirmSheet` + `onDiscard` / `onSaveAsync`）、`DropWindowBackground` |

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

详细文档与安全纪律见 [../docs/12-host-view-kit.md](../docs/12-host-view-kit.md)。核心能力：
- **配色、G² 圆角与系统感知**：`clearViewColors(..., highContrast)`、`ViewAccent.from(seedArgb)`、`HostThemeResolver`（含 Android 14+ 高对比度）、`SmoothRoundRectDrawable` / `SmoothCornerMath`（零依赖 G² 连续曲率超椭圆）、`HostHaptics`、`ViewRadius`、`ViewSpace`、`ViewType`（含 `MONO` / `MONO_CAPTION`）、`ViewHue`、`ViewMotion.physic`。
- **物理与布局纯函数（100% JVM 可测）**：`HostSpringPhysics`、`HostViewSpring`（120Hz `Choreographer`）、`HostSpringInterpolator`、`HostCapsuleMetrics`、`HostPanelPlacement`、`HostFloatingPanelMath`、`HostSheetDragMath`、`HostSheetMetrics`、`HostToastTiming`、`HostToastQueue`。
- **开箱即用宿主浮层与全套控件**：`HostWindow.configureCleanDialogWindow` & `HostDialog`（零灰泥底纯净对话框）、`HostFloatingPanel`（360° 拖拽 + 双底角缩放 + 可读性底面底线）、`HostFloatingCapsule`（免权限 `decorView` 悬浮球 + 弹簧贴边 + 6dp 自动收折把手）、`HostSheet`（`show` / `confirm` / `edit` 阻尼拖拽抽屉 + Android 12+ 虚化）、主线程安全 `HostToast`、`HostInsets` 安全区工具及完备 `HostUi` 控件（`sectionHeader`、`searchBar`、`chipRow`、`flowChipGroup`、`codeBlock`、`logBlock`、`metricTile`、`metricRow`、`emptyState`、`errorState`、`loadingRow`、`checkboxRow`、`optionRow`、`expandableCard`、`progressBar`、`stackedMetricBar`、`hueBadge`、`hueTile` 等）。

---

## 5. 可视化陈列馆、单测、视觉回归与 API 守护

```bash
# 安装独立陈列馆 App 到真机
./gradlew :catalog:installDebug

# 运行全套单测 + Robolectric 视觉回归 + Release Lint(0 问题) + API/文档门禁 + MavenLocal 发布
bash scripts/verify.sh

# 有意变更公开 Kotlin API 后刷新基线
python3 tools/check_api.py --update
```

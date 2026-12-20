# ClearKit UI：净界家族双端共用界面库（`:clearkit-ui` & `:clearkit-view`）

统一设计 v2 落到代码的部分：App 端基于 120Hz Jetpack Compose（`:clearkit-ui`，100% 稳定可跳过），宿主进程内基于**零 AndroidX / 零 Compose / 零模块资源**纯代码 Android View（`:clearkit-view`），同一套配色、G² 圆角、动效与交互语言贯穿双端。

---

## 1. 三种接入方式

### 方式 A：并排源码直连（家族模块默认，零发版等待）

ClearKit 与业务仓库并排放（`../ClearKit` 或 `../clear-kit`），在业务模块的 `settings.gradle.kts` 加入：

```kotlin
include(":clearkit-ui", ":clearkit-view")
project(":clearkit-ui").projectDir = file("../ClearKit/ui/compose")
project(":clearkit-view").projectDir = file("../ClearKit/ui/view")
```

### 方式 B：Gradle 复合构建（`includeBuild`）

```kotlin
// settings.gradle.kts
includeBuild("../ClearKit")
```

```kotlin
// build.gradle.kts
implementation("io.github.wzgrx.clearkit:clearkit-ui")
implementation("io.github.wzgrx.clearkit:clearkit-view")
```

### 方式 C：本地 / 私有 Maven 制品（推荐搭配 `:clearkit-bom`）

在 ClearKit 根目录执行 `./gradlew publishToMavenLocal`，业务模块通过 BOM 统一对齐版本引入（含 sources jar）：

```kotlin
implementation(platform("io.github.wzgrx.clearkit:clearkit-bom:2.9.0"))
implementation("io.github.wzgrx.clearkit:clearkit-ui")
implementation("io.github.wzgrx.clearkit:clearkit-view")
```

> 使用方式 A 时，版本跟随业务模块自己的 `gradle/libs.versions.toml`：`plugins`（`android-library`、`kotlin-compose`）；`versions`（`compileSdk`、`compileSdkMinor`、`buildTools`、`minSdk`）；`libraries`（`androidx-compose-bom`、`androidx-compose-ui`、`androidx-compose-foundation`、`androidx-compose-material3`、`androidx-activity-compose`、`androidx-lifecycle-runtime-compose`、`androidx-lifecycle-viewmodel-compose`、`backdrop`、`kyant-shapes`、`junit`）。

---

## 2. App 端（Compose）：`io.github.wzgrx.clearkit.ui`

| 包 | 核心能力与公开入口 |
|---|---|
| `theme` | `ClearColors`（暖纸浅色 `#F6F6F3` / 近黑深色 `#0E0F10`、高对比度模式与 `ClearPreviewPalette`）、`ClearAccent`（极端种子自动满足 WCAG AA）、`bestOnColor` / `contrastRatio` / `parseAccent`、`ClearType`、`ClearHue`、`ClearShapes` / `ClearShapeTokens`、`ClearTheme(type, motion)`、`rememberSystemUiEffects`、`Clear.*` |
| `motion` | `ClearMotionScheme`（`Standard` / `Expressive` 双轨弹簧）、`RubberBandOverscroll`、`Modifier.pinchZoom`、`ClearHaptics`、`PressIndication`、`liquidGlass` / `headerGlass`（`Modifier.Node` 零重组） |
| `icons` | `ClearIcons`：90+ 枚 24×24、2px 圆头统一线条图标（方向性图标自动 `autoMirror = true` 支持 RTL） |
| `components` | **布局与自适应排版**：`ClearCardGroup`、`LazyListScope.clearCardItems`、`AdaptivePairLayout`、`CardSurface`、`MetricTile`、`StackedMetricBar`、`ClearCompactField`、`SearchBar`（解除固定死高，支持大字号折行）<br>**高频业务与编辑**：`ClearPinyinMatcher`、`ClearConfirmHost` / `LocalClearConfirm`、`ClearRestartBar`、`ClearHideTiles`、`ClearColorPicker`、`ClearOrderChipPicker`、`ClearSecureTextField`、`ClearRuleListEditor`、`ClearConfigDiffPreview`<br>**首页、诊断与弹层**：`HeroCarousel`（`HeroBentoTile` / `HeroStatStrip`）、`ClearLogViewer`（可选实验配置 `ClearLogMaintenance`）、`ClearIncidentCard`、`ClearCodeBlock`、`ClearStackTraceCard`、`ClearLazySheet`、`ClearSheet`、`ClearEditSheet`、`ClearConfirmSheet`、`ClearDialog`、`ClearToastHost`、`SwitchRow` / `NavRow` / `SliderRow` / `ClearSearchablePicker` / `ClearChipGroup` |
| `preview` | `LivePreviewCanvas` v2（`PreviewCompareMode` `ORIGINAL/SAVED/DRAFT` 三态对比、`PhonePreviewFrame`、`PreviewEvidenceGrid`、`Modifier.Node` 零重组脉冲与 `PreviewPagerStage`）、`ClearCapsulePreviewBox` 与 `SchematicKit` 全套 |
| `shell` | `ClearShell`（`rememberSaveable` 路由栈 + `ClearShellController` + 内置 `ClearConfirmHost` + `AdaptiveListDetail` + `LocalFoldingPosture`）、`CollapsingPageHeader`、`Navigator`（`popUpTo` / `popWithResult` / `consumeResultTyped`）、`PageStack`（`PageStoreKey` 结构化作用域、硬件圆角裁剪与 `backEpoch` 预测返回竞争守卫） |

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

- 单卡仅维护一个 `Animatable(0f)`，所有热点在绘制期渲染脉冲光环，零逐块动画开销；
- 顶部自动提供「已净化 / 原貌」对比切换胶囊，点击即可透视已被规则去除的原广告区块。

---

## 4. 宿主端（纯 View）：`io.github.wzgrx.clearkit.view`

完整开发与安全纪律见 [../docs/12-host-view-kit.md](../docs/12-host-view-kit.md)，外部 10 分钟接入指南见 [../docs/13-consumer-integration.md](../docs/13-consumer-integration.md)，双端共享设计契约见 [design-contract.json](design-contract.json)，公开 API 稳定性与实验期生命周期见 [../docs/api-stability.md](../docs/api-stability.md) · [../docs/api-lifecycle.md](../docs/api-lifecycle.md)。

| 能力分组 | 核心入口（v2.9.0） |
|---|---|
| **并发、异步与所有权** | `HostAsyncTaskRunner` / `HostAsyncTask` / `HostTaskScope`（`@ClearExperimentalApi`，非协程 Executor 统一执行器）、`ProgressTokenOwner`（`HostToast.openProgress`，主线程合并提交 + 挂窗强锚点）、`HostTouchGate.registerHandle()` / `observeHandle()`（自动清理 `Closeable` 句柄 + `DRAINING` 吞尾防点穿）、`HostActivityDestroyWatcher` |
| **视觉对齐与宿主隔离** | `clearViewColors`、`ViewAccent.from`、`ClearViewPreviewPalette`、`HostContextIsolation`（Theme 隔离 + 抗 `AndroidAutoSize`）、`HostMotionPolicy`、`HostIcons` / `HostVectorDrawable`、`HostBackDispatcherCompat`（含 250ms 预测返回防重窗口）、`HostOverlayStack`、`HostPinyinMatcher`、`HostWallpaperPalette` |
| **浮层与多页容器** | `HostFloatingCapsule`（拖藏+撤销 / IME 避让 / 世代生命周期 `HostFloatingLifecycleTracker` / `HostFloatingPositionStore` 跨进程文件锁）、`HostToolPanel`（多列重排 + 双角缩放）、`HostNavPanel`（路由栈 + 视差转场 + 行内搜索）、`HostAdaptCard`、`HostPreviewView` |
| **弹层与控件体系** | `HostDialog`（防键盘高度卡死，支持单/多选/数值/三按钮）、`HostToast`、`HostSheet`（防连点 + 拼音搜索）、`HostInsets.installImeAnimation` 与 `HostUi`（`manageableLogBlock` 为实验入口、`card`、`ToggleRow`、`hideChip`、`HostProgressBarView`、`HostPagedSlice` + `pagerBar`、API 36 无障碍代理与 RTL 镜像） |

---

## 5. 验证、黄金图与基线维护

```bash
# 安装独立陈列馆 App 到真机
./gradlew :catalog:installDebug

# 全套本地门禁（Python 单测 + API/Docs/Pure View 边界 + JVM 单测与 68 张黄金图 + 0-Issue Lint + 100% 稳定性 + 二进制 ABI）
bash scripts/verify.sh

# 四路径外部 Maven 消费者验证（GMM 探针 / GMM+R8 / POM-only+R8 / v2.7.0→当前版本 旧二进制真调用）
python3 tools/verify_external_consumers.py

# 真机功能测试 + 120Hz R8 FrameMetrics 性能门禁
ANDROID_SERIAL=<device_serial> bash scripts/verify_device.sh

# 显式录制像素黄金图基线（默认严格校验模式绝不自动覆盖）
./gradlew :catalog:testDebugUnitTest --tests "*.CatalogGoldenScreenshotTest" -Pclearkit.recordGoldens=true

# 有意变更公开 Kotlin API 或二进制 ABI 后刷新基线
python3 tools/check_api.py --update
./gradlew updateBinaryAbi
```

# 更新日志

## 2.0.0（2026-12-01）

### 共用 Compose 库（`:clearkit-ui`）
- **全库升级 G² 连续曲率圆角与线性马达触觉**：基于已引入 `kyant-shapes` 封装 `ClearShapes`（`RoundedCornerStyle.Continuous`）并统一迁移全库组件；新增 `ClearHaptics` / `LocalClearHaptics` 自动按 Android 14+ 与旧版分级触发线性马达触感并接入开关、分段、底栏拖格与滑块。
- **补齐高频业务与表达力组件**：新增 `ClearSlider` / `SliderRow`、`ClearDialog` / `ConfirmDialog` / `InputDialog`（同步替换 `UnsavedGuard` 的裸 M3 弹窗）、`ClearToastHost` / `ClearToastState` / `FloatingUndoBar`（内建进 `ClearShell`）、`ExpandableCard`、`CheckboxRow`、`ClearDropdown`、`SplitButton`、`FloatingActionBar`、`ClearPullToRefresh`、`ClearShimmer` / `SkeletonRow`，并扩充 14 枚常用逆向/净化图标。
- **可复用实物预览引擎**：新增 `ui/compose/.../preview/LivePreview.kt`（`LivePreviewCanvas`、`LivePreviewController`、`PreviewHotspotChip`、`PreviewMediaStage`、`PreviewSectionBox`、`PreviewDiffToggle`），内置单卡绘制期脉冲光环与「已净化 / 原貌」一键对比模式，并已接入 `starter/` 模板。
- **液态玻璃进阶与大屏自适应壳层**：新增 `Modifier.headerGlass(scrolled)` 滚动渐进磨砂页头、`LocalClearLowPower` 降级与 `liquidGlass(..., interactiveScale)`；新增 `ClearWindowSizeClass`、`GlassNavRail` 与 `AdaptiveTwoPane`，`ClearShell(adaptive = true)` 在平板/折叠屏自动切换侧边玻璃导航轨。
- **Compose 稳定性与基线配置**：新增 `ui/compose/compose_compiler_config.conf` 稳定性白名单与 `@Immutable` 审计，精细化 `baseline-prof.txt` 热点覆盖，扩充 `ClearKitComposeTest` 至 16 项单测。

### 宿主端纯 View 套件（`:clearkit-view`）
- **沉淀全家族宿主端纯代码 View 完整套件**（零 Compose、零 AndroidX、零资源依赖）：新增 `HostSpringPhysics` / `HostViewSpring`（120Hz `Choreographer`）/ `HostSpringInterpolator`、`HostCapsuleMetrics` / `HostPanelPlacement` / `HostSheetDragMath` / `HostToastTiming`、`HostInsets`、`HostUi` 原子控件、`HostFloatingCapsule`（免权限 `decorView` 悬浮球 + 弹簧贴边 + 6dp 自动收折把手）、`HostSheet`（可拖拽底部抽屉 + Android 12+ 可选 `RenderEffect` 虚化）、`HostToast`（底部/顶部提示与环形进度胶囊）与 `ui/view/src/main/baseline-prof.txt`；扩充 `ClearKitViewTest` 至 10 项单测；新增 [docs/12-host-view-kit.md](docs/12-host-view-kit.md)。

### 工程化、可视化陈列馆、工具链与 CI
- **独立根 Gradle 工程与分发解耦**：新增根 `settings.gradle.kts` / `build.gradle.kts` / `gradlew`，支持 `includeBuild("../clear-kit")` 复合构建与 `publishToMavenLocal`（零侵入保持既有 `projectDir` 引入兼容）。
- **独立可视化陈列馆与视觉回归测试（`:catalog`）**：新增 4 页签陈列馆 App 与 `CatalogVisualRegressionTest`（Robolectric 原生图形模式覆盖浅/深色、Teal/Rose/Copper、1.5× 大字号、900dp 平板大屏、实物预览交互对比与宿主 View 挂载）。
- **API / 文档守护、脚本增强与自动化 CI**：新增 `tools/check_api.py`（`ui/api/*.api` 签名快照）、`tools/check_docs.py`（Markdown 死链与版本一致检查）、`scripts/release.sh`（支持 `--dry-run` 演练与正式发版）及 `.github/workflows/ci.yml`；`tools/svg2vector.py` 新增 `<use>` 展开、`opacity` 与 `--batch-dir`；`tools/new_module.py` 新增 `--accent`（WCAG AA 自动推导）与 `--preset multi`。

## 1.1.0（2026-12-01）

### 共用 UI 库（`:clearkit-ui` & `:clearkit-view`）
- **修复 120Hz 滑动卡顿与中段下滑误反弹**：重写 `RubberBandOverscroll` 严格遵守 Compose `applyToFling` 的 `velocity - consumed` 速度契约；新增 `0.5px` 亚像素死区、边缘反向拨回即时透传、`1.15×` 主轴跨轴隔离与静止零 `placeWithLayer` 图层开销，保留 `Rubber.shown` / `Rubber.raw` 精确可逆契约。
- **新增 120Hz 虚拟化骨架与自动玻璃取景节流**：新增 `LazyPageFrame`、`LazyCardGroup`、`ScrollPageFrame` 与 `ScrollBackdropBudget`；`ClearShell` 自动在根页签高速滚动期间暂停底栏全屏 `layerBackdrop` 模糊取景并在停稳 `120ms` 后恢复。
- **新增 `HeroCarousel` 多卡轮播组件**：提供 `HeroCarousel`、`HeroCarouselPage`、`HeroBentoTile`、`HeroStatStrip`、`HeroBadge`、`HeroActionPill`，支持渐进胶囊指示条、自动轮播暂停与 `reduceMotion` 适配。
- **修复页面栈、导航与卡片流隐患**：
  - `PageMotion.physicEasing` 与 `ViewMotion.physic` 补齐临界阻尼 / 过阻尼平滑退化，杜绝 `damping >= 1` 时的 `NaN`。
  - `Navigator` 新增 `pruneOrigin` 与 `PageStack` 退场联动，防止卡片来源坐标泄漏；`UnsavedGuard` 按栈深绑定所有权，修复压上子页返回后未保存守卫丢失或互相覆盖的问题。
  - `GlassTabBar` 防止空列表 / 零宽除零并串行化横拖协程，避免快速拖动与回弹动画竞态。
  - `CardRow` / `CloseCard` / `InCard` / `ClearTextField` / `Notice` 按 `LocalCardFlow` 建键记忆，修复切换 `flowKey` 时圆角错乱。
  - `Glass.supported` 补充 `@ChecksSdkIntAtLeast`，消除 Release Lint 警告。
- **配色与宿主端 View 对齐**：`ClearAccent` 新增 `Copper` 预设，`ClearAccent.from` 与新增的 `ViewAccent.from` / `parseViewAccent` / `ViewSpace` 共享 WCAG AA ≥ 4.5:1 自动对比度保障。
- **补齐 UI 库原生单测**：新增 `ClearKitComposeTest`（9 项）与 `ClearKitViewTest`（4 项）。

### 工具链、模板与文档
- **新增仓库级统一门禁**：新增 `scripts/verify.sh`（支持 `--full` 自动完成临时模块生成、完整验证与 `guard.sh` 越界测试）及 `tests/test_tools.py`（Python 工具与模板卫生自动化单测）。
- **清理模板宿主残留并优化实物预览性能**：修复 `starter/` 中 3 处具体宿主/模块注释残留；`starter` 的 `PagePreviewCard` 改用单卡级 `Animatable` + 绘制期 `drawBehind` 脉冲光环，消除逐块 `animateColorAsState` 开销。
- **增强脚本健壮性**：`tools/svg2vector.py` 支持 SVGO 紧凑弧线标志位、SVG 规范矩形圆角限幅、镜像翻转 sweep 与自动创建输出目录；`tools/new_module.py` 增加失败自动清理与脚本可执行权限保障。
- **全面重写文档**：更新根目录 `README.md`、`ui/README.md`、`AGENTS.md`、`docs/ui-page-stack-performance.md`、`docs/02-color.md`、`docs/05-live-preview-ui.md`。

## 1.0.0（2026-11-26）

- 首次归档发布净界家族工具包、共用界面库、模块模板与生成工具。
- 模板升级 Gradle 9.9.2、AGP 9.5.3、KSP 2.3.14、Compose BOM 2026.11.01 及当前兼容依赖。
- 跟进 DexAdapt 0.13.1，复用固定源码的 DexKit / FlatBuffers 公共构建。
- 同步解析器源码摘要，临时生成项目的完整门禁通过，测试 73 项通过、5 项条件跳过，Lint 问题为 0。

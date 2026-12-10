# 更新日志

## 2.2.1（2026-12-10）

### 共用 Compose 库（`:clearkit-ui`）
- **修复 `CardFlow` 与分组卡片圆角及重组缺陷**：
  - `CardFlow` 新增 `initialOpen: Boolean = false` 构造参数，并在首个布局 pass 开始前同步尊重外部写入的 `open`，彻底修复 v2.2.0 `nextTop()` 强制重置 `passOpen = false` 导致虚拟化设置列表非末行全部呈现「上圆下直」的问题；
  - `CardRow`、`InCard` 与 `CloseCard` 在 `LocalInCard.current == true`（`LazyCardRow` / `Card` / `ClearSheet` 内）立即提前短路，零 `LocalCardFlow` 污染、零额外 `SideEffect`/`DisposableEffect`，并精准保留单条行间分割线；
  - `CardRow` / `InCard` 引入一次性 `CardFlowRowState` 状态机替代永不清零的 `val enteredAfterSeal`，彻底根治折叠分组动态展开后的 120fps 无限重组循环；
  - 优化 `Modifier.lightCardHairline` 拼接边裁切并补齐左右外框 0.5dp 竖向端点，消除浅色模式行间左右边框微小断口；`ClearKitComposeTest` 增补 4 项回归单测。

## 2.2.0（2026-12-09）

### 共用 Compose 库（`:clearkit-ui`）
- **全量双主题 WCAG AA 语义令牌与逐位对齐**：
  - `ClearColors` 向后兼容新增 `onOkSoft`、`onWarn`、`onDanger`、`recessed`、`surfaceElevated`、`fieldBorder`、`inverseSurface`、`onInverseSurface`、`inverseAccent` 9 项语义色，并与 `:clearkit-view` 的 `ClearViewColors` 逐色值对齐；`textTertiary` 提亮至浅色 `#676A71` / 深色 `#8C9098` 全面满足 WCAG AA ≥ 4.5:1。
  - `ClearAccent.from` 升级双底色约束（`surface` 与 `accentSoft` 上 `accentInk` 均 ≥ 4.5:1）；公开 `bestOnColor`；`ClearTheme` 开放 `lowPower: Boolean = false`（`Clear.lowPower`）；补充 `ClearType.micro`（11sp/15sp Medium）与 `DividerThickness` / `MinTouchTarget` / `CompactTouchTarget` / `RowHeightCompact` / `RowHeightRelaxed` 尺寸基元；修复 `ClearIcons.Tune`/`Wand` 路径并新增 9 枚图标（`Scan`/`Radar`/`QrCode`/`Cpu`/`Database`/`ArrowUp`/`ArrowDown`/`Reset`/`CheckCircle`）。
- **新增 6 大通用设计系统组件（`Surfaces.kt`）**：
  - 新增 `ClearDivider`、`CardSurface`、`MetricTile`、`ClearCompactField`、`LazyCardRow`、`StackedMetricBar`（含 `@Immutable` `MetricSegment` 与 `compose_compiler_config.conf` 白名单登记），统一沉淀卡片表面、指标砖、带内联清空的紧凑输入框、懒加载卡片行与多段占比条。
- **边距、滚动、交互与组件细节全面打磨**：
  - 新增 `LocalHorizontalGutter`，彻底消除 `Notice`、`SearchBar`、`FilterPills`、`Segmented`、`Legend` 与空/加载/错误态在 `ClearSheet(cardWrap = false)`、`ClearEditSheet` 与 `ClearDialog` 中的 32dp 双倍缩进；浅色卡片/分段/瓷砖/预览统一 `0.5dp` 细描边 `lightCardHairline`；`CardFlow` 新增 `structureVersion` 修复条件显隐行圆角错乱。
  - `ClearSlider` / `SliderRow` 修复连续拖拽回原值不回调、扣除滑块半径、触控高升至 `44dp` 并新增可选 `stepButtons`/`presets`/`onValueCommit`；`Navigator.open` 默认防止同路由栈顶重复压栈（`allowDuplicate = false`）；`UnsavedGuard` 支持异步保存校验 `onSaveAsync`；`PageFrame`/`LazyPageFrame` 二级页 `navBar` 迁入滚动底边距实现 Edge-to-Edge 并补齐 `imePadding` 与 `LocalTabBarInset` 护底；`GlassTabBar` 补底部防漏缝渐变、浅色纯净磨砂与 `fontScale` 自适应高度；`HeroCarousel` 窗口失焦自动暂停轮播。
  - `FloatingUndoBar` `Tone.INFO` 切换反色语义（`inverseSurface`/`onInverseSurface`/`inverseAccent`）且 `ClearToastHost` 补 `imePadding`；`ClearTextField` 卡内切 `recessed` + `fieldBorder`；`ClearDialog` 支持 82% 最大高滚动与 `imePadding`，`InputDialog` 延迟至编辑后报错；`ClearSheet` 关闭键触控区扩至 `44dp`，`ClearEditSheet` 新增 `dirty`/`onDiscard` 内联放弃确认条，`ClearConfirmSheet` 补 86% 滚动；`EmptyState`/`LoadingState`/`ErrorState` 去除硬编码前缀并统一 `PillButton(Tonal)`；`ValueRow` 长值自动折行叠放；`ClearKitComposeTest` 扩充至 22 项单测。

### 宿主端纯 View 套件（`:clearkit-view`）
- **色板与语义令牌同源同步**：`ClearViewColors` 同步追加 9 项语义色并修正 `textTertiary`（浅色 `#676A71` / 深色 `#8C9098`）；`ViewAccent.from` 升级双底色 WCAG AA 约束，新增 `ViewAccent.fromHex`、`bestOnColor` 与 `clearViewColors(accentHex, dark, fallback)` 工厂。
- **宿主弹层、悬浮球、Toast 与控件全面升级**：
  - 新增 `HostSheetMetrics`、`HostEdgeInsets` 与纯平台 `HostInsets` 动态安全区/IME 监听工具（不覆盖宿主 `decorView` 监听）。
  - `HostSheet.show` 落地 86% 封顶高度与固定页脚，新增 44dp 纯绘制关闭按钮、`cancelable`/`dismissGuard`/`footer`、`dispatchKeyEvent` 返回拦截与双保险 `RenderEffect` 虚化释放，并新增 `HostSheet.confirm` 二次确认抽屉。
  - `HostToast` 新增 `HostToastTone`（`INFO` 切反色体系修复对比度、动作键升至 `44dp`、`progress` 消除硬编码色并同步主题）；`HostUi` 补齐 `textInput`/`chip`/`segmented`/`badge`/`notice` 并升级 `pillButton`/`card`/`divider`/`switchRow`/`actionRow`/`sliderRow`；`HostFloatingCapsule` 新增 `updateColors` 热切主题、Android 10+ 侧滑手势排除区与 IME/窗口重排；`ClearKitViewTest` 扩充至 15 项单测。

## 2.1.1（2026-12-09）

### 共用 Compose 库（`:clearkit-ui`）
- **修复高内容底部弹层顶撞状态栏与排版错位**：`ClearSheet` 新增 86% 屏高上限约束，确保所有高弹层顶部完整露出 28dp G² 连续圆角与暗色遮罩；统一页头、内容区与底部固定栏左右边距至同一 `16dp` 纵轴，标题支持 2 行防截断，关闭键扩大至 `36dp` 舒适触控区，列表滚动时自动浮现页头 0.5dp 分割线。
- **优化弹层选项行可读性**：`SheetOption` 新增 `divider: Boolean = false` 可选分割线与 `10dp` 纵向呼吸留白，长复选清单层次分明。

## 2.1.0（2026-12-09）

### 共用 Compose 库（`:clearkit-ui`）
- **全面重构底部弹层、表单编辑与退出确认体验**：
  - `ClearSheet` 新增右上角圆形关闭键（`showClose`）、`imePadding()` 键盘避让、精简 36×4dp 把手、`headerExtra` 与底部固定 `footer` 槽位（带 0.5dp 顶线），并支持 `cardWrap = false` 供表单抽屉直接平铺；`cardWrap = true` 时自动提供 `LocalInCard = true`，配合 `CardSegment` 防套壳保护彻底消除弹层内 `ListRow / SwitchRow` 双重白盒与双重边距。
  - 新增 `ClearEditSheet`（G² 连续曲率圆角 + 线性马达触觉 + 顶部可选「恢复默认」胶囊 + 底部固定「取消 / 保存」双胶囊按钮），统一所有二级/三级参数编辑与表单填写抽屉。
  - 新增 `ClearConfirmSheet`（支持二选与三选操作，单手拇指热区友好），并升级 `UnsavedGuard` 采用 `ClearConfirmSheet` + `onDiscard` 回滚回调，修复点击遮罩/返回误丢草稿与“放弃修改”未回滚问题。
- **暖纸浅色 / 近黑深色中性色板与输入细节**：
  - `clearColors` 与宿主端 `clearViewColors` 同步升级暖纸浅色（`#F6F6F3` / `#FFFFFF` / `#E8E8E3`）与近黑深色（`#0E0F10` / `#18191B` / `#2A2B2F`），`bestOnColor` 适配高对比深色墨水 `#0E1418`。
  - `ClearTextField` 在卡片内（`LocalInCard`）自动切换柔和浅底（`c.ground`），消除白底叠白框问题；`BottomActions` 补齐 0.5dp 顶部分割线；`PillStyle.Danger` 统一使用 `c.onDangerSoft` 保障深浅模式高对比可读性；`PageHeader` 兼容 `scrolled` 与 `elevated` 双驱动。

### 宿主端纯 View 套件（`:clearkit-view`）
- `clearViewColors` 与 `ViewAccent.from` 同步暖纸浅色 / 近黑深色中性色与 `#0E1418` 深色前景，保持 App 端与宿主端像素级一致。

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

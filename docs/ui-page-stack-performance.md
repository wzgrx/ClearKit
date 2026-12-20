# ClearKit 120Hz 滚动、回弹与页面栈性能规范

本篇记录 `:clearkit-ui` 与 `:clearkit-view` 在高刷屏幕（120Hz）下保持流畅的 5 条核心工程约束，所有约束均已落入源码与 `ClearKitComposeTest` / `ClearKitViewTest` 单测门禁。

---

## 1. 页面栈离屏测量与来源清理（`PageStack`）

- 深层页面组合和 `ViewModel` 要保留，方便返回时恢复滚动位置与展开状态；已经完全离屏（`placed == false`）且父约束宽高有界的页不参与新一轮屏幕测量，只保留容器尺寸。
- 紧邻栈顶的上一页（`placed == true && shown == false`）保持排版与绘制记录但透明度 `0`，返回手势或退栈转场时仅改图层属性，主线程不重新排版。
- 退栈动画结束调用 `dropped(keys)` 时，同步调用 `Navigator.pruneOrigin(key)` 清理卡片展开来源矩形，避免长期深栈操作残留内存引用。
- `PageMotion.physicEasing` 与 `ViewMotion.physic` 对 `response <= 0` 与临界/过阻尼（`damping >= 1`）做数学退化保护，杜绝 `NaN`。

## 2. 橡皮筋越界回弹契约（`RubberBandOverscroll`）

Jetpack Compose `OverscrollEffect.applyToFling(velocity, performFling)` 中，**`performFling(velocity)` 返回的是列表已消费的速度，不是撞边剩余速度**。

- 正确计算：`val consumed = performFling(velocity); val left = velocity - consumed`。若误把 `consumed` 当成 `left`，列表在中段向下惯性滚动后会被强行反向弹回。
- **亚像素死区（`0.5px`）**：`ScrollState` / `LazyListState` 整数像素舍入常留下 `< 0.5px` 的未消费残余，未进入拉伸态时必须忽略，防止误触越界并吞掉后续 `performFling`。
- **边界反向拨回透传**：在边界轻拉后立刻反方向拨回列表时，立即清零越界位移并将完整速度透传给 `performFling`。
- **跨轴隔离（`1.15×`）**：只对主方向轴产生越界拉伸，避免横向 `HorizontalPager` / `FilterPills` 与纵向列表互抢手势。
- **静止零离屏层**：`x == 0f && y == 0f` 时直接 `p.place(0, 0)`，不调用 `p.placeWithLayer`。

## 3. 虚拟化页面骨架（`LazyPageFrame`）

- 多区块或长列表页（首页、功能清单、设置详情、全局搜索）优先使用 `LazyPageFrame`（基于 `LazyColumn`）搭配 `LazyCardGroup`（隔离每个 item 内的 `CardFlow`）。
- 避免将数十项卡片与复杂预览塞进非虚拟化的 `Column.verticalScroll` 导致首帧与滚动测量抖动。

## 4. 液态玻璃底栏取景节流（`ScrollBackdropBudget`）

- `ClearShell` 在根部提供 `LocalScrollBackdropBudget`，`PageFrame` 与 `LazyPageFrame` 在根页签滑动期间自动暂停 `TabBase` 的全屏 `layerBackdrop` 模糊取景（回落至半透明 `Clear.colors.glass` 面板色），停稳 `120ms` 后自动恢复，避免 120Hz 滑动每帧付出整屏 GPU 模糊开销。
- 与业务方手动提供的 `LocalTabBackdropEnabled` 呈逻辑与关系，完全向后兼容。

## 5. 实物预览与卡片流的重组纪律

- **严禁在每个预览块内独立挂载 `animateColorAsState`**：单卡 30~60 个独立动画会在联动闪烁时引发明显掉帧；优先直接复用 `:clearkit-ui` 的 `LivePreviewCanvas` / `LivePreviewController`（单卡级 `Animatable` + 绘制期 `drawBehind` 脉冲光环 + 「已净化 / 原貌」对比切换）。
- **`CardFlow` 记忆必须带键**：`CardRow` / `CloseCard` / `InCard` 必须以 `remember(flow)` 记忆首尾状态，切换 `flowKey` 时圆角才不会错乱。

## 6. Compose 稳定性白名单与精细化基线配置

- `:clearkit-ui` 已配置 `ui/compose/compose_compiler_config.conf`（`composeCompiler.stabilityConfigurationFiles`），将主题、形状、动效、页签与预览热点模型标记为稳定，避免跨模块调用触发非必要重组。
- `:clearkit-ui` 与 `:clearkit-view` 均随库打包精细化 `baseline-prof.txt`（覆盖主题、动效、页面栈、预览与宿主弹簧/浮层热路径），各下游模块打包 APK 时自动合并。
- `:catalog` 附带 `CatalogVisualRegressionTest`（JVM Robolectric 原生图形模式），每次门禁自动回归浅/深色、大字号 `1.5×` 与平板大屏自适应布局。
- Kotlin 增量编译可能只输出本次改动文件的 Compose 报告。核对整个库的稳定性时，关闭增量编译并重新执行 Release Kotlin 编译，再用 `tools/check_compose_stability.py` 核对类与函数数量。
- 迁移 Compose 测试规则时要复查真实焦点。API 35 的 Robolectric 对照测试中，`CatalogAccessibilityAuditTest` 切换到 JUnit4 v2 规则后，弹窗触发按钮与 Tab 导航的开关未按预期获得焦点。该套件暂时保留原规则和全部焦点断言。

> 其它模块复用同一套源码时，仍需保留各自的发布门禁与真机 `dumpsys gfxinfo` 帧率验收；库源码测试通过不能替代各模块的实机验收。

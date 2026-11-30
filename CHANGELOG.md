# 更新日志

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

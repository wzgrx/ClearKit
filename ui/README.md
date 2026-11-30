# ClearKit UI：净界家族共用界面库（`:clearkit-ui` & `:clearkit-view`）

统一设计 v1 落到代码的部分。家族各模块通过 Gradle 源码工程直接引用同一份源码，升级一处、全家族同步受益。

---

## 1. 接入方式

ClearKit 仓库与模块仓库并排放（`~/projects/clear-kit`、`~/projects/<模块>`），在模块的 `settings.gradle.kts` 加入：

```kotlin
include(":clearkit-ui", ":clearkit-view")
project(":clearkit-ui").projectDir = file("../clear-kit/ui/compose")
project(":clearkit-view").projectDir = file("../clear-kit/ui/view")
```

- App 端模块：`implementation(project(":clearkit-ui"))`
- 宿主进程 UI 模块：`implementation(project(":clearkit-view"))`

版本跟随业务模块自己的 `gradle/libs.versions.toml`：
- `plugins`：`android-library`、`kotlin-compose`
- `versions`：`compileSdk`、`compileSdkMinor`、`buildTools`、`minSdk`
- `libraries`：`androidx-compose-bom`、`androidx-compose-ui`、`androidx-compose-foundation`、`androidx-compose-material3`、`androidx-activity-compose`、`androidx-lifecycle-runtime-compose`、`androidx-lifecycle-viewmodel-compose`、`backdrop`、`kyant-shapes`、`junit`

---

## 2. App 端（Compose）：`io.github.wzgrx.clearkit.ui`

| 包 | 核心 API |
|---|---|
| `theme` | `ClearColors`、`ClearAccent`（`Teal` / `Rose` / `Copper` / `from(seed)`，自动满足 WCAG AA ≥ 4.5:1）、`contrastRatio`、`parseAccent`、`ClearType` 九档字号、`ClearHue` 九色相、`Radius`、`Space`、`ClearTheme`、`Clear.colors/type/compact/reduceMotion/glass` |
| `motion` | `RubberBandOverscroll` / `RubberBandOverscrollFactory` / `Rubber`（120Hz 速度契约修正版）、`PressIndication`、`liquidGlass` / `Glass` / `LocalGlassBackdrop`、`ClearMotion`、`ClearSprings` |
| `icons` | `ClearIcons`：24×24、2px 圆头统一线条图标集 |
| `components` | 卡片拼接（`CardFlow`、`CardRow`、`CardSegment`、`InCard`、`CloseCard`、`SectionLabel`、`GroupLabel`、`Card`、`SummaryCard`、`PageSummary`、`EntryCard`、`CountChip`）；列表行（`ListRow`、`NavRow`、`SwitchRow`、`PickerRow`、`ValueRow`、`CategoryRow`、`UndoRow`、`ClearSwitch`、`Badge`、`HueTile`、`IconTile`、`Legend`）；输入与选择（`ClearTextField`、`Segmented`、`FilterPill(s)`、`ClearChip`、`SearchBar`）；按钮与反馈（`PillButton`、`BottomActions`、`IconButton`、`Notice`、`ClearSheet`、`SheetOption`、`LoadingState`、`EmptyState`、`ErrorState`）；首页（`BlockHeading`、`HeroCard` / `HeroNumber` / `HeroChips`、`HeroCarousel` / `HeroCarouselPage` / `HeroBentoTile` / `HeroStatStrip` / `HeroBadge` / `HeroActionPill`、`TileGrid` + `ToggleTile`、`QuickGrid`）；媒体（`ProgressBar`、`ProgressCard`、`CoverCard` + `CoverBadge`、`MasonryColumns`、`ThumbRow` + `ThumbBox`） |
| `shell` | `ClearShell`、`PageStack`、`PageMotion`、`CardOrigin` / `cardOrigin`、`PageHeader`、`PageFrame`、**`LazyPageFrame` / `LazyCardGroup` / `ScrollPageFrame`**、`ScrollBackdropBudget` / `LocalScrollBackdropBudget`、`LocalTabBackdropEnabled`、`GlassTabBar` / `ShellTab` / `TabBarSize`、`Navigator`、`UnsavedGuard`、`DropWindowBackground`、`LocalPageRoute` / `LocalPageDepth` / `LocalPageGroundDrawn` / `LocalTabBarInset` / `rememberTabReturns` |

---

## 3. 120Hz 滚动、回弹与玻璃底栏性能设计

详细基准与防回归约束见 [../docs/ui-page-stack-performance.md](../docs/ui-page-stack-performance.md)。核心保证如下：

1. **正确实现 `OverscrollEffect.applyToFling` 契约**：
   - `performFling(velocity)` 返回列表**已消费**速度，撞边剩余冲击速度 = `velocity - consumed`。彻底消除列表中段下滑松手后的误反弹。
   - 内置 `0.5px` 亚像素舍入死区（避免 `ScrollState` 整像素截断残余吞掉 fling）、边缘反向拨回即时清零并透传速度、`1.15×` 主轴跨轴隔离，以及静止态跳过 `placeWithLayer`。
   - `Rubber.shown` / `Rubber.raw` 保持严格可逆双射；`RubberBandOverscroll` 内部对可视最大拉伸幅度做柔和限幅（`28%` 视口）。
2. **虚拟化页面骨架 `LazyPageFrame`**：
   - 推荐所有页签与长列表页使用 `LazyPageFrame` + `LazyCardGroup`，仅组合和布局视口内可见区块；短页面可继续使用 `PageFrame` 或 `ScrollPageFrame`。
3. **自动底栏取景节流 `ScrollBackdropBudget`**：
   - `ClearShell` 内置 `LocalScrollBackdropBudget`，`PageFrame` 与 `LazyPageFrame` 在根页签滑动期间自动暂停 `TabBase` 的全屏 `layerBackdrop` 模糊取景，停稳 `120ms` 后恢复；同时完全兼容业务方手动覆写 `LocalTabBackdropEnabled`。
4. **安全生命周期与零内存泄漏**：
   - `UnsavedGuard` 按 `LocalPageDepth == nav.depth` 绑定栈顶所有权：压上子页后再返回，未保存守卫自动恢复，且销毁时只清理自身引用不误伤其它页。
   - `PageStack` 在退出动画完成后自动调用 `Navigator.pruneOrigin(key)` 回收来源卡片矩形。
   - `PageMotion.physicEasing` 支持欠阻尼、临界阻尼与过阻尼全区间平滑退化，绝不产生 `NaN`。

---

## 4. 首页多卡轮播（`HeroCarousel`）

```kotlin
HeroCarousel(
    liveOk = frameworkConnected,
    pages = listOf(
        HeroCarouselPage(title = "全景总览", badge = "v1.1.0", action = "诊断", onAction = onDiag) { jumpTo ->
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HeroBentoTile("已启用规则", "18", "/ 24", "点看分布", Modifier.weight(1f).fillMaxHeight()) { jumpTo(1) }
                HeroBentoTile("今日拦截", "142", "次", "实时统计", Modifier.weight(1f).fillMaxHeight())
            }
        },
        HeroCarouselPage(title = "运行健康", action = "详情", onAction = onDiag) { _ ->
            HeroStatStrip("宿主状态", "正常", "全部功能运行中", Modifier.weight(1f))
        },
    ),
)
```

---

## 5. 宿主端（View）：`io.github.wzgrx.clearkit.view`

跑在宿主进程里的纯代码界面（设置抽屉、工具盘、悬浮胶囊、提示卡）无法依赖 Compose 与模块资源，使用 `:clearkit-view` 获得与 App 端同值的规范 v1 令牌：

- **`clearViewColors(accent, dark)`**：内置 `ViewAccent.Teal` / `ViewAccent.Rose` / `ViewAccent.Copper`，或用 **`ViewAccent.from(seedArgb)`** 从任意种子色自动推导浅/深色强调组（内置 WCAG AA ≥ 4.5:1 对比度保障，零 Android Framework 依赖）。
- **`parseViewAccent(hex)`** / **`viewContrastRatio(a, b)`**：十六进制种子解析与对比度检查。
- **`ViewRadius`** / **`ViewSpace`** / **`ViewType`** / **`ViewHue`**：与 Compose 端 `Radius` / `Space` / `ClearType` / `ClearHue` 数值完全对齐。
- **`ViewMotion.physic(response, damping)`**：与 App 端 `PageMotion.physicEasing` 同构的物理插值器（全阻尼域零 `NaN`）。

---

## 6. 本地单测与 Lint 验证

在 ClearKit 仓库根目录执行：

```bash
bash scripts/verify.sh
```

自动运行 `:clearkit-ui:testDebugUnitTest`、`:clearkit-view:testDebugUnitTest`、`:clearkit-ui:lintRelease` 与 `:clearkit-view:lintRelease`，要求测试全绿且 Lint 问题为 `0`。

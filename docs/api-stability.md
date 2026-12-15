# ClearKit 公开 API 稳定性分级治理与四下游调用热力图（v2.8.0）

> 对应战略蓝图 **CK-05**：ClearKit v2.6.0 已达到 **`656`（`:clearkit-ui`）+ `578`（`:clearkit-view`）= `1,234` 项公开声明**（共 `419` 个顶层符号）。本文档给出基于四下游真实源码的只读调用热力图统计、四级稳定性契约与 `2.7+` 公开声明增长控制准则。

---

## 1. 四级 API 稳定性契约

| 稳定等级 | 标记方式 | 兼容性承诺 | 准入与演进条件 |
|---|---|---|---|
| **Stable（稳定公共 API）** | 无额外实验注解（所有既有公开声明默认属于此级） | 同一大版本（`2.x`）内 100% 源码与二进制向后兼容；受 `tools/check_api.py` 与 `checkBinaryAbi` 双门禁强制守护 | 至少 2 个独立下游验证过同一语义需求，具备行为契约、失败策略与自动化测试 |
| **Experimental（试用期 API）** | `@ClearExperimentalApi`（双端分别提供，零跨模块依赖） | 次版本（`2.x`）允许按实测反馈调整参数或形态，调用方需显式 `@OptIn(ClearExperimentalApi::class)` | 仅用于 `2.7+` 新增试探能力；**严禁对已有 Stable API 追溯追加此注解**以免制造源码破坏 |
| **Internal（模块内部实现）** | Kotlin `internal` / `private` | 不纳入公开 API 契约，随时可重构 | 仅服务本模块内部状态机、渲染缓存与测试钩子 |
| **Deprecated（弃用迁移期）** | `@Deprecated(message, replaceWith, level = WARNING)` | 至少保留 2 个完整次版本再考虑在大版本移除 | 必须给出等价替代 API、迁移示例与 `CHANGELOG.md` 说明 |

---

## 2. 四下游真实调用热力图（只读实测快照）

统计范围：只读扫描同级四下游仓生产与测试源码（排除 `build/`、`.gradle/`、`.git/`），共计 **4,355 个 Kotlin 文件**，对照 `ui/api/clearkit-ui.api`（`319` 顶层符号 / `656` 声明）与 `ui/api/clearkit-view.api`（`100` 顶层符号 / `578` 声明）：

| 下游仓库 | 扫描 `.kt` 文件数 | `:clearkit-ui` 引用符号 | `:clearkit-view` 引用符号 | 主要接入特征 |
|---|---:|---:|---:|---|
| **WeClear** | 1,662 | **229 / 319** (71.8%) | **42 / 100** (42.0%) | 规模最大消费者（665+ 设置项），覆盖卡片组、搜索选择器、规则编辑器与宿主浮窗全套 |
| **BiliClear** | 1,073 | **85 / 319** (26.6%) | **8 / 100** (8.0%) | 核心 Compose 壳层、预览画布与基础宿主色板/动效 |
| **OmniClear** | 450 | **77 / 319** (24.1%) | **23 / 100** (23.0%) | 重度使用 `HostAdaptCard`、`HostPreviewView` 与宿主弹层组件 |
| **ShuClear** | 1,170 | **58 / 319** (18.2%) | **5 / 100** (5.0%) | 核心 Compose 主题/页面帧/列表行与基础宿主色板/提示 |

### 2.1 `:clearkit-ui` 分桶热力分布（319 顶层符号 / 656 声明）

| 覆盖下游数 | 符号数 | 对应声明数 | 治理定位 | 代表核心符号 |
|---|---:|---:|---|---|
| **4 / 4 仓共用** | 24 | 165 | **冻结核心基石（Tier-0）** | `Clear`、`ClearTheme`、`ClearAccent`、`clearColors`、`ClearIcons`、`ClearHue`、`ClearDialog`、`ConfirmDialog`、`ClearTextField`、`PageFrame`、`SwitchRow`、`NavRow`、`ListRow`、`EntryCard`、`HueTile`、`IconButton`、`PillButton`、`PillStyle`、`SectionLabel`、`Segmented`、`ShellTab`、`LocalNavigator`、`Text`、`Tone` |
| **3 / 4 仓共用** | 44 | 74 | **高频稳定契约（Tier-1）** | `ClearShell`、`Navigator`、`LazyPageFrame`、`LazyCardGroup`、`ClearSheet`、`ClearSwitch`、`ClearChip`、`ClearColors`、`ClearType`、`HeroCard`、`HeroCarousel`、`GlassTabBar`、`Notice`、`Badge`、`FilterPills`、`EmptyState`、`BlockHeading`、`BottomActions`、`ClearHaptic` |
| **2 / 4 仓共用** | 54 | 84 | **多仓稳定契约（Tier-1）** | `AdaptiveTwoPane`、`ClearSlider`、`ClearToastHost`、`ClearMotion`、`ClearWindowSizeClass`、`GlassNavRail`、`ExpandableCard`、`HeroBentoTile`、`HeroStatStrip`、`CardFlow`、`CardRow`、`ErrorState`、`LoadingState` |
| **仅 1 / 4 仓使用** | 113 | 194 | **单仓高采纳 / 推广期** | `ClearCardGroup`、`ClearChipGroup`、`ClearEditSheet`、`ClearConfirmSheet`、`ClearSearchField`、`ClearMultiSearchablePicker`、`ClearCodeBlock`、`ClearLogRow`、`ClearPullToRefresh`、`CardSurface`、`CheckboxRow` 等（多数为 v2.3–v2.5 由 WeClear 率先采纳） |
| **0 / 4 仓暂未迁入** | 84 | 139 | **观察名单 / 待下游升级** | `AdaptiveListDetail`、`ClearColorPicker`、`ClearHideTiles`、`ClearConfirmHost`、`ClearConfigDiffPreview`、`ClearDiffHighlightCard`、`ClearBeforeAfterCard`、`ClearEvidenceBarCard`、`ClearCapsulePreviewBox` 等 v2.5–v2.6 新反哺组件 |

### 2.2 `:clearkit-view` 分桶热力分布（100 顶层符号 / 578 声明）

| 覆盖下游数 | 符号数 | 对应声明数 | 治理定位 | 代表核心符号 |
|---|---:|---:|---|---|
| **4 / 4 仓共用** | 4 | 24 | **冻结核心基石（Tier-0）** | `HostToast`、`ViewAccent`、`ViewMotion`、`clearViewColors` |
| **3 / 4 仓共用** | 4 | 25 | **高频稳定契约（Tier-1）** | `HostViewSpring`、`HostSpringPhysics`、`HostSpringInterpolator`、`ViewHue` |
| **2 / 4 仓共用** | 11 | 110 | **多仓稳定契约（Tier-1）** | `ClearViewColors`、`HostUi`、`HostInsets`、`HostCapsuleMetrics`、`HostCapsuleSize`、`HostPanelPlacement`、`HostSheetDragMath`、`HostTouchBox`、`ViewRadius`、`ViewType`、`bestOnColor` |
| **仅 1 / 4 仓使用** | 28 | 151 | **单仓生产验证中** | `HostDialog`、`HostSheet`、`HostFloatingCapsule`、`HostFloatingPanel`、`HostThemeResolver`、`HostHaptics`（WeClear）；`HostAdaptCard`、`HostPreviewView`、`HostIconView`（OmniClear） |
| **0 / 4 仓暂未迁入** | 53 | 268 | **观察名单 / 底层基础设施** | `HostNavPanel`、`HostToolPanel`、`HostOverlayStack`、`HostTouchGate`、`HostBackDispatcherCompat`、`HostContextIsolation`、`HostMotionPolicy`、`HostFloatingLifecycleTracker`、`HostFloatingPositionStore`、`HostIcons`、`HostPinyinMatcher`、`HostWallpaperPalette`（由 `:catalog` 与组合测试持续验证，随四下游迁移逐步收敛） |

---

## 3. `2.7+` 公共声明增长控制准则

1. **双下游准入红线**：新增稳定公开组件或 DSL 入口前，必须确认至少两个独立下游存在相同需求，并附带清晰行为契约、失败兜底与单元测试；单一业务的页面组合留在业务仓，不下沉至 ClearKit。
2. **新能力先走 `@ClearExperimentalApi`**：确需在公共库试探的新能力先标注 `@ClearExperimentalApi`，避免一落地即永久背负二进制兼容包袱；禁止批量修改或删除现有 Stable API。
3. **参数膨胀收敛**：单一 Composable 或宿主构造器参数超过 12 个时，优先抽象不可变配置对象（如 `HostCapsuleConfig` / `HostToolPanelConfig`），而不是无限追加重载。
4. **双端契约零共享模块**：设计参数与行为一致性统一登记在 [`ui/design-contract.json`](../ui/design-contract.json) 并由两端测试共同校验，严禁为共享常量新建运行时依赖破坏 `:clearkit-view` 的零依赖边界。
5. **每次 API 变更必走双门禁**：源码层 `python3 tools/check_api.py`（区分 `[BREAKING]`/`[ADDITIVE]`，自动结合 [`tools/api_policy.json`](../tools/api_policy.json) 核验 `@ClearExperimentalApi` 与 `STABLE_WATCH` 观察名单）与字节码层 `./gradlew checkBinaryAbi`（Release AAR `classes.jar`）必须全部 **0 BREAKING**。

---

## 4. `v2.8.0` 零调用观察名单与实验 API 策略落盘（CK28-12）

- 完整策略登记于 [`tools/api_policy.json`](../tools/api_policy.json)，实验期晋升条件见 [`docs/api-lifecycle.md`](api-lifecycle.md)。
- **历史零调用符号零破坏原则**：v2.7.0 扫描出的零调用旧符号全量归入 `STABLE_WATCH`（保留原公开签名，**绝不追溯追加 `@ClearExperimentalApi`、`@Deprecated` 或 `@RequiresOptIn`**），确保启用 `allWarningsAsErrors = true` 的既有下游零新增警告。
- **v2.8.0 新增 `@ClearExperimentalApi` 能力（17 条增量声明）**：
  - `ProgressTokenOwner` 与 `HostToast.openProgress(...)`
  - `HostAsyncTask`、`HostTaskScope`、`HostAsyncTaskRunner` 与 `HostAsyncTaskRunner.submit(...)`
  - `HostTouchGate.registerHandle(...)` 与 `HostTouchGate.observeHandle(...)`
- **门禁阻断规则**：`tools/check_api.py` 严格区分声明自身 `@ClearExperimentalApi`、所属公开类型继承的实验态、调用侧 `@OptIn`（绝不当作实验声明）与历史稳定 API；对历史稳定 API 追溯加实验注解立即判 `[BREAKING]`，实验 API 摘除实验标记必须提供 `>= 2` 项独立下游晋升证据。

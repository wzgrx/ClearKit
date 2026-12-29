# 更新日志

## 2.10.0（2026-12-29）

### 构建治理、双端引擎加固、边到边视觉与零破坏 API 升级（0 BREAKING）
- **CK210-01 构建、配置缓存、CI 与依赖现代化**：
  - 根构建零侵入启用 `-Werror`（支持 `-Pclearkit.werror=false` 开关，不改动 `ui/*/build.gradle.kts`），将 `verifyComposeStability`、`updateBinaryAbi`、`checkBinaryAbi`、`verifyExternalConsumers` 迁移为 Configuration-Cache 安全类型化 `DefaultTask` 并启用 `org.gradle.configuration-cache=true`；修复 `cleanTmpConsumerMaven` 与实际 `PublishToMavenRepository` 任务的并行竞态；`verifyComposeStability` 移除 `*Node`/`*Element` 豁免并校验 CSV 表头与非零计数；`checkBinaryAbi` 升级为按公开类逐类比对；为 `:catalog` 与 `starter/` Robolectric 测试补齐 JDK 27 `--enable-native-access=ALL-UNNAMED`。
  - 根依赖升级至 `activityCompose 1.13.1`、`backdrop 2.0.2`、`androidx.test.ext:junit 1.3.0`、`uiautomator 2.4.1`，移除根目录未用条目；`.github/workflows/ci.yml` 升级至 Actions `v6/v7` 并补齐 Linux/Windows 的 `check_compose_stability.py` 与 `check_view_boundary.py --require-aar` 步骤；`tools/new_module.py` 对齐 WCAG 2.1 阈值 `0.04045`；清理过时的 `docs/TOOLCHAIN-2026-11-26.md` 与空目录 `templates/android/`。
  - 精简 `starter/`：移除旧 Xposed 82 Maven 仓库（`api.xposed.info`）、未使用 `ksp` 插件及 17 项冗余业务依赖，DexAdapt 升级至 `0.23.0`（`ca464ea`）并同步 `activityCompose 1.13.1`、`backdrop 2.0.2`、`coreKtx 1.20.0`，修正 `Setting.kt` 失效 KDoc。
- **CK210-02 双端色板、拼音与并发状态机加固**：
  - 修复 `Rose` 浅色 `onHeroSecondary` 对比度不足（`#FFDCE7` `3.66:1` → `#FFFCFD` `4.53:1`）及 `highContrast = true` 下中灰 `#777777`/预设状态卡无法达到 WCAG AAA `7:1` 的问题，统一双端 256 项 sRGB 线性化查表与背景亮度缓存；冻结 `ClearColors`/`ClearViewColors` 主构造函数保证 100% 二进制与源码向后兼容。
  - 双端拼音匹配器升级连续汉字整段转写保留多音字上下文、无汉字快速路径、512 字符缓存上限、锁内缓存发布、预编译分隔正则与无冗余分配，移除旧 BMP-only 内部垫片，为 `ClearPinyinMatcher.scoreMatch` 补齐 `@JvmOverloads`。
  - 加固 `HostAsyncTaskRunner`（启动期重入销毁与异常统一回滚、拒绝投递即时结算、取消后清空队列载荷引用）、`HostProgressCoordinator`（跨 `reset()` 单调计数与 `HostToast` 刷新失败回滚）、`HostFloatingLifecycle`（临时认领失败回滚、取消钩子释放、新增 `@ClearExperimentalApi retryForWindowTokenManaged`）、`HostFloatingPositionStore`（严格校验与 `NOFOLLOW_LINKS` 原子写）、`HostActivityDestroyWatcher`（消除 `WeakHashMap` 引用环与注册后销毁复检）、`HostWindowLifetime`（单锁 `DISPOSED` 吸收态）、`HostBackDispatcherCompat`/`HostBackRegistration`（离窗重绑、后台注销原子立即失效与跨源去重）、`HostTouchRegistry`（手势世代序列校验与同步计数）、`HostMotionPolicy`（新增省电模式广播观测与原子解绑）、`HostContextIsolation`（API 30+ 优先非废弃显示接口）、`Navigator`/`UnsavedGuard`（弹窗触发时刻锁定 `entryId`、栈修订号恢复守卫）与 `ClearMotion`（双 `ContentObserver` 独立注册注销并释清引用）。
- **CK210-03 Compose 视觉、Insets、低功耗、新实验 API 与陈列馆重构**：
  - `ClearTheme` 根部共享 `LocalGlassAvailable` 并静态化 `motionProviders`，消除组件级重复系统监听与重组分配；`HueTile`/`IconTile` 命中预分配单例零重组分配；`PageStack` 切换 G² 连续曲率裁剪并按 `entryId` 隔离 `PageStoreKey`；刷新双端 `baseline-prof.txt` 移除失效 `PinyinMatcherKt`。
  - 修复 `ClearSheet` / `ClearLazySheet` / `BottomActions` 的 IME+导航条双倍底距，移除 `Dialogs.kt` 冗余 `.imePadding()`，为 `ClearShell` / `GlassNavRail` / `GlassTabBar` / `PageFrame` / `LazyPageFrame` 补齐横屏 `displayCutout` 避让；`Sheets.kt` 迁移至 M3 1.5 非废弃 `rememberBottomSheetState`；`ClearLinearProgress` 与 `HeroCarousel` 尊重 `Clear.lowPower` 并修正 `heroHighlightStatColor` WCAG AA 对比度。
  - 新增 3 项 Compose `@ClearExperimentalApi`：`rememberSystemHighContrast()`、`ClearCompactField(state: TextFieldState, ...)`、`ClearSearchField(state: TextFieldState, ...)`，全量登记于 `tools/api_policy.json`；Compose 稳定性 **83/83 (100%)、skippable 182/182 (100%)**。
  - `CatalogActivity` 动态同步浅/深色系统栏，`CatalogApp.kt`（1,746 行）拆分为 5 个文件；测试迁移至 Compose UI Test `v2`（消除全部 `androidTest` `-Werror` 警告），刷新并视觉核验 `03_foundation_palette_light_high_contrast.png` 黄金图（68/68 全绿）。

## 2.9.0（2026-12-20）

- **CK29-01** 宿主进度胶囊按 Activity 引用分配独立槽位，并用递增的 64 位标识隔离复用槽位前后的请求。两端复制超长内容时保留完整字符并提示截断，获取剪贴板服务或写入失败时跳过成功回调。
- **CK29-02** 新增 3 项[实验 API](docs/api-lifecycle.md)。Compose 的 `ClearLogMaintenance` 与 `ClearLogViewer(..., maintenance)` 重载支持容量、清空和导出。纯 View 的 `HostUi.manageableLogBlock` 支持容量、复制和清空。两端的空白清空文案均回退为“清空”，宿主端操作按钮具备 48 dp 触控区和无障碍按钮角色。旧入口保留原签名和默认参数。
- **CK29-03** `HeroCarousel` 动态缩页时回到最后一个有效页面，过渡帧安全读取页面和指示文案。
- **CK29-04** 新模块模板的 8 个 DexAdapt 依赖升级至 `0.21.0`，锁定提交 `a9cda0ecb2ae85b6cb9f974d48960c5b3709f3a9`。
- **CK29-05** 同步 API 策略、源码和二进制快照，新增槽位回收与回绕、剪贴板异常、双端日志操作和动态缩页回归测试。

## 2.8.0（2026-12-15）

### 全栈 P0 并发与生命周期根治、100% Compose 稳定性、高 DPI 自适应排版与真机 120Hz 门禁（CK28-01 ~ CK28-15，0 API/ABI BREAKING）
- **P0 宿主并发、异步与窗口生命周期闭环（`:clearkit-view`，严守零 Compose / 零 AndroidX / 零 `R.*`）**：
  - **CK28-01 `HostToast` 进度胶囊所有权重构**：新增 `@ClearExperimentalApi ProgressTokenOwner` 与 `HostToast.openProgress(...)`，底层引入纯 JVM 状态机 `HostProgressCoordinator` 与主线程合并刷新，按 Activity 槽位隔离所有权、杜绝令牌接管与挂载时间差、挂载失败回滚原显示并防旧 `hideProgress(null)` 误关新进度；同步缓存外观/背景/点击监听，避免高频刷新重建 Drawable。
  - **CK28-02 统一非协程异步执行器 `HostAsyncTaskRunner`**：新增 `@ClearExperimentalApi HostAsyncTaskRunner` / `HostAsyncTask` / `HostTaskScope` 与 `HostTaskStateMachine`，统一闭环 `Executor` 提交、`RejectedExecutionException`、未启动取消、中断标志恢复、排队+执行全链路超时、独立清理与投递通道、主线程直跑拦截、弱引用 `Activity` 与销毁自动回收。
  - **CK28-03 & CK28-04 `HostTouchGate` 自动清理句柄与热路径零分配**：新增 `@ClearExperimentalApi HostTouchGate.registerHandle()` / `observeHandle()` 返回弱引用幂等 `Closeable` 句柄；引入 `HostTouchRegistry` 预排序快照消除 `ACTION_DOWN` 分配；空表自动安全解包恢复宿主 `Window.Callback`（保留第三方包装器）；支持手势中途注销吞尾（`IDLE -> OWNED -> DRAINING -> IDLE`）防底层点穿、延迟动作有效性守卫与 `replayDepth` 嵌套重入保护；`HostOverlayTouchTarget` 全量迁移至 `Closeable` 句柄与统一逆矩阵命中测试。
  - **CK28-05 `HostFloatingLifecycle` 原子抢占与防泄漏**：新增 `HostCallbackScheduler` 统一单 `Handler`、`safeUptime` 饱和定时与 `ClearableTask`；`HostFloatingLifecycleTracker` 升级单次原子抢占（同线程可重入）、延迟清理随生命周期取消，公开数组 `COLD_SWEEP_MS` / `TOKEN_RETRY_DELAYS_MS` 返回防御副本防污染。
  - **CK28-06 `HostOverlayStack` / `HostDialog` / `HostActivityDestroyWatcher` 线程安全与异常隔离**：抽出 `HostActivityDestroyWatcher`（弱引用解耦 Application 回调）与 `HostWindowLifetime`（有序异常隔离幂等清理）；`HostOverlayStack` 全表加锁、显式追踪 `PENDING_ATTACH/ATTACHED/DETACHED/DISPOSED` 离窗即删；`HostDialog` 保障清理异常绝不中断 `dialog.dismiss()`，修正 `MaxHeightCardLayout` 保留 `EXACTLY` 测量模式与 IME 防二次扣减。
- **P1 高 DPI 自适应排版、100% Compose 稳定性、页面栈与预测返回（`:clearkit-ui` & `:clearkit-view`）**：
  - **CK28-07 & CK28-08 高 DPI、窄卡与大字号无障碍排版**：新增单次测量零反馈重组的 `AdaptivePairLayout` 与 `AdaptiveTextLayoutRules`；重构 `HeroBentoTile`、`HeroStatStrip`、`EntryCard`、`ExpandableCard`（补齐 `stateDescription`）、`HeroCard` 在窄宽与大字号下自动分行不省略；解除 `SearchBar` 46dp 死高并升级 `SearchBar`/`ClearCompactField`/`ClearSearchField` 至 `heightIn(min = 48.dp)`；`HostToast` 进度胶囊支持 2 行折行、可点击 48dp 热区与无点击去 `ACTION_CLICK` 语义、进度播报节流。
  - **CK28-09 100% Compose 稳定性与白名单收紧**：彻底治理全部 5 个剩余非稳定类（`CardFlowRowState`、`SliderDragTracker`、`PageStores`、`PageOwner`、`CardExpandShapes`），达到 **100% stable（0 unstable / 0 runtime）+ 100% skippable**；收紧 `ui/compose/compose_compiler_config.conf` 移除全部 `**` 通配符；根 `verifyComposeStability` 允许列表清零，新增 `tools/check_compose_stability.py`。
  - **CK28-10 & CK28-11 `PageStack` 与预测返回加固**：引入结构化 `PageStoreKey` 消除冒号前缀误清、`PageStores` 先移除后清 ViewModel 防重入、`findActivity` 对象身份防环、`PageScreenCorners` 四角边缘接触判定、`PageStack` 逐手势 `backEpoch` 竞争守卫与 `HostPredictiveBackStateMachine`；同步审计 `ui/view/consumer-rules.pro`。
- **P1/P2 API 治理、68 张严格黄金图、真机 `androidTest`、120Hz `FrameMetrics` 与外部消费证据链**：
  - **CK28-12 公开 API 治理门禁**：新增 `tools/api_policy.json` 与 `docs/api-lifecycle.md`，升级 `tools/check_api.py` 追踪 `@ClearExperimentalApi`（区分自身/宿主继承/`@OptIn`/历史稳定追溯标实验判 `[BREAKING]`），全量零调用旧符号纳入 `STABLE_WATCH`（既有下游零新增警告）。
  - **CK28-13 & CK28-14 `:catalog` 真机 `androidTest`、悬浮窗实测沙盒与 120Hz 性能门禁**：`:catalog` 接入 `AndroidJUnitRunner`、`perf` 构建类型（R8 + debug 签名）与内置 v2.8.0 悬浮窗/异步沙盒；新增 10 组真机功能测试（WM-01~07、HT-01~08、PB-01~07、IME-01~06、高 DPI、无障碍、分屏）、真实 `Window.OnFrameMetricsAvailableListener`（F01~F10）与独立 Compose 重组审计；新增 `tools/check_device_metrics.py`、`scripts/verify_device.sh`；严格黄金图扩充至 **68 张**（含 `TextLayoutResult` 零溢出断言）。
  - **CK28-15 外部消费者正向 GMM 与旧二进制兼容门禁**：升级 `tools/verify_external_consumers.py` 新增随机 `io.github.wzgrx.clearkit.metadata-probe` GMM 正向溯源验证、POM-only 零探针隔离（含 R8 Release）、固定 4 生产配置全图 `allDependencies` 零未解析边校验、第四组预编译 v2.7.0 Legacy 二进制不重编运行于 v2.8.0 兼容验证，以及 `tools/check_view_boundary.py` 源码+字节码三零联合守卫；同步 `starter/gradle/dexadapt.commit` 与 `starter/gradle/libs.versions.toml` 至 `DexAdapt 0.20.0`。

## 2.7.0（2026-12-14）

### 真窗组合集成测试、44 张像素黄金图、设计契约、性能基准与外部消费验证（CK-01 ~ CK-09，100% 向后兼容）
- **CK-01 纯 View 真实窗口生命周期组合集成测试（`HostViewWindowLifecycleIntegrationTest`）**：
  - 在 `:catalog` 测试源集基于 Robolectric 真实 `ActivityController` / `Dialog` / `Window` / `DecorView` / `Configuration` / `WindowInsets` / `OnBackAnimationCallback` 自动化实测全部 8 个组合场景（生产 `:clearkit-view` 仍严守零 Compose / 零 AndroidX / 零 `R.*`）：`Activity → Dialog → HostSheet` 分层返回不误关底层、`HostSheet.edit → IME 展开 → 旋屏重建` 草稿保留与旧回调失效、`HostFloatingCapsule` 跨重建防重复挂载与防旧窗残留、预测返回开始 → 取消 → 再返回完整复位、5 类浮层 100 次高频开关引用/监听器收敛、分屏与副屏 `DisplayMetrics` 坐标隔离、`ANIMATOR_DURATION_SCALE = 0` 减敏回调确定执行，以及宿主替换 `Window.Callback` 后浮层退出恢复最新有效回调。
- **CK-02 确定性像素级黄金图体系（`CatalogGoldenScreenshotTest`，44 张基准图）**：
  - 基于 Robolectric Native Graphics 固定字体、密度（xhdpi）、视口、语言与无动效时钟，录制并严格校验 44 张高价值 PNG 黄金图（覆盖浅/深/高对比/中灰 `#777777`/极端种子、G² 圆角与字阶、高频控件、弹层与 `ClearEditSheet` 脏态、`ClearShell`/`AdaptiveListDetail`/`LazyPage`/`LivePreviewCanvas`、宿主纯 View 五大容器、大字号 `1.5×` 与 `RTL` 镜像）；
  - 默认运行在严格比对模式（绝不自动覆盖黄金图，缺图或像素差异超阈即报错并将 `actual` + `diff` PNG 写入 `catalog/build/reports/goldens-diff/` 供 CI 归档），仅在显式 `-Pclearkit.recordGoldens=true` 时录制基线；保留原 `CatalogVisualRegressionTest` 作为快速烟雾检查。
- **CK-03 跨平台 CI 与严格制品断言（`.github/workflows/ci.yml`）**：
  - 新增 `windows-tools-and-build`（`windows-latest` 执行 Python 工具测试、API/文档门禁与 Gradle 单测/稳定性/ABI）；
  - 新增 `starter-e2e`（按 `starter/gradle/dexadapt.commit` 固定拉取 DexAdapt 并执行 `scripts/verify.sh --full`）；
  - 强化 Catalog Release APK 存在与非空断言（`if-no-files-found: error`），并自动归档黄金图 diff 报告与性能基线 JSON。
- **CK-04 独立外部 Maven 消费者兼容性校验（`tools/verify_external_consumers.py` + Gradle `verifyExternalConsumers`）**：
  - 将 `clearkit-bom`/`clearkit-ui`/`clearkit-view` 发布至隔离临时仓库 `build/tmp-consumer-maven`，审计 POM/Module 元数据与 `clearkit-view` AAR 三零边界，并完全独立构建验证 3 个外部消费者工程（Compose App 经 BOM 消费、Pure View App 全配置零 AndroidX/Compose 传递依赖校验、Release R8 混淆压缩构建）。
- **CK-05 1,234 项公开 API 分级治理与四下游热力图（`docs/api-stability.md` + `@ClearExperimentalApi`）**：
  - 只读扫描 `WeClear`、`ShuClear`、`BiliClear`、`OmniClear`（4,355 个 Kotlin 文件）产出四下游真实调用热力图与四级稳定性治理规范；
  - 双端增量新增纯注解 `@ClearExperimentalApi`（不改动任何既有稳定 API，0 BREAKING）。
- **CK-06 WeClear 700 项设置规模性能与 `SavedState` 体积基准（`ClearKitScaleBenchmarkTest`）**：
  - 模拟 700 项设置目录，实测双端拼音搜索 P50/P95 延迟、500 条规则批量解析校验、浅/深色切换、`AdaptiveListDetail` 连续 24 页切换与真实 Android `Parcel` `SavedState` 字节体积上限（≤ 64 KB），产出结构化基线报告 `catalog/build/reports/benchmarks/clearkit-scale-baseline.json`。
- **CK-07 双端共享设计契约规范（`ui/design-contract.json`）**：
  - 不新建运行时共享模块，将色板、对比度底线、极端/中灰种子、预览色板、场景色、圆角、间距、热区、字阶与窗口/动效行为契约版本化沉淀至 `ui/design-contract.json`，由 `:clearkit-ui`（`DesignContractParityTest`）与 `:clearkit-view`（`ViewDesignContractParityTest`）双端单测共同强制校验。
- **CK-08 动态无障碍交互与多输入设备审计（`CatalogAccessibilityAuditTest`）**：
  - 新增 5 项动态审计：Dialog/Sheet 焦点迁移与关闭回焦、`Toast`/`Notice` 动态播报去重、大字号 `2.0×` 按钮可达与防裁切、外接键盘 `Tab`/方向键/`Enter`/`Escape` 导航，以及 `reduceMotion = true` 即时确定状态反馈。
- **CK-09 外部开发者 10 分钟接入指南与兼容性矩阵（`docs/13-consumer-integration.md`）**：
  - 补齐已验证工具链兼容矩阵、BOM 独立消费最小示例、相邻版本迁移指南与正式发布前自检清单；同步 `starter/gradle/libs.versions.toml` 至 `DexAdapt 0.19.0`。

## 2.6.0（2026-12-14）

### 核心库 100% 审计 P0/P1 根治（`:clearkit-ui`、`:clearkit-view`、`:catalog`，100% 向后兼容）
- **`:clearkit-ui` 全部核心 P0 与高危 P1 硬化**：
  - `Navigator`：新增类型安全 `consumeResult(key, clazz)` 与 `inline fun <reified T : Any> consumeResultTyped(key)`（自动兼容基本类型与装箱类，类型不匹配时保留原值不误删且返回 `null`）；全部退栈/清空/替换操作先修改栈结构再派发 `onDrop` 根治重入 `IndexOutOfBoundsException`；空操作 `popUpTo` 保留当前离开守卫；引入可观察栈版本号与 `mutableStateMapOf` 保证 `@Stable` 契约一致；`UnsavedGuard` 补齐 `finally` 解锁 `saving` 与条目 ID 所有权校验，避免异步保存取消卡死或误退新页。
  - `ClearSlider` / `SliderRow`：统一校验并兜底反向区间、`NaN`/无穷区间、`-Float.MAX_VALUE..Float.MAX_VALUE` 浮点跨度溢出及 `steps = Int.MAX_VALUE` 整数溢出；拆分 `cancelDrag()` 与 `finishDrag()` 杜绝拖动取消误触发提交；修复非整除 `stepSize` 尾段跳步与极小范围容差失效，并将 `stepSize` 与轨道刻度、语义步数、预设吸附统一到同一刻度模型；修复 `displayedState` / `liveValue` 过期键与拖动中禁用残留。
  - `ClearRuleListEditor`：批量草稿独立可保存生命周期（外部刷新 `hitCount`、重复点选当前段或 Activity 重建不丢草稿）；单条删除改为按索引精准移除（不误删同名规则），撤销按最新列表增量插回（不覆盖后续编辑）；实时防抖与点击应用统一走 `customValidate` 与 `trim()` 校验，大批量校验迁至 `Dispatchers.Default`。
  - `ClearToastState` / `ClearToastHost`：全量复合状态迁移加互斥锁串行化消除并发 `current == null` 且队列非空卡死态；队尾去重返回真实已有 ID 并刷新最新动作回调；退场动画期间冻结动作并原子单次消费，退场后清空快照释放引用；同步累加拖动距离并分离按压/拖拽状态；`pendingCount` 升级为可观察状态。
  - 其余核心组件全量加固：`ProgressBar` / `ClearLinearProgress` / `ProgressRow` 守卫 `NaN`/`Inf` 并补齐 `ProgressBarRangeInfo` 无障碍语义；`Notice` 补 `LiveRegionMode`、语气 `stateDescription`、44dp 动作热区、大字换行及 `CardFlowRowState` 参与；`Text(AnnotatedString)` 繁简转换完整保留 `LinkAnnotation`/`StringAnnotation`/`TtsAnnotation`/`ParagraphStyle`；`ClearChipGroup` / `ClearSingleChipGroup` 修复折叠丢失并补 44dp 热区与 `Role.RadioButton`；`ClearEvidenceBarCard` / `ClearHeroRankTile` / `ClearHeroBarTile` 补齐 RTL 镜像；`ValueEditors` 修复精确整数比较（2^53）与提交期最新快照重检；`ClearConfirmController` 增加递增请求令牌防旧回调误消费；`HeroCarousel` 修复自动轮播自取消动画、改用可选页签指示器并放宽大字高度上限；`Cards` 修复 `CloseCard` 条件显隐与重排圆角；`Surfaces` 修复 `normalizeMetricWeights` 大权重 `Float` 溢出与 `LazyCardRow` 双分割线；`SchematicKit` / `LivePreview` / `TabBar` / `Glass` / `LazyPage` / `PressIndication` / `Diagnostics` / `Pickers` / `Fields` / `RestartBar` / `Controls` / `Rows` / `Shapes` / `Haptics` 同步收口；`:catalog` 补齐状态可保存恢复与已保存脏状态基线。
- **`:clearkit-view` 全部核心 P0 与高危 P1 硬化（零 Compose / 零 AndroidX / 零 `R.*`）**：
  - `HostPagination.slice` 修复 `(total + safeSize - 1)` 与 `start + safeSize` 整数溢出并返回不可变快照；`HostProgressBarView` 全入口守卫 `NaN`/无穷防 `roundToInt()` 崩溃；`HostViewSpring` 收敛阈值与非有限输入安全归一化并防护结束帧重入覆盖新 `onEnd`。
  - `SmoothRoundRectDrawable` 修复 `setAlpha`/`setFillColor`/`setStroke` 破坏半透明原始 Alpha、修复 `SmoothCornerMath` `NaN`/`Inf` 透传、支持 `isAutoMirrored` RTL 镜像及 API 28–32 仅底圆角 `getOutline`；`ViewMotion.physic` 保证 `t >= 1f` 精确返回 `1f` 并缓存默认实例；`HostHaptics` 接入 `HostMotionPolicy.isReduceMotion`、去冗余二次 `CLOCK_TICK` 并隔离宿主异常。
  - `HostFloatingPanel` 统一物理左右几何与小视口硬上限、监听尺寸变化重排、清零锁定残余位移与唤醒缩放、为缩放手柄补齐无障碍动作；`HostInsets` 升级多订阅分发不互相覆盖、修正 Android 10 及以下根窗口屏幕坐标、补齐 API 30+ 底部 `displayCutout`；`HostToast` 严格区分创建与令牌更新防过期令牌抢占所有权、续期同步最新回调且按住期间不重启定时、离窗走幂等清理并防超长时长溢出；`HostWidgets` 整数滑块 `Long` 跨度防溢出、去冗余点击无障碍事件、`FlowChipLayout` 支持 RTL、移除开关临时篡改全局减敏覆写；`HostIcons` 切换图标动态沿用镜像策略并缓存只读图元与叠乘 Alpha；`HostWallpaperPalette` 校验主/次前景真实合成 WCAG AA 对比度；`HostDecorLayers` / `HostPinyinMatcher` / `HostLayoutMath` 同步收口。

### 工具链与跨平台脚本加固（`tools/` + `scripts/`）
- `tools/new_module.py`：全部非 `.bat` 写入强制 `newline="\n"` 根治 Windows CRLF 破坏 `gradlew`/`scripts/*.sh`/`.githooks/pre-commit`；改用同父目录独占临时目录生成校验后再发布，失败绝不误删已有目录；修复 Windows 反斜杠路径残留漏检与旧包前缀包名迁移。
- `tools/svg2vector.py`：根治 `Z/z` 后非分隔符触发的确定性死循环；`--batch-dir` 预检目标重名冲突防止静默覆盖；首条相对 `m` 保留画布平移；修复畸形缺参、镜像未反弧线 `rot`、`10-20` 坐标与 `style` 优先级。
- `tools/check_api.py` & `tools/check_docs.py`：修复函数类型 `->` 误扣泛型深度 `angle`；尾部函数类型后追加默认参数保守判 `[BREAKING]`；`check_docs.py` 支持 `%20` 链接解码、按重载分组校验命名参数与严格版本边界匹配。
- `scripts/verify.sh`、`scripts/release.sh`、`starter/scripts/{smoke.sh,signing-env.sh}`：全量兼容 Windows `python`/`python3` 与 macOS BSD `grep`/`sed`/`mktemp`/`shasum`；`release.sh` 校验 `--publish` 参数与 `$TAG == HEAD`；`smoke.sh` 不再硬编码 4 段包名；`signing-env.sh` 兼容 `set -u`；`tests/test_tools.py` 扩充至 23 项回归单测。

## 2.5.0（2026-12-14）

### App Compose 端（`:clearkit-ui`）深度升级、120Hz 止血与全量稳定性硬化
- **P0/P1 根治与 120Hz 零重组**：
  - `StatusDot`、`ClearShimmer`（新增 `ClearShimmerGroup` 共享单 `InfiniteTransition`）、`ClearLinearProgress` 与 `ClearSwitch` 全部迁至绘制/图层期读取状态；
  - `ClearShell` 修复空 `tabs` 崩溃与动态缩减/重排 `tabs` 重复注册 `SaveableStateProvider` 崩溃，修复 `PageFrame` / `LazyPageFrame` 底部插槽 `navigationBars + bottomDock` 与 `ime` 冲突，`ClearShellController.isAttached` 切为响应状态且 `detach()` 清空旧绑定，`BindScrollBackdropBudget` 引入实例令牌与全局空闲序号防抖；
  - `PageStack` 修复预测返回期间栈变更取消导致卡死旧页、修复 `PageOwner` 未达 `CREATED` 直接迁至 `DESTROYED` 异常、隔离多栈 `PageStores` 默认命名空间并自动清理、过渡期背景页阻断点击且 `replace` 离场页不再误收 `ON_RESUME`；
  - `ClearEditSheet` 根治脏态二次关闭/下滑绕过确认条静默丢弃数据缺陷并在 `dirty` 变 `false` 时自动复位；`ClearDialog`/`ConfirmDialog` 将副标题与长正文纳入滚动区；`InputDialog` 回车提交即时校验最新文本；`RubberBandOverscroll` 在全路径正确转发 `performFling`；`AdaptiveListDetail` 改用容器宽、统一容器局部铰链坐标并支持 RTL/偏心铰链、仅在 `LocalTabVisible` 时抢占返回、引入 16 项有界 `SaveableStateHolder` LRU，`GlassNavRail` 支持竖向滚动；`ClearPinyinMatcher` 支持增补平面码点并用有界 LRU 替代全量清空。
- **全量 TalkBack 无障碍、RTL 与极端/中灰种子对比度**：`SwitchRow`/`ToggleTile`/`CheckboxRow`/`ClearChip`/`SheetOption` 补齐标准 `ToggleableState`；`ClearSwitch`/`ClearSlider`/`GlassTabBar`/`PageStack`/`HeroCarousel`/`Segmented`/`ClearIcons` 全量支持 RTL；`bestOnColor` / `ensureContrast` / `ensureContrastOnBoth` 兜底纯白/纯黑根治 `#777777` 等中灰种子死区，`highContrast` 同步强化状态卡前景，`parseAccent` 严格正则拒收带符号十六进制，同步新增 `onInverseAccent`/`highlight`/`heroLiveDotColor`/`ClearPreviewPalette`。
- **动效、壳层与高频组件**：新增双轨物理弹簧 `ClearMotionScheme`（`Standard`/`Expressive`）、`rememberSystemUiEffects`、`Modifier.pinchZoom`、`Modifier.Node` 版 `headerGlass`、`ClearLazySheet`、`CollapsingPageHeader`、`AdaptiveListDetail`、`LocalFoldingPosture`、`ClearPinyinMatcher`、`ClearSecureTextField`、`ClearTextField(TextFieldState)`、`ClearConfirmHost`、`ClearRestartBar`、`ClearHideTiles`、`ClearEditDialog`/`ClearOptionDialog`/`ClearNumberDialog`、`ClearRuleListEditor`、`ClearConfigDiffPreview`、`ClearLogViewer`、`ClearIncidentCard`、`LivePreviewCanvas` v2（三态对比、`PhonePreviewFrame`、`PreviewEvidenceGrid`），并补齐 5 组高复用业务组件：**`ClearDiffHighlightCard` / `ClearBeforeAfterCard` / `ClearEvidenceBarCard` / `ClearTimelineCard`**、**`ClearColorPicker` / `ClearColorSwatchGrid`**、**`ClearOrderChipPicker` / `ClearReorderableActionCard`**、**`ClearCapsulePreviewBox`** 与 **`ClearProblemHeroCard` / `ClearHeroRankTile` / `ClearHeroBarTile`**。

### 宿主端纯 View 套件（`:clearkit-view`）防污染基座、P0/P1 硬化与生产容器沉淀
- **1:1 像素对齐色板**：`ViewAccent.from` 与 `ClearViewColors` 严格按双端浮点公式对齐 `ClearAccent.from` / `ClearColors`（含 `#777777` 中灰种子纯白/纯黑兜底、`highContrast` 状态卡强化、严格 Hex 正则、`ViewAccent` 防御拷贝与长度校验），同步新增 `onInverseAccent`、`highlight`、`heroLiveDotColor`、`ClearViewPreviewPalette`。
- **P0/P1 防污染、返回路由与安全硬化**：
  - 修复 `HostOverlayStack.resolveWindowOf()` 无条件推进父类消除主线程死循环 ANR；
  - `HostBackDispatcherCompat` 新增 `register(targetView, activity, ...)` 优先绑定当前窗口/Dialog 的 `OnBackInvokedDispatcher`；`HostTouchGate` 自动感知宿主覆盖 `window.callback` 并迁移重包，采用窗口↔局部矩阵变换兼容缩放/平移视图，不可见或离窗目标自动放弃拦截；
  - `HostContextIsolation` 按当前 `Display` 真实物理密度判定（新增 `resolveReferenceDensity`），不再误把副屏/外接屏 DPI 当 `AndroidAutoSize` 污染；
  - `HostMotionPolicy`（`ANIMATOR_DURATION_SCALE` / `areAnimatorsEnabled` 减敏与 API 31+ 跨窗口模糊动态降级）接入全部浮层；新增纯 `Canvas`/`Path` 24×24 矢量图标 `HostIcons`/`HostVectorDrawable`/`HostIconView`、线程安全 `HostPinyinMatcher` 与 `HostWallpaperPalette`。
- **核心弹层、浮窗、纯 View 预览与生产容器**：
  - `HostSheet` 根治 `HostSheet.edit` 脏态二次关闭绕过与 `onDiscard`/`onReset` 漏调，修复关闭期 `SheetOverlayLayout` 触摸穿透、预测返回被拒后位移残留与 `MaxHeightScrollView` 高度扣减，新增 `picker`/`multiPicker`（原地切换行 `SelectableOptionRow`）；
  - `HostDialog` 与 `HostNavPanel` 接入 `HostActivityDestroyWatcher` 防 `WindowLeaked`，`HostDialog` 改用 `MaxHeightCardLayout` 根治键盘高度卡死并新增 `singleChoice`/`multiChoice`/`textInput`/`numberInput`/`threeAction`/`dismissOwned`；
  - `HostFloatingCapsule` 全面改用物理左右坐标根治 RTL 位移错乱、补齐标准 `OnClickListener` 让 TalkBack 可激活、隐藏/离窗即时清空 800ms 宽限区；`HostFloatingLifecycleTracker` 新增单次原子 `claimAttach` 消除同代双挂载；`HostFloatingPositionStore` 改用可逆编码保留 `#` 前缀键且读异常绝不覆盖原文件；
  - `HostToolPanel` 适配 Dialog 返回分发、物理左右对齐与底部动作区不裁切；`HostNavPanel` 按栈帧独立记录 `scrollY`、搜索/子弹窗期间抑制预测返回并监听分屏/折叠屏尺寸变化；`HostAdaptCard` 折叠期同步保留进度、`updateProgress` 原地刷新且抑制场景清理旧卡；`HostToast` 新增 `ProgressToken` 所有权令牌；
  - 新增零 Compose 拟真手机壳交互示意图组件 **`HostPreviewView`**（含 `HostPreviewStyleMapper` 与 `ClearViewPreviewPalette` 消费），统一宿主端示意图渲染。

### 脚手架现代化、治理门禁、陈列馆与文档升级
- **`starter/` 全面现代化**：移除 `starter/app/ui/` 5 份与 `starter/hook/ui/` 11 份 v1 重复代码，直接基于 `:clearkit-ui` v2.5 与 `:clearkit-view` v2.5 重建，完整保留 `new_module.py` / `guard.sh` / `verify.sh` 全部契约；`SymbolCatalog.kt` 改用 `DexAdapt 0.17.0` `Catalog.engineFingerprint(dexkitVersion = SymbolBuildInfo.DEXKIT_VERSION)` 消除过期路径哈希依赖。
- **零侵入 Compose 稳定性与二进制 ABI 守卫**：仅在根 `build.gradle.kts` 挂载 Compose Compiler Metrics + `verifyComposeStability` 与基于 Release AAR `classes.jar` 的 `checkBinaryAbi` / `updateBinaryAbi`（遵循 KT-83410 实测结论保持 `ui/*/build.gradle.kts` 零自定义插件耦合，待 Kotlin 2.5.20 切原生），并全量登记 `ui/compose/compose_compiler_config.conf`。
- **陈列馆、API/文档守卫与回归矩阵**：`:catalog` 开启 `buildConfig = true` 并展示全部双端新组件，扩充 `#777777` 中灰种子双端逐位校验、Astra P0/P1 真渲染回归与自动化无障碍语义树审计；`tools/check_api.py` 保留关键注解并区分 `[BREAKING]`/`[ADDITIVE]`，`tools/check_docs.py` 校验 Kotlin 文档代码块命名参数，同步全部文档、`ui/api/*.api` 与 `ui/abi/*.abi`。

## 2.4.0（2026-12-13）

### 页面转场与宿主浮层

- `PageStack` 交替复用两个裁剪形状，卡片展开和收回时逐帧刷新圆角与高度。页面或卡片尺寸为零时走普通平移，避免除零。
- 预览页签自动滚动时继续传递协程取消异常。预览滚动和宿主对话框关闭都显式处理异常，消除未消费的 `runCatching` 返回值。
- `HostToast` 续播时保留后续提示，遇到宿主已销毁的条目继续出队。主动替换提示时仍清空等待队列。
- 拖动悬浮胶囊期间离窗会回收速度追踪器。悬浮面板离窗或完成关闭动画时释放硬件层，关闭回调只触发一次。
- Android 12 及以上按背景视图记录虚化层数，关闭顶层抽屉时保留下层虚化，最后一层关闭后再清除。
- 增加裁剪形状轮换、零尺寸转场、提示队列续播与过期跳过、嵌套抽屉虚化的单元测试。两个 UI 库的公开接口保持不变。

### 模板与工具链

- 模板和生成工具优先读取 `CLEARKIT_DIR`，再查找并排的 `ClearKit` 和 `clear-kit` 目录。Xposed 仓库仅查询 `de.robv.android.xposed` 组。
- 模板升级至 DexAdapt 0.16.0，加入 `android-runtime` 源码替换。配套使用 Gradle 9.9.4、AGP 9.5.3、Kotlin 2.5.0、Compose BOM 2026.12.00 和 DexKit 2.3.1。
- 清理模板生产源码的非空断言。配置导入限制读取大小，适配数据、配置历史、崩溃记录和契约判定先写入同目录临时文件，文件系统不支持原子移动时回退到覆盖移动。

## 2.3.0（2026-12-12）

### 工程质量、CI 门禁与 API 守护重写（P0）
- **Release Lint 清零与 CI 加固**：
  - 彻底清除 `:clearkit-ui:lintRelease` 全部 10 项问题（`Dialogs.kt` / `Sheets.kt` 迁移 `LocalWindowInfo` + `LocalDensity` 替代 `LocalConfiguration.screenHeightDp`；`Glass.kt` / `LivePreview.kt` / `Buttons.kt` / `Sheets.kt` 规范注解与 `@Immutable` 标注；`:clearkit-ui` / `:clearkit-view` / `:catalog` 显式配置 `lint { disable += setOf("GradleDependency", "NewerVersionAvailable") }`）；
  - `.github/workflows/ci.yml` 升级 Python XML 解析逐条打印 Lint 详情并在失败时归档 Lint 报告；补齐 `ui/compose/consumer-rules.pro` 与 `ui/view/consumer-rules.pro` 防止消费方 R8 误裁剪；
  - 新增 `:clearkit-bom`（`java-platform`）并补齐 Maven POM `licenses` / `developers` / `scm` 元数据；`:catalog` 改为从 `VERSION` 动态计算 `versionCode`。
- **彻底重写 `tools/check_api.py`（词法 + 作用域树解析）**：
  - 修复原正则遇到默认参数 `=` 即截断、主构造参数 `val`/`var` 泄漏成伪顶层声明、忽略 `brace_depth > 0` 类/对象/伴生对象成员（`HostUi.*`、`HostSheet.*`、`ClearIcons.*`）三大缺陷；刷新 `ui/api/clearkit-ui.api` 与 `ui/api/clearkit-view.api`，并在 `tests/test_tools.py` 增补 `CheckApiGuardTest` 4 项门禁自测。

### 真实 Bug 修复、120Hz 热点优化与声明式卡片组（P0）
- **6 项真实缺陷修复**：
  - `ClearSlider` / `SliderRow`：新增 `sliderStepDelta` 修复 `0f..1f` 等浮点区间因 `.coerceAtLeast(1f)` 直接跳 1.0 的 Bug；新增可选 `stepSize: Float? = null`、`valueFormatter: ((Float) -> String)? = null` 及内部 `liveValue` 追踪，解决使用 `onValueCommit` 拖拽时数值胶囊冻结不动的问题；
  - `ClearToastState` / `ClearToastHost`：去重复用同一 Toast 时递增 `refreshNonce` 重置定时器，新增队列上限 `maxQueueSize = 8`、`AccessibilityManager` 推荐超时与下滑手动关闭手势；
  - 彻底清零全库 6 处 `< 11.sp` 字号违规（`HeroCarousel.kt` 5 处、`Media.kt` 1 处）；
  - 修正 `ClearColors` 主构造默认 `fieldBorder`（浅色 `#C8C9C4` / 深色 `#3C3E44`）与 `clearColors` 工厂一致；
  - 修复 `ClearViewColors` 深/浅色 `inverseAccent` 错用主色板导致的低对比度问题（现与 Compose 端逐色值对齐）；
  - 消除 `Glass.kt` / `TabBar.kt` 硬编码 `0xFFFAFAF8`，改走 `colors.glass` 并在 `headerGlass` 接入 `LocalClearLowPower`。
- **120Hz 渲染热点与稳定性优化**：
  - `ClearShimmer` 与 `HeroCarousel` 径向光晕迁入 `drawWithCache`，消除每帧 `Brush` 分配；`HeroCarousel` 使用 `derivedStateOf` 与单 `Canvas` 指示条替代逐点布局重测；
  - `ClearSwitch` 拇指改用 `Modifier.graphicsLayer`（避免 `Modifier.offset` + `shadow` 触发每帧重新布局）；`ClearTheme` 缓存 `DefaultClearType` 与 `remember(colors) { materialScheme(colors) }`；`ClearShapeTokens.rounded(...)` 预分配常用圆角（4/6/7/9/10/13dp）缓存；`ClearShell` 移除根 `BoxWithConstraints` 改用 `LocalWindowInfo`；`PageStack` 复用 `MutableRectShape`；修正 `compose_compiler_config.conf` 无效白名单并扩展双端 `baseline-prof.txt`。
- **声明式 `ClearCardGroup` 与 `LazyListScope.clearCardItems`**：
  - 新增零副作用声明式卡片组 `ClearCardGroup`（`ClearCardGroupScope.item` 自动渲染组内单条分割线并屏蔽内部 `LocalSuppressRowDivider`）与 `LazyListScope.clearCardItems` / `clearCardItemsIndexed`；与旧版 `CardFlow` 100% 向后兼容共存。

### 共用 Compose 库反哺升级（`:clearkit-ui`，P1）
- **语义令牌与字阶扩展**：`ClearColors` 与 `ClearViewColors` 双端同步新增 `onOk`、`info`、`infoSoft`、`onInfoSoft`、`codeSurface`、`codeText`、`codeBorder`，`clearColors` / `clearViewColors` 新增 `highContrast: Boolean = false` 高对比度模式；`ClearType` 新增 `mono`（12.5sp/18sp 等宽代码/日志）、`monoCaption`（11sp/15sp 等宽注解）并为 `display` 开启 `tnum` 等宽数字。
- **高价值通用组件反哺**：
  - 日志与诊断套件（`Diagnostics.kt`）：`SeverityLevel`、`SeverityBadge`（`CRITICAL`/`ERROR`/`WARN`/`INFO`/`OK`）、`StatusDot`、`ClearCodeBlock`（行号/等宽/复制/换行）、`ClearLogRow`、`ClearStackTraceCard`（可展开完整堆栈 + 一键复制）；
  - 边界态与进度套件（`Steppers.kt`）：`EmptyStateCard`、`ErrorStateCard`、`SummaryBannerCard`、`BannerActionPill`、`ClearStepper`（`StepState` / `StepItem`）、`ClearLinearProgress`、`ProgressRow`；
  - 检索与多选套件（`Pickers.kt` / `ChipGroup.kt`）：`ClearSearchField`、`ClearSearchablePicker`、`ClearMultiSearchablePicker`、`ClearChipGroup`（基于 `FlowRow` 自适应换行，绝不右缘裁切）、`ClearSingleChipGroup`；
  - 实物预览工具箱（`preview/SchematicKit.kt`）：`rememberPreviewPulseState`、`Modifier.clearPreviewHotspot`（G² 裁切内高亮脉冲）、`PreviewControlBar`、`PreviewSceneTabs`、`PreviewStageFrame`、`PreviewPagerStage`、`PreviewCompactCard`（完全保留原 `LivePreview.kt` 符号并修复 `LocalInCard` 双层卡片嵌套）。

### 宿主端纯 View 套件反哺升级（`:clearkit-view`，P1）
- **零依赖 G² 圆角与感知基础设施**：新增 `SmoothRoundRectDrawable` / `SmoothCornerMath`（纯数学 G² 连续曲率超椭圆，API 33+ `Outline.setPath` + API 28–32 圆角平滑退化）、`HostHaptics` / `HostHaptic`（对齐 Compose 线性马达分级）、`HostThemeResolver` / `HostThemeMode`（含 Android 14+ `UiModeManager.contrast` 高对比度感知）。
- **纯净窗口、浮窗与交互对齐**：
  - 新增 `HostWindow.configureCleanDialogWindow` 与 `HostDialog`（`show` / `confirm` / `input`），彻底剥离系统 `FLAG_DIM_BEHIND` 灰泥底并统一干净浅/深色 G² 底面；
  - 新增 `HostFloatingPanel`（360° GPU 拖拽 + 双底角 44dp 缩放把手 + 94/92/60 可读性不透明度底线 + 闲置柔和透明 + 触摸穿透 + `clipToOutline = true`）与纯 JVM 可测 `HostFloatingPanelMath`；
  - `HostToast` 全入口主线程自动派发、去重续期、队列上限与 `HostToastQueue` 纯状态机；
  - `HostSheet` 新增 `headerExtra`、滚动显隐 0.5dp 页头分割线、G² 28dp 顶圆角、`confirm(..., solidDanger)` 及与 `ClearEditSheet` 齐平的 `HostSheet.edit(...)`（含 `isDirty` 内联放弃确认条）；
  - `HostUi` 新增 `smoothRounded` / `smoothTopRounded`、`sectionHeader`、`searchBar`、`chipRow`、`flowChipGroup`（自适应换行）、`codeBlock`、`logBlock`、`metricTile`、`metricRow`、`emptyState`、`errorState`、`loadingRow`、`checkboxRow`、`optionRow`、`expandableCard`、`progressBar`、`stackedMetricBar`、`hueBadge`、`hueTile`，并全面补齐 `clipToOutline = true`。

### 测试倍增、陈列馆、模板与文档同步（P2）
- 扩充 `ClearKitComposeTest`、`ClearKitViewTest`，并在 `:catalog` 新增 `ClearKitParityAndComponentsTest`（Compose ↔ View 38+ 色值跨 7 色系 × 浅/深 × 普通/高对比度逐位校验 + 真实 Compose UI 与 Pure-View Activity 交互测试）；
- 更新 `:catalog` 陈列馆展示全部 v2.3 能力并修复 `PreviewCatalogTab` 双边距；同步 `starter/`（移除 v1.0 `#F3F5F4` / `#0F1413` 硬编码，直接基于 `clearColors` / `HostThemeResolver` 动态派生）；升级 `scripts/release.sh` 动态读取版本号并清理文档个人本机路径。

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

# 12 · 宿主端纯 View 套件指南（`:clearkit-view`）

LSPosed / Xposed 模块在宿主 App 进程内运行时，无法安全初始化 Jetpack Compose 运行时，也无法直接读取模块 APK 的 `R.*` 资源。`:clearkit-view` 提供一整套**零 Compose、零 AndroidX、零资源依赖**的纯代码 Android View 组件，与 App 端 `:clearkit-ui` 保持像素级同源，并在 `v2.6.0` 完成全量 100% 边界硬化、无障碍、RTL 与动效减敏闭环。

---

## 1. 接入方式

在业务模块的 `settings.gradle.kts` 引用源码工程（或通过 `includeBuild("../clear-kit")` / Maven 坐标 `io.github.wzgrx.clearkit:clearkit-view`）：

```kotlin
include(":clearkit-view")
project(":clearkit-view").projectDir = file("../clear-kit/ui/view")
```

```kotlin
// hook/ui 模块
implementation(project(":clearkit-view"))
```

---

## 2. 核心模块一览（v2.6.0）

| 类 / 对象 | 职责 | 可纯 JVM 单测 |
|---|---|---|
| `ClearViewColors` / `ClearViewPreviewPalette` / `ViewAccent` / `HostThemeResolver` / `viewContrastRatio` | 与 Compose 端逐色值对齐的浅/深/高对比度色板（v2.5 新增 `onInverseAccent` / `highlight` / `heroLiveDotColor` / `preview` 深色媒体与机身令牌），极端种子（`#FFFFFF`/`#FFFF00`/`#000000`/`#E0F2FE`）非文字 ≥ 3:1、文字 ≥ 4.5:1 | 是 |
| `HostContextIsolation` / `HostUiMetrics` | 包裹干净原生 Theme、解包 `Activity.baseContext` 实现子 View 百倍加速、对比系统 `DisplayMetrics` 抵御 `AndroidAutoSize` 异常 density 并夹紧极端 `fontScale` | 度量纯测 |
| `HostMotionPolicy` | 感知系统 `ANIMATOR_DURATION_SCALE` / `areAnimatorsEnabled()` 减敏与 Android 12+ 跨窗口模糊动态可用性（含省电模式降级与实时监听） | 策略纯测 |
| `HostIcons` / `HostVectorDrawable` / `HostIconView` / `HostIcon` | 零资源纯 `Canvas`/`Path` 24×24 圆头矢量图标集（Search/Close/Back/Chevron/Check/Alert/Info/Copy/Refresh/Settings/Eye/Undo/ResizeLeft/ResizeRight/GridDots 等，支持 RTL 自动镜像），彻底杜绝 Unicode 豆腐块 | 几何纯测 |
| `HostBackDispatcherCompat` / `HostBackDedup` | API 33 `OnBackInvokedCallback(PRIORITY_OVERLAY)`、API 34+ `OnBackAnimationCallback` 预测返回与 `KEYCODE_BACK` 防重复去重 | 去重纯测 |
| `HostOverlayStack` / `HostTouchGate` / `HostOverlayTouchTarget` / `HostDecorLayers` | 按 Activity 隔离的多窗口叠层追踪（自有 Dialog + 宿主异源弹层）、单层去重 `Window.Callback` 分层触摸闸门（含 800ms 折叠宽限盒与 `HostTapObserver`）及统一 Z-Order 契约 | 栈/路由纯测 |
| `HostPinyinMatcher` / `HostWallpaperPalette` | 线程安全 ICU 拼音全拼/首字母加权搜索匹配器（带 `icuLock`）与 64 桶壁纸取色对比度安全毛玻璃算法 | 是 |
| `SmoothRoundRectDrawable` / `SmoothCornerMath` / `HostHaptics` / `HostSpringPhysics` / `HostViewSpring` | 零依赖 G² 超椭圆圆角、Android 14+ 分级触觉、1/240s 弹簧积分与遵守减敏的 120Hz `Choreographer` 驱动器 | 物理/几何纯测 |
| `HostInsets` / `HostEdgeInsets` | Android 11+ 安全区避让与 API 30+ `installImeAnimation` 120Hz 软键盘逐帧跟手 | 数据纯测 |
| `HostWindow` / `HostDialog` | 剥离 `FLAG_DIM_BEHIND` 与 `dimAmount = 0f`、无键盘卡死的 `MaxHeightCardLayout`、按 Activity 托管 `dismissOwned`，提供 `show`/`confirm`/`threeAction`/`input`/`textInput`/`numberInput`/`singleChoice`/`multiChoice` | — |
| `HostToast` / `ProgressToken` | 全入口主线程安全、挂载至 `HostOverlayStack.topOverlayFor`、接入 `HostTouchGate`，进度胶囊返回/校验 `ProgressToken` 防止旧任务误关新进度 | 超时/队列纯测 |
| `HostSheet` / `HostPickerOption` | 关闭期防连点吞触摸、预测式下滑返回、大字体自适应折叠标题栏、模糊动态降级与保护宿主 `RenderEffect`，提供 `show`/`confirm`/`edit`/`picker`/`multiPicker`（内置拼音搜索） | 拖拽/过滤纯测 |
| `HostFloatingCapsule` / `HostFloatingLifecycleTracker` / `HostFloatingColdStart` / `HostFloatingPositionStore` | 免权限悬浮球（底部拖藏热区+撤销 Toast、IME 避让不污染持久化 `yFraction`、2×2 圆点图标、`raise()`、TalkBack `ACTION_HIDE`）、防 `WindowLeaked` 世代状态机与 `FileChannel.lock` 跨进程原子位置存储 | 状态机/存储纯测 |
| `HostFloatingPanel` / `HostToolPanel` / `FloatingViewportReflow` / `FloatingPointerStream` | 自由拖拽双角缩放浮窗与紧贴胶囊弹出的锚定工具面板（`QuickSwitch` + 带 `disabledReason` 的 `Action`、1/2/3/auto 列重排、Sticky Footer、多指防干扰与可读性透明底线） | 数学/防抖纯测 |
| `HostNavPanel` / `HostNavRouteStack` / `HostMenuScrollView` | 宿主内多页可导航设置面板（路由栈 + 视差转场 + `scrollY` 记忆 + API 34+ 预测跟手返回 + 行内拼音搜索 + 动态 Sticky Footer + `PanelDialogLayer` 内建对话层 + 120ms 滚动静默调度） | 路由/调度纯测 |
| `HostAdaptCard` / `HostAdaptSuppressionPolicy` | 跨 Activity 顶部适配与状态浮卡（进度条、状态标签、上滑收折为边沿小胶囊、跨页 `moveTo`、折叠期进度同步与原地刷新、开屏/横屏/分屏/PiP 自动退避并清理旧卡） | 策略纯测 |
| `HostPreviewView` / `HostPreviewStyleMapper` | 零 Compose 拟真手机壳交互示意图组件（直接消费 `ClearViewPreviewPalette`、支持 `MEDIA`/`OVERLAY`/`GROUP`/`TABS`/`KEYBOARD`/`LIST`、删除线与 `✕` 标记、RTL 感知流式布局及热更新主题） | 样式纯测 |
| `HostUi` / `ToggleRow` / `SelectableOptionRow` / `HostProgressBarView` / `HostPagedSlice` / `HostPagination` | 全套抗污染纯代码控件：新增 `card(rows)`、`toggleRow`、`selectableOptionRow`、`compactTarget`、`hideChip`、`HostProgressBarView`、`pagerBar`、`icon`、`hueActionRow` 及 API 36 无障碍代理，修复 `searchBar` 44dp 清空热区、RTL `switchThumb` 与 `chipRow`/`flowChipGroup` 原地更新 | 分页纯测 |

---

## 3. 快速上手示例

```kotlin
val colors = HostThemeResolver.resolveColors(activity, accentHex = "#A95728", mode = HostThemeMode.SYSTEM)

// 1. 挂载生产级免权限悬浮球（带底部拖藏热区、IME 避让、2×2 圆点图标与触摸闸门）
val capsule = HostFloatingCapsule(
    colors = colors,
    config = HostCapsuleConfig(
        badgeText = "净",
        size = HostCapsuleSize.MEDIUM,
        showGridDotsIcon = true,
        enableDragToHide = true,
    ),
    onTap = { anchor, onRight ->
        HostToolPanel.show(
            activity = activity,
            anchor = anchor,
            anchorOnRight = onRight,
            colors = colors,
            config = HostToolPanelConfig(title = "快捷净化", columnMode = HostToolColumnMode.AUTO),
            items = listOf(
                HostToolItem.QuickSwitch("ad", "去除信息流广告", checked = enabled) { onToggle(it) },
                HostToolItem.Action("rules", "打开全部设置", icon = HostIcon.Settings) {
                    HostSheet.show(activity, title = "快捷净化", colors = colors, blurBackdrop = true) { container ->
                        container.addView(sectionHeader("当前页面", actionLabel = "更多") { onMore() })
                        container.addView(
                            card(
                                listOf(
                                    switchRow("去除信息流广告", "立即生效", checked = enabled) { onToggle(it) },
                                    sliderRow("悬浮球不透明度", 30, 100, 88, format = { "$it%" }) { onAlpha(it) },
                                ),
                            ),
                        )
                    }
                },
            ),
        )
    },
)
capsule.attach(activity)

// 2. 弹出无灰泥底对话框（含单选/多选/数值区间校验）或编辑/拼音选择抽屉
HostDialog.confirm(
    activity = activity,
    title = "重置规则",
    message = "将恢复为默认净化配置",
    colors = colors,
    danger = true,
) { reset() }

HostDialog.numberInput(
    activity = activity,
    title = "设置缓存上限",
    colors = colors,
    initial = 128,
    min = 16,
    max = 1024,
    unit = "MB",
    resetLabel = "恢复默认",
    defaultValue = 128,
) { saveLimit(it) }

HostSheet.edit(
    activity = activity,
    title = "编辑屏蔽词",
    colors = colors,
    isDirty = { hasDraft },
    onConfirm = { save() },
) { container ->
    container.addView(textInput(initial = draft, hint = "每行一条关键词") { draft = it })
}

HostSheet.picker(
    activity = activity,
    title = "选择匹配模式",
    options = listOf(
        HostPickerOption("fast", "极速模式", detail = "仅匹配核心字段", keywords = "jisu"),
        HostPickerOption("full", "完整模式", detail = "全量正则扫描", keywords = "wanzheng"),
    ),
    selectedValue = "fast",
    colors = colors,
) { applyMode(it) }

// 3. 弹出主线程安全提示条与带所有权令牌的进度胶囊（自动挂到最顶层窗口）
HostToast.show(activity, colors, "已拦截开屏请求", detail = "按住可暂停消失", action = "撤销") { undo() }
val token = HostToast.progress(activity, colors, "本机适配 12/20", 0.6f)
HostToast.hideProgress(token)
```

---

## 4. 宿主进程防污染与安全纪律

1. **隔离宿主主题与 AutoSize 度量**：`HostUi` 默认启用 `isolateContext = true`，自动通过 `HostContextIsolation.wrapTheme` 隔离宿主自定义 `EditText`/`SeekBar` 主题、用 `HostContextIsolation.viewContext` 解包 `Activity.baseContext` 实现子 View 百倍构造加速，并通过 `resolveReferenceDensity` 对比当前 `Display` 真实物理密度修正 `AndroidAutoSize` 篡改的 `density`（不误伤副屏/外接屏 DPI）与极端 `fontScale`。
2. **禁止使用易变豆腐块的 Unicode 符号作图标**：全部控件图标统一走 `HostIcons` / `HostIconView` 纯 `Canvas`/`Path` 绘制，绝不依赖定制 ROM 字体覆盖率。
3. **适配多窗口与 Android 13–16 返回机制**：所有浮层默认经由 `HostOverlayStack.topOverlayFor` 挂载，在宿主评论弹层之上清晰可见；非穿透面板与抽屉自动通过 `HostBackDispatcherCompat` 注册 `PRIORITY_OVERLAY` 回调，防止预测返回直接退出宿主 Activity。
4. **严格防泄漏与多进程写安全**：`HostOverlayStack`、`HostTouchGate`、`HostFloatingCapsule` 与 `HostToast` 全程使用 `WeakReference`；悬浮球附着请结合 `HostFloatingLifecycleTracker` 世代状态机与 `HostFloatingPositionStore` 跨进程文件锁持久化；在宿主页面退出前可调用 `HostDialog.dismissOwned(activity)` 逆序释放挂起对话框。
5. **绝不申请 `SYSTEM_ALERT_WINDOW` 与 `R.*`**：所有界面零权限、零资源、零 AndroidX 依赖；可在 ClearKit 根目录运行 `./gradlew :catalog:installDebug`，切到「宿主」页签在真机同屏体验全部组件（含 v2.8.0 内置悬浮窗与异步任务实测沙盒）。
6. **v2.8.0 并发所有权与自动释放契约（`@ClearExperimentalApi`）**：
   - **进度所有权**：`HostToast.openProgress(activity, colors, label, fraction, tone, onTap)` 返回 `ProgressTokenOwner : Closeable`，按 Activity 槽位隔离并走主线程合并提交，外观未变化时复用背景 Drawable 与点击监听；
   - **非协程异步执行器**：`HostAsyncTaskRunner.submit(...)` 统一收口排队/运行超时、`RejectedExecutionException`、中断标志恢复、独立清理与结果投递通道及 Activity 销毁自动取消；
   - **触摸句柄与防点穿**：`HostTouchGate.registerHandle(...)` 与 `observeHandle(...)` 返回弱引用幂等 `Closeable`，支持空表安全解包（保留第三方包装器）、预排序快照零 DOWN 分配与手势中途注销吞尾。

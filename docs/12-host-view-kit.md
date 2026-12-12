# 12 · 宿主端纯 View 套件指南（`:clearkit-view`）

LSPosed / Xposed 模块在宿主 App 进程内运行时，无法安全初始化 Jetpack Compose 运行时，也无法直接读取模块 APK 的 `R.*` 资源。`:clearkit-view` 提供一整套**零 Compose、零 AndroidX、零资源依赖**的纯代码 Android View 组件，与 App 端 `:clearkit-ui` 保持像素级同源。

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

## 2. 核心模块一览

| 类 / 对象 | 职责 | 可纯 JVM 单测 |
|---|---|---|
| `ClearViewColors` / `ViewAccent` / `HostThemeResolver` / `viewContrastRatio` | 与 App 端逐色值对齐的浅/深/高对比度色板（含 `onOk` / `infoSoft` / `codeSurface`），`HostThemeResolver` 自动感知系统深浅与 Android 14+ 对比度 | 是 |
| `SmoothRoundRectDrawable` / `SmoothCornerMath` | 零依赖纯数学 G² 连续曲率超椭圆背景（API 33+ `Outline.setPath` + API 28–32 圆角平滑降级），与 Compose `ClearShapes` 对齐 | 几何纯测 |
| `HostHaptics` / `HostHaptic` | 与 Compose `ClearHaptics` 对齐的 Android 14+ / 旧版线性马达分级触觉映射 | 常量映射纯测 |
| `ViewRadius` / `ViewSpace` / `ViewType` / `ViewHue` / `ViewMotion` | 与 Compose 端对齐的圆角、间距、字号（含 `MONO` / `MONO_CAPTION`）、场景色与物理转场插值器 | 是 |
| `HostSpringPhysics` / `HostViewSpring` / `HostSpringInterpolator` | 1/240s 固定微步弹簧积分、松手惯性投射与 120Hz `Choreographer` 驱动器 | 物理/曲线纯测 |
| `HostCapsuleMetrics` / `HostPanelPlacement` / `HostFloatingPanelMath` / `HostSheetDragMath` / `HostSheetMetrics` / `HostToastTiming` / `HostToastQueue` | 48dp 无障碍触控底线、浮窗可读性底线/缩放数学、抽屉阻尼/甩动关闭判定与去重队列状态机 | 是 |
| `HostInsets` / `HostEdgeInsets` | Android 11+ `WindowInsets.Type.systemBars() or ime()` 动态避让（不覆盖宿主 `decorView` 监听）与状态栏兜底 | 数据纯测 |
| `HostWindow` / `HostDialog` | `configureCleanDialogWindow` 剥离系统 `FLAG_DIM_BEHIND` 灰泥底并统一干净浅/深色 G² 底面，开箱提供 `show` / `confirm` / `input` 对话框 | — |
| `HostFloatingPanel` | 挂载到宿主 `decorView` 的可自由拖拽（360° GPU 位移）+ 双底角 44dp 缩放 + 可读性底面不透明度下限 + 闲置透明/触摸穿透工具面板 | 布局/不透明度纯测 |
| `HostFloatingCapsule` | 挂载到宿主 `decorView` 的免悬浮窗权限悬浮胶囊（拖拽贴边弹簧 + 自动收折 6dp 把手 + 热切主题 + 侧滑手势排除区） | 尺寸/吸附纯测 |
| `HostSheet` | 纯 View 可拖拽底部抽屉（G² 28dp 顶圆角 + 86% 限高 + 滚动显隐顶线 + `show` / `confirm` / `edit` 含脏状态内联放弃确认 + Android 12+ 虚化） | 拖拽/高度纯测 |
| `HostToast` | 全入口主线程安全、去重续期、带队列上限与反色 `HostToastTone` 的提示条及顶部环形进度胶囊 | 超时/队列纯测 |
| `HostUi` | 全套纯代码控件：`smoothRounded` / `card` / `sectionHeader` / `searchBar` / `textInput` / `chip` / `chipRow` / `flowChipGroup` / `segmented` / `badge` / `notice` / `codeBlock` / `logBlock` / `metricTile` / `metricRow` / `emptyState` / `errorState` / `loadingRow` / `switchRow` / `checkboxRow` / `optionRow` / `actionRow` / `sliderRow` / `expandableCard` / `progressBar` / `stackedMetricBar` / `hueBadge` / `hueTile` / `pillButton` | — |

---

## 3. 快速上手示例

```kotlin
val colors = HostThemeResolver.resolveColors(activity, accentHex = "#A95728", mode = HostThemeMode.SYSTEM)

// 1. 挂载免权限悬浮球（Activity.onResume 时挂载，onDestroy 自动随视图解绑）
val capsule = HostFloatingCapsule(
    colors = colors,
    config = HostCapsuleConfig(badgeText = "净", size = HostCapsuleSize.MEDIUM),
    onTap = { _, _ ->
        HostSheet.show(activity, title = "快捷净化", colors = colors, blurBackdrop = true) { container ->
            container.addView(sectionHeader("当前页面", trailing = "3 项已开"))
            container.addView(card {
                addView(switchRow("去除信息流广告", "立即生效", checked = enabled) { onToggle(it) })
                addView(divider())
                addView(sliderRow("悬浮球不透明度", 30, 100, 88, format = { "$it%" }) { onAlpha(it) })
            })
        }
    },
)
capsule.attach(activity)

// 2. 弹出无灰泥底纯净对话框或编辑抽屉
HostDialog.confirm(activity, colors, title = "重置规则", message = "将恢复为默认净化配置", danger = true) { reset() }
HostSheet.edit(activity, title = "编辑屏蔽词", colors = colors, isDirty = { hasDraft }, onSave = { save() }) {
    addView(textInput(value = draft, hint = "每行一条关键词") { draft = it })
}

// 3. 弹出主线程安全提示条与进度胶囊（允许直接从后台线程调用）
HostToast.show(activity, colors, "已拦截开屏请求", detail = "按住可暂停消失", action = "撤销") { undo() }
HostToast.progress(activity, colors, "本机适配 12/20", 0.6f)
```

---

## 4. 宿主进程安全纪律

1. **绝不申请 `SYSTEM_ALERT_WINDOW`**：`HostFloatingCapsule` 与 `HostSheet` 直接挂在当前 `Activity.window.decorView`，随宿主页面生命周期自动清理，不污染全局窗口。
2. **禁止读取模块 `R.*`**：`HostUi` 全部背景与控件纯代码构造，天然免疫宿主 `Resources` 混淆与类加载器隔离问题。
3. **防止内存泄漏**：`HostFloatingCapsule` 与 `HostToast` 内部持有 `WeakReference` 并在 `onViewDetachedFromWindow` 自动取消 `Choreographer` 回调与 `Handler` 定时任务。
4. **验证方式**：可在 ClearKit 根目录运行 `./gradlew :catalog:installDebug`，切到「宿主」页签在真机同屏体验悬浮球、抽屉与 Toast。

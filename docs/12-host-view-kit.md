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
| `ClearViewColors` / `ViewAccent` / `parseViewAccent` / `viewContrastRatio` | 与 App 端同源的浅/深色板，`ViewAccent.from(seedArgb)` 自动保障 WCAG AA ≥ 4.5:1 | 是 |
| `ViewRadius` / `ViewSpace` / `ViewType` / `ViewHue` / `ViewMotion` | 与 Compose 端对齐的圆角、间距、字号、场景色与物理转场插值器 | 是 |
| `HostSpringPhysics` / `HostViewSpring` / `HostSpringInterpolator` | 1/240s 固定微步弹簧积分、松手惯性投射与 120Hz `Choreographer` 驱动器 | 物理/曲线纯测 |
| `HostCapsuleMetrics` / `HostPanelPlacement` / `HostSheetDragMath` / `HostToastTiming` | 48dp 无障碍触控底线、工具盘避让布局、抽屉阻尼/甩动关闭判定与无障碍超时 | 是 |
| `HostInsets` | Android 11+ `WindowInsets.Type.systemBars() or ime()` 避让与状态栏兜底 | — |
| `HostUi` | 纯代码圆角/胶囊 `GradientDrawable`、卡片、开关行、操作行、滑块行与胶囊按钮 | — |
| `HostFloatingCapsule` | 挂载到宿主 `decorView` 的免悬浮窗权限悬浮胶囊（拖拽贴边弹簧 + 自动收折 6dp 把手） | 尺寸/吸附纯测 |
| `HostSheet` | 纯 View 可拖拽底部抽屉（28dp 顶圆角 + 阻尼下拉关闭 + Android 12+ 可选 `RenderEffect` 虚化） | 拖拽纯测 |
| `HostToast` | 底部/顶部结果提示条（带动作按钮、按住暂停消失）与顶部环形进度胶囊 | 超时纯测 |

---

## 3. 快速上手示例

```kotlin
val colors = clearViewColors(ViewAccent.from(0xFFA95728.toInt()), dark = isNightMode)

// 1. 挂载免权限悬浮球（Activity.onResume 时挂载，onDestroy 自动随视图解绑）
val capsule = HostFloatingCapsule(
    colors = colors,
    config = HostCapsuleConfig(badgeText = "净", size = HostCapsuleSize.MEDIUM),
    onTap = { _, _ ->
        HostSheet.show(activity, title = "快捷净化", colors = colors, blurBackdrop = true) { container ->
            container.addView(sectionLabel("当前页面"))
            container.addView(card {
                addView(switchRow("去除信息流广告", "立即生效", checked = enabled) { onToggle(it) })
                addView(divider())
                addView(sliderRow("悬浮球不透明度", 30, 100, 88, format = { "$it%" }) { onAlpha(it) })
            })
        }
    },
)
capsule.attach(activity)

// 2. 弹出宿主内提示条与进度胶囊
HostToast.show(activity, colors, "已拦截开屏请求", detail = "按住可暂停消失", action = "撤销") { undo() }
HostToast.progress(activity, colors, "本机适配 12/20", 0.6f)
```

---

## 4. 宿主进程安全纪律

1. **绝不申请 `SYSTEM_ALERT_WINDOW`**：`HostFloatingCapsule` 与 `HostSheet` 直接挂在当前 `Activity.window.decorView`，随宿主页面生命周期自动清理，不污染全局窗口。
2. **禁止读取模块 `R.*`**：`HostUi` 全部背景与控件纯代码构造，天然免疫宿主 `Resources` 混淆与类加载器隔离问题。
3. **防止内存泄漏**：`HostFloatingCapsule` 与 `HostToast` 内部持有 `WeakReference` 并在 `onViewDetachedFromWindow` 自动取消 `Choreographer` 回调与 `Handler` 定时任务。
4. **验证方式**：可在 ClearKit 根目录运行 `./gradlew :catalog:installDebug`，切到「宿主」页签在真机同屏体验悬浮球、抽屉与 Toast。

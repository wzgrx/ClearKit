# ClearKit 外部开发者 10 分钟接入指南与兼容性矩阵（v2.9.0）

> 对应战略蓝图 **CK-09**：面向独立应用与外部 LSPosed 模块开发者，提供经自动化独立消费者工程（`tools/verify_external_consumers.py`）实测验证的 10 分钟接入闭环、兼容矩阵、版本迁移指引与正式发布自检清单。

---

## 1. 已验证工具链与平台兼容矩阵

以下组合已在 ClearKit v2.8.0 CI（Linux + Windows）及独立外部 Maven 消费者工程中实测全绿：

| 维度 | 已验证基线版本 | 支持下限 / 说明 |
|---|---|---|
| **ClearKit 版本** | `2.8.0` | `2.x` 全系列保持 100% 源码与二进制向后兼容（`0 BREAKING`） |
| **Android `minSdk`** | `28`（Android 9.0） | 运行时覆盖 API 28–37.2；API 31+ 启用液态玻璃/跨窗口模糊，API 33–36 启用预测返回 |
| **Android `compileSdk` / `targetSdk`** | `37`（minor `2` / `37.2`） | `buildTools 37.0.0` |
| **Android Gradle Plugin (AGP)** | `9.5.3` | Built-in Kotlin 模式（无需额外声明 `kotlin-android` 插件） |
| **Gradle** | `9.9.4` | 需 JDK 21（Temurin 21 已在 Ubuntu 与 Windows CI 实测） |
| **Kotlin** | `2.5.0` | 配合 `org.jetbrains.kotlin.plugin.compose:2.5.0` |
| **Jetpack Compose BOM** | `2026.12.00` | 仅 `:clearkit-ui` 需要；`:clearkit-view` **0 Compose / 0 AndroidX / 0 `R.*`** |
| **外部渲染与圆角依赖** | `io.github.kyant0:backdrop:2.0.1`、`io.github.kyant0:shapes:1.2.1` | 仅 `:clearkit-ui` 传递引入；`:clearkit-view` 零依赖 |
| **R8 混淆与资源压缩** | `isMinifyEnabled = true` + `isShrinkResources = true` | 两个 AAR 均自带 `consumer-rules.pro`，开箱通过 Release 压缩 |

---

## 2. 发布制品坐标（推荐通过 BOM 统一对齐）

| 坐标 | 制品类型 | 定位与依赖边界 |
|---|---|---|
| `io.github.wzgrx.clearkit:clearkit-bom:2.9.0` | Gradle `java-platform` BOM | 统一锁定 `clearkit-ui` 与 `clearkit-view` 版本，免除双端版本漂移 |
| `io.github.wzgrx.clearkit:clearkit-ui` | Android AAR + `sources.jar` | App 端 120Hz Jetpack Compose 设计系统、壳层、实物预览引擎与诊断组件 |
| `io.github.wzgrx.clearkit:clearkit-view` | Android AAR + `sources.jar` | 宿主进程纯代码 View 套件（**零 Compose / 零 AndroidX / 零 `R.*` 传递依赖**） |

---

## 3. 10 分钟最小接入示例

### 3.1 独立 Compose 应用（经 BOM 消费 `:clearkit-ui`）

在 ClearKit 仓执行 `./gradlew publishToMavenLocal`（或配置私有 Maven 仓库 / Maven Central）后，在消费方工程配置：

**`settings.gradle.kts`：**
```kotlin
dependencyResolutionManagement {
    repositories {
        mavenLocal() // 或替换为私有 Maven / Maven Central 地址
        google()
        mavenCentral()
    }
}
```

**`app/build.gradle.kts`：**
```kotlin
dependencies {
    implementation(platform("io.github.wzgrx.clearkit:clearkit-bom:2.9.0"))
    implementation("io.github.wzgrx.clearkit:clearkit-ui")
}
```

**最小页面代码（`MainActivity.kt`）：**
```kotlin
@Composable
fun DemoApp() {
    var enabled by remember { mutableStateOf(true) }
    val tabs = remember { listOf(ShellTab("home", "首页", ClearIcons.Home)) }
    ClearTheme(colors = clearColors(ClearAccent.Teal, dark = false)) {
        ClearShell(
            tabs = tabs,
            tabOf = { 0 },
            tab = {
                PageFrame(title = "示例模块", subtitle = "ClearKit 2.9.0", back = false) {
                    ClearCardGroup(title = "核心设置") {
                        item {
                            SwitchRow(
                                title = "启用信息流净化",
                                summary = "自动过滤推广与广告卡片",
                                checked = enabled,
                                onChange = { enabled = it },
                            )
                        }
                    }
                }
            },
            page = { route -> PageFrame(title = route, subtitle = "") {} },
        )
    }
}
```

### 3.2 独立纯 View 宿主模块（零 AndroidX / 零 Compose）

**`hook-ui/build.gradle.kts`：**
```kotlin
dependencies {
    implementation(platform("io.github.wzgrx.clearkit:clearkit-bom:2.9.0"))
    implementation("io.github.wzgrx.clearkit:clearkit-view")
}
```

**最小宿主抽屉调用：**
```kotlin
fun showHostSettings(activity: Activity) {
    val colors = clearViewColors(ViewAccent.Teal, dark = false)
    HostSheet.show(
        activity = activity,
        title = "模块快捷设置",
        colors = colors,
    ) { container ->
        container.addView(sectionLabel("基础开关"))
        container.addView(
            card {
                addView(switchRow("启用净化", checked = true) {})
            },
        )
    }
}
```

---

## 4. 相邻版本迁移指南

### 从 `2.8.0` 升级至 `2.9.0`

将 `clearkit-bom` 升至 `2.9.0` 后，沿用原有日志入口即可。需要容量和清空操作时，Compose 端向 `ClearLogViewer` 传入 `maintenance`，宿主端使用 `HostUi.manageableLogBlock`。两端各自启用对应的[实验 API](api-lifecycle.md)。两端复制超长日志时，剪贴板可能只包含带截断提示的前缀，成功回调仍收到原文。

### 从 `2.7.0` 升级至 `2.8.0`

- **源码与二进制兼容性**：**100% 向后兼容（0 API BREAKING / 0 ABI BREAKING / 既有消费者 `allWarningsAsErrors = true` 零新增警告）**，直接将 `clearkit-bom` 更新至 `2.8.0` 即可，业务代码无需改动。
- **可选增量能力（`@ClearExperimentalApi`）**：
  - 宿主侧推荐逐步迁入 `HostAsyncTaskRunner.submit`、`HostToast.openProgress`（`ProgressTokenOwner`）与 `HostTouchGate.registerHandle` / `observeHandle` 自动释放句柄（晋升规则见 [实验 API 生命周期](api-lifecycle.md)）；
  - Compose 端全部卡片、搜索条与胶囊已自动支持高 DPI 与大字号自适应折行，并达到 **100% stable + 100% skippable**。

### 从 `2.5.x` / `2.6.0` 升级至 `2.7.0`

- **源码与二进制兼容性**：**100% 向后兼容（0 BREAKING）**，直接将 `clearkit-bom` 版本或子模块源码更新至 `2.7.0` 即可，业务代码无需改动。
- **可选增量能力**：
  - 如需试探未来新增实验 API，可通过 `@OptIn(ClearExperimentalApi::class)` 显式启用（详见 [API 稳定性治理与四下游热力图](api-stability.md)）；
  - 双端设计参数与行为契约已沉淀至 [`ui/design-contract.json`](../ui/design-contract.json)，定制主题或衍生组件时可直接对照核验对比度、圆角、热区与动效减敏规则；
  - 若业务仓复用 ClearKit 视觉回归工作流，可参考 `CatalogGoldenScreenshotTest` 的严格比对 + `-Pclearkit.recordGoldens=true` 显式录制模式。

### 从 `2.3.x` / `2.4.x` 升级至 `2.7.0`

- `ClearCardGroup` / `LazyListScope.clearCardItems` 为推荐声明式卡片分组方案，旧版 `CardFlow` 仍 100% 保留兼容；
- `Navigator.consumeResultTyped<T>(key)` 为类型安全结果消费推荐入口，原有 `consumeResult(key)` 仍保持兼容；
- 宿主端 `HostSheet` / `HostDialog` / `HostFloatingCapsule` 已内置 `HostOverlayStack`、`HostTouchGate`、`HostBackDispatcherCompat` 与 `HostMotionPolicy` 协调，无需在业务侧重复手写 `Window.Callback` 拦截与模糊降级逻辑。

---

## 5. 正式发布前自动化自检清单

发版前必须逐项全绿（全部已有对应自动化脚本与 CI 门禁）：

1. **工具与治理门禁**：`python3 -m unittest discover -s tests -v`、`python3 tools/check_api.py`、`python3 tools/check_docs.py` 全绿；
2. **双端契约与真窗测试**：`:clearkit-ui:testDebugUnitTest`（含 `DesignContractParityTest`）、`:clearkit-view:testDebugUnitTest`（含 `ViewDesignContractParityTest`）、`:catalog:testDebugUnitTest`（含 `HostViewWindowLifecycleIntegrationTest` 8 组真窗场景、`ClearKitScaleBenchmarkTest`、`CatalogAccessibilityAuditTest` 与全部像素黄金图严格比对）100% 通过；
3. **三模块 Release Lint 清零**：`:clearkit-ui:lintRelease`、`:clearkit-view:lintRelease`、`:catalog:lintRelease` 均 **0 issues**；
4. **稳定性与二进制 ABI 守卫**：`verifyComposeStability` 与 `python3 tools/check_compose_stability.py`（100% stable / 100% skippable，0 通配符白名单）、`python3 tools/check_view_boundary.py --require-aar` 与 `checkBinaryAbi`（Release AAR 字节码 **0 BREAKING**）通过；
5. **独立外部消费者验证**：`python3 tools/verify_external_consumers.py`（或 `./gradlew verifyExternalConsumers`）完成 GMM 随机探针正向溯源、POM-only 零探针隔离（含 R8 Release）、固定 4 生产配置 0 未解析边校验、UI-only / View-only / BOM Mixed / Legacy v2.7.0 预编译二进制四组消费者全绿；
6. **真机功能与 120Hz 性能验收**：`bash scripts/verify_device.sh --all --serial <设备序列号>` 与 `python3 tools/check_device_metrics.py` 通过；
7. **脚手架 E2E 与发版演练**：`bash scripts/verify.sh --full` 与 `bash scripts/release.sh --dry-run` 通过，且 `catalog/build/outputs/apk/release/catalog-release.apk` 存在并校验非空。

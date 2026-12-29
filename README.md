# ClearKit · 净界家族统一 UI 库与模块工具包

[![版本](https://img.shields.io/badge/version-v2.10.0-0B6E69)](CHANGELOG.md)
[![CI](https://img.shields.io/badge/CI-GitHub%20Actions-2088FF)](.github/workflows/ci.yml)
[![Android](https://img.shields.io/badge/Android-9%2B%20(API%2028–37.2)-3DDC84)](#工具链与环境)
[![Compose Stability](https://img.shields.io/badge/Compose%20Stability-100%25%20(83%2F83)-2EA043)](#独立陈列馆本地门禁与真机验收)
[![libxposed](https://img.shields.io/badge/libxposed-API%20102-A95728)](docs/references.md)

> 当前版本 **v2.10.0**（2026-12-29）· 完整变更记录见 [CHANGELOG.md](CHANGELOG.md) · 外部接入指南见 [docs/13-consumer-integration.md](docs/13-consumer-integration.md)。

**ClearKit** 是「净界」系列 Android / LSPosed 模块家族的**双端共用界面库、可视化陈列馆、设计规范、脚手架模板与自动化工程工具集**——同一套 G² 连续圆角、WCAG AA 自动对比配色、120Hz 弹簧动效与交互语言，无缝贯穿 **App 端 Jetpack Compose** 与 **宿主端零依赖纯 View**。

![家族图标：哔哩净界、红薯净界、红果映境](examples/family/family.png)

---

## v2.10.0 核心亮点

- **构建与门禁全面现代化**：根构建启用 `-Werror`、类型化 Configuration Cache 任务（`org.gradle.configuration-cache=true`）、按公开类比对的 `checkBinaryAbi`、JDK 27 `--enable-native-access=ALL-UNNAMED`；依赖升级至 Activity Compose `1.13.1`、Backdrop `2.0.2`、`androidx.test.ext:junit` `1.3.0`、UIAutomator `2.4.1`，CI Actions 升级至 `v6/v7` 并补齐 Compose 稳定性与 Pure View AAR 边界步骤；精简 `starter/` 冗余依赖并移除旧 Xposed 82 仓库，DexAdapt 升级至 `0.23.0`。
- **双端配色、拼音与并发引擎加固**：修复 `Rose` 浅色 `onHeroSecondary` 对比度（`#FFFCFD`，`4.53:1`）及高对比度模式 `7:1` WCAG AAA 状态卡自适应深化，引入 256 项 sRGB 亮度查表；双端拼音匹配支持连续汉字整段转写多音字上下文、无汉字快速路径、512 字符缓存上限与 `@JvmOverloads`；加固 `HostAsyncTaskRunner`、`HostProgressCoordinator`、`HostFloatingLifecycle`、`HostFloatingPositionStore`、`HostActivityDestroyWatcher`、`HostWindowLifetime`、`HostBackDispatcherCompat`、`HostTouchRegistry`、`HostMotionPolicy`（新增省电模式广播观测）、`HostContextIsolation`（API 30+ 优先非废弃显示接口）、`Navigator` 与 `ClearMotion`。
- **Compose 视觉、边到边 Insets 与低功耗对齐**：`ClearTheme` 根部共享 `LocalGlassAvailable` 消除 N 份重复系统监听；修复 `ClearSheet` / `ClearLazySheet` / `BottomActions` 的 IME+导航条双倍底距；补齐 `ClearShell` / `GlassNavRail` / `GlassTabBar` / `PageFrame` / `LazyPageFrame` 横屏 `displayCutout` 避让；`ClearLinearProgress` 与 `HeroCarousel` 尊重 `Clear.lowPower` 并修正高亮数值对比度；`PageStack` 切换 G² 连续圆角裁剪并按 `entryId` 隔离存储键；新增 4 项 `@ClearExperimentalApi`（`ClearCompactField(TextFieldState)`、`ClearSearchField(TextFieldState)`、`rememberSystemHighContrast()`、`HostFloatingColdStart.retryForWindowTokenManaged()`），Compose 稳定性 **83/83 (100%)、skippable 182/182 (100%)**，零 API/ABI 破坏。
- **陈列馆重构与测试现代化**：`CatalogActivity` 动态同步浅/深色系统栏，`CatalogApp.kt`（1,746 行）拆分为 5 个职责文件，测试全面迁移至 Compose UI Test `v2`（仅保留 1 处 Robolectric API 35 焦点回归豁免注释），68 张像素黄金图全绿并通过视觉核验。

---

## 核心模块组成

| 目录 / 模块 | 定位与职责 |
|---|---|
| **`ui/compose`（`:clearkit-ui`）** | App 端 120Hz Jetpack Compose 组件库：G² 圆角、M3 Expressive 双轨弹簧、WCAG AA 自动配色、90+ 线条图标、声明式卡片流、诊断/日志/规则编辑器、`LivePreviewCanvas` v2 实物预览引擎与 `ClearShell` 大屏自适应薄壳 |
| **`ui/view`（`:clearkit-view`）** | 宿主进程**零 Compose / 零 AndroidX / 零模块 `R` 资源**纯代码 View 套件：1:1 像素对齐色板、宿主防污染隔离层、悬浮胶囊与工具盘、多页导航面板、`HostDialog` / `HostSheet` / `HostToast`、`HostAsyncTaskRunner` 与 `HostTouchGate` |
| **`bom/`（`:clearkit-bom`）** | Gradle `java-platform` 物料清单，统一对齐 `:clearkit-ui` 与 `:clearkit-view` 版本 |
| **`catalog/`（`:catalog`）** | 独立可视化陈列馆 App（内置悬浮窗/异步沙盒）、68 张确定性像素黄金图、700 项规模基准与 120Hz 真机 `androidTest` |
| **`starter/` + `tools/new_module.py`** | 一条命令（支持 `--accent` 与 `--preset single\|multi`）生成开箱即构建、带完整门禁与防越界护栏的新模块工程 |
| **`blender/` + `tools/svg2vector.py`** | 一条命令渲染水晶玻璃家族图标与 Android 自适应矢量资源（支持 `<use>`、透明度与批量转换） |
| **`tools/` + `scripts/` + `docs/`** | 公开 API/ABI 守护、Pure View 边界审计、Compose 稳定性校验、文档死链门禁、外部消费者矩阵与自动化 CI/发版流水线 |

---

## 快速导航

| 你要做的事 | 推荐入口 |
|---|---|
| **10 分钟接入共用 UI 库（源码 / `includeBuild` / Maven BOM）** | [ui/README.md](ui/README.md) · [docs/13-consumer-integration.md](docs/13-consumer-integration.md) |
| **开发宿主内悬浮球、抽屉、异步任务与 Toast（纯 View 零依赖）** | [docs/12-host-view-kit.md](docs/12-host-view-kit.md) |
| **公开 API 稳定性分级、实验期契约与双端设计契约** | [docs/api-stability.md](docs/api-stability.md) · [docs/api-lifecycle.md](docs/api-lifecycle.md) · [`ui/design-contract.json`](ui/design-contract.json) |
| **120Hz 滚动、回弹、Compose 稳定性与页面栈性能规范** | [docs/ui-page-stack-performance.md](docs/ui-page-stack-performance.md) |
| 了解净界家族分工边界、命名、配色与图标设计 | [docs/00-overview.md](docs/00-overview.md) · [docs/01-naming.md](docs/01-naming.md) · [docs/02-color.md](docs/02-color.md) · [docs/03-icon-design.md](docs/03-icon-design.md) · [docs/04-icon-pipeline.md](docs/04-icon-pipeline.md) |
| 设计实物预览、模块分层架构与研发流 | [docs/05-live-preview-ui.md](docs/05-live-preview-ui.md) · [docs/06-module-architecture.md](docs/06-module-architecture.md) · [docs/07-workflow.md](docs/07-workflow.md) · [docs/11-cookbook.md](docs/11-cookbook.md) |
| AI 协作开发、环境搭建与各阶段检查清单 | [AGENTS.md](AGENTS.md) · [docs/08-ai-playbook.md](docs/08-ai-playbook.md) · [docs/10-environment.md](docs/10-environment.md) · [docs/references.md](docs/references.md) · [docs/checklists/](docs/checklists/) |

---

## 共用 UI 库接入（`:clearkit-ui` & `:clearkit-view`）

支持三种接入方式（完整配置见 [ui/README.md](ui/README.md) 与 [docs/13-consumer-integration.md](docs/13-consumer-integration.md)）：

1. **家族并排源码直连（零发版等待，默认推荐）**：
   ```kotlin
   // settings.gradle.kts（兼容 ../ClearKit 或 ../clear-kit 目录名）
   include(":clearkit-ui", ":clearkit-view")
   project(":clearkit-ui").projectDir = file("../ClearKit/ui/compose")
   project(":clearkit-view").projectDir = file("../ClearKit/ui/view")
   ```
2. **Gradle 复合构建（`includeBuild`）**：
   ```kotlin
   includeBuild("../ClearKit")
   // dependencies: implementation("io.github.wzgrx.clearkit:clearkit-ui")
   ```
3. **本地 / 私有 Maven 构件（含 `:clearkit-bom`）**：在根目录运行 `./gradlew publishToMavenLocal` 即可发布 `clearkit-bom`、`clearkit-ui` 与 `clearkit-view`（含 sources jar 与完整 POM / `.module` 元数据）。

### 双端核心能力矩阵

| 维度 | Compose App 端（`:clearkit-ui`） | 宿主纯 View 端（`:clearkit-view`） |
|---|---|---|
| **色彩与圆角** | WCAG AA 自动推导 `ClearAccent`、极端种子对比闭环、`ClearShapes`（G² 预分配缓存）与高对比度模式 | 1:1 像素对齐 `ViewAccent.from`、`SmoothRoundRectDrawable`、`HostThemeResolver` 与 `HostContextIsolation`（抗 AutoSize / 宿主主题污染） |
| **120Hz 动效与触觉** | `ClearMotionScheme` 双轨弹簧、`RubberBandOverscroll`、`ClearHaptics`、82/82 100% 稳定与硬件圆角 `PageStack` | `ViewMotion` / `HostSpring` 120Hz 物理弹簧、`HostMotionPolicy`（减敏与模糊降级）、`HostHaptics` 与 API 30+ `HostInsets` 软键盘跟手 |
| **高频与诊断组件** | `ClearCardGroup`、`AdaptiveTextLayout`、规则/差异/日志/栈追踪组件、`ClearSearchablePicker`、`ClearSecureTextField`、`ClearConfirmHost`、`ClearShell` 自适应大屏壳层 | `HostFloatingCapsule`（拖藏+撤销/IME 避让/多进程锁持久化）、`HostToolPanel`、`HostNavPanel`、`HostDialog`、`HostSheet`、`HostAdaptCard`、`HostUi` 与 24×24 纯 Canvas `HostIcons` |
| **并发与防泄漏治理** | `PageStoreKey` 结构化作用域、防重入 `PageStack`、`backEpoch` 预测返回竞争守卫、全量 TalkBack / RTL / 键盘无障碍 | `ProgressTokenOwner`（`HostToast.openProgress`）、`HostAsyncTaskRunner`、`HostTouchGate` 自动清理 `Closeable` 句柄与 `HostActivityDestroyWatcher` |
| **实物预览引擎** | `LivePreviewCanvas` v2（三态对比、`PhonePreviewFrame`、单卡零逐块动画脉冲热点、`SchematicKit`） | `HostPreviewView`（宿主内纯 View 交互示意图） |

---

## 独立陈列馆、本地门禁与真机验收

```bash
# 1. 安装独立可视化陈列馆 App（内置 Compose 全组件与宿主悬浮窗/异步沙盒）
./gradlew :catalog:installDebug

# 2. 快速全量门禁（Python 55 项单测 + API/Docs/Pure View 边界 + JVM 单测与 68 张黄金图 + 三模块 0-Issue Lint + 100% Compose 稳定性 + 二进制 ABI + MavenLocal）
bash scripts/verify.sh

# 3. 完整端到端门禁（额外执行模板生成 -> git init -> 跑通生成项目 verify.sh -> guard.sh 越界拦截 -> 自动清理）
bash scripts/verify.sh --full

# 4. 独立外部 Maven 消费者四路径验证（GMM 探针 / GMM+R8 / POM-only+R8 / v2.7.0→当前版本 旧二进制真调用）
python3 tools/verify_external_consumers.py

# 5. 连接真机执行功能测试 + 120Hz R8 FrameMetrics 性能门禁与重组审计
ANDROID_SERIAL=<device_serial> bash scripts/verify_device.sh

# 6. 发版演练（不修改 git / GitHub，产出归档包、validation.json 与 SHA256SUMS.txt）
bash scripts/release.sh --dry-run
```

---

## 一条命令生成新模块

```bash
python3 tools/new_module.py \
  --out ~/projects/foo-clear \
  --name 某某净界 --host 某某 \
  --host-package com.foo.app \
  --package io.github.wzgrx.fooclear \
  --code FooClear --repo wzgrx/FooClear \
  --accent "#D6336C" --preset single

cd ~/projects/foo-clear && git init && git config core.hooksPath .githooks && git add -A && git commit -m "从 ClearKit 模板生成"
scripts/verify.sh        # 单测 + Lint + Release 打包，首次生成即通过
```

- `--accent "#RRGGBB"`：按 WCAG AA ≥ 4.5:1 自动推导浅/深色强调组并同步写入 App 端 `Theme.kt` 与宿主端 `HostTheme.kt`；
- `--preset multi`：额外生成多目标聚合模块架构指引 `docs/MULTI_TARGET_GUIDE.md`；
- 将 [DexAdapt](https://github.com/wzgrx/dexadapt) 放在生成项目旁的 `../dexadapt`；模板优先使用 `CLEARKIT_DIR`，再依次查找 `../ClearKit` 与 `../clear-kit`。

---

## 三分钟渲染家族图标

需要 Blender 4.2+（推荐 5.2），无额外插件依赖：

```bash
cp blender/specs/template.json blender/specs/mymodule.json
blender -b --python blender/build_icon.py -- blender/specs/mymodule.json --out out/mymodule --quick
blender -b --python blender/build_icon.py -- blender/specs/mymodule.json --out out/mymodule
```

Android 13+ 单色主题图标与磁贴矢量批量转换：

```bash
python3 tools/svg2vector.py 线稿.svg -o app/src/main/res/drawable/ic_launcher_monochrome.xml
python3 tools/svg2vector.py --batch-dir icons/svg -o app/src/main/res/drawable --size 24
```

![红薯净界的桌面效果预览](examples/renders/shuclear-preview.png)

---

## 工具链与环境

详细配置说明见 [docs/10-environment.md](docs/10-environment.md)。

| 类别 | 当前锁定版本 |
|---|---|
| **构建工具链** | Gradle `9.9.4` · AGP `9.5.3` · Kotlin `2.5.0` |
| **Android SDK** | `compileSdk 37.2` · `buildTools 37.0.0` · `minSdk 28` |
| **Compose 与 UI** | Compose BOM `2026.12.00` · Activity Compose `1.13.1` · Lifecycle `2.11.1` · Backdrop `2.0.2` · Kyant Shapes `1.2.1` |
| **模块与适配生态** | DexAdapt `0.23.0`（`starter/gradle/dexadapt.commit`）· DexKit `2.3.1` · libxposed API `102.0.0` |

---

## 仓库目录结构

```text
ClearKit/
├── settings.gradle.kts / build.gradle.kts   独立根工程（支持 includeBuild、MavenLocal 与 ABI/稳定性校验）
├── bom/                                     :clearkit-bom（Maven / Gradle 平台 BOM 版本对齐）
├── ui/
│   ├── README.md                            双端共用界面库组件与接入文档
│   ├── design-contract.json                 Compose ↔ View 双端共享设计契约（色板 / 圆角 / 间距 / 字阶）
│   ├── api/                                 公开 Kotlin API 基线与冻结历史基线（baselines/v2.7.0/）
│   ├── abi/                                 公开二进制 ABI 快照（checkBinaryAbi 零破坏守护）
│   ├── compose/                             :clearkit-ui（100% 稳定 120Hz Jetpack Compose 组件库与单测）
│   └── view/                                :clearkit-view（零 AndroidX / 零 Compose / 零 R 纯 View 宿主套件与单测）
├── catalog/                                 :catalog 陈列馆 App、68 张严格黄金图、700 项规模基准与 120Hz 真机 androidTest
├── starter/                                 新模块工程骨架（零宿主硬编码，锁定 DexAdapt 0.23.0）
├── tools/
│   ├── new_module.py / svg2vector.py        新模块脚手架与 SVG → VectorDrawable 批量转换器
│   ├── check_api.py / api_policy.json       公开 Kotlin API 与实验期晋升/回溯治理门禁
│   ├── check_view_boundary.py               :clearkit-view 源码 + Release AAR 常量池三零边界审计
│   ├── check_compose_stability.py           Compose 编译器 100% stable/skippable 门禁
│   ├── check_docs.py                        Markdown 死链、版本一致性与 Kotlin 代码块参数校验
│   ├── check_device_metrics.py              120Hz 真机 FrameMetrics 与 Compose 重组审计主机复算门禁
│   └── verify_external_consumers.py         四路径外部 Maven 消费者兼容性校验（GMM / POM-only / R8 / Legacy 二进制）
├── tests/                                   55 项 Python 工具、策略与消费端治理单元测试
├── scripts/
│   ├── verify.sh / verify_device.sh         仓库本地全量门禁与真机功能/120Hz 性能验收脚本
│   └── release.sh                           一键发版与本地演练脚本（--dry-run / --publish）
├── .github/workflows/ci.yml                 Linux + Windows 自动化 CI（含 starter-e2e、外部消费与 APK 严格断言）
├── blender/                                 水晶玻璃家族图标渲染引擎、配置与示例线稿
├── docs/                                    编号化全链路规范、接入指南、API 生命周期与检查清单
├── templates/ & skills/                     新模块文档模板与 AI 技能文件
└── examples/                                家族图标合影与示例渲染图
```

---

## 现有净界家族成员

| 模块 | 宿主 / 定位 | 仓库 | 界面强调色 | 图标意象 |
|---|---|---|---|---|
| **微净界 WeClear** | 微信 | [wzgrx/WeClear](https://github.com/wzgrx/WeClear) | 翠绿（种子推导） | 晶透对话气泡与净盾 |
| **红薯净界 ShuClear** | 小红书 | [wzgrx/ShuClear](https://github.com/wzgrx/ShuClear) | 玫红 `#D6336C` (`ClearAccent.Rose`) | 红薯 + 笔记卡 + 四角星 |
| **哔哩净界 BiliClear** | 哔哩哔哩 | [wzgrx/BiliClear](https://github.com/wzgrx/BiliClear) | 青绿 `#0B6E69` (`ClearAccent.Teal`) | 小电视 + 进度条播放键 |
| **万象净界 OmniClear** | 多目标聚合模块 | [wzgrx/OmniClear](https://github.com/wzgrx/OmniClear) | 暖铜橙 `#A95728` (`ClearAccent.Copper`) | 多维菱镜与净化光环 |
| **红果映境** | 独立 App（非 Xposed 模块） | `wzgrx/hongguo-jing` | 红橙 | 琉璃胶片 + 播放键 |

> 红果映境为独立 App，仅图标视觉同源，命名不套「净界」。

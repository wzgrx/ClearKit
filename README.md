# ClearKit · 净界家族统一 UI 库与模块工具包

[![Release](https://img.shields.io/badge/release-v2.8.0-0B6E69)](https://github.com/wzgrx/ClearKit/releases/tag/v2.8.0)
[![CI](https://img.shields.io/badge/CI-GitHub%20Actions-2088FF)](.github/workflows/ci.yml)
[![Android](https://img.shields.io/badge/Android-9%2B%20(API%2028–37.2)-3DDC84)](#工具链与环境)
[![Compose](https://img.shields.io/badge/Compose%20BOM-2026.12.00-4285F4)](#共用-ui-库clearkit-ui--clearkit-view)
[![libxposed](https://img.shields.io/badge/libxposed-API%20102-A95728)](docs/references.md)

> 当前版本 **[v2.8.0](https://github.com/wzgrx/ClearKit/releases/tag/v2.8.0)**（2026-12-15）· 完整更新记录见 [CHANGELOG.md](CHANGELOG.md) · 工具链与依赖基线见 [docs/TOOLCHAIN-2026-11-26.md](docs/TOOLCHAIN-2026-11-26.md)。

**ClearKit** 是「净界」系列 Android / LSPosed 模块家族的**双端共用界面库、可视化陈列馆、设计规范、脚手架模板与自动化工程工具集**：
- **`ui/compose`（`:clearkit-ui`）**：App 端 120Hz Jetpack Compose 组件库——G² 连续曲率圆角 `ClearShapes`、M3 Expressive 双轨弹簧 `ClearMotionScheme`、线性马达分级触觉 `ClearHaptics`、WCAG AA 自动对比度配色（极端种子对比闭环 + `onInverseAccent`/`highlight`/`heroLiveDotColor`/`ClearPreviewPalette`）、全量 TalkBack 无障碍与 RTL 镜像、声明式卡片组 `ClearCardGroup` / `clearCardItems`、虚拟化抽屉 `ClearLazySheet`、线程安全拼音匹配 `ClearPinyinMatcher`、密文输入框 `ClearSecureTextField`、删除线隐藏组 `ClearHideTiles`、根级确认宿主 `ClearConfirmHost`、待重启条 `ClearRestartBar`、规则与差异预览（`ClearRuleListEditor`/`ClearConfigDiffPreview`/`ClearLogViewer`/`ClearIncidentCard`）、`ClearShell` 深链与状态保存、`AdaptiveListDetail` 铰链感知及 `LivePreviewCanvas` v2（三态对比、`PhonePreviewFrame`、`PreviewEvidenceGrid`）。
- **`ui/view`（`:clearkit-view`）**：宿主进程**零 Compose、零 AndroidX、零资源依赖**纯代码 View 套件——1:1 像素对齐色板 `ViewAccent.from` + `ClearViewPreviewPalette` + `HostThemeResolver`、宿主防污染隔离层 `HostContextIsolation`、动效减敏与模糊降级 `HostMotionPolicy`、纯 Canvas 24×24 矢量图标 `HostIcons`、API 33–36 返回分发 `HostBackDispatcherCompat`、多窗口叠层 `HostOverlayStack` + 单层去重触摸闸门 `HostTouchGate`、API 30+ 软键盘跟手 `HostInsets.installImeAnimation`、防键盘卡死 `HostDialog`（含单/多选/数值输入/三按钮）、带所有权令牌 `ProgressToken` 的 `HostToast`、防连点可拼音搜索 `HostSheet`、生产级 `HostFloatingCapsule`（拖藏+撤销/IME避让/世代生命周期 `HostFloatingLifecycleTracker`/多进程锁存储 `HostFloatingPositionStore`）、锚定工具盘 `HostToolPanel`、多页导航设置面板 `HostNavPanel` 及跨 Activity 顶卡 `HostAdaptCard`。
- **`bom/`（`:clearkit-bom`）**：Gradle `java-platform` 物料清单，统一对齐 `:clearkit-ui` 与 `:clearkit-view` 版本。
- **`catalog/`（`:catalog`）**：独立可视化陈列馆 App 与 Robolectric 视觉渲染回归测试套件，支持一键调参体验 App 端与宿主端全部能力。
- **`starter/` + `tools/new_module.py`**：一条命令（支持 `--accent` 与 `--preset single|multi`）生成开箱即构建、带完整门禁与防越界护栏的新模块工程。
- **`blender/` + `tools/svg2vector.py`**：一条命令渲染水晶玻璃家族图标与 Android 自适应矢量资源（支持 `<use>`、透明度与整目录批量转换）。
- **`docs/` + `skills/` + `scripts/verify.sh` + `scripts/release.sh` + `.github/workflows/ci.yml`**：全链路规范、公开 API 守护、文档死链门禁、自动化发版与 CI。

![家族图标：哔哩净界、红薯净界、红果映境](examples/family/family.png)

---

## 快速导航（先看哪里）

| 你要做的事 | 看这里 |
|---|---|
| **接入共用 UI 库（Compose & View / Maven / `includeBuild`）** | [ui/README.md](ui/README.md) · [docs/13-consumer-integration.md](docs/13-consumer-integration.md)：组件全览、10 分钟外部接入指南与已验证兼容矩阵 |
| **公开 API 稳定性分级与生命周期契约** | [docs/api-stability.md](docs/api-stability.md) · [docs/api-lifecycle.md](docs/api-lifecycle.md) · [`ui/design-contract.json`](ui/design-contract.json)：四级稳定性契约、实验 API 晋升条件与双端设计契约 |
| **开发宿主内悬浮球、抽屉与 Toast（纯 View 零依赖）** | [docs/12-host-view-kit.md](docs/12-host-view-kit.md)：`:clearkit-view` 完整开发指南与宿主安全纪律 |
| **120Hz 滚动、回弹、稳定性与页面栈性能规范** | [docs/ui-page-stack-performance.md](docs/ui-page-stack-performance.md)：`RubberBandOverscroll`、`PageStack`、稳定性白名单与基线配置 |
| 第一次了解净界家族与分工边界 | [docs/00-overview.md](docs/00-overview.md)：哪些统一、哪些各自定、8 阶段过关条件 |
| 给新模块起名与定强调色 | [docs/01-naming.md](docs/01-naming.md) · [docs/02-color.md](docs/02-color.md) |
| 设计与一键渲染家族图标 | [docs/03-icon-design.md](docs/03-icon-design.md) · [docs/04-icon-pipeline.md](docs/04-icon-pipeline.md) |
| 设计实物预览（点击图块即改配置） | [docs/05-live-preview-ui.md](docs/05-live-preview-ui.md) |
| 模块分层架构与从零到发版流程 | [docs/06-module-architecture.md](docs/06-module-architecture.md) · [docs/07-workflow.md](docs/07-workflow.md) |
| **让 AI 接手开发与交接** | [AGENTS.md](AGENTS.md) · [docs/08-ai-playbook.md](docs/08-ai-playbook.md) · [docs/09-low-capability-models.md](docs/09-low-capability-models.md) |
| 从空电脑搭建开发环境 | [docs/10-environment.md](docs/10-environment.md) · [docs/TOOLCHAIN-2026-11-26.md](docs/TOOLCHAIN-2026-11-26.md) |
| 常见开发任务实战手册（Cookbook） | [docs/11-cookbook.md](docs/11-cookbook.md) |
| 外部框架参考与各阶段检查清单 | [docs/references.md](docs/references.md) · [docs/checklists/](docs/checklists/) |

---

## 共用 UI 库（`:clearkit-ui` & `:clearkit-view`）

支持三种接入方式（详见 [ui/README.md](ui/README.md)）：

1. **家族并排源码直连（零发版延迟，默认推荐）**：
   ```kotlin
   // settings.gradle.kts
   include(":clearkit-ui", ":clearkit-view")
   project(":clearkit-ui").projectDir = file("../clear-kit/ui/compose")
   project(":clearkit-view").projectDir = file("../clear-kit/ui/view")
   ```
2. **Gradle 复合构建（`includeBuild`）**：
   ```kotlin
   includeBuild("../clear-kit")
   // 依赖：implementation("io.github.wzgrx.clearkit:clearkit-ui")
   ```
3. **本地 Maven 构件发布（含 `:clearkit-bom`）**：在 ClearKit 根目录执行 `./gradlew publishToMavenLocal` 即可输出 `io.github.wzgrx.clearkit:clearkit-bom`、`io.github.wzgrx.clearkit:clearkit-ui` 与 `io.github.wzgrx.clearkit:clearkit-view`（含 sources jar 与完整 POM 元数据）。

### 核心能力一览

| 维度 | 说明 |
|---|---|
| **G² 连续圆角与触觉反馈** | Compose 端基于 `kyant-shapes` 封装 `ClearShapes`（预分配常用圆角缓存），View 端零依赖自研 `SmoothRoundRectDrawable` 像素对齐；双端 `ClearHaptics` / `HostHaptics` 自动按 Android 14+ / 旧版分级触发线性马达触感 |
| **120Hz 顺滑滚动与稳定性** | `RubberBandOverscroll` 严守 `velocity - consumed` 契约；`LazyPageFrame` + `ScrollBackdropBudget` 自动节流底栏取景；`ClearShimmer`/`HeroCarousel` 零每帧 `Brush` 分配、`ClearSwitch` GPU `graphicsLayer` 动画、`ClearCardGroup` / `clearCardItems` 零副作用声明式分组 |
| **全套高频与诊断组件** | 除基础卡片流与 `HeroCarousel` 外，提供 `ClearCardGroup` / `CardSurface` / `MetricTile` / `ClearCompactField` / `StackedMetricBar`、`ClearCodeBlock` / `ClearLogRow` / `ClearStackTraceCard` / `SeverityBadge` / `StatusDot`、`EmptyStateCard` / `ErrorStateCard` / `SummaryBannerCard` / `ClearStepper` / `ProgressRow`、`ClearSearchField` / `ClearSearchablePicker` / `ClearChipGroup`（`FlowRow` 自适应换行）、`ClearSlider` / `SliderRow`（支持 `0f..1f` 浮点步进与预设）、`ClearDialog` / `ClearSheet` / `ClearEditSheet` / `ClearConfirmSheet`、`ClearToastHost`（去重续期 + 下滑关闭）与 90+ 统一线条图标 |
| **可复用实物预览引擎** | `LivePreviewCanvas` + `SchematicKit`（`rememberPreviewPulseState`、`Modifier.clearPreviewHotspot`、`PreviewControlBar`、`PreviewSceneTabs`、`PreviewStageFrame`、`PreviewPagerStage`）：单卡绘制期脉冲光环、双向配置联动与「已净化 / 原貌」一键对比 |
| **大屏自适应壳层与液态玻璃** | `ClearShell(adaptive = true)` 自动按 `ClearWindowSizeClass` 在折叠屏/平板切换侧边 `GlassNavRail` 与 `AdaptiveTwoPane` 双栏；页头内置滚动渐进磨砂 `headerGlass` 与低功耗降级 `LocalClearLowPower` |
| **宿主端纯 View 完整套件** | `:clearkit-view` 内置 `SmoothRoundRectDrawable`、`HostThemeResolver`（支持高对比度）、`HostWindow` / `HostDialog`（剥离 `FLAG_DIM_BEHIND` 灰泥底）、`HostFloatingPanel`（360° 拖拽 + 底角缩放 + 可读性底面底线）、`HostFloatingCapsule`、`HostSheet`（`show`/`confirm`/`edit` + Android 12+ 虚化）、主线程安全 `HostToast` 及完备 `HostUi` 控件 |

---

## 独立陈列馆、本地门禁与一键发版

```bash
# 运行独立可视化陈列馆 App（安装到真机同屏体验 Compose 全组件与宿主 View 悬浮球/抽屉/Toast）
./gradlew :catalog:installDebug

# 快速门禁：Python 单测 + 公开 API 守护 + 文档死链校验 + :clearkit-ui / :clearkit-view / :catalog 单测、视觉回归、Release Lint(0 问题) 与 MavenLocal 发布
bash scripts/verify.sh

# 完整门禁：额外执行 AGENTS.md 全流程（生成临时模块 -> git init -> 跑通生成项目 verify.sh -> 验证 guard.sh 越界拦截 -> 自动清理）
bash scripts/verify.sh --full

# 发版演练（不修改 git / GitHub，完整产出 ClearKit-<ver>.zip、validation.json 与 SHA256SUMS.txt）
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
scripts/verify.sh        # 单测 + lint + release 包，首次生成即应通过
```

- `--accent "#RRGGBB"`：按 WCAG AA ≥ 4.5:1 算法自动推导浅/深色强调组并同步写入 App 端 `Theme.kt` 与宿主端 `HostTheme.kt`。
- `--preset multi`：额外生成多目标聚合模块架构指引 `docs/MULTI_TARGET_GUIDE.md`。
- 生成的项目默认已接入 ClearKit 的 `LivePreviewCanvas` 实物预览引擎与完整防越界护栏（`scripts/guard.sh`）。

> 将 [DexAdapt](docs/10-environment.md) 放在生成项目旁的 `../dexadapt`。模板优先使用 `CLEARKIT_DIR` 指定的 ClearKit 源码目录，再依次查找 `../ClearKit` 和 `../clear-kit`。

---

## 三分钟出一个家族图标

需要 Blender 4.2 以上（推荐 5.2），无额外插件依赖：

```bash
cp blender/specs/template.json blender/specs/mymodule.json
blender -b --python blender/build_icon.py -- blender/specs/mymodule.json --out out/mymodule --quick
blender -b --python blender/build_icon.py -- blender/specs/mymodule.json --out out/mymodule
```

Android 13+ 单色主题图标与磁贴矢量转换（支持单文件或 `--batch-dir` 整目录批量转换）：

```bash
python3 tools/svg2vector.py 线稿.svg -o app/src/main/res/drawable/ic_launcher_monochrome.xml
python3 tools/svg2vector.py --batch-dir icons/svg -o app/src/main/res/drawable --size 24
```

![红薯净界的桌面效果预览](examples/renders/shuclear-preview.png)

---

## 工具链与环境

当前工具链配置（环境说明见 [docs/10-environment.md](docs/10-environment.md)，历史基线见 [docs/TOOLCHAIN-2026-11-26.md](docs/TOOLCHAIN-2026-11-26.md)）
- **Gradle** `9.9.4` · **AGP** `9.5.3` · **Kotlin** `2.5.0` · **KSP** `2.3.15`
- **Android SDK** `compileSdk 37.2` / `buildTools 37.0.0` / `minSdk 28`
- **Compose BOM** `2026.12.00` · **Lifecycle** `2.11.1` · **Backdrop** `2.0.1` · **Kyant Shapes** `1.2.1`
- **DexAdapt** `0.20.0`（`starter/gradle/dexadapt.commit`）· **DexKit** `2.3.1` · **libxposed API** `102.0.0`

---

## 仓库目录结构

```text
clear-kit/
├── settings.gradle.kts / build.gradle.kts / gradlew   独立根工程（支持 includeBuild 与 MavenLocal 分发）
├── bom/                     :clearkit-bom（Maven / Gradle 平台 BOM 版本对齐）
├── ui/
│   ├── README.md            共用界面库接入与组件文档
│   ├── api/                 公开 Kotlin API 签名基线（tools/check_api.py 词法/作用域树自动守护）
│   ├── compose/             :clearkit-ui（G² 圆角、触觉、120Hz 动效、声明式卡片组、诊断/步进/搜索/换行胶囊、SchematicKit、自适应壳层与单测）
│   └── view/                :clearkit-view（宿主端零依赖色板、G² 圆角、120Hz 弹簧、纯净对话框、可缩放浮窗、悬浮胶囊、拖拽/编辑抽屉、主线程安全 Toast 与单测）
├── catalog/                 :catalog 独立可视化陈列馆 App + Compose↔View 令牌对齐与 Robolectric 视觉/交互回归测试
├── starter/                 新模块工程骨架（零具体宿主硬编码，已接入 LivePreviewCanvas）
├── tools/
│   ├── new_module.py        新模块生成器（支持 --accent WCAG 推导、--preset single|multi、失败自动清理）
│   ├── svg2vector.py        SVG → Android VectorDrawable（支持 SVGO 紧凑弧线、<use>、opacity 与 --batch-dir）
│   ├── check_api.py         公开 Kotlin API 表面守护工具
│   └── check_docs.py        Markdown 站内死链与版本一致性门禁
├── tests/test_tools.py      Python 工具、模板卫生与治理门禁单测
├── scripts/
│   ├── verify.sh            ClearKit 仓库统一本地门禁（--full 含临时模块生成与 guard 越界拦截）
│   └── release.sh           一键发版与本地演练脚本（--dry-run / --publish）
├── .github/workflows/ci.yml GitHub Actions 自动化 CI（单测、视觉回归、Lint、APK 与 API/文档守护）
├── blender/                 水晶玻璃家族图标渲染引擎、配置与示例线稿
├── docs/                    编号化全链路规范与检查清单（含 docs/12-host-view-kit.md）
├── templates/ & skills/     新模块文档模板与 AI 技能文件
└── examples/                家族图标合影与示例渲染图
```

---

## 现有净界家族成员

| 模块 | 宿主 / 定位 | 仓库 | 界面强调色 | 图标意象 |
|---|---|---|---|---|
| 哔哩净界 BiliClear | 哔哩哔哩 | `wzgrx/BiliClear` | 青绿 `#0B6E69` (`ClearAccent.Teal`) | 小电视 + 进度条播放键 |
| 红薯净界 ShuClear | 小红书 | `wzgrx/ShuClear` | 玫红 `#D6336C` (`ClearAccent.Rose`) | 红薯 + 笔记卡 + 四角星 |
| 万象净界 OmniClear | 多目标聚合模块 | `wzgrx/tiangong-kaiwu` | 暖铜橙 `#A95728` (`ClearAccent.Copper`) | 多维菱镜与净化光环 |
| 微净界 WeClear | 微信 | `wzgrx/WeClear` | 翠绿（种子推导） | 晶透对话气泡与净盾 |
| 红果映境 | 独立 App（非 Xposed 模块） | `wzgrx/hongguo-jing` | 红橙 | 琉璃胶片 + 播放键 |

> 红果映境为独立 App，仅图标视觉同源，命名不套「净界」。

# ClearKit · 净界家族统一 UI 库与模块工具包

[![Release](https://img.shields.io/badge/release-v1.1.0-0B6E69)](https://github.com/wzgrx/ClearKit/releases/tag/v1.1.0)
[![Android](https://img.shields.io/badge/Android-9%2B%20(API%2028–37.2)-3DDC84)](#工具链与环境)
[![Compose](https://img.shields.io/badge/Compose%20BOM-2026.11.01-4285F4)](#共用-ui-库clearkit-ui--clearkit-view)
[![libxposed](https://img.shields.io/badge/libxposed-API%20102-A95728)](docs/references.md)

> 当前版本：**[v1.1.0](https://github.com/wzgrx/ClearKit/releases/tag/v1.1.0)**（2026-12-01）· 完整更新记录见 [CHANGELOG.md](CHANGELOG.md) · 工具链与依赖基线见 [docs/TOOLCHAIN-2026-11-26.md](docs/TOOLCHAIN-2026-11-26.md)。

**ClearKit** 是「净界」系列 Android / LSPosed 模块家族的**共用界面库、设计规范、脚手架模板与自动化工具集**：
- **`ui/compose`（`:clearkit-ui`）**：App 端 120Hz Jetpack Compose 组件库——主题色板、WCAG AA 自动对比度推导、HyperOS 物理转场 `PageStack`、液态玻璃底栏（滚动自动节流取景）、修复速度契约的 `RubberBandOverscroll`、`LazyPageFrame` 虚拟化页骨架、`HeroCarousel` 多卡轮播、卡片流拼接与统一线条图标。
- **`ui/view`（`:clearkit-view`）**：宿主进程纯代码 Android View 色板与转场参数库——零资源依赖、支持 `ViewAccent.from(seedArgb)` 与 App 端像素级同源。
- **`starter/` + `tools/new_module.py`**：一条命令生成开箱即构建、带完整门禁与防越界护栏的新模块工程。
- **`blender/` + `tools/svg2vector.py`**：一条命令渲染水晶玻璃家族图标与 Android 自适应矢量资源。
- **`docs/` + `skills/` + `scripts/verify.sh`**：面向人与 AI 的全链路规范、踩坑经验与一键本地门禁。

### v1.1.0 重点升级

- **120Hz 顺滑滚动与回弹根治**：重写 `RubberBandOverscroll` 修正 `applyToFling` 速度契约（根治列表中段下滑松手误反弹），补齐亚像素死区、边界反向透传、跨轴隔离与静止零 GPU 离屏层。
- **虚拟化页面骨架与玻璃底栏自动节流**：新增 `LazyPageFrame` / `LazyCardGroup` / `ScrollPageFrame` 与 `ScrollBackdropBudget`，根页签高速滑动期间自动暂停底栏全屏模糊取景并在停稳 `120ms` 后恢复。
- **多卡轮播与全端配色对齐**：新增 `HeroCarousel` 全套 Bento 轮播组件；`ClearAccent` 与宿主端 `ViewAccent` 共同支持 `from(seed)` WCAG AA ≥ 4.5:1 自动对比度修正、新增 `Copper` 预设与 `ViewSpace`。
- **工程健壮性与统一门禁**：修复 `PageMotion` / `ViewMotion` 过阻尼 `NaN`、`UnsavedGuard` 栈深归属、`Navigator` 来源矩形泄漏、`GlassTabBar` 拖拽竞态与 `CardFlow` 记忆键；新增 `scripts/verify.sh` 与全套 Python / Compose / View 自动化单测（Release Lint 0 问题）。

![家族图标：哔哩净界、红薯净界、红果映境](examples/family/family.png)

---

## 快速导航（先看哪里）

| 你要做的事 | 看这里 |
|---|---|
| **接入共用 UI 库（Compose & View）** | [ui/README.md](ui/README.md)：组件全览、120Hz `LazyPageFrame`、液态玻璃与接入代码 |
| **120Hz 滚动、回弹与页面栈性能规范** | [docs/ui-page-stack-performance.md](docs/ui-page-stack-performance.md)：`RubberBandOverscroll`、`PageStack` 与取景节流原理 |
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

将 ClearKit 与业务模块仓库并排放在同一父目录（如 `~/projects/clear-kit`、`~/projects/<模块>`），在业务模块的 `settings.gradle.kts` 直接源码引入：

```kotlin
include(":clearkit-ui", ":clearkit-view")
project(":clearkit-ui").projectDir = file("../clear-kit/ui/compose")
project(":clearkit-view").projectDir = file("../clear-kit/ui/view")
```

```kotlin
// App 模块（Compose）
implementation(project(":clearkit-ui"))

// 宿主进程 UI 模块（纯代码 View，无 Compose 与模块资源依赖）
implementation(project(":clearkit-view"))
```

### 核心能力一览

| 维度 | 说明 |
|---|---|
| **120Hz 顺滑滚动与回弹** | `RubberBandOverscroll` 严格遵守 `velocity - consumed` 契约，根治中段下滑误反弹；内置 `0.5px` 亚像素死区、边缘反向拨回透传、`1.15×` 跨轴隔离、静止零 GPU 离屏层 |
| **虚拟化页面骨架** | `LazyPageFrame` + `LazyCardGroup` 原生基于 `LazyColumn`，配合 `ScrollBackdropBudget` 在高速滚动期间自动暂停底栏全屏玻璃取景，停稳 `120ms` 后恢复 |
| **HyperOS 物理页面栈** | `PageStack` + `PageMotion` 实现 1:1 预测式返回、下层 1/4 视差压暗、卡片展开缩放、完全离屏层零重测、独立 Lifecycle/ViewModel 存储与自动来源清理 |
| **主题与 WCAG AA 对比度** | `ClearTheme` + `ClearAccent`（内置 `Teal` / `Rose` / `Copper` 及任意 `from(seed)`），与宿主端 `ViewAccent.from(seedArgb)` 保持像素级同源且自动保障 `accentInk` 对比度 ≥ 4.5:1 |
| **丰富家族组件** | `HeroCard`、`HeroCarousel`（Bento 多卡轮播）、`TileGrid`、`QuickGrid`、`CardFlow` 自动拼接行组件、`Segmented`、`FilterPills`、`ClearSwitch`、`ClearSheet`、`ClearIcons` 线条图标集 |

详细接口与最佳实践见 [ui/README.md](ui/README.md)。

---

## 仓库验证（一条命令跑全套门禁）

修改 ClearKit 源码、工具或模板后，在仓库根目录直接运行统一门禁：

```bash
# 快速门禁（~20s）：Python 工具与模板卫生单测 + :clearkit-ui / :clearkit-view 单测与 Release Lint（0 警告）
bash scripts/verify.sh

# 完整门禁：额外执行 AGENTS.md 全流程（生成临时模块 -> git init -> 跑通生成项目 verify.sh -> 验证 guard.sh 越界拦截 -> 自动清理）
bash scripts/verify.sh --full
```

---

## 一条命令生成新模块

```bash
python3 tools/new_module.py \
  --out ~/projects/foo-clear \
  --name 某某净界 --host 某某 \
  --host-package com.foo.app \
  --package io.github.wzgrx.fooclear \
  --code FooClear --repo wzgrx/FooClear

cd ~/projects/foo-clear && git init && git config core.hooksPath .githooks && git add -A && git commit -m "从 ClearKit 模板生成"
scripts/verify.sh        # 单测 + lint + release 包，首次生成即应通过
```

生成的项目自带：两个示例功能（JSON 接口改写、按特征挂方法）、两个通用拦截示例（广告 SDK、摇一摇传感器）、防越界改动护栏（`scripts/guard.sh`）、模块 App（自动生成功能页、实物预览、本机适配、诊断、备份）、宿主设置窗、冒烟脚本及 AI 交接文档（`AGENTS.md`、`docs/STATUS.md`、`docs/TASKS.md`）。

> 需与 [DexAdapt](docs/10-environment.md) 并排放于 `../dexadapt`。

---

## 三分钟出一个家族图标

需要 Blender 4.2 以上（推荐 5.2），无额外插件依赖：

```bash
# 1. 复制模板，修改名称、颜色与形状（字段见 docs/04-icon-pipeline.md）
cp blender/specs/template.json blender/specs/mymodule.json

# 2. 快速预览（512px / 64 采样，数秒出图）
blender -b --python blender/build_icon.py -- blender/specs/mymodule.json --out out/mymodule --quick

# 3. 正式渲染（1024px / 512 采样）
blender -b --python blender/build_icon.py -- blender/specs/mymodule.json --out out/mymodule
```

输出包含母版 `master.png`、四种桌面效果 `preview.png`、Android 自适应资源 `android/res/`、商店图标 `store/icon-512.png`、宿主品牌图 `host/brand_mark_192.png` 以及安全区检查报告 `report.txt`。

Android 13+ 单色主题图标与磁贴矢量转换：

```bash
python3 tools/svg2vector.py 线稿.svg -o app/src/main/res/drawable/ic_launcher_monochrome.xml
```

![红薯净界的桌面效果预览](examples/renders/shuclear-preview.png)

---

## 工具链与环境

当前验证工具链（详见 [docs/TOOLCHAIN-2026-11-26.md](docs/TOOLCHAIN-2026-11-26.md) 与 [docs/10-environment.md](docs/10-environment.md)）：
- **Gradle** `9.9.2` · **AGP** `9.5.3` · **Kotlin** `2.4.21` · **KSP** `2.3.14`
- **Android SDK** `compileSdk 37.2` / `buildTools 37.0.0` / `minSdk 28`
- **Compose BOM** `2026.11.01` · **Lifecycle** `2.11.1` · **Backdrop** `2.0.1` · **Kyant Shapes** `1.2.1`
- **DexAdapt** `0.13.1`（`starter/gradle/dexadapt.commit`）· **libxposed API** `102.0.0`

---

## 仓库目录结构

```text
clear-kit/
├── ui/
│   ├── README.md            共用界面库接入与组件文档
│   ├── compose/             :clearkit-ui（Compose 主题、120Hz 滚动/回弹、PageStack、LazyPageFrame、组件、图标、单测）
│   └── view/                :clearkit-view（宿主端 View 配色推导、间距/圆角/字号、ViewMotion 转场、单测）
├── starter/                 新模块工程骨架（可直接构建，零具体宿主硬编码）
├── tools/
│   ├── new_module.py        从 starter/ 一键生成新模块工程（失败自动清理、自动恢复脚本权限）
│   └── svg2vector.py        SVG → Android VectorDrawable（支持 SVGO 紧凑弧线与半径限幅）
├── tests/
│   └── test_tools.py        Python 工具链与 starter 模板卫生自动化单测
├── scripts/
│   └── verify.sh            ClearKit 仓库统一本地门禁（--full 含临时模块生成与 guard 越界测试）
├── blender/
│   ├── crystal_kit.py       水晶玻璃图标材质、灯光、外发光与导出引擎（家族视觉基准）
│   ├── build_icon.py        命令行入口：读 JSON 生成全套图标资源
│   ├── specs/               图标配置与示例 SVG 线稿
│   └── scenes/              定稿 Blender 参考场景
├── docs/                    编号化完整设计/工程规范与检查清单（docs/checklists/）
├── templates/               新模块文档模板（AGENTS、品牌说明、更新日志）
├── skills/                  AI 技能文件（实物预览设计、家族出图）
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

# ClearKit · 给 AI 的约定

这个仓库是「净界」模块家族的共用界面库、规范和工具。你（AI）在这里或拿这里的东西去做模块时，按下面做。

## 必读

- 要做什么先查 [README.md](README.md) 的「快速导航」，读对应的 `docs/` 篇目和 [ui/README.md](ui/README.md)。
- 具体步骤、判断标准、提示词在 [docs/08-ai-playbook.md](docs/08-ai-playbook.md)。照着做，不要自己发明流程。
- 写代码的逐步做法在 [docs/11-cookbook.md](docs/11-cookbook.md)；环境在 [docs/10-environment.md](docs/10-environment.md)；
  在某个模块项目里干活时，以那个项目的 `AGENTS.md`、`docs/STATUS.md`、`docs/TASKS.md` 为准。

## 规则

1. 所有文档、文案、提交信息用中文，写人话。
2. 改文件前先读；一次改一件事，改完马上验证（跑门禁 / 出图 / 看结果）。
3. 必须先问维护者的事：起名、选图标意象、改家族风格参数（`blender/crystal_kit.py` 里的材质、灯光、外发光、色彩管理）、发 GitHub Release、删东西。
4. 不说没验证过的结论；报告格式见 docs/08 第 4 节。
5. 不做绕过付费的功能；不提交签名私钥、令牌、`.env`。

## 改这个仓库本身

- **通用门禁（必跑）**：改了 `ui/`、`catalog/`、`tools/`、`tests/`、`docs/` 后，跑 `bash scripts/verify.sh`，必须全绿（Python 单测 + `tools/check_api.py` 公开 API 守护 + `tools/check_docs.py` 文档死链门禁 + `:clearkit-ui` / `:clearkit-view` / `:catalog` 单测、视觉渲染回归、Release Lint 0 问题与 `publishToMavenLocal`）。
- **公开 API 变更**：若有意新增/修改 `:clearkit-ui` 或 `:clearkit-view` 公开声明，先确认不破坏既有下游兼容，再跑 `python3 tools/check_api.py --update` 刷新 `ui/api/*.api` 并写入 `CHANGELOG.md`。
- **改了 `starter/` 或 `tools/new_module.py`**：跑 `bash scripts/verify.sh --full`（自动与 `../dexadapt` 并排生成临时项目、`git init`、提交基线、跑完生成项目的 `scripts/verify.sh`、故意做一次越界改动验证 `guard.sh` 拦截，再清理临时目录）。模板里不能出现任何具体宿主或模块名，占位只用 `【模块】`、`【宿主】`、`com.example.host`、`io.github.clearkit.starter`、`ClearStarter`。
- **准备发版**：先跑 `bash scripts/release.sh --dry-run` 演练验证，征得维护者同意后再提交、打标签并执行 `--publish`。
- **改了 `blender/` 的代码**：至少用 `--quick` 重跑 `blender/specs/` 下全部 JSON，`report.txt` 都要「通过」，`shuclear.json` 出来的图要和 `examples/family/shuclear.png` 一致（形状、颜色、位置）。
- **改了 `tools/svg2vector.py`**：`tests/test_tools.py` 会自动转换并校验 `blender/specs/svg/` 下全部 SVG 的合法 XML 与画布内坐标。
- **`docs/11-cookbook.md` 里的代码改了**：贴进生成的临时项目编译一遍。
- 文档里的命令改了要实际跑一遍；新的踩坑经验写进对应文档，不要只留在对话里。

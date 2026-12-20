# ClearKit 公开 API 生命周期与治理规范（v2.9.0）

> 对应任务卡 **CK28-12**：在保持 `2.x` 零源码破坏、零二进制 ABI 破坏的前提下，对 `:clearkit-ui` 与 `:clearkit-view` 的全部公开声明实施结构化生命周期治理，并由 `tools/check_api.py` 与 `tools/api_policy.json` 联合强制门禁。

---

## 1. 四级治理状态

| 状态 | 适用范围 | 源码注解 | 兼容与演进规则 |
|---|---|---|---|
| `STABLE` | 已验证且在多下游稳定使用的公开 API | 无实验注解 | `2.x` 内 100% 源码与二进制向后兼容；禁止追溯添加 `@ClearExperimentalApi` 或 `@Deprecated` |
| `STABLE_WATCH` | v2.7.0 已公开、四下游快照当前零调用的符号（`84` UI + `53` View） | 无实验注解（保持源码兼容） | 进入观察名单登记在 `tools/api_policy.json`，保护启用 `allWarningsAsErrors` 的既有消费者；不得静默删除或追溯标实验 |
| `EXPERIMENTAL` | `2.8.0+` 新增公开能力 | `@ClearExperimentalApi`（`WARNING` 级 `BINARY` 保留） | 调用方需显式 `@OptIn(ClearExperimentalApi::class)`；必须登记在 `tools/api_policy.json`；满足全部晋升条件后方可移除注解 |
| `DEPRECATION_CANDIDATE` | 长期零使用且已有明确替代路径的候选 API | 仅在策略文件中登记评估 | 需独立架构审议并通过正式弃用周期（至少 2 个完整次版本）后方可在大版本移除 |

---

## 2. 双端 `@ClearExperimentalApi` 零耦合约定

- `:clearkit-ui` 使用 `io.github.wzgrx.clearkit.ui.ClearExperimentalApi`；
- `:clearkit-view` 使用 `io.github.wzgrx.clearkit.view.ClearExperimentalApi`；
- 两端均采用 `RequiresOptIn.Level.WARNING` 与 `AnnotationRetention.BINARY`，保持 `:clearkit-view` 绝对零 Compose / 零 AndroidX 依赖边界；
- 在公开 `interface` / `class` / `object` 上标注 `@ClearExperimentalApi` 时，其公开成员自动继承有效实验状态；仅在调用点标注 `@OptIn(ClearExperimentalApi::class)` **绝不**构成实验 API 声明。

---

## 3. 各版本新增实验 API 清单

### v2.9.0 新增实验 API

| 模块 | 符号 | 用途 | 对应任务卡 |
|---|---|---|---|
| `:clearkit-ui` | `ClearLogMaintenance` | 不可变配置，提供容量摘要、清空与导出的文案和回调 | CK29-02 |
| `:clearkit-ui` | `ClearLogViewer(..., maintenance: ClearLogMaintenance)` | 在日志头部显示管理操作，空间不足时自动换行 | CK29-02 |
| `:clearkit-view` | `HostUi.manageableLogBlock(...)` | 宿主内显示容量、复制日志和清空日志 | CK29-02 |

原有 `ClearLogViewer` 仍为 `STABLE_WATCH`，参数和默认值保持原样。只有传入 `maintenance` 的重载需要启用实验 API。原有 `HostUi.codeBlock` 与 `HostUi.logBlock` 也可直接沿用。

两端均由调用方提供容量摘要并负责更新数据。传入 `onClear` 才显示清空操作。`clearLabel` 去除首尾空白后若为空，按钮显示“清空”。日志为空且容量摘要为空白时，清空按钮禁用。Compose 端同时传入非空白的 `exportLabel` 和 `onExport` 才显示导出按钮。回调在界面线程执行，耗时读写应由调用方调度到后台。

两端复制时最多保留 256 × 1024 个 UTF-16 码元的正文，避免拆开代理对，并在截断时附上提示。写入成功后 `onCopy` 仍收到原文。服务缺失、权限拒绝或 Binder 事务失败时，两端都跳过成功回调，宿主端按钮显示“复制失败”。宿主端复制和清空按钮的触控区域至少为 48 × 48 dp，无障碍服务可以识别按钮角色和禁用状态。

### v2.8.0 新增实验 API

| 模块 | 符号 | 用途 | 对应任务卡 |
|---|---|---|---|
| `:clearkit-view` | `ProgressTokenOwner` | 带 `Closeable` 自动释放与世代校验的进度胶囊所有权句柄 | CK28-01 |
| `:clearkit-view` | `HostToast.openProgress(...)` | 返回 Activity 维度隔离 `ProgressTokenOwner?` 的进度胶囊入口 | CK28-01 |
| `:clearkit-view` | `HostAsyncTask` | 统一宿主非协程异步任务取消/状态句柄 | CK28-02 |
| `:clearkit-view` | `HostTaskScope` | 后台任务执行期取消探测与合并进度上报作用域 | CK28-02 |
| `:clearkit-view` | `HostAsyncTaskRunner.submit(...)` | 统一 Executor 提交、超时兜底、取消中断与 Activity 销毁收尾执行器 | CK28-02 |
| `:clearkit-view` | `HostTouchGate.registerHandle(...)` | 返回弱引用自动解包 `Closeable?` 句柄的触摸拦截登记 | CK28-03 |
| `:clearkit-view` | `HostTouchGate.observeHandle(...)` | 返回弱引用自动解包 `Closeable?` 句柄的单击观察登记 | CK28-03 |

---

## 4. `EXPERIMENTAL` 晋升 `STABLE` 准入条件

任何实验 API 晋升稳定并移除 `@ClearExperimentalApi` 前，必须同时满足以下 6 项并在 `tools/api_policy.json` 的 `promotions` 中记录至少 2 条独立证据：

1. 至少 2 个独立下游仓库完成真实迁移；
2. 至少 2 个下游仓库通过 Release R8 编译与真机运行验证；
3. 具备完整的取消、异常与生命周期自动化回归测试；
4. 明确文档化线程模型、所有权、回调与关闭幂等语义；
5. 通过 `tools/check_api.py` 与 `./gradlew checkBinaryAbi` 对比并经维护者审核；
6. 同步更新 `docs/api-stability.md`、`docs/11-cookbook.md` 与 `CHANGELOG.md`。

---

## 5. 自动化门禁与策略检查

```bash
python3 tools/check_api.py
python3 tools/check_api.py --policy-report build/api-policy-report.json
python3 tools/check_view_boundary.py
```

门禁拦截以下违规：

- 历史 `STABLE` / `STABLE_WATCH` 声明被追溯追加 `@ClearExperimentalApi`；
- 新增公开 API 缺少有效 `@ClearExperimentalApi` 或缺少 `tools/api_policy.json` 规范化签名登记；
- 试图仅以 `@OptIn(...)` 伪装实验声明；
- 移除 `@ClearExperimentalApi` 却缺少 `promotions` 晋升依据；
- 删除或修改 `STABLE_WATCH` 符号而无迁移记录。

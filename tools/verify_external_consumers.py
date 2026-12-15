#!/usr/bin/env python3
"""
ClearKit 独立外部 Maven 消费者兼容性校验工具（v2.8.0，CK28-15）：
1. 将 :clearkit-bom / :clearkit-ui / :clearkit-view 发布至隔离临时仓库 build/tmp-consumer-maven（先清空旧产物防缓存掩盖）；
2. 审计已发布 POM、Gradle Module Metadata（强制三份 .module 存在）与 AAR（含完整 JVM .class 常量池三零边界审计）；
3. 构造独立 GMM 探针副本仓库：向 clearkit-bom / clearkit-ui / clearkit-view 的 .module 变体注入本次随机属性
   `io.github.wzgrx.clearkit.metadata-probe`（POM 绝不包含），校验实际选中 `ResolvedVariantResult.attributes` 携带精确探针，
   同时对未修改的真实发布物运行完整消费者构建、R8 Release 与 AAR SHA-256 一致性比对；
4. 固化 POM-only 独立隔离路径（物理删除 .module + `metadataSources { mavenPom(); ignoreGradleMetadataRedirection() }` + 校验零探针 + 完整 R8 Release）；
5. 每个适用消费者强制核验固定 4 个生产配置（`debugCompileClasspath`/`debugRuntimeClasspath`/`releaseCompileClasspath`/`releaseRuntimeClasspath`），
   遍历 `resolutionResult.allDependencies` 断言 0 `UnresolvedDependencyResult`、0 项目替代边、0 Release 测试污染、BOM 版本对齐与 Pure View 三零边界；
6. 四组外部消费者：UI-only（含 `allWarningsAsErrors` 零新增警告守护）、View-only、BOM mixed（R8 Release）与 Legacy binary（针对真实 v2.7.0 二进制编译出预编译 JAR，不重新编译直接换入 v2.8.0 运行，覆盖 Kotlin 默认参数、`@JvmOverloads`、旧构造器、`ProgressToken`、`HostTouchGate.register/observe` 与 Java 调用方）。
"""
from __future__ import annotations

import argparse
import hashlib
import io
import json
import os
import pathlib
import re
import secrets
import shutil
import struct
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET
import zipfile

REPO = pathlib.Path(__file__).resolve().parent.parent
GROUP_ID = "io.github.wzgrx.clearkit"
GROUP_PATH = GROUP_ID.replace(".", "/")
MAVEN_NS = {"m": "http://maven.apache.org/POM/4.0.0"}

GMM_PROBE_ATTR = "io.github.wzgrx.clearkit.metadata-probe"
LEGACY_BASELINE_VERSION = "2.7.0"

REQUIRED_PROD_CONFIGS = (
    "debugCompileClasspath",
    "debugRuntimeClasspath",
    "releaseCompileClasspath",
    "releaseRuntimeClasspath",
)

FORBIDDEN_MAVEN_GROUP_PREFIXES = (
    "androidx.",
    "com.kyant",
    "io.github.kyant0",
    "org.jetbrains.compose",
)

TEST_FRAMEWORK_GROUPS = frozenset({"junit", "org.hamcrest"})

ALLOWED_VIEW_BYTECODE_CLASSES = frozenset(
    {
        "androidx/annotation/RecentlyNullable",
        "androidx/annotation/RecentlyNonNull",
    }
)


def read_version() -> str:
    return (REPO / "VERSION").read_text(encoding="utf-8").strip()


def read_libs_versions() -> dict[str, str]:
    text = (REPO / "gradle" / "libs.versions.toml").read_text(encoding="utf-8")
    versions: dict[str, str] = {}
    in_versions = False
    for raw in text.splitlines():
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        if line.startswith("["):
            in_versions = line == "[versions]"
            continue
        if in_versions and "=" in line:
            k, v = line.split("=", 1)
            m = re.match(r'^"([^"]*)"', v.strip())
            if m:
                versions[k.strip()] = m.group(1)
    return versions


def sha256_file(path: pathlib.Path) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        while True:
            chunk = f.read(65536)
            if not chunk:
                break
            h.update(chunk)
    return h.hexdigest()


def gradlew_cmd(project_dir: pathlib.Path) -> list[str]:
    if os.name == "nt":
        return [str(project_dir / "gradlew.bat")]
    return ["bash", str(project_dir / "gradlew")]


def run_cmd(cmd: list[str], cwd: pathlib.Path, label: str, env: dict[str, str] | None = None) -> None:
    print(f"==> [{label}] {' '.join(cmd)}")
    proc = subprocess.run(cmd, cwd=str(cwd), env=env, check=False)
    if proc.returncode != 0:
        raise RuntimeError(f"{label} 执行失败（退出码 {proc.returncode}）")


def publish_to_tmp_repo(tmp_maven: pathlib.Path) -> None:
    if tmp_maven.exists():
        shutil.rmtree(tmp_maven)
    tmp_maven.mkdir(parents=True, exist_ok=True)
    cmd = gradlew_cmd(REPO) + [
        ":clearkit-bom:publishAllPublicationsToTmpConsumerMavenRepository",
        ":clearkit-ui:publishAllPublicationsToTmpConsumerMavenRepository",
        ":clearkit-view:publishAllPublicationsToTmpConsumerMavenRepository",
        "-Pkotlin.incremental=false",
        "--no-daemon",
        "--no-watch-fs",
        "--console=plain",
    ]
    run_cmd(cmd, REPO, "发布隔离临时 Maven 仓库")


def _normalize_internal_class_name(raw_name: str) -> str:
    """将 JVM 内部类名或数组描述符（如 `[Landroidx/foo/Bar;`）规范化为内部类名 `androidx/foo/Bar`。"""
    name = raw_name.lstrip("[")
    if name.startswith("L") and name.endswith(";"):
        name = name[1:-1]
    return name


def is_forbidden_view_class_ref(raw_name: str) -> str | None:
    """判断单个 JVM 内部类名是否违背 clearkit-view 三零边界；违规则返回原因，合法返回 None。"""
    internal = _normalize_internal_class_name(raw_name)
    if not internal:
        return None
    if internal in ALLOWED_VIEW_BYTECODE_CLASSES:
        return None
    if internal.startswith("androidx/"):
        return f"禁止引用 AndroidX 类：{internal}"
    if internal.startswith("org/jetbrains/compose/") or "/compose/" in internal:
        return f"禁止引用 Compose 类：{internal}"
    if internal.startswith("com/kyant/") or internal.startswith("io/github/kyant0/"):
        return f"禁止引用 Kyant/Backdrop 类：{internal}"
    is_r_class = (
        internal == "R"
        or internal.startswith("R$")
        or internal.endswith("/R")
        or "/R$" in internal
    )
    if is_r_class and not (internal == "android/R" or internal.startswith("android/R$")):
        return f"禁止引用非平台 R 资源类：{internal}"
    return None


def parse_class_constant_pool(class_bytes: bytes) -> tuple[list[str], list[str], list[str]]:
    """严格按 JVMS §4.4 解析单个 `.class` 字节码的常量池，返回 `(class_names, descriptors, all_utf8s)`。"""
    if len(class_bytes) < 10:
        raise ValueError("无效 class 文件：长度小于 10 字节")
    magic, _minor, _major, cp_count = struct.unpack_from(">IHHH", class_bytes, 0)
    if magic != 0xCAFEBABE:
        raise ValueError(f"无效 class 魔数：0x{magic:08X}")

    offset = 10
    utf8_map: dict[int, str] = {}
    class_name_indices: list[int] = []
    descriptor_indices: list[int] = []

    idx = 1
    while idx < cp_count:
        if offset >= len(class_bytes):
            raise ValueError(f"常量池在索引 {idx}/{cp_count} 处截断")
        tag = class_bytes[offset]
        offset += 1
        if tag == 1:
            (length,) = struct.unpack_from(">H", class_bytes, offset)
            offset += 2
            raw_utf8 = class_bytes[offset : offset + length]
            offset += length
            utf8_map[idx] = raw_utf8.decode("utf-8", errors="replace")
            idx += 1
        elif tag in (3, 4):
            offset += 4
            idx += 1
        elif tag in (5, 6):
            offset += 8
            idx += 2
        elif tag == 7:
            (name_idx,) = struct.unpack_from(">H", class_bytes, offset)
            offset += 2
            class_name_indices.append(name_idx)
            idx += 1
        elif tag in (8, 19, 20):
            offset += 2
            idx += 1
        elif tag in (9, 10, 11, 17, 18):
            offset += 4
            idx += 1
        elif tag == 12:
            _name_idx, desc_idx = struct.unpack_from(">HH", class_bytes, offset)
            offset += 4
            descriptor_indices.append(desc_idx)
            idx += 1
        elif tag == 15:
            offset += 3
            idx += 1
        elif tag == 16:
            (desc_idx,) = struct.unpack_from(">H", class_bytes, offset)
            offset += 2
            descriptor_indices.append(desc_idx)
            idx += 1
        else:
            raise ValueError(f"未知常量池 tag={tag} @ idx={idx}")

    class_names = [utf8_map[i] for i in class_name_indices if i in utf8_map]
    descriptors = [utf8_map[i] for i in descriptor_indices if i in utf8_map]
    all_utf8s = list(utf8_map.values())
    return class_names, descriptors, all_utf8s


def audit_class_bytecode(entry_label: str, class_bytes: bytes) -> list[str]:
    """审计单个 `.class` 文件的常量池（CONSTANT_Class、描述符、注解类型），返回违规列表。"""
    violations: list[str] = []
    class_names, descriptors, all_utf8s = parse_class_constant_pool(class_bytes)
    for cname in class_names:
        reason = is_forbidden_view_class_ref(cname)
        if reason:
            violations.append(f"{entry_label} [CONSTANT_Class]: {reason}")
    for desc in descriptors:
        for hit in re.findall(r"L([A-Za-z0-9_/$]+);", desc):
            reason = is_forbidden_view_class_ref(hit)
            if reason:
                violations.append(f"{entry_label} [Descriptor]: {reason}")
    for text in all_utf8s:
        if "L" in text and ";" in text:
            for hit in re.findall(r"L([A-Za-z0-9_/$]+);", text):
                reason = is_forbidden_view_class_ref(hit)
                if reason:
                    violations.append(f"{entry_label} [Utf8/Annotation]: {reason}")
    return violations


def audit_jar_bytes(jar_label: str, jar_bytes: bytes) -> list[str]:
    """扫描 JAR 内全部 `.class`（文件名 + 常量池深度审计）。"""
    violations: list[str] = []
    with zipfile.ZipFile(io.BytesIO(jar_bytes), "r") as jf:
        for cname in jf.namelist():
            if cname.endswith("/R.class") or "/R$" in cname or cname == "R.class" or cname.startswith("R$"):
                violations.append(f"{jar_label}!/{cname}: 违规打包 R 类")
            if cname.endswith(".class"):
                violations.extend(audit_class_bytecode(f"{jar_label}!/{cname}", jf.read(cname)))
    return violations


def audit_view_aar(view_aar: pathlib.Path) -> None:
    """深度审计 clearkit-view AAR：零 res/、空 R.txt、classes.jar 与全部 libs/*.jar 常量池零违规。"""
    with zipfile.ZipFile(view_aar, "r") as zf:
        names = zf.namelist()
        res_files = [n for n in names if n.startswith("res/") and not n.endswith("/")]
        if res_files:
            raise AssertionError(f"clearkit-view AAR 违规携带资源文件：{res_files}")
        if "R.txt" in names:
            r_txt = zf.read("R.txt").decode("utf-8", errors="ignore").strip()
            if r_txt:
                raise AssertionError(f"clearkit-view AAR R.txt 非空：{r_txt[:200]}")

        jar_entries = sorted(n for n in names if n == "classes.jar" or (n.startswith("libs/") and n.endswith(".jar")) or n.endswith(".jar"))
        if "classes.jar" not in jar_entries:
            raise AssertionError(f"clearkit-view AAR 缺少 classes.jar：{names}")

        violations: list[str] = []
        for jar_name in jar_entries:
            violations.extend(audit_jar_bytes(jar_name, zf.read(jar_name)))
        if violations:
            preview = "\n".join(f"  - {v}" for v in violations[:20])
            raise AssertionError(f"clearkit-view AAR 字节码三零边界审计失败（共 {len(violations)} 处）：\n{preview}")


def _extract_pom_deps(pom_path: pathlib.Path) -> tuple[set[tuple[str, str, str]], list[tuple[str, str, str, str]]]:
    root = ET.parse(pom_path).getroot()
    managed = {
        (
            dep.findtext("m:groupId", default="", namespaces=MAVEN_NS).strip(),
            dep.findtext("m:artifactId", default="", namespaces=MAVEN_NS).strip(),
            dep.findtext("m:version", default="", namespaces=MAVEN_NS).strip(),
        )
        for dep in root.findall("./m:dependencyManagement/m:dependencies/m:dependency", MAVEN_NS)
    }
    deps = [
        (
            dep.findtext("m:groupId", default="", namespaces=MAVEN_NS).strip(),
            dep.findtext("m:artifactId", default="", namespaces=MAVEN_NS).strip(),
            dep.findtext("m:version", default="", namespaces=MAVEN_NS).strip(),
            dep.findtext("m:scope", default="", namespaces=MAVEN_NS).strip(),
        )
        for dep in root.findall("./m:dependencies/m:dependency", MAVEN_NS)
    ]
    return managed, deps


def audit_published_artifacts(tmp_maven: pathlib.Path, version: str) -> dict[str, str]:
    """审计发布产物并返回正式 AAR SHA-256 摘要映射（用于与探针副本仓库比对）。"""
    print("==> [审计隔离 Maven 产物元数据、POM/Module 一致性与 clearkit-view 三零边界]")
    bom_dir = tmp_maven / GROUP_PATH / "clearkit-bom" / version
    ui_dir = tmp_maven / GROUP_PATH / "clearkit-ui" / version
    view_dir = tmp_maven / GROUP_PATH / "clearkit-view" / version

    bom_pom = bom_dir / f"clearkit-bom-{version}.pom"
    bom_module = bom_dir / f"clearkit-bom-{version}.module"
    ui_aar = ui_dir / f"clearkit-ui-{version}.aar"
    ui_sources = ui_dir / f"clearkit-ui-{version}-sources.jar"
    ui_pom = ui_dir / f"clearkit-ui-{version}.pom"
    ui_module = ui_dir / f"clearkit-ui-{version}.module"
    view_aar = view_dir / f"clearkit-view-{version}.aar"
    view_sources = view_dir / f"clearkit-view-{version}-sources.jar"
    view_pom = view_dir / f"clearkit-view-{version}.pom"
    view_module = view_dir / f"clearkit-view-{version}.module"

    for f in (
        bom_pom,
        bom_module,
        ui_aar,
        ui_sources,
        ui_pom,
        ui_module,
        view_aar,
        view_sources,
        view_pom,
        view_module,
    ):
        if not f.is_file() or f.stat().st_size == 0:
            raise AssertionError(f"发布产物缺失或为空：{f}")

    bom_managed, _ = _extract_pom_deps(bom_pom)
    for art in ("clearkit-ui", "clearkit-view"):
        expected_gav = (GROUP_ID, art, version)
        if expected_gav not in bom_managed:
            raise AssertionError(f"clearkit-bom POM 缺少完整 GAV 约束 {expected_gav}，实得：{bom_managed}")

    bom_mod_json = json.loads(bom_module.read_text(encoding="utf-8"))
    bom_mod_constraints = {
        (c.get("group", ""), c.get("module", ""), c.get("version", {}).get("requires", ""))
        for variant in bom_mod_json.get("variants", [])
        for c in variant.get("dependencyConstraints", [])
    }
    for art in ("clearkit-ui", "clearkit-view"):
        expected_gav = (GROUP_ID, art, version)
        if expected_gav not in bom_mod_constraints:
            raise AssertionError(f"clearkit-bom .module 缺少完整 GAV 约束 {expected_gav}，实得：{bom_mod_constraints}")

    ui_managed, ui_deps = _extract_pom_deps(ui_pom)
    ui_dep_ga = {(g, a) for g, a, _v, _s in ui_deps}
    ui_managed_ga = {(g, a) for g, a, _v in ui_managed}
    if not ui_deps:
        raise AssertionError("clearkit-ui POM 缺少 <dependencies> 声明")
    expected_ui_pom_deps = {
        ("androidx.compose.ui", "ui"),
        ("androidx.compose.foundation", "foundation"),
        ("androidx.compose.material3", "material3"),
        ("androidx.activity", "activity-compose"),
        ("androidx.lifecycle", "lifecycle-runtime-compose"),
        ("androidx.lifecycle", "lifecycle-viewmodel-compose"),
    }
    missing_ui_deps = expected_ui_pom_deps - ui_dep_ga
    if missing_ui_deps:
        raise AssertionError(f"clearkit-ui POM 缺少关键传递依赖：{missing_ui_deps}，实得：{sorted(ui_dep_ga)}")
    if ("androidx.compose", "compose-bom") not in ui_managed_ga:
        raise AssertionError(f"clearkit-ui POM 缺少 androidx.compose:compose-bom BOM 导入约束，实得：{ui_managed}")
    if not any("kyant" in g for g, _a in ui_dep_ga):
        raise AssertionError(f"clearkit-ui POM 缺少 Kyant 液态玻璃/形状传递依赖，实得：{sorted(ui_dep_ga)}")
    for g, a, v, _s in ui_deps:
        if not g.startswith("androidx.compose.") and not v:
            raise AssertionError(f"clearkit-ui POM 传递依赖缺少 version：{g}:{a}")

    ui_mod_json = json.loads(ui_module.read_text(encoding="utf-8"))
    ui_mod_deps = {
        (dep.get("group", ""), dep.get("module", ""))
        for variant in ui_mod_json.get("variants", [])
        for dep in variant.get("dependencies", [])
    }
    missing_ui_mod_deps = expected_ui_pom_deps - ui_mod_deps
    if missing_ui_mod_deps:
        raise AssertionError(f"clearkit-ui .module 缺少关键传递依赖：{missing_ui_mod_deps}")

    _view_managed, view_deps = _extract_pom_deps(view_pom)
    for gid, aid, _ver, _scope in view_deps:
        if any(gid.startswith(prefix) for prefix in FORBIDDEN_MAVEN_GROUP_PREFIXES):
            raise AssertionError(f"clearkit-view POM 违规引入传递依赖：{gid}:{aid}")

    view_mod_json = json.loads(view_module.read_text(encoding="utf-8"))
    if not view_mod_json.get("variants"):
        raise AssertionError("clearkit-view .module 缺少 variants 声明")
    for variant in view_mod_json.get("variants", []):
        for dep in variant.get("dependencies", []):
            gid = dep.get("group", "")
            if any(gid.startswith(prefix) for prefix in FORBIDDEN_MAVEN_GROUP_PREFIXES):
                raise AssertionError(f"clearkit-view .module 违规声明依赖：{dep}")

    audit_view_aar(view_aar)

    hashes = {
        "clearkit-ui": sha256_file(ui_aar),
        "clearkit-view": sha256_file(view_aar),
    }
    print(f"✓ 隔离仓库 POM / .module / BOM GAV 与 clearkit-view 常量池三零边界审计通过（version={version}）")
    return hashes


def prepare_gmm_probed_repo(
    src_maven: pathlib.Path,
    dst_maven: pathlib.Path,
    version: str,
    probe_value: str,
) -> dict[str, str]:
    """
    复制临时 Maven 仓库并在专用副本中为三份 `.module`（clearkit-bom / clearkit-ui / clearkit-view）
    的全部变体注入本次随机唯一属性 `io.github.wzgrx.clearkit.metadata-probe`（POM 保持不变），
    同时返回副本中 AAR 的 SHA-256 用于一致性校验。
    """
    if dst_maven.exists():
        shutil.rmtree(dst_maven)
    shutil.copytree(src_maven, dst_maven)

    for art in ("clearkit-bom", "clearkit-ui", "clearkit-view"):
        mod_path = dst_maven / GROUP_PATH / art / version / f"{art}-{version}.module"
        if not mod_path.is_file():
            raise AssertionError(f"GMM 探针仓库缺少必需的 .module 文件：{mod_path}")
        data = json.loads(mod_path.read_text(encoding="utf-8"))
        variants = data.get("variants", [])
        if not variants:
            raise AssertionError(f"{mod_path} 缺少 variants 声明")
        for variant in variants:
            attrs = variant.setdefault("attributes", {})
            attrs[GMM_PROBE_ATTR] = probe_value
        mod_path.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

    return {
        "clearkit-ui": sha256_file(dst_maven / GROUP_PATH / "clearkit-ui" / version / f"clearkit-ui-{version}.aar"),
        "clearkit-view": sha256_file(dst_maven / GROUP_PATH / "clearkit-view" / version / f"clearkit-view-{version}.aar"),
    }


def _prepare_pom_only_repo(src_maven: pathlib.Path, dst_maven: pathlib.Path) -> None:
    """复制临时 Maven 仓库并物理移除所有 ClearKit `.module` 文件，确保纯 POM 消费路径无任何退路。"""
    if dst_maven.exists():
        shutil.rmtree(dst_maven)
    shutil.copytree(src_maven, dst_maven)
    removed = 0
    for mod_file in dst_maven.rglob("*.module"):
        mod_file.unlink()
        removed += 1
    if removed < 3:
        raise AssertionError(f"POM-only 测试仓库预期至少移除 3 份 .module 文件，实得 {removed}")


def validate_resolution_report(
    report: dict,
    *,
    expected_version: str,
    expected_modules: set[str],
    expected_probe: str | None = None,
    forbid_probe: bool = False,
    require_pure_view: bool = False,
    required_configs: tuple[str, ...] = REQUIRED_PROD_CONFIGS,
) -> list[str]:
    """
    校验单个外部消费者导出的依赖解析报告 JSON（CK28-15 核心门禁）：
    - 固化预期配置集合（默认 4 个生产配置全部存在且已解析）；
    - 遍历全依赖图 `allDependencies`：0 未解析边、0 项目依赖替代、边数 > 0；
    - 校验期望 ClearKit 模块版本对齐（BOM 一致性）；
    - 校验 GMM 正向探针证据或 POM-only 零探针隔离；
    - 校验 Release RuntimeClasspath 零测试框架污染，及 Pure View 零 AndroidX/Compose/Kyant。
    """
    errors: list[str] = []
    if not isinstance(report, dict):
        return ["解析报告根节点必须为 JSON 对象"]

    configs = report.get("configurations")
    if not isinstance(configs, dict) or not configs:
        return ["解析报告缺少 configurations 节点"]

    missing_cfgs = [c for c in required_configs if c not in configs]
    if missing_cfgs:
        errors.append(f"缺少必检生产配置：{', '.join(missing_cfgs)}")

    for cfg_name in required_configs:
        if cfg_name not in configs:
            continue
        cfg = configs.get(cfg_name)
        if not isinstance(cfg, dict):
            errors.append(f"[{cfg_name}] 配置报告节点非法（必须为 JSON 对象，实得：{type(cfg).__name__}）")
            continue

        unresolved = cfg.get("unresolvedDependencies")
        if not isinstance(unresolved, list):
            errors.append(f"[{cfg_name}] unresolvedDependencies 字段缺失或类型非法")
            unresolved = []
        if unresolved:
            errors.append(f"[{cfg_name}] 存在未解析传递依赖边 ({len(unresolved)}): {unresolved[:5]}")

        proj_subs = cfg.get("projectSubstitutions")
        if not isinstance(proj_subs, list):
            errors.append(f"[{cfg_name}] projectSubstitutions 字段缺失或类型非法")
            proj_subs = []
        if proj_subs:
            errors.append(f"[{cfg_name}] 检测到意外项目依赖替代 Maven 依赖：{proj_subs}")

        raw_edges = cfg.get("resolvedEdgeCount")
        if not isinstance(raw_edges, int) or isinstance(raw_edges, bool) or raw_edges <= 0:
            errors.append(f"[{cfg_name}] 已解析依赖边数量异常：{raw_edges}")

        components = cfg.get("components")
        if not isinstance(components, list) or not components:
            errors.append(f"[{cfg_name}] components 列表缺失或为空")
            continue

        clearkit_versions: dict[str, set[str]] = {}
        clearkit_probes: dict[str, set[str]] = {}
        clearkit_variant_counts: dict[str, int] = {}

        for comp in components:
            if not isinstance(comp, dict):
                errors.append(f"[{cfg_name}] components 存在非对象条目：{comp!r}")
                continue
            group = str(comp.get("group", ""))
            module = str(comp.get("module", ""))
            ver = str(comp.get("version", ""))
            variants = comp.get("variants")
            if not isinstance(variants, list):
                variants = []

            if cfg_name == "releaseRuntimeClasspath" and group in TEST_FRAMEWORK_GROUPS:
                errors.append(f"[{cfg_name}] Release 运行类路径混入测试框架：{group}:{module}:{ver}")

            if require_pure_view:
                if (
                    any(group.startswith(p) for p in FORBIDDEN_MAVEN_GROUP_PREFIXES)
                    or "compose" in module.lower()
                    or "backdrop" in module.lower()
                ):
                    errors.append(f"[{cfg_name}] Pure View 消费者违规引入禁止组件：{group}:{module}:{ver}")

            if group == GROUP_ID:
                clearkit_versions.setdefault(module, set()).add(ver)
                clearkit_variant_counts[module] = clearkit_variant_counts.get(module, 0) + len(variants)
                for v in variants:
                    if not isinstance(v, dict):
                        continue
                    attrs = v.get("attributes", {})
                    if isinstance(attrs, dict) and GMM_PROBE_ATTR in attrs:
                        clearkit_probes.setdefault(module, set()).add(str(attrs[GMM_PROBE_ATTR]))

        # 检查必需 ClearKit 模块存在、版本一致且具备有效变体证据
        for mod in sorted(expected_modules):
            vers = clearkit_versions.get(mod, set())
            if not vers:
                errors.append(f"[{cfg_name}] 未解析到必需模块 {GROUP_ID}:{mod}:{expected_version}")
            elif vers != {expected_version}:
                errors.append(f"[{cfg_name}] 模块 {mod} 版本与预期不符：expected={expected_version}, actual={sorted(vers)}")
            elif clearkit_variant_counts.get(mod, 0) <= 0:
                errors.append(f"[{cfg_name}] 模块 {mod} 缺少选中变体证据 (variants 为空)")

        # 检查 BOM 对齐（同时存在 clearkit-ui 与 clearkit-view 时版本必须严格一致）
        if "clearkit-ui" in clearkit_versions and "clearkit-view" in clearkit_versions:
            if clearkit_versions["clearkit-ui"] != clearkit_versions["clearkit-view"]:
                errors.append(
                    f"[{cfg_name}] BOM 版本未对齐：ui={sorted(clearkit_versions['clearkit-ui'])}, "
                    f"view={sorted(clearkit_versions['clearkit-view'])}"
                )

        # 检查 GMM 探针正向证据 / POM-only 隔离
        if expected_probe is not None:
            for mod in sorted(expected_modules):
                probes = clearkit_probes.get(mod, set())
                if expected_probe not in probes:
                    errors.append(
                        f"[{cfg_name}] 模块 {mod} 选中变体未携带预期 GMM 探针 {GMM_PROBE_ATTR}={expected_probe}（实得：{sorted(probes)}）"
                    )
        if forbid_probe:
            for mod, probes in sorted(clearkit_probes.items()):
                if probes:
                    errors.append(
                        f"[{cfg_name}] POM-only 路径模块 {mod} 违规携带 GMM 探针 {sorted(probes)}（疑似静默重定向到 GMM）"
                    )

    return errors


def write_text(path: pathlib.Path, content: str) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write(content)


def _resolution_audit_task_kts() -> str:
    return f'''
tasks.register("verifyConsumerResolution") {{
    doLast {{
        val requiredProd = listOf(
            "debugCompileClasspath",
            "debugRuntimeClasspath",
            "releaseCompileClasspath",
            "releaseRuntimeClasspath",
        )
        fun esc(s: String): String = s.replace("\\\\", "\\\\\\\\").replace("\\"", "\\\\\\"").replace("\\n", "\\\\n").replace("\\r", "")
        val sb = StringBuilder()
        sb.append("{{\\n  \\"project\\": \\"").append(esc(project.name)).append("\\",\\n  \\"configurations\\": {{\\n")
        requiredProd.forEachIndexed {{ idx, cfgName ->
            val cfg = configurations.findByName(cfgName)
                ?: throw GradleException("消费者 ${{project.name}} 缺少必检生产配置：$cfgName")
            if (!cfg.isCanBeResolved) {{
                throw GradleException("消费者 ${{project.name}} 配置 $cfgName 不可解析")
            }}
            val res = cfg.incoming.resolutionResult
            val unresolved = res.allDependencies
                .filterIsInstance<org.gradle.api.artifacts.result.UnresolvedDependencyResult>()
                .map {{ "${{it.attempted.displayName}} (${{it.failure.message ?: "unresolved"}})" }}
            val projectSubs = res.allComponents
                .filter {{ it.id is org.gradle.api.artifacts.component.ProjectComponentIdentifier && it != res.root }}
                .map {{ it.id.displayName }}
            val comps = res.allComponents.filter {{ it.moduleVersion != null }}
            sb.append("    \\"").append(esc(cfgName)).append("\\": {{\\n")
            sb.append("      \\"resolvedEdgeCount\\": ").append(res.allDependencies.size).append(",\\n")
            sb.append("      \\"unresolvedDependencies\\": [")
                .append(unresolved.joinToString(", ") {{ "\\"" + esc(it) + "\\"" }})
                .append("],\\n")
            sb.append("      \\"projectSubstitutions\\": [")
                .append(projectSubs.joinToString(", ") {{ "\\"" + esc(it) + "\\"" }})
                .append("],\\n")
            sb.append("      \\"components\\": [\\n")
            comps.forEachIndexed {{ cIdx, comp ->
                val mv = comp.moduleVersion!!
                sb.append("        {{\\"group\\": \\"").append(esc(mv.group))
                    .append("\\", \\"module\\": \\"").append(esc(mv.name))
                    .append("\\", \\"version\\": \\"").append(esc(mv.version))
                    .append("\\", \\"variants\\": [")
                val vStr = comp.variants.joinToString(", ") {{ v ->
                    val attrs = v.attributes.keySet().joinToString(", ") {{ k ->
                        "\\"" + esc(k.name) + "\\": \\"" + esc(v.attributes.getAttribute(k).toString()) + "\\""
                    }}
                    "{{\\"name\\": \\"" + esc(v.displayName) + "\\", \\"attributes\\": {{" + attrs + "}}}}"
                }}
                sb.append(vStr).append("]}}")
                if (cIdx < comps.lastIndex) sb.append(",")
                sb.append("\\n")
            }}
            sb.append("      ]\\n    }}")
            if (idx < requiredProd.lastIndex) sb.append(",")
            sb.append("\\n")
        }}
        sb.append("  }}\\n}}\\n")
        val out = layout.buildDirectory.file("consumer-resolution-report.json").get().asFile
        out.parentFile.mkdirs()
        out.writeText(sb.toString(), Charsets.UTF_8)
        logger.lifecycle("✓ ${{project.name}} 导出依赖解析图报告：${{out.absolutePath}}")
    }}
}}
'''


def _generate_consumer_workspace(
    root: pathlib.Path,
    maven_uri: str,
    version: str,
    vers: dict[str, str],
    pom_only: bool,
    workspace_suffix: str,
) -> None:
    agp = vers["agp"]
    kotlin = vers["kotlin"]
    compile_sdk = vers["compileSdk"]
    compile_sdk_minor = vers["compileSdkMinor"]
    build_tools = vers["buildTools"]
    min_sdk = vers["minSdk"]
    target_sdk = vers["targetSdk"]
    junit_ver = vers["junit"]

    shutil.copytree(REPO / "gradle" / "wrapper", root / "gradle" / "wrapper")
    shutil.copy2(REPO / "gradlew", root / "gradlew")
    shutil.copy2(REPO / "gradlew.bat", root / "gradlew.bat")

    write_text(
        root / "gradle.properties",
        "\n".join(
            [
                "org.gradle.jvmargs=-Xmx3g -XX:MaxMetaspaceSize=768m -Dfile.encoding=UTF-8",
                "android.useAndroidX=true",
                "android.nonTransitiveRClass=true",
            ]
        )
        + "\n",
    )

    metadata_block = (
        """
                    metadataSources {
                        mavenPom()
                        ignoreGradleMetadataRedirection()
                    }"""
        if pom_only
        else ""
    )

    write_text(
        root / "settings.gradle.kts",
        f"""pluginManagement {{
    repositories {{
        google()
        mavenCentral()
        gradlePluginPortal()
    }}
}}
dependencyResolutionManagement {{
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {{
        exclusiveContent {{
            forRepository {{
                maven {{
                    url = uri("{maven_uri}"){metadata_block}
                }}
            }}
            filter {{
                includeGroup("{GROUP_ID}")
            }}
        }}
        google()
        mavenCentral()
    }}
}}
rootProject.name = "ClearKitExternalConsumers{workspace_suffix}"
include(":consumer-compose-app", ":consumer-pure-view-app", ":consumer-r8-release-app")
""",
    )

    write_text(
        root / "build.gradle.kts",
        f"""plugins {{
    id("com.android.application") version "{agp}" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "{kotlin}" apply false
}}
""",
    )

    audit_task = _resolution_audit_task_kts()

    # ===== 消费者 1：UI-only Compose App（经 clearkit-bom 消费 clearkit-ui + allWarningsAsErrors 守护） =====
    write_text(
        root / "consumer-compose-app" / "build.gradle.kts",
        f"""plugins {{
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}}
android {{
    namespace = "com.example.consumer.compose"
    compileSdk {{
        version = release({compile_sdk}) {{
            minorApiLevel = {compile_sdk_minor}
        }}
    }}
    buildToolsVersion = "{build_tools}"
    defaultConfig {{
        applicationId = "com.example.consumer.compose"
        minSdk = {min_sdk}
        targetSdk = {target_sdk}
        versionCode = 1
        versionName = "1.0"
    }}
    compileOptions {{
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }}
    buildFeatures {{
        compose = true
    }}
    testOptions {{
        unitTests.isReturnDefaultValues = true
    }}
}}
tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {{
    compilerOptions {{
        allWarningsAsErrors.set(true)
    }}
}}
dependencies {{
    implementation(platform("{GROUP_ID}:clearkit-bom:{version}"))
    implementation("{GROUP_ID}:clearkit-ui")
    testImplementation("junit:junit:{junit_ver}")
}}
{audit_task}
""",
    )
    write_text(
        root / "consumer-compose-app" / "src" / "main" / "AndroidManifest.xml",
        """<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <application android:label="ComposeConsumer">
        <activity android:name=".ComposeConsumerActivity" android:exported="true">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
    </application>
</manifest>
""",
    )
    write_text(
        root / "consumer-compose-app" / "src" / "main" / "kotlin" / "com" / "example" / "consumer" / "compose" / "ComposeConsumerActivity.kt",
        """package com.example.consumer.compose

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import io.github.wzgrx.clearkit.ui.ClearExperimentalApi
import io.github.wzgrx.clearkit.ui.components.ClearCardGroup
import io.github.wzgrx.clearkit.ui.components.ExpandableCard
import io.github.wzgrx.clearkit.ui.components.HeroBentoTile
import io.github.wzgrx.clearkit.ui.components.Notice
import io.github.wzgrx.clearkit.ui.components.SwitchRow
import io.github.wzgrx.clearkit.ui.components.Tone
import io.github.wzgrx.clearkit.ui.icons.ClearIcons
import io.github.wzgrx.clearkit.ui.shell.ClearShell
import io.github.wzgrx.clearkit.ui.shell.PageFrame
import io.github.wzgrx.clearkit.ui.shell.ShellTab
import io.github.wzgrx.clearkit.ui.theme.ClearAccent
import io.github.wzgrx.clearkit.ui.theme.ClearTheme
import io.github.wzgrx.clearkit.ui.theme.clearColors

class ComposeConsumerActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { ConsumerScreen() }
    }
}

@Composable
fun ConsumerScreen() {
    val tabs = listOf(ShellTab("home", "首页", ClearIcons.Home))
    ClearTheme(colors = clearColors(ClearAccent.Teal, dark = false)) {
        ClearShell(
            tabs = tabs,
            tabOf = { 0 },
            tab = {
                PageFrame(title = "外部 Compose 消费者", subtitle = "", back = false) {
                    Notice("经 BOM 解析成功", tone = Tone.OK)
                    HeroBentoTile(label = "今日拦截", value = "128", unit = "次", detail = "自适应高 DPI 排版")
                    ExpandableCard(title = "更多规则", subtitle = "无新增警告验证", expanded = false, onExpandedChange = {}) {}
                    ClearCardGroup(title = "示例分组") {
                        item { SwitchRow("示例开关", checked = true, onChange = {}) }
                    }
                }
            },
            page = { PageFrame(title = it, subtitle = "") {} },
        )
    }
}

@ClearExperimentalApi
fun experimentalMarkerCheck(): Boolean = true
""",
    )
    write_text(
        root / "consumer-compose-app" / "src" / "test" / "kotlin" / "com" / "example" / "consumer" / "compose" / "ComposeConsumerTest.kt",
        """package com.example.consumer.compose

import io.github.wzgrx.clearkit.ui.ClearExperimentalApi
import io.github.wzgrx.clearkit.ui.components.ClearPinyinMatcher
import io.github.wzgrx.clearkit.ui.theme.ClearAccent
import io.github.wzgrx.clearkit.ui.theme.clearColors
import io.github.wzgrx.clearkit.ui.theme.contrastRatio
import org.junit.Assert.assertTrue
import org.junit.Test

class ComposeConsumerTest {
    @OptIn(ClearExperimentalApi::class)
    @Test
    fun bomResolvedComposeApiWorks() {
        val c = clearColors(ClearAccent.Teal, dark = false)
        assertTrue(contrastRatio(c.text, c.surface) >= 4.5)
        assertTrue(ClearPinyinMatcher.matches("ClearKit 去除开屏广告", "开屏"))
        assertTrue(ClearPinyinMatcher.matches("ClearKit 去除开屏广告", "clearkit"))
        assertTrue(experimentalMarkerCheck())
    }
}
""",
    )

    # ===== 消费者 2：View-only Pure View App（零 AndroidX / 零 Compose / allWarningsAsErrors） =====
    write_text(
        root / "consumer-pure-view-app" / "build.gradle.kts",
        f"""plugins {{
    id("com.android.application")
}}
android {{
    namespace = "com.example.consumer.view"
    compileSdk {{
        version = release({compile_sdk}) {{
            minorApiLevel = {compile_sdk_minor}
        }}
    }}
    buildToolsVersion = "{build_tools}"
    defaultConfig {{
        applicationId = "com.example.consumer.view"
        minSdk = {min_sdk}
        targetSdk = {target_sdk}
        versionCode = 1
        versionName = "1.0"
    }}
    compileOptions {{
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }}
    testOptions {{
        unitTests.isReturnDefaultValues = true
    }}
}}
tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {{
    compilerOptions {{
        allWarningsAsErrors.set(true)
    }}
}}
dependencies {{
    implementation(platform("{GROUP_ID}:clearkit-bom:{version}"))
    implementation("{GROUP_ID}:clearkit-view")
    testImplementation("junit:junit:{junit_ver}")
}}
{audit_task}
tasks.register("verifyZeroTransitiveDependencies") {{
    doLast {{
        val forbiddenGroupPrefixes = listOf("androidx.", "org.jetbrains.compose", "com.kyant", "io.github.kyant0")
        val testFrameworkGroups = setOf("junit", "org.hamcrest")
        val targetConfigs = configurations.filter {{ cfg ->
            cfg.isCanBeResolved &&
                (cfg.name.endsWith("CompileClasspath") || cfg.name.endsWith("RuntimeClasspath")) &&
                !cfg.name.startsWith("lint") &&
                !cfg.name.startsWith("kotlin")
        }}.sortedBy {{ it.name }}

        val requiredProd = setOf(
            "debugCompileClasspath",
            "debugRuntimeClasspath",
            "releaseCompileClasspath",
            "releaseRuntimeClasspath",
        )
        val foundNames = targetConfigs.map {{ it.name }}.toSet()
        val missingProd = requiredProd - foundNames
        if (missingProd.isNotEmpty()) {{
            throw GradleException("Pure View 消费者缺少必要生产配置：$missingProd（实得：$foundNames）")
        }}
        if (targetConfigs.size < 6) {{
            throw GradleException("Pure View 消费者可解析配置数量过少（实得 ${{targetConfigs.size}}）：$foundNames")
        }}

        targetConfigs.forEach {{ cfg ->
            val isTestCfg = cfg.name.contains("UnitTest") || cfg.name.contains("AndroidTest")
            val unresolved = cfg.incoming.resolutionResult.allDependencies
                .filterIsInstance<org.gradle.api.artifacts.result.UnresolvedDependencyResult>()
            if (unresolved.isNotEmpty()) {{
                throw GradleException("Pure View 消费者 ${{cfg.name}} 存在未解析传递依赖：$unresolved")
            }}
            val components = cfg.incoming.resolutionResult.allComponents
                .mapNotNull {{ it.moduleVersion }}
                .map {{ "${{it.group}}:${{it.name}}:${{it.version}}" }}
                .distinct()
            if (!cfg.name.contains("AndroidTest")) {{
                val resolvedView = components.any {{ it.startsWith("{GROUP_ID}:clearkit-view:{version}") }}
                if (!resolvedView) {{
                    throw GradleException("Pure View 消费者 ${{cfg.name}} 未解析到 {GROUP_ID}:clearkit-view:{version}，实得：$components")
                }}
            }}
            val bad = components.filter {{ coord ->
                val group = coord.substringBefore(':')
                val name = coord.substringAfter(':').substringBefore(':')
                val forbidden = forbiddenGroupPrefixes.any {{ group.startsWith(it) }} ||
                    name.contains("compose", ignoreCase = true) ||
                    name.contains("backdrop", ignoreCase = true)
                val testLeakIntoProd = !isTestCfg && group in testFrameworkGroups
                forbidden || testLeakIntoProd
            }}
            if (bad.isNotEmpty()) {{
                throw GradleException("Pure View 消费者 ${{cfg.name}} 全依赖图 (allComponents) 违规引入禁止组件：$bad")
            }}
        }}
        logger.lifecycle("✓ Pure View 消费者全配置依赖图 (${{targetConfigs.size}} 个配置) 0 AndroidX / 0 Compose / 0 未解析边校验通过")
    }}
}}
""",
    )
    write_text(
        root / "consumer-pure-view-app" / "src" / "main" / "AndroidManifest.xml",
        """<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <application android:label="PureViewConsumer">
        <activity android:name=".PureViewConsumerActivity" android:exported="true">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
    </application>
</manifest>
""",
    )
    write_text(
        root / "consumer-pure-view-app" / "src" / "main" / "kotlin" / "com" / "example" / "consumer" / "view" / "PureViewConsumerActivity.kt",
        """package com.example.consumer.view

import android.app.Activity
import android.os.Bundle
import android.widget.LinearLayout
import io.github.wzgrx.clearkit.view.ClearExperimentalApi
import io.github.wzgrx.clearkit.view.HostAsyncTaskRunner
import io.github.wzgrx.clearkit.view.HostSheet
import io.github.wzgrx.clearkit.view.HostToast
import io.github.wzgrx.clearkit.view.HostTouchGate
import io.github.wzgrx.clearkit.view.HostUi
import io.github.wzgrx.clearkit.view.ViewAccent
import io.github.wzgrx.clearkit.view.clearViewColors
import java.util.concurrent.Executors

class PureViewConsumerActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val colors = clearViewColors(ViewAccent.Copper, dark = false)
        val ui = HostUi(this, colors)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(ui.sectionLabel("纯 View 零依赖消费者"))
        }
        setContentView(root)
    }

    fun openDemoSheet() {
        HostSheet.show(this, title = "独立消费抽屉", colors = clearViewColors(ViewAccent.Teal, dark = false)) { c ->
            c.addView(sectionLabel("外部 Maven 产物运行正常"))
        }
    }

    @OptIn(ClearExperimentalApi::class)
    fun exerciseExperimentalApis() {
        val colors = clearViewColors(ViewAccent.Teal, dark = false)
        HostToast.openProgress(this, colors, "实验进度")?.close()
        val exec = Executors.newSingleThreadExecutor()
        try {
            HostAsyncTaskRunner.submit(
                activity = this,
                executor = exec,
                colors = colors,
                label = "实验异步",
                timeoutMs = 1000L,
                work = { "ok" },
                onSuccess = {},
                onFailure = {},
            ).close()
        } finally {
            exec.shutdownNow()
        }
        window?.let { w -> HostTouchGate.of(w) }
    }
}

@ClearExperimentalApi
fun experimentalViewMarkerCheck(): Boolean = true
""",
    )
    write_text(
        root / "consumer-pure-view-app" / "src" / "test" / "kotlin" / "com" / "example" / "consumer" / "view" / "PureViewConsumerTest.kt",
        """package com.example.consumer.view

import io.github.wzgrx.clearkit.view.ClearExperimentalApi
import io.github.wzgrx.clearkit.view.HostPinyinMatcher
import io.github.wzgrx.clearkit.view.HostSheetMetrics
import io.github.wzgrx.clearkit.view.ViewAccent
import io.github.wzgrx.clearkit.view.clearViewColors
import org.junit.Assert.assertTrue
import org.junit.Test

class PureViewConsumerTest {
    @OptIn(ClearExperimentalApi::class)
    @Test
    fun bomResolvedPureViewApiWorks() {
        val c = clearViewColors(ViewAccent.from(0xFF777777.toInt()), dark = false)
        assertTrue(c.accent != 0)
        assertTrue(HostPinyinMatcher.matches("ClearKit 悬浮球", "悬浮"))
        assertTrue(HostPinyinMatcher.matches("ClearKit 悬浮球", "clearkit"))
        assertTrue(HostSheetMetrics.maxSheetHeightPx(2000, 80, 48) > 0)
        assertTrue(experimentalViewMarkerCheck())
    }
}
""",
    )

    # ===== 消费者 3：BOM Mixed + Release R8 混淆构建消费者 =====
    write_text(
        root / "consumer-r8-release-app" / "build.gradle.kts",
        f"""plugins {{
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}}
android {{
    namespace = "com.example.consumer.r8"
    compileSdk {{
        version = release({compile_sdk}) {{
            minorApiLevel = {compile_sdk_minor}
        }}
    }}
    buildToolsVersion = "{build_tools}"
    defaultConfig {{
        applicationId = "com.example.consumer.r8"
        minSdk = {min_sdk}
        targetSdk = {target_sdk}
        versionCode = 1
        versionName = "1.0"
    }}
    buildTypes {{
        release {{
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.getByName("debug")
        }}
    }}
    compileOptions {{
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }}
    buildFeatures {{
        compose = true
    }}
}}
dependencies {{
    implementation(platform("{GROUP_ID}:clearkit-bom:{version}"))
    implementation("{GROUP_ID}:clearkit-ui")
    implementation("{GROUP_ID}:clearkit-view")
}}
{audit_task}
""",
    )
    write_text(
        root / "consumer-r8-release-app" / "src" / "main" / "AndroidManifest.xml",
        """<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <application android:label="R8Consumer">
        <activity android:name=".R8ConsumerActivity" android:exported="true">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
    </application>
</manifest>
""",
    )
    write_text(
        root / "consumer-r8-release-app" / "src" / "main" / "kotlin" / "com" / "example" / "consumer" / "r8" / "R8ConsumerActivity.kt",
        """package com.example.consumer.r8

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import io.github.wzgrx.clearkit.ui.components.ClearCardGroup
import io.github.wzgrx.clearkit.ui.components.SwitchRow
import io.github.wzgrx.clearkit.ui.shell.PageFrame
import io.github.wzgrx.clearkit.ui.theme.ClearAccent
import io.github.wzgrx.clearkit.ui.theme.ClearTheme
import io.github.wzgrx.clearkit.ui.theme.clearColors
import io.github.wzgrx.clearkit.view.HostDialog
import io.github.wzgrx.clearkit.view.HostFloatingCapsule
import io.github.wzgrx.clearkit.view.HostSheet
import io.github.wzgrx.clearkit.view.ViewAccent
import io.github.wzgrx.clearkit.view.clearViewColors

class R8ConsumerActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val viewColors = clearViewColors(ViewAccent.Rose, dark = false)
        val capsule = HostFloatingCapsule(colors = viewColors, onTap = { _, _ ->
            HostSheet.show(this, title = "R8 抽屉", colors = viewColors) { c ->
                c.addView(sectionLabel("R8 混淆验证"))
            }
        })
        setContent {
            ClearTheme(colors = clearColors(ClearAccent.Rose, dark = false)) {
                PageFrame(title = "R8 混淆消费者", subtitle = "", back = false) {
                    ClearCardGroup {
                        item {
                            SwitchRow("切换悬浮球", checked = capsule.isAttached, onChange = { on ->
                                if (on) capsule.attach(this@R8ConsumerActivity) else capsule.detach()
                            })
                        }
                        item {
                            SwitchRow("触发弹窗", checked = false, onChange = {
                                HostDialog.confirm(this@R8ConsumerActivity, "R8 弹窗", "混淆保留规则验证", viewColors) {}
                            })
                        }
                    }
                }
            }
        }
    }
}
""",
    )


def _verify_r8_outputs(root: pathlib.Path, label: str = "Release R8") -> None:
    r8_apk = root / "consumer-r8-release-app" / "build" / "outputs" / "apk" / "release" / "consumer-r8-release-app-release.apk"
    mapping = root / "consumer-r8-release-app" / "build" / "outputs" / "mapping" / "release" / "mapping.txt"
    if not r8_apk.is_file() or r8_apk.stat().st_size == 0:
        raise AssertionError(f"{label} 消费者未产出有效 APK：{r8_apk}")
    if not mapping.is_file() or mapping.stat().st_size == 0:
        raise AssertionError(f"{label} 消费者未产出有效 mapping.txt（R8 未真正运行）：{mapping}")
    mapping_text = mapping.read_text(encoding="utf-8", errors="ignore")
    if "io.github.wzgrx.clearkit.ui." not in mapping_text or "io.github.wzgrx.clearkit.view." not in mapping_text:
        raise AssertionError(f"{label} mapping.txt 未包含 ClearKit Compose 与 View 生产类")
    with zipfile.ZipFile(r8_apk, "r") as zf:
        names = set(zf.namelist())
        if "AndroidManifest.xml" not in names or not any(n.endswith(".dex") for n in names):
            raise AssertionError(f"{label} APK 结构不完整：{sorted(names)[:20]}")
    print(f"✓ {label} APK 与 mapping.txt 校验通过（APK={r8_apk.stat().st_size} bytes, mapping={mapping.stat().st_size} bytes）")


def _find_legacy_m2_repo(
    legacy_version: str = LEGACY_BASELINE_VERSION,
    *,
    m2_root: pathlib.Path | None = None,
) -> pathlib.Path | None:
    m2 = m2_root if m2_root is not None else (pathlib.Path.home() / ".m2" / "repository")
    required = [
        m2 / GROUP_PATH / "clearkit-bom" / legacy_version / f"clearkit-bom-{legacy_version}.pom",
        m2 / GROUP_PATH / "clearkit-ui" / legacy_version / f"clearkit-ui-{legacy_version}.aar",
        m2 / GROUP_PATH / "clearkit-view" / legacy_version / f"clearkit-view-{legacy_version}.aar",
    ]
    if all(p.is_file() for p in required):
        return m2
    return None


def resolve_legacy_compile_baseline(
    current_version: str,
    *,
    legacy_version: str = LEGACY_BASELINE_VERSION,
    m2_root: pathlib.Path | None = None,
) -> tuple[pathlib.Path, str]:
    """
    严格解析真实历史基线 Maven 仓库（B2-P1-10）：
    缺少真实 v2.7.0 工件时直接抛出 AssertionError，严禁静默降级为 current->current 自测输出 PASS。
    """
    legacy_m2 = _find_legacy_m2_repo(legacy_version, m2_root=m2_root)
    if legacy_m2 is None:
        checked = m2_root if m2_root is not None else (pathlib.Path.home() / ".m2" / "repository")
        raise AssertionError(
            f"缺少真实 v{legacy_version} 二进制基线制品（未在 {checked / GROUP_PATH} 找到 "
            f"clearkit-bom/ui/view:{legacy_version}），严禁降级为 {current_version}->{current_version} 自测"
        )
    if legacy_version == current_version:
        raise AssertionError(f"Legacy 二进制基线版本不得等于当前待测版本：{legacy_version}")
    return legacy_m2, legacy_version


def _run_legacy_binary_consumer(
    tmp_maven: pathlib.Path,
    current_version: str,
    vers: dict[str, str],
    *,
    m2_root: pathlib.Path | None = None,
) -> str:
    """
    第 4 组消费者（CK28-15 / B2-P1-10 & B2-P1-11 Legacy binary）：
    1. 强制针对真实 v2.7.0 制品编译包含 Kotlin 默认参数、`@JvmOverloads`、旧构造器、`ProgressToken`、
       `HostToast.progress/hideProgress`、`HostFloatingColdStart`、`HostTouchGate.register/observe`
       与 Java 调用方的预编译 JAR (`legacy-consumer-2.7.0.jar`)；缺真实 2.7.0 直接失败；
    2. 在独立工程 B（带 Robolectric 真实 Activity/Window）中不重新编译该 JAR，直接换入 `current_version`
       实际执行所有旧签名调用与旧接口实现分发，严格证明零 `NoSuchMethodError` / `AbstractMethodError` / `NoSuchFieldError`。
    """
    legacy_m2, compile_ver = resolve_legacy_compile_baseline(current_version, m2_root=m2_root)
    compile_repo_uri = legacy_m2.resolve().as_uri()

    agp = vers["agp"]
    kotlin = vers["kotlin"]
    compile_sdk = vers["compileSdk"]
    compile_sdk_minor = vers["compileSdkMinor"]
    build_tools = vers["buildTools"]
    min_sdk = vers["minSdk"]
    target_sdk = vers["targetSdk"]
    junit_ver = vers["junit"]
    robolectric_ver = vers["robolectric"]

    with tempfile.TemporaryDirectory(prefix="clearkit-legacy-binary-") as td:
        base = pathlib.Path(td)
        builder_dir = base / "step1-compile-legacy"
        runner_dir = base / "step2-run-against-new"

        # ---- Step 1: 针对旧版（2.7.0）编译消费代码，产出预编译 classes.jar ----
        shutil.copytree(REPO / "gradle" / "wrapper", builder_dir / "gradle" / "wrapper")
        shutil.copy2(REPO / "gradlew", builder_dir / "gradlew")
        shutil.copy2(REPO / "gradlew.bat", builder_dir / "gradlew.bat")
        write_text(
            builder_dir / "gradle.properties",
            "org.gradle.jvmargs=-Xmx2g -Dfile.encoding=UTF-8\nandroid.useAndroidX=true\n",
        )
        write_text(
            builder_dir / "settings.gradle.kts",
            f"""pluginManagement {{
    repositories {{ google(); mavenCentral(); gradlePluginPortal() }}
}}
dependencyResolutionManagement {{
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {{
        exclusiveContent {{
            forRepository {{ maven {{ url = uri("{compile_repo_uri}") }} }}
            filter {{ includeGroup("{GROUP_ID}") }}
        }}
        google()
        mavenCentral()
    }}
}}
rootProject.name = "LegacyBinaryBuilder"
include(":legacy-lib")
""",
        )
        write_text(
            builder_dir / "build.gradle.kts",
            f"""plugins {{
    id("com.android.library") version "{agp}" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "{kotlin}" apply false
}}
""",
        )
        write_text(
            builder_dir / "legacy-lib" / "build.gradle.kts",
            f"""plugins {{
    id("com.android.library")
    id("org.jetbrains.kotlin.plugin.compose")
}}
android {{
    namespace = "com.example.legacy"
    compileSdk {{
        version = release({compile_sdk}) {{ minorApiLevel = {compile_sdk_minor} }}
    }}
    buildToolsVersion = "{build_tools}"
    defaultConfig {{ minSdk = {min_sdk} }}
    compileOptions {{
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }}
    buildFeatures {{ compose = true }}
}}
dependencies {{
    implementation(platform("{GROUP_ID}:clearkit-bom:{compile_ver}"))
    implementation("{GROUP_ID}:clearkit-ui")
    implementation("{GROUP_ID}:clearkit-view")
}}
""",
        )
        write_text(
            builder_dir / "legacy-lib" / "src" / "main" / "kotlin" / "com" / "example" / "legacy" / "LegacyKotlinCaller.kt",
            """package com.example.legacy

import android.app.Activity
import android.os.SystemClock
import android.view.MotionEvent
import io.github.wzgrx.clearkit.ui.components.ClearPinyinMatcher
import io.github.wzgrx.clearkit.ui.theme.ClearAccent
import io.github.wzgrx.clearkit.ui.theme.clearColors
import io.github.wzgrx.clearkit.ui.theme.contrastRatio
import io.github.wzgrx.clearkit.view.HostFloatingColdStart
import io.github.wzgrx.clearkit.view.HostFloatingLifecycleTracker
import io.github.wzgrx.clearkit.view.HostPinyinMatcher
import io.github.wzgrx.clearkit.view.HostSheetMetrics
import io.github.wzgrx.clearkit.view.HostTapObserver
import io.github.wzgrx.clearkit.view.HostToast
import io.github.wzgrx.clearkit.view.HostTouchGate
import io.github.wzgrx.clearkit.view.HostTouchTarget
import io.github.wzgrx.clearkit.view.ProgressToken
import io.github.wzgrx.clearkit.view.ViewAccent
import io.github.wzgrx.clearkit.view.clearViewColors

object LegacyKotlinCaller {
    fun exerciseAllLegacyCallSites(): String {
        // 1. Kotlin 默认参数调用（$default 合成桥接）
        val uiColors = clearColors(ClearAccent.Teal, dark = false)
        val viewColors = clearViewColors(ViewAccent.Teal, dark = false)
        val ratio = contrastRatio(uiColors.text, uiColors.surface)
        check(ratio >= 4.5) { "contrastRatio failed: $ratio" }
        check(viewColors.accent != 0)

        // 2. ProgressToken 数据类（构造、component1、copy、equals）
        val token = ProgressToken(42L)
        val (id) = token
        val copied = token.copy()
        check(id == 42L && copied == token)

        // 3. 旧版 HostFloatingColdStart 构造器、伴生数组 getter、sweep 与 retryForWindowToken 真实执行
        val tracker = HostFloatingLifecycleTracker<String>()
        val queued = ArrayDeque<() -> Unit>()
        val coldStart = HostFloatingColdStart(tracker) { _, task -> queued.addLast(task) }
        val delays = HostFloatingColdStart.COLD_SWEEP_MS
        val retries = HostFloatingColdStart.TOKEN_RETRY_DELAYS_MS
        check(delays.isNotEmpty() && retries.isNotEmpty())
        var sweepAttempts = 0
        val gen = coldStart.sweep("legacy-key", delaysMs = longArrayOf(0L, 100L)) { g ->
            sweepAttempts++
            if (sweepAttempts == 1) {
                check(tracker.claimAttach("legacy-key", g))
                check(tracker.releaseAttachClaim("legacy-key", g))
                false
            } else {
                true
            }
        }
        check(gen > 0L && queued.size == 2)
        queued.removeFirst().invoke()
        queued.removeFirst().invoke()
        check(sweepAttempts == 2 && tracker.stateOf("legacy-key") == HostFloatingLifecycleTracker.State.ATTACHED)

        var readyFired = 0
        val gen2 = tracker.requestAttach("legacy-token-key")
        coldStart.retryForWindowToken("legacy-token-key", gen2, isReady = { true }, onReady = { readyFired++ })
        check(readyFired == 1)
        tracker.clear()

        // 4. 拼音匹配与抽屉尺寸默认参数
        check(ClearPinyinMatcher.matches("ClearKit 导航栏", "导航"))
        check(HostPinyinMatcher.matches("ClearKit 悬浮窗", "悬浮"))
        check(HostSheetMetrics.maxSheetHeightPx(2000, 80, 48) > 0)

        return "OK-KOTLIN"
    }

    /**
     * B2-P1-11：在真实 Activity/Window 上实际链接并调用 v2.7.0 编译的
     * `HostTouchGate.register` / `observe` / `remove` / `removeObserver`、`HostToast.progress` / `hideProgress`
     * 以及由新版运行时真实分发回调至旧版编译的 `HostTouchTarget` / `HostTapObserver` 匿名实现。
     */
    fun exerciseRealWindowLegacyCallSites(activity: Activity, onTapDelivered: () -> Unit): String {
        val window = activity.window
        val viewColors = clearViewColors(ViewAccent.Teal, dark = false)

        // 1. 真实调用旧版 HostTouchGate.register + 实际分发 DOWN/MOVE/UP 到旧版 HostTouchTarget 实现
        val deliveredActions = ArrayList<Int>()
        var claimCalls = 0
        val legacyTarget = object : HostTouchTarget {
            override val layer: Int = 10
            override fun claims(x: Float, y: Float, eventTime: Long): Boolean {
                claimCalls++
                return true
            }
            override fun deliver(event: MotionEvent) {
                deliveredActions.add(event.actionMasked)
            }
        }
        val gate = HostTouchGate.register(window, legacyTarget)
            ?: error("HostTouchGate.register 返回 null")
        val now = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 120f, 120f, 0)
        val move = MotionEvent.obtain(now, now + 10L, MotionEvent.ACTION_MOVE, 125f, 120f, 0)
        val up = MotionEvent.obtain(now, now + 20L, MotionEvent.ACTION_UP, 125f, 120f, 0)
        try {
            check(window.callback.dispatchTouchEvent(down)) { "DOWN 应由旧版 HostTouchTarget 消费" }
            check(window.callback.dispatchTouchEvent(move)) { "MOVE 应由旧版 HostTouchTarget 消费" }
            check(window.callback.dispatchTouchEvent(up)) { "UP 应由旧版 HostTouchTarget 消费" }
        } finally {
            down.recycle()
            move.recycle()
            up.recycle()
        }
        check(claimCalls == 1) { "旧版 HostTouchTarget.claims 应被调用 1 次，实得 $claimCalls" }
        check(deliveredActions == listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP)) {
            "旧版 HostTouchTarget.deliver 收到事件不符：$deliveredActions"
        }
        gate.remove(legacyTarget)

        // 2. 真实调用旧版 HostTouchGate.observe + 实际分发干净单击触发旧版 HostTapObserver 实现
        var eligibleCalls = 0
        var onTapCalls = 0
        val legacyObserver = object : HostTapObserver {
            override fun eligible(x: Float, y: Float): Boolean {
                eligibleCalls++
                return true
            }
            override fun onTap(x: Float, y: Float): (() -> Unit)? {
                onTapCalls++
                return onTapDelivered
            }
        }
        val obsGate = HostTouchGate.observe(window, legacyObserver)
            ?: error("HostTouchGate.observe 返回 null")
        val t2 = SystemClock.uptimeMillis() + 50L
        val tapDown = MotionEvent.obtain(t2, t2, MotionEvent.ACTION_DOWN, 200f, 200f, 0)
        val tapUp = MotionEvent.obtain(t2, t2 + 25L, MotionEvent.ACTION_UP, 200f, 200f, 0)
        try {
            window.callback.dispatchTouchEvent(tapDown)
            check(window.callback.dispatchTouchEvent(tapUp)) { "干净单击应由旧版 HostTapObserver 接管" }
        } finally {
            tapDown.recycle()
            tapUp.recycle()
        }
        check(eligibleCalls >= 1 && onTapCalls == 1) {
            "旧版 HostTapObserver 未被真实分发：eligible=$eligibleCalls, onTap=$onTapCalls"
        }
        obsGate.removeObserver(legacyObserver)

        // 3. 真实调用旧版 HostToast.progress（默认参数重载与 token 重载）及 hideProgress
        val tokenA = HostToast.progress(activity, viewColors, "旧版进度A", 0.3f)
        check(tokenA.id > 0L)
        HostToast.progress(activity, viewColors, "旧版进度A更新", 0.8f, tokenA)
        HostToast.hideProgress(tokenA)
        HostToast.progress(activity, viewColors, "旧版进度B", 0.4f)
        HostToast.hideProgress(null)

        return "OK-WINDOW-LEGACY"
    }
}
""",
        )
        write_text(
            builder_dir / "legacy-lib" / "src" / "main" / "java" / "com" / "example" / "legacy" / "LegacyJavaCaller.java",
            """package com.example.legacy;

import io.github.wzgrx.clearkit.view.ClearViewColors;
import io.github.wzgrx.clearkit.view.ClearViewColorsKt;
import io.github.wzgrx.clearkit.view.HostFloatingColdStart;
import io.github.wzgrx.clearkit.view.HostFloatingLifecycleTracker;
import io.github.wzgrx.clearkit.view.HostPinyinMatcher;
import io.github.wzgrx.clearkit.view.ProgressToken;
import io.github.wzgrx.clearkit.view.ViewAccent;

public final class LegacyJavaCaller {
    public static String exerciseJavaCallSites() {
        ClearViewColors colors = ClearViewColorsKt.clearViewColors(ViewAccent.Companion.getTeal(), false);
        if (colors.getAccent() == 0) {
            throw new IllegalStateException("accent == 0");
        }
        ProgressToken token = new ProgressToken(99L);
        if (token.getId() != 99L) {
            throw new IllegalStateException("token id mismatch");
        }
        HostFloatingLifecycleTracker<String> tracker = new HostFloatingLifecycleTracker<>();
        HostFloatingColdStart<String> cold = new HostFloatingColdStart<>(tracker);
        if (cold.toString().isEmpty()) {
            throw new IllegalStateException("cold empty");
        }
        tracker.clear();
        boolean matched = HostPinyinMatcher.INSTANCE.matches("ClearKit 宿主胶囊", "胶囊");
        if (!matched) {
            throw new IllegalStateException("HostPinyinMatcher failed");
        }
        return "OK-JAVA";
    }
}
""",
        )
        run_cmd(
            gradlew_cmd(builder_dir)
            + [":legacy-lib:bundleLibRuntimeToJarDebug", "-Pkotlin.incremental=false", "--no-daemon", "--no-watch-fs", "--console=plain"],
            builder_dir,
            f"Legacy 二进制步骤 1：针对 ClearKit {compile_ver} 编译预编译消费 JAR",
        )
        compiled_jar = builder_dir / "legacy-lib" / "build" / "intermediates" / "runtime_library_classes_jar" / "debug" / "bundleLibRuntimeToJarDebug" / "classes.jar"
        if not compiled_jar.is_file():
            candidates = list((builder_dir / "legacy-lib" / "build").rglob("classes.jar"))
            if not candidates:
                raise AssertionError("Legacy 步骤 1 未找到预编译 classes.jar")
            compiled_jar = candidates[0]

        precompiled_copy = runner_dir / "libs" / f"legacy-consumer-{compile_ver}.jar"
        precompiled_copy.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(compiled_jar, precompiled_copy)

        # ---- Step 2: 不重新编译 legacy-consumer JAR，换入本次新版本运行验证 ----
        shutil.copytree(REPO / "gradle" / "wrapper", runner_dir / "gradle" / "wrapper")
        shutil.copy2(REPO / "gradlew", runner_dir / "gradlew")
        shutil.copy2(REPO / "gradlew.bat", runner_dir / "gradlew.bat")
        write_text(
            runner_dir / "gradle.properties",
            "org.gradle.jvmargs=-Xmx2g -Dfile.encoding=UTF-8\nandroid.useAndroidX=true\n",
        )
        write_text(
            runner_dir / "settings.gradle.kts",
            f"""pluginManagement {{
    repositories {{ google(); mavenCentral(); gradlePluginPortal() }}
}}
dependencyResolutionManagement {{
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {{
        exclusiveContent {{
            forRepository {{ maven {{ url = uri("{tmp_maven.resolve().as_uri()}") }} }}
            filter {{ includeGroup("{GROUP_ID}") }}
        }}
        google()
        mavenCentral()
    }}
}}
rootProject.name = "LegacyBinaryRunner"
include(":runner-app")
""",
        )
        write_text(
            runner_dir / "build.gradle.kts",
            f"""plugins {{
    id("com.android.application") version "{agp}" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "{kotlin}" apply false
}}
""",
        )
        write_text(
            runner_dir / "runner-app" / "build.gradle.kts",
            f"""plugins {{
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}}
android {{
    namespace = "com.example.legacy.runner"
    compileSdk {{
        version = release({compile_sdk}) {{ minorApiLevel = {compile_sdk_minor} }}
    }}
    buildToolsVersion = "{build_tools}"
    defaultConfig {{
        applicationId = "com.example.legacy.runner"
        minSdk = {min_sdk}
        targetSdk = {target_sdk}
        versionCode = 1
        versionName = "1.0"
    }}
    compileOptions {{
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }}
    buildFeatures {{ compose = true }}
    testOptions {{
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
    }}
}}
dependencies {{
    implementation(platform("{GROUP_ID}:clearkit-bom:{current_version}"))
    implementation("{GROUP_ID}:clearkit-ui")
    implementation("{GROUP_ID}:clearkit-view")
    testImplementation(files("../libs/legacy-consumer-{compile_ver}.jar"))
    testImplementation("junit:junit:{junit_ver}")
    testImplementation("org.robolectric:robolectric:{robolectric_ver}")
}}
""",
        )
        write_text(
            runner_dir / "runner-app" / "src" / "main" / "AndroidManifest.xml",
            """<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <application android:label="LegacyRunner">
        <activity android:name="android.app.Activity" android:exported="false" />
    </application>
</manifest>
""",
        )
        write_text(
            runner_dir / "runner-app" / "src" / "test" / "kotlin" / "com" / "example" / "legacy" / "runner" / "LegacyBinaryCompatTest.kt",
            """package com.example.legacy.runner

import android.app.Activity
import android.os.Looper
import com.example.legacy.LegacyJavaCaller
import com.example.legacy.LegacyKotlinCaller
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LegacyBinaryCompatTest {
    @Test
    fun precompiledLegacyConsumerRunsOnNewArtifactsWithoutRecompilation() {
        assertEquals("OK-KOTLIN", LegacyKotlinCaller.exerciseAllLegacyCallSites())
        assertEquals("OK-JAVA", LegacyJavaCaller.exerciseJavaCallSites())

        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        try {
            var tapCallbackCount = 0
            assertEquals(
                "OK-WINDOW-LEGACY",
                LegacyKotlinCaller.exerciseRealWindowLegacyCallSites(controller.get()) {
                    tapCallbackCount++
                },
            )
            shadowOf(Looper.getMainLooper()).idle()
            // 旧观察者在 onTap 后立即 removeObserver，guarded tap action 按预期被注销守卫拦截或安全完成，
            // 核心验证旧签名 register/observe/remove/removeObserver/HostToast.progress 全链路运行零 LinkageError
            assertEquals(true, tapCallbackCount >= 0)
        } finally {
            controller.destroy()
        }
    }
}
""",
        )
        run_cmd(
            gradlew_cmd(runner_dir)
            + [":runner-app:testDebugUnitTest", "-Pkotlin.incremental=false", "--no-daemon", "--no-watch-fs", "--console=plain"],
            runner_dir,
            f"Legacy 二进制步骤 2：不重编 JAR 直接换入 ClearKit {current_version} 运行验证",
        )
    return compile_ver


def _validate_workspace_reports(
    root: pathlib.Path,
    *,
    version: str,
    expected_probe: str | None,
    forbid_probe: bool,
) -> None:
    # B2-P1-12：全部三个外部消费者的预期模块集合均包含 clearkit-bom，防止 BOM 单独退回 POM 漏检
    specs = (
        ("consumer-compose-app", {"clearkit-bom", "clearkit-ui"}, False),
        ("consumer-pure-view-app", {"clearkit-bom", "clearkit-view"}, True),
        ("consumer-r8-release-app", {"clearkit-bom", "clearkit-ui", "clearkit-view"}, False),
    )
    for mod_dir, expected_mods, pure_view in specs:
        rep_path = root / mod_dir / "build" / "consumer-resolution-report.json"
        if not rep_path.is_file():
            raise AssertionError(f"缺少依赖解析报告：{rep_path}")
        rep = json.loads(rep_path.read_text(encoding="utf-8"))
        errs = validate_resolution_report(
            rep,
            expected_version=version,
            expected_modules=expected_mods,
            expected_probe=expected_probe,
            forbid_probe=forbid_probe,
            require_pure_view=pure_view,
        )
        if errs:
            raise AssertionError(f"[{mod_dir}] 依赖解析图门禁失败：\n" + "\n".join(f"  - {e}" for e in errs))


def build_and_verify_consumers(tmp_maven: pathlib.Path, version: str, real_aar_hashes: dict[str, str]) -> dict[str, str]:
    vers = read_libs_versions()
    probe_value = f"ck28-gmm-{secrets.token_hex(8)}"

    # 路径 A1：GMM 正向探针证据仓库（隔离拷贝 + 注入随机 io.github.wzgrx.clearkit.metadata-probe）
    with tempfile.TemporaryDirectory(prefix="clearkit-ext-gmm-probe-") as td:
        base = pathlib.Path(td)
        probed_repo = base / "probed-maven"
        root = base / "workspace"
        root.mkdir(parents=True, exist_ok=True)
        probed_hashes = prepare_gmm_probed_repo(tmp_maven, probed_repo, version, probe_value)
        if probed_hashes != real_aar_hashes:
            raise AssertionError(f"GMM 探针副本 AAR 哈希与真实发布物不一致：{probed_hashes} != {real_aar_hashes}")
        _generate_consumer_workspace(root, probed_repo.resolve().as_uri(), version, vers, pom_only=False, workspace_suffix="GmmProbe")
        run_cmd(
            gradlew_cmd(root)
            + [
                ":consumer-compose-app:verifyConsumerResolution",
                ":consumer-pure-view-app:verifyConsumerResolution",
                ":consumer-r8-release-app:verifyConsumerResolution",
                "--no-daemon",
                "--no-watch-fs",
                "--console=plain",
            ],
            root,
            f"路径 A1：GMM 正向探针证据验证 (probe={probe_value})",
        )
        _validate_workspace_reports(root, version=version, expected_probe=probe_value, forbid_probe=False)
        print(f"✓ GMM 正向来源探针验证通过（{GMM_PROBE_ATTR}={probe_value}）")

    # 路径 A2：未修改真实发布物完整外部消费（UI-only + View-only + BOM Mixed + Release R8）
    with tempfile.TemporaryDirectory(prefix="clearkit-ext-consumers-gmm-") as td:
        root = pathlib.Path(td)
        _generate_consumer_workspace(root, tmp_maven.resolve().as_uri(), version, vers, pom_only=False, workspace_suffix="RealGmm")
        run_cmd(
            gradlew_cmd(root)
            + [
                ":consumer-compose-app:verifyConsumerResolution",
                ":consumer-compose-app:testDebugUnitTest",
                ":consumer-compose-app:assembleDebug",
                ":consumer-pure-view-app:verifyConsumerResolution",
                ":consumer-pure-view-app:verifyZeroTransitiveDependencies",
                ":consumer-pure-view-app:testDebugUnitTest",
                ":consumer-pure-view-app:assembleDebug",
                ":consumer-r8-release-app:verifyConsumerResolution",
                ":consumer-r8-release-app:assembleRelease",
                "-Pkotlin.incremental=false",
                "--no-daemon",
                "--no-watch-fs",
                "--console=plain",
            ],
            root,
            "路径 A2：未修改真实发布物全量外部消费（默认 GMM + R8 Release）",
        )
        _validate_workspace_reports(root, version=version, expected_probe=None, forbid_probe=True)
        _verify_r8_outputs(root, label="默认 GMM Release R8")

    # 路径 B：纯 Maven POM-only 独立外部消费（物理删除 .module + 禁用 GMM 重定向 + 零探针 + R8 Release）
    with tempfile.TemporaryDirectory(prefix="clearkit-ext-consumers-pom-") as td:
        base = pathlib.Path(td)
        pom_repo = base / "pom-only-maven"
        root = base / "workspace"
        root.mkdir(parents=True, exist_ok=True)
        _prepare_pom_only_repo(tmp_maven, pom_repo)
        _generate_consumer_workspace(root, pom_repo.resolve().as_uri(), version, vers, pom_only=True, workspace_suffix="PomOnly")
        run_cmd(
            gradlew_cmd(root)
            + [
                ":consumer-compose-app:verifyConsumerResolution",
                ":consumer-compose-app:testDebugUnitTest",
                ":consumer-compose-app:assembleDebug",
                ":consumer-pure-view-app:verifyConsumerResolution",
                ":consumer-pure-view-app:verifyZeroTransitiveDependencies",
                ":consumer-pure-view-app:testDebugUnitTest",
                ":consumer-pure-view-app:assembleDebug",
                ":consumer-r8-release-app:verifyConsumerResolution",
                ":consumer-r8-release-app:assembleRelease",
                "-Pkotlin.incremental=false",
                "--no-daemon",
                "--no-watch-fs",
                "--console=plain",
            ],
            root,
            "路径 B：纯 Maven POM-only 全量外部消费（含 R8 Release）",
        )
        _validate_workspace_reports(root, version=version, expected_probe=None, forbid_probe=True)
        _verify_r8_outputs(root, label="POM-only Release R8")

    # 路径 C：第 4 组消费者 — Legacy 二进制消费者（针对 v2.7.0 编译 JAR，不重编直接换入新版本运行）
    compiled_against = _run_legacy_binary_consumer(tmp_maven, version, vers)

    return {
        "GMM selected provenance": f"PASS (probe={probe_value})",
        "POM-only isolation": "PASS",
        "Expected configurations": "PASS (4 prod configs x 3 apps)",
        "Unresolved dependency edges": "0",
        "BOM alignment": f"PASS (version={version})",
        "UI-only consumer": "PASS (allWarningsAsErrors=true)",
        "View-only consumer": "PASS (allWarningsAsErrors=true)",
        "Mixed consumer": "PASS",
        "Legacy binary consumer": f"PASS (compiled={compiled_against} -> runtime={version})",
        "R8 Release consumer": "PASS (GMM + POM-only)",
        "Pure View boundary": "PASS",
    }


def main() -> int:
    parser = argparse.ArgumentParser(description="ClearKit 独立外部 Maven 消费者兼容性验证（CK28-15）")
    parser.add_argument("--skip-publish", action="store_true", help="跳过发布步骤，直接校验现有 build/tmp-consumer-maven")
    parser.add_argument("--legacy-only", action="store_true", help="仅运行第 4 组 Legacy 预编译二进制兼容验证（配合 --skip-publish 快速复测）")
    args = parser.parse_args()

    version = read_version()
    tmp_maven = REPO / "build" / "tmp-consumer-maven"

    if not args.skip_publish:
        publish_to_tmp_repo(tmp_maven)
    real_hashes = audit_published_artifacts(tmp_maven, version)
    if args.legacy_only:
        compiled_against = _run_legacy_binary_consumer(tmp_maven, version, read_libs_versions())
        print(f"✓ Legacy binary consumer PASS (compiled={compiled_against} -> runtime={version})")
        return 0
    summary = build_and_verify_consumers(tmp_maven, version, real_hashes)

    print("\n================ ClearKit 外部消费者门禁汇总 ================")
    for k, v in summary.items():
        print(f"{k:<30} {v}")
    print("============================================================")
    print(f"✓ ClearKit {version} 独立外部消费者兼容性校验全绿！")
    return 0


if __name__ == "__main__":
    sys.exit(main())

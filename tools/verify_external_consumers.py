#!/usr/bin/env python3
"""
ClearKit 独立外部 Maven 消费者兼容性校验工具（v2.7.0，CK-04）：
1. 将 :clearkit-bom / :clearkit-ui / :clearkit-view 发布至隔离临时仓库 build/tmp-consumer-maven（先清空旧产物防缓存掩盖）；
2. 直接审计已发布 POM、Gradle Module Metadata（强制三份 .module 存在）与 AAR：
   - 核验 clearkit-bom POM 与 .module 完整 GAV（groupId/artifactId/version）约束；
   - 核验 clearkit-ui POM 与 .module 声明预期 Compose / Activity / Kyant 传递依赖；
   - 核验 clearkit-view POM 与 .module 零 AndroidX / 零 Compose / 零 Kyant 依赖；
   - 通过完整 JVM .class 常量池解析扫描 clearkit-view AAR 内 classes.jar 及全部 libs/*.jar，严查 CONSTANT_Class、描述符与注解引用（仅豁免平台 android/R 与 JDK/SDK RecentlyNullable/RecentlyNonNull 桩注解）；
3. 在仓库外独立临时目录分别执行两条完全隔离的外部消费链路（绝不走 includeBuild 或 mavenLocal）：
   - 路径 A（默认 Gradle Module Metadata）：构建并验证 Compose BOM、Pure View 全配置 resolutionResult.allComponents 依赖图、Release R8 混淆 APK + mapping.txt + DEX 结构；
   - 路径 B（纯 Maven POM-only，物理剥离 .module 且启用 metadataSources { mavenPom(); ignoreGradleMetadataRedirection() }）：独立验证纯 POM 消费者的传递解析与 Pure View 零污染边界！
"""
from __future__ import annotations

import argparse
import io
import json
import os
import pathlib
import re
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

FORBIDDEN_MAVEN_GROUP_PREFIXES = (
    "androidx.",
    "com.kyant",
    "io.github.kyant0",
    "org.jetbrains.compose",
)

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


def gradlew_cmd(project_dir: pathlib.Path) -> list[str]:
    if os.name == "nt":
        return [str(project_dir / "gradlew.bat")]
    return ["bash", str(project_dir / "gradlew")]


def run_cmd(cmd: list[str], cwd: pathlib.Path, label: str) -> None:
    print(f"==> [{label}] {' '.join(cmd)}")
    proc = subprocess.run(cmd, cwd=str(cwd), check=False)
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
    # 仅允许平台 android/R 与 android/R$*，禁止模块或任意外部 R / R$*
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
    """
    严格按 JVMS §4.4 解析单个 `.class` 字节码的常量池：
    返回 `(class_internal_names, descriptor_utf8s, all_utf8s)`。
    """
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
        if tag == 1:  # CONSTANT_Utf8
            (length,) = struct.unpack_from(">H", class_bytes, offset)
            offset += 2
            raw_utf8 = class_bytes[offset : offset + length]
            offset += length
            utf8_map[idx] = raw_utf8.decode("utf-8", errors="replace")
            idx += 1
        elif tag in (3, 4):  # Integer, Float
            offset += 4
            idx += 1
        elif tag in (5, 6):  # Long, Double (occupies 2 constant pool slots)
            offset += 8
            idx += 2
        elif tag == 7:  # CONSTANT_Class
            (name_idx,) = struct.unpack_from(">H", class_bytes, offset)
            offset += 2
            class_name_indices.append(name_idx)
            idx += 1
        elif tag in (8, 19, 20):  # String, Module, Package
            offset += 2
            idx += 1
        elif tag in (9, 10, 11, 17, 18):  # Fieldref, Methodref, InterfaceMethodref, Dynamic, InvokeDynamic
            offset += 4
            idx += 1
        elif tag == 12:  # CONSTANT_NameAndType
            _name_idx, desc_idx = struct.unpack_from(">HH", class_bytes, offset)
            offset += 4
            descriptor_indices.append(desc_idx)
            idx += 1
        elif tag == 15:  # CONSTANT_MethodHandle
            offset += 3
            idx += 1
        elif tag == 16:  # CONSTANT_MethodType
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
    """解析 POM 的 dependencyManagement 与 dependencies，返回 `(managed_gavs, deps_gavs_scope)`。"""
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


def audit_published_artifacts(tmp_maven: pathlib.Path, version: str) -> None:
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

    # 强制校验全部预期制品及三份 .module 文件存在且非空（严禁静默跳过）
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

    # 1. 校验 BOM POM 与 .module 均按完整 GAV 约束 clearkit-ui 与 clearkit-view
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

    # 2. 校验 clearkit-ui POM 与 .module 完整声明核心传递依赖（保障纯 POM 消费者可完整解析）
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
    # 对未受 compose-bom 托管的依赖断言必须显式带非空 version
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

    # 3. 校验 clearkit-view POM 与 .module 零 AndroidX / 零 Compose / 零 Kyant 依赖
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

    # 4. 深度审计 clearkit-view AAR（res/ + R.txt + classes.jar + libs/*.jar 常量池）
    audit_view_aar(view_aar)

    print(f"✓ 隔离仓库 POM / .module / BOM GAV 与 clearkit-view 常量池三零边界审计通过（version={version}）")


def write_text(path: pathlib.Path, content: str) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write(content)


def _prepare_pom_only_repo(src_maven: pathlib.Path, dst_maven: pathlib.Path) -> None:
    """复制临时 Maven 仓库并物理移除所有 ClearKit `.module` 文件，确保纯 POM 消费路径无任何退路。"""
    shutil.copytree(src_maven, dst_maven)
    removed = 0
    for mod_file in dst_maven.rglob("*.module"):
        mod_file.unlink()
        removed += 1
    if removed < 3:
        raise AssertionError(f"POM-only 测试仓库预期至少移除 3 份 .module 文件，实得 {removed}")


def _generate_consumer_workspace(
    root: pathlib.Path,
    maven_uri: str,
    version: str,
    vers: dict[str, str],
    pom_only: bool,
) -> None:
    agp = vers["agp"]
    kotlin = vers["kotlin"]
    compile_sdk = vers["compileSdk"]
    compile_sdk_minor = vers["compileSdkMinor"]
    build_tools = vers["buildTools"]
    min_sdk = vers["minSdk"]
    target_sdk = vers["targetSdk"]
    junit_ver = vers["junit"]

    # 复用 ClearKit 的 gradle wrapper（离线免重新下载 wrapper）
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
rootProject.name = "ClearKitExternalConsumers{'PomOnly' if pom_only else ''}"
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

    # ===== 消费者 1：Compose App（经 clearkit-bom 消费 clearkit-ui） =====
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
dependencies {{
    implementation(platform("{GROUP_ID}:clearkit-bom:{version}"))
    implementation("{GROUP_ID}:clearkit-ui")
    testImplementation("junit:junit:{junit_ver}")
}}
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

    # ===== 消费者 2：Pure View App（仅消费 clearkit-view，强制扫描全部可解析配置全依赖图） =====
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
dependencies {{
    implementation(platform("{GROUP_ID}:clearkit-bom:{version}"))
    implementation("{GROUP_ID}:clearkit-view")
    testImplementation("junit:junit:{junit_ver}")
}}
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
            throw GradleException("Pure View 消费者可解析配置数量过少（需覆盖生产+测试全变体，实得 ${{targetConfigs.size}}）：$foundNames")
        }}

        targetConfigs.forEach {{ cfg ->
            val isTestCfg = cfg.name.contains("UnitTest") || cfg.name.contains("AndroidTest")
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
        logger.lifecycle("✓ Pure View 消费者全配置依赖图 (${{targetConfigs.size}} 个配置: ${{targetConfigs.map {{ it.name }}}}) 0 AndroidX / 0 Compose 校验通过")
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
import io.github.wzgrx.clearkit.view.HostSheet
import io.github.wzgrx.clearkit.view.HostUi
import io.github.wzgrx.clearkit.view.ViewAccent
import io.github.wzgrx.clearkit.view.clearViewColors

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

    # ===== 消费者 3：Release R8 混淆构建消费者（同时消费 clearkit-ui + clearkit-view，开启 minify + shrink） =====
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


def _verify_r8_outputs(root: pathlib.Path) -> None:
    r8_apk = root / "consumer-r8-release-app" / "build" / "outputs" / "apk" / "release" / "consumer-r8-release-app-release.apk"
    mapping = root / "consumer-r8-release-app" / "build" / "outputs" / "mapping" / "release" / "mapping.txt"
    if not r8_apk.is_file() or r8_apk.stat().st_size == 0:
        raise AssertionError(f"Release R8 消费者未产出有效 APK：{r8_apk}")
    if not mapping.is_file() or mapping.stat().st_size == 0:
        raise AssertionError(f"Release R8 消费者未产出有效 mapping.txt（R8 未真正运行）：{mapping}")
    mapping_text = mapping.read_text(encoding="utf-8", errors="ignore")
    if "io.github.wzgrx.clearkit.ui." not in mapping_text or "io.github.wzgrx.clearkit.view." not in mapping_text:
        raise AssertionError("R8 mapping.txt 未包含 ClearKit Compose 与 View 生产类，疑似生产调用链被裁剪或未参与混淆")
    with zipfile.ZipFile(r8_apk, "r") as zf:
        names = set(zf.namelist())
        if "AndroidManifest.xml" not in names or not any(n.endswith(".dex") for n in names):
            raise AssertionError(f"Release R8 APK 结构不完整：{sorted(names)[:20]}")
    print(f"✓ Release R8 APK 与 mapping.txt 校验通过（APK={r8_apk.stat().st_size} bytes, mapping={mapping.stat().st_size} bytes）")


def build_and_verify_consumers(tmp_maven: pathlib.Path, version: str) -> None:
    vers = read_libs_versions()

    # 路径 A：默认 Gradle Module Metadata 全量外部消费（Compose BOM + Pure View 全图 + Release R8）
    with tempfile.TemporaryDirectory(prefix="clearkit-ext-consumers-gmm-") as td:
        root = pathlib.Path(td)
        _generate_consumer_workspace(root, tmp_maven.resolve().as_uri(), version, vers, pom_only=False)
        cmd = gradlew_cmd(root) + [
            ":consumer-compose-app:testDebugUnitTest",
            ":consumer-compose-app:assembleDebug",
            ":consumer-pure-view-app:verifyZeroTransitiveDependencies",
            ":consumer-pure-view-app:testDebugUnitTest",
            ":consumer-pure-view-app:assembleDebug",
            ":consumer-r8-release-app:assembleRelease",
            "-Pkotlin.incremental=false",
            "--no-daemon",
            "--console=plain",
        ]
        run_cmd(cmd, root, "构建并验证独立外部消费者（默认 Gradle Module Metadata）")
        _verify_r8_outputs(root)

    # 路径 B：纯 Maven POM-only 独立外部消费（物理删除 .module + 禁用 Gradle Module Metadata 重定向）
    with tempfile.TemporaryDirectory(prefix="clearkit-ext-consumers-pom-") as td:
        base = pathlib.Path(td)
        pom_repo = base / "pom-only-maven"
        root = base / "workspace"
        root.mkdir(parents=True, exist_ok=True)
        _prepare_pom_only_repo(tmp_maven, pom_repo)
        _generate_consumer_workspace(root, pom_repo.resolve().as_uri(), version, vers, pom_only=True)
        cmd = gradlew_cmd(root) + [
            ":consumer-compose-app:testDebugUnitTest",
            ":consumer-compose-app:assembleDebug",
            ":consumer-pure-view-app:verifyZeroTransitiveDependencies",
            ":consumer-pure-view-app:testDebugUnitTest",
            ":consumer-pure-view-app:assembleDebug",
            "-Pkotlin.incremental=false",
            "--no-daemon",
            "--console=plain",
        ]
        run_cmd(cmd, root, "构建并验证独立外部消费者（纯 Maven POM-only）")
        print("✓ 纯 Maven POM-only 外部消费路径（Compose BOM + Pure View 全配置零污染）验证通过")


def main() -> int:
    parser = argparse.ArgumentParser(description="ClearKit 独立外部 Maven 消费者兼容性验证（CK-04）")
    parser.add_argument("--skip-publish", action="store_true", help="跳过发布步骤，直接校验现有 build/tmp-consumer-maven")
    args = parser.parse_args()

    version = read_version()
    tmp_maven = REPO / "build" / "tmp-consumer-maven"

    if not args.skip_publish:
        publish_to_tmp_repo(tmp_maven)
    audit_published_artifacts(tmp_maven, version)
    build_and_verify_consumers(tmp_maven, version)
    print(f"✓ ClearKit {version} 独立外部消费者兼容性校验全绿（默认元数据 + POM-only 双路径）！")
    return 0


if __name__ == "__main__":
    sys.exit(main())

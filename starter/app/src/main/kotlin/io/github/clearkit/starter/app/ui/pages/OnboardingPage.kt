package io.github.clearkit.starter.app.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.clearkit.starter.app.ModuleApp
import io.github.clearkit.starter.app.data.ModuleService
import io.github.clearkit.starter.model.settings.BoolSetting
import io.github.clearkit.starter.model.settings.FeatureCatalog
import io.github.clearkit.starter.model.settings.Setting
import io.github.clearkit.starter.model.settings.Settings
import io.github.wzgrx.clearkit.ui.components.HueTile
import io.github.wzgrx.clearkit.ui.components.Notice
import io.github.wzgrx.clearkit.ui.components.PillButton
import io.github.wzgrx.clearkit.ui.components.PillStyle
import io.github.wzgrx.clearkit.ui.components.Text
import io.github.wzgrx.clearkit.ui.components.Tone
import io.github.wzgrx.clearkit.ui.icons.ClearIcons
import io.github.wzgrx.clearkit.ui.shell.LocalNavigator
import io.github.wzgrx.clearkit.ui.theme.Clear
import io.github.wzgrx.clearkit.ui.theme.ClearHue
import io.github.wzgrx.clearkit.ui.theme.PageGutter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 第一次打开要不要引导：没看过、也几乎没改过设置（从旧版升级上来的不打扰）。 */
fun needsOnboarding(): Boolean {
    val app = ModuleApp.instance
    if (app.settings[Settings.Module.onboarded]) return false
    return app.settings.stored().keys.count { !it.startsWith("module.") } < 3
}

private val FeatureCatalogGroups by lazy { FeatureCatalog.pages.map { it.group }.toSet() }

private val STARTS: List<Triple<String, String, Map<Setting<*>, Any>>> by lazy {
    val off = Settings.groups.filter { FeatureCatalogGroups.contains(it) }.flatMap { it.all }.filterIsInstance<BoolSetting>().associate<BoolSetting, Setting<*>, Any> { it to false }
    listOf(
        Triple("推荐", "用默认设置：去广告类开着，其它关着", emptyMap()),
        Triple("全部关闭", "自己一项一项开", off),
    )
}

/** 首次打开：三步检查 + 选一个起点方案（全 G² 连续曲率，完整单选组无障碍语义，备份落盘在 IO 线程并有错必报）。 */
@Composable
fun OnboardingPage() {
    val app = ModuleApp.instance
    val nav = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val c = Clear.colors
    val s = Clear.shapes
    val module by collect(ModuleService.state)
    val hosts by collect(app.hostAdapter.statuses)
    val reports by collect(app.status.all)
    var pick by rememberSaveable { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val active = module as? ModuleService.State.Active
    val installed = hosts.values.filter { it.installed }

    fun finish(apply: Boolean) {
        if (busy) return
        val values = if (apply) STARTS[pick].third else emptyMap()
        if (values.isEmpty()) {
            app.settings.set(Settings.Module.onboarded, true)
            nav.back()
            return
        }
        busy = true
        errorMessage = null
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    app.configHistory.save(app.settings.stored(), "首次引导前")
                    app.journal.paused {
                        app.settings.setAll(*values.map { it.key to it.value }.toTypedArray())
                    }
                    app.settings.set(Settings.Module.onboarded, true)
                }
                nav.back()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errorMessage = "应用起点方案前备份失败：${e.message ?: e.javaClass.simpleName}；当前设置未改动，请重试"
            } finally {
                busy = false
            }
        }
    }

    Column(Modifier.fillMaxSize().background(c.ground).statusBarsPadding()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = PageGutter + 4.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(Modifier.size(56.dp).clip(s.small).background(c.accent), contentAlignment = Alignment.Center) {
                Icon(ClearIcons.Shield, contentDescription = null, tint = c.onAccent, modifier = Modifier.size(30.dp))
            }
            Text("欢迎使用【模块】", style = Clear.type.pageTitle, color = c.text)
            Text("三步准备好。设置都存在本机，不登录、不上传。", style = Clear.type.body, color = c.textSecondary)
            errorMessage?.let { Notice(it, Tone.DANGER) }
            Column(Modifier.fillMaxWidth().clip(s.card).background(c.surface).padding(horizontal = 16.dp, vertical = 6.dp)) {
                val patched = active == null && patchedRecently(reports.values)
                Step(
                    1, "在 LSPosed 里启用模块并勾选【宿主】",
                    when {
                        patched -> "免根权限模式：【宿主】已用 LSPatch / NPatch 加载模块"
                        active == null -> "还没检测到模块服务；免根权限修补的【宿主】打开一次也行"
                        active.scope.isEmpty() -> "已启用，但还没勾选【宿主】"
                        else -> "已检测到 · 作用域 ${active.scope.size} 个"
                    },
                    if (patched || active != null && active.scope.isNotEmpty()) 2 else if (module is ModuleService.State.Connecting) 1 else 0,
                )
                val ready = installed.filter { it.ready }
                Step(
                    2, "打开一次【宿主】",
                    when {
                        installed.isEmpty() -> "没找到【宿主】，先装好【宿主】"
                        reports.isNotEmpty() -> "已连上 · " + ready.joinToString("、") { "${it.channel?.label} ${it.versionName}" }
                        ready.isNotEmpty() -> "已适配 " + ready.joinToString("、") { "${it.channel?.label} ${it.versionName}" } + "，打开一次让模块连上"
                        else -> "打开后会自动适配，大约几秒"
                    },
                    if (reports.isNotEmpty()) 2 else if (installed.isNotEmpty()) 1 else 0,
                )
                Step(3, "选一个起点", "以后随时能在“我的 → 备份与恢复”里调整", 0)
            }
            Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                STARTS.forEachIndexed { i, (title, summary, _) ->
                    val on = i == pick
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(s.card)
                            .background(if (on) c.accentSoft else c.surface)
                            .border(if (on) 2.dp else 1.dp, if (on) c.accent else c.line, s.card)
                            .selectable(selected = on, enabled = !busy, role = Role.RadioButton) { pick = i }
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        HueTile(listOf(ClearIcons.Star, ClearIcons.AdOff, ClearIcons.Power)[i], if (i == 0) ClearHue.TEAL else ClearHue.GRAY)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(title, style = Clear.type.item, fontWeight = FontWeight.Bold, color = c.text)
                            Text(summary, style = Clear.type.caption, color = c.textSecondary)
                        }
                        if (on) Icon(ClearIcons.Check, contentDescription = "已选", tint = c.accent, modifier = Modifier.size(22.dp))
                    }
                }
            }
        }
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = PageGutter + 4.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            PillButton(if (busy) "正在准备…" else "开始使用", { finish(true) }, Modifier.fillMaxWidth(), enabled = !busy, height = 52.dp)
            PillButton(
                "从备份恢复",
                {
                    app.settings.set(Settings.Module.onboarded, true)
                    nav.replace("config")
                },
                Modifier.fillMaxWidth(),
                PillStyle.Text,
                enabled = !busy,
            )
        }
    }
}

@Composable
private fun Step(n: Int, title: String, summary: String, state: Int) {
    val c = Clear.colors
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.Top) {
        Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
            when (state) {
                2 -> Box(Modifier.size(28.dp).clip(CircleShape).background(c.accent), contentAlignment = Alignment.Center) {
                    Icon(ClearIcons.Check, contentDescription = "完成", tint = c.onAccent, modifier = Modifier.size(16.dp))
                }
                1 -> CircularProgressIndicator(Modifier.size(24.dp), color = c.accent, trackColor = c.seg, strokeWidth = 3.dp)
                else -> Box(Modifier.size(28.dp).clip(CircleShape).border(2.dp, c.outline, CircleShape), contentAlignment = Alignment.Center) {
                    Text("$n", style = Clear.type.caption, color = c.textSecondary)
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = Clear.type.item, color = c.text)
            Spacer(Modifier.height(2.dp))
            Text(summary, style = Clear.type.caption, color = c.textSecondary)
        }
    }
}

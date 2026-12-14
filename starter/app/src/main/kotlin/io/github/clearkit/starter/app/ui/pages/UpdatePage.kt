package io.github.clearkit.starter.app.ui.pages

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.clearkit.starter.app.data.Updater
import io.github.clearkit.starter.app.ui.PageScaffold
import io.github.clearkit.starter.app.ui.components.ChipsPicker
import io.github.wzgrx.clearkit.ui.components.BottomActions
import io.github.wzgrx.clearkit.ui.components.NavRow
import io.github.wzgrx.clearkit.ui.components.Notice
import io.github.wzgrx.clearkit.ui.components.SectionLabel
import io.github.wzgrx.clearkit.ui.components.Text
import io.github.wzgrx.clearkit.ui.components.Tone
import io.github.wzgrx.clearkit.ui.components.ValueRow
import io.github.wzgrx.clearkit.ui.theme.Clear
import io.github.wzgrx.clearkit.ui.theme.PageGutter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 更新检查与文件校验状态协调器：
 * 切渠道时递增代次并立即释放检查忙碌态（不影响独立的安装/文件校验忙碌态），
 * 防止旧协程在 `finally` 因代次不匹配跳过复位导致 `busy` 永久锁死。
 */
internal class UpdateCheckCoordinator {
    var pre by mutableStateOf(false)
        private set
    var fetchGen by mutableIntStateOf(0)
        private set
    var checking by mutableStateOf(false)
        private set
    var fileBusy by mutableStateOf(false)
        private set
    val busy: Boolean get() = checking || fileBusy

    fun beginCheck(): Pair<Int, Boolean>? {
        if (busy) return null
        checking = true
        val gen = ++fetchGen
        return gen to pre
    }

    fun switchChannel(nextPre: Boolean): Boolean {
        if (nextPre == pre) return false
        pre = nextPre
        fetchGen++
        checking = false
        return true
    }

    fun canApplyResult(gen: Int, includePre: Boolean): Boolean = gen == fetchGen && includePre == pre

    fun finishCheck(gen: Int) {
        if (gen == fetchGen) {
            checking = false
        }
    }

    fun beginFileOperation(): Boolean {
        if (busy) return false
        fileBusy = true
        return true
    }

    fun finishFileOperation() {
        fileBusy = false
    }
}

/** 模块更新：选渠道、明确点了才检查、下载并核对签名后交系统安装。 */
@Composable
fun UpdatePage() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val updater = remember { Updater(context.applicationContext) }
    var installed by remember { mutableStateOf(updater.installedVersion()) }
    val coordinator = remember { UpdateCheckCoordinator() }
    var fetchJob by remember { mutableStateOf<Job?>(null) }
    var releases by remember { mutableStateOf<List<Updater.Release>?>(null) }
    var selected by remember { mutableStateOf<Updater.Release?>(null) }
    var verified by remember { mutableStateOf<Updater.Verified?>(null) }
    var progress by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<Pair<String, Tone>?>(null) }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null || !coordinator.beginFileOperation()) return@rememberLauncherForActivityResult
        verified = null
        message = null
        scope.launch {
            try {
                val res = withContext(Dispatchers.IO) { updater.fromFile(uri) }
                verified = res
                message = "已核对：${res.versionName}（${res.versionCode}），签名和已安装的一致" to Tone.OK
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "没通过核对：${e.message ?: e.javaClass.simpleName}" to Tone.DANGER
            } finally {
                coordinator.finishFileOperation()
            }
        }
    }
    val sel = selected
    val v = verified
    val busy = coordinator.busy
    PageScaffold(
        "模块更新", "当前 ${installed.first}",
        bottom = when {
            v != null -> ({
                BottomActions("取消", { verified = null }, "交给系统安装", primaryEnabled = !busy) {
                    if (!updater.install(v)) message = "请允许【模块】安装应用，然后回来再点一次" to Tone.WARN
                }
            })
            sel != null && sel.apkUrl != null -> ({
                BottomActions("返回", { selected = null }, if (coordinator.fileBusy) "下载中 $progress" else "下载并核对", primaryEnabled = !busy) {
                    if (!coordinator.beginFileOperation()) return@BottomActions
                    verified = null
                    progress = ""
                    message = null
                    scope.launch {
                        try {
                            val res = withContext(Dispatchers.IO) {
                                val f = updater.download(sel) { done, total ->
                                    val text = if (total > 0) "${done * 100 / total}%" else "${done / 1024} KB"
                                    scope.launch(Dispatchers.Main.immediate) { progress = text }
                                }
                                updater.verify(f)
                            }
                            verified = res
                            message = "已下载并核对：${res.versionName}（${res.versionCode}），签名和已安装的一致" to Tone.OK
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            message = "没通过核对：${e.message ?: e.javaClass.simpleName}" to Tone.DANGER
                        } finally {
                            coordinator.finishFileOperation()
                            progress = ""
                        }
                    }
                }
            })
            else -> null
        },
    ) {
        message?.let { (t, tone) -> Notice(t, tone) }
        if (sel != null) {
            SectionLabel(sel.name)
            ValueRow("版本", if (sel.prerelease) "预发布，不是正式版" else "正式版", sel.tag)
            ValueRow("发布日期", null, sel.publishedAt)
            ValueRow("安装包", sel.apkName ?: "这个版本没有安装包", if (sel.apkSize > 0) "${sel.apkSize / 1024 / 1024} MB" else "")
            SectionLabel("完整更新说明")
            SelectionContainer { Text(sel.notes.ifBlank { "（没有写说明）" }, style = Clear.type.body, color = Clear.colors.text, modifier = Modifier.padding(horizontal = PageGutter, vertical = 8.dp)) }
            return@PageScaffold
        }
        SectionLabel("当前安装")
        ValueRow("版本", null, "${installed.first}（${installed.second}）")
        NavRow("重新核对安装结果", "安装器回来后点这里，看版本是否真的变了", divider = false) {
            val before = installed
            installed = updater.installedVersion()
            message = (if (installed.second > before.second) "已更新到 ${installed.first}" else "版本没变：还是 ${installed.first}") to Tone.INFO
        }
        SectionLabel("检查更新")
        ChipsPicker("渠道", listOf("stable" to "正式版", "pre" to "含预发布"), setOf(if (coordinator.pre) "pre" else "stable")) {
            val nextPre = it == "pre"
            if (coordinator.switchChannel(nextPre)) {
                fetchJob?.cancel()
                fetchJob = null
                releases = null
            }
        }
        NavRow(if (coordinator.checking) "正在检查…" else "检查更新", "访问 GitHub（${Updater.REPO}）的发布页；只在点了才联网", enabled = !busy) {
            val started = coordinator.beginCheck() ?: return@NavRow
            val (gen, includePre) = started
            message = null
            fetchJob?.cancel()
            fetchJob = scope.launch {
                try {
                    val list = withContext(Dispatchers.IO) { updater.releases(includePre) }
                    if (coordinator.canApplyResult(gen, includePre)) {
                        releases = list
                        if (list.isEmpty()) message = "没有找到发布的版本" to Tone.INFO
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (gen == coordinator.fetchGen) {
                        message = "检查失败：${e.message ?: e.javaClass.simpleName}" to Tone.DANGER
                    }
                } finally {
                    coordinator.finishCheck(gen)
                    if (gen == coordinator.fetchGen) {
                        fetchJob = null
                    }
                }
            }
        }
        NavRow(
            "从文件安装", "选一个【模块】的安装包（网盘、聊天软件里收到的都行）；核对包名、版本和签名证书，一致才交给系统安装",
            "选择", enabled = !busy, divider = releases == null,
        ) { pick.launch(arrayOf("application/vnd.android.package-archive", "application/octet-stream")) }
        releases?.let { list ->
            SectionLabel("可用版本（${list.size}）")
            list.forEachIndexed { i, r ->
                val newer = r.tag.removePrefix("v") != installed.first
                NavRow(
                    r.name,
                    listOfNotNull(r.publishedAt, if (r.prerelease) "预发布" else null, if (r.apkUrl == null) "没有安装包" else null).joinToString(" · "),
                    if (!newer) "当前" else "查看",
                    divider = i < list.lastIndex,
                ) {
                    selected = r
                    verified = null
                    message = null
                }
            }
        }
    }
}

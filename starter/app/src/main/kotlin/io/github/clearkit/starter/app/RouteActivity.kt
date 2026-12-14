package io.github.clearkit.starter.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import io.github.clearkit.starter.app.data.ConfigHistory
import io.github.clearkit.starter.app.ui.AppShell
import io.github.clearkit.starter.app.ui.pages.Pages
import io.github.clearkit.starter.app.ui.pages.routeParam
import io.github.clearkit.starter.app.ui.theme.StarterTheme
import io.github.clearkit.starter.model.bridge.Bridge
import io.github.wzgrx.clearkit.ui.components.rememberClearToastState
import io.github.wzgrx.clearkit.ui.shell.rememberClearShellController

/**
 * 从【宿主】、通知打开的单个页面。【宿主】不加 `NEW_TASK` 启动它，它就在【宿主】当前的任务里，目标页是栈底：
 * 按一次返回就 `finish()` 回到原来的【宿主】页面。路由在 [Bridge.EXTRA_ROUTE] 里（如 `adapt`、`status`）。
 * 使用 ClearKit v2.6 [io.github.wzgrx.clearkit.ui.shell.ClearShellController] 原地直驱深链，彻底消除整树重建。
 */
class RouteActivity : ComponentActivity() {
    private data class Entry(val route: String, val serial: Int)

    private val entry = mutableStateOf(Entry("", 0))

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val initialRoute = sanitizeExternalRoute(
            savedInstanceState?.getString(STATE_ROUTE) ?: intent?.getStringExtra(Bridge.EXTRA_ROUTE),
        )
        val initialSerial = savedInstanceState?.getInt(STATE_SERIAL, 0) ?: 0
        entry.value = Entry(initialRoute, initialSerial)
        setContent {
            StarterTheme {
                val controller = rememberClearShellController()
                val toastState = rememberClearToastState()
                val baseRoute = rememberSaveable { initialRoute }
                val singleMode = baseRoute.isNotEmpty() && Pages.tabOf(baseRoute) == null
                val handledSerial = rememberSaveable { mutableIntStateOf(initialSerial) }
                val current = entry.value

                LaunchedEffect(current) {
                    if (current.serial <= handledSerial.intValue) return@LaunchedEffect
                    handledSerial.intValue = current.serial
                    val target = current.route
                    if (target.isEmpty()) return@LaunchedEffect
                    if (singleMode) {
                        controller.popToRoot()
                        controller.replace(target)
                    } else {
                        controller.navigateTo(target, clearStackOnTab = true)
                    }
                }

                AppShell(
                    entry = baseRoute,
                    onExit = ::finish,
                    controller = controller,
                    toastState = toastState,
                    singleEntryRoute = if (singleMode) baseRoute else null,
                )
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_ROUTE, entry.value.route)
        outState.putInt(STATE_SERIAL, entry.value.serial)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val sanitized = sanitizeExternalRoute(intent.getStringExtra(Bridge.EXTRA_ROUTE))
        entry.value = Entry(sanitized, entry.value.serial + 1)
    }

    companion object {
        private const val STATE_ROUTE = "route"
        private const val STATE_SERIAL = "serial"
        private const val MAX_ROUTE_LENGTH = 256

        /** 校验外部 Intent 传入的路由，拦截控制字符、超长输入及非法历史 ID（防路径遍历）。 */
        internal fun sanitizeExternalRoute(raw: String?): String {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty() || trimmed.length > MAX_ROUTE_LENGTH) return ""
            if (trimmed.any { it.isISOControl() }) return ""
            val path = trimmed.substringBefore('?')
            if (path == "config/history/item") {
                val id = routeParam(trimmed, "id")
                if (id == null || !ConfigHistory.isValidId(id)) return "config"
            }
            return trimmed
        }
    }
}

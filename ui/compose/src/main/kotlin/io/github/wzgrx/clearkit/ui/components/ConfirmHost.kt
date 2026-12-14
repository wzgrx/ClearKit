package io.github.wzgrx.clearkit.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import io.github.wzgrx.clearkit.ui.icons.ClearIcons

/** 根级命令式确认请求载荷（v2.5.0）：可渲染为 [ClearConfirmSheet] 或居中 [ConfirmDialog]。 */
@Immutable
data class ClearConfirmRequest(
    val title: String,
    val message: String,
    val confirmText: String = "确定",
    val confirmStyle: PillStyle = PillStyle.Primary,
    val secondaryText: String? = null,
    val onSecondary: (() -> Unit)? = null,
    val secondaryStyle: PillStyle = PillStyle.Danger,
    val cancelText: String = "取消",
    val icon: ImageVector? = null,
    val iconTone: Tone = Tone.WARN,
    val useDialog: Boolean = false,
    val onDismiss: (() -> Unit)? = null,
    val onConfirm: () -> Unit,
)

/**
 * 根级命令式确认控制器（纯状态机，可 JVM 单测）：
 * 消除各业务页面散落手写 `var showConfirm by remember` 与裸 Material 3 `AlertDialog` 样板，
 * 任意深层页面只需 `LocalClearConfirm.current?.confirmDanger(...)` 一行呼出统一确认抽屉；
 * v2.6.0 为每次请求分配递增令牌，杜绝旧确认回调误消费后续新请求或重复触发业务动作。
 */
@Stable
class ClearConfirmController {
    var pending by mutableStateOf<ClearConfirmRequest?>(null)
        private set

    internal var activeToken by mutableLongStateOf(0L)
        private set

    fun request(req: ClearConfirmRequest) {
        activeToken++
        pending = req
    }

    fun confirmAction(
        title: String,
        message: String,
        confirmText: String = "确认继续",
        cancelText: String = "取消",
        icon: ImageVector? = ClearIcons.Alert,
        iconTone: Tone = Tone.WARN,
        useDialog: Boolean = false,
        onConfirm: () -> Unit,
    ) {
        request(
            ClearConfirmRequest(
                title = title,
                message = message,
                confirmText = confirmText,
                confirmStyle = PillStyle.Primary,
                cancelText = cancelText,
                icon = icon,
                iconTone = iconTone,
                useDialog = useDialog,
                onConfirm = onConfirm,
            ),
        )
    }

    fun confirmDanger(
        title: String,
        message: String,
        confirmText: String = "确认执行",
        cancelText: String = "取消",
        icon: ImageVector? = ClearIcons.Trash,
        useDialog: Boolean = false,
        onConfirm: () -> Unit,
    ) {
        request(
            ClearConfirmRequest(
                title = title,
                message = message,
                confirmText = confirmText,
                confirmStyle = PillStyle.Danger,
                cancelText = cancelText,
                icon = icon,
                iconTone = Tone.DANGER,
                useDialog = useDialog,
                onConfirm = onConfirm,
            ),
        )
    }

    fun dismiss() {
        val current = pending ?: return
        pending = null
        current.onDismiss?.invoke()
    }

    /** 仅当 [expectedToken] 仍匹配当前活跃请求时取消并触发取消回调，防止旧弹层回调误关新请求。 */
    internal fun dismiss(expectedToken: Long): Boolean {
        val current = pending ?: return false
        if (activeToken != expectedToken) return false
        pending = null
        current.onDismiss?.invoke()
        return true
    }

    /** 执行确认或次动作后静默关闭当前确认请求，不重复触发取消回调。 */
    internal fun consume() {
        pending = null
    }

    /** 按请求令牌原子消费当前确认请求：返回 `true` 才允许执行业务回调，杜绝旧回调错配或连点重入。 */
    internal fun consume(expectedToken: Long): Boolean {
        if (pending == null || activeToken != expectedToken) return false
        pending = null
        return true
    }
}

val LocalClearConfirm = compositionLocalOf<ClearConfirmController?> { null }

@Composable
fun rememberClearConfirmController(): ClearConfirmController = remember { ClearConfirmController() }

/**
 * 根级命令式确认宿主（v2.5.0 / v2.6.0）：
 * 包裹页面或挂载于外壳顶层，自动提供 [LocalClearConfirm] 并统一渲染 [ClearConfirmSheet] / [ConfirmDialog]。
 */
@Composable
fun ClearConfirmHost(
    controller: ClearConfirmController = rememberClearConfirmController(),
    content: @Composable () -> Unit = {},
) {
    CompositionLocalProvider(LocalClearConfirm provides controller) {
        content()
        val req = controller.pending
        val token = controller.activeToken
        if (req != null) {
            if (req.useDialog) {
                ConfirmDialog(
                    title = req.title,
                    message = req.message,
                    confirmText = req.confirmText,
                    dismissText = req.cancelText,
                    danger = req.confirmStyle == PillStyle.Danger,
                    onDismiss = { controller.dismiss(token) },
                    onConfirm = {
                        if (controller.consume(token)) {
                            req.onConfirm()
                        }
                    },
                )
            } else {
                ClearConfirmSheet(
                    title = req.title,
                    message = req.message,
                    onDismiss = { controller.dismiss(token) },
                    confirmText = req.confirmText,
                    onConfirm = {
                        if (controller.consume(token)) {
                            req.onConfirm()
                        }
                    },
                    confirmStyle = req.confirmStyle,
                    secondaryText = req.secondaryText,
                    onSecondary = req.onSecondary?.let { sec ->
                        {
                            if (controller.consume(token)) {
                                sec()
                            }
                        }
                    },
                    secondaryStyle = req.secondaryStyle,
                    cancelText = req.cancelText,
                    icon = req.icon,
                    iconTone = req.iconTone,
                )
            }
        }
    }
}

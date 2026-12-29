package io.github.wzgrx.clearkit.catalog

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import io.github.wzgrx.clearkit.view.HostDialog
import io.github.wzgrx.clearkit.view.HostFloatingCapsule
import io.github.wzgrx.clearkit.view.HostToast

/**
 * ClearKit 独立可视化陈列馆入口：
 * 集中展示全部 Compose 组件、G² 连续圆角、120Hz 虚拟化滚动、实物预览引擎、大屏自适应壳层，
 * 以及 `:clearkit-view` 宿主端纯 View 悬浮球、工具面板、多页导航面板、跨页顶卡与队列 Toast。
 */
class CatalogActivity : ComponentActivity() {
    private var activeCapsule: HostFloatingCapsule? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        setContent {
            var darkTheme by rememberSaveable { mutableStateOf(false) }
            DisposableEffect(darkTheme) {
                val barStyle = if (darkTheme) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(
                    statusBarStyle = barStyle,
                    navigationBarStyle = barStyle,
                )
                onDispose { }
            }
            DisposableEffect(Unit) {
                onDispose {
                    activeCapsule?.detach()
                    activeCapsule = null
                    HostToast.hideProgress()
                    HostDialog.dismissOwned(this@CatalogActivity)
                }
            }
            CatalogApp(
                activity = this,
                initialDark = darkTheme,
                onDarkModeChanged = { darkTheme = it },
                onBindCapsule = { next ->
                    activeCapsule?.detach()
                    activeCapsule = next
                },
            )
        }
    }
}

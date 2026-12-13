package io.github.wzgrx.clearkit.catalog

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.DisposableEffect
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
        enableEdgeToEdge()
        setContent {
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
                onBindCapsule = { next ->
                    activeCapsule?.detach()
                    activeCapsule = next
                },
            )
        }
    }
}

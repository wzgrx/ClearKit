package io.github.wzgrx.clearkit.catalog

import android.os.Bundle
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity

/**
 * 真机 Perf 120Hz 性能测试专用宿主 Activity（仅存在于 debug / perf 构建，绝不打入 release 产物）。
 */
class DeviceTestHostActivity : ComponentActivity() {
    private var container: FrameLayout? = null

    val rootContainer: FrameLayout
        get() = container ?: FrameLayout(this).also {
            container = it
            setContentView(it)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
}

/** 真机 Perf 双窗口隔离辅助 Activity。 */
class DeviceSecondaryActivity : ComponentActivity() {
    private var container: FrameLayout? = null

    val rootContainer: FrameLayout
        get() = container ?: FrameLayout(this).also {
            container = it
            setContentView(it)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
}

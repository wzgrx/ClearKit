package io.github.wzgrx.clearkit.catalog

import android.os.Bundle
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity

/**
 * 真机仪器化测试专用宿主 Activity（仅存在于 debug / perf 测试构建，绝不打入 release 产物）：
 * 默认不提前调用 `setContentView`，以同时兼容 Compose `createAndroidComposeRule.setContent` 与纯 View 浮层测试。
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

/** 真机双 Activity / 多窗口隔离测试专用副 Activity（仅存在于 debug / perf）。 */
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

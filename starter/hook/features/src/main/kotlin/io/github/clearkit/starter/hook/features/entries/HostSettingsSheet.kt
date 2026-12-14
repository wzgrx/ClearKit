package io.github.clearkit.starter.hook.features.entries

import android.app.Activity
import io.github.clearkit.starter.hook.runtime.FeatureRuntime
import io.github.clearkit.starter.hook.runtime.ModuleLog
import io.github.clearkit.starter.hook.runtime.SettingsWriter
import io.github.clearkit.starter.hook.ui.HostTheme
import io.github.clearkit.starter.hook.ui.SettingsSheet
import io.github.clearkit.starter.hook.ui.SettingsStore
import io.github.clearkit.starter.model.settings.Setting
import io.github.wzgrx.clearkit.view.HostToast
import io.github.wzgrx.clearkit.view.HostToastTone

/**
 * 打开【宿主】里的设置窗（[SettingsSheet]）：不用跳到 App 就能改设置。
 * 模板里从“模块已加载”提示上的“设置”按钮打开；想在宿主自己的设置页里加入口，可在宿主设置页生命周期里挂载入口项。
 */
object HostSettingsSheet {
    fun open(activity: Activity, scene: String? = null) {
        val runtime = FeatureRuntime.current ?: return
        try {
            SettingsSheet(activity, Store(runtime), scene).show()
        } catch (e: Exception) {
            ModuleLog.w("settings sheet failed", e)
            ModuleLauncher.open(activity, "home")
        }
    }

    /** 设置窗的读写：读本进程的设置，写经桥接交给 App 校验保存。 */
    private class Store(private val runtime: FeatureRuntime) : SettingsStore {
        override fun value(setting: Setting<*>): Any = runtime.settings.value(setting)

        override fun write(setting: Setting<*>, value: Any?, done: (String?) -> Unit) {
            val values = if (value == null) emptyMap() else mapOf(setting to value)
            val reset = if (value == null) listOf(setting) else emptyList()
            writeBatch(values, reset, done)
        }

        override fun writeBatch(values: Map<Setting<*>, Any>, reset: Collection<Setting<*>>, done: (String?) -> Unit) {
            val app = runtime.application ?: return done("【宿主】还没准备好，稍后再试")
            SettingsWriter.write(app, runtime.settings, values, reset) { r ->
                done(
                    when {
                        !r.reachable -> "没连上【模块】App：先打开一次 App（系统的自启动 / 关联启动要允许）"
                        r.rejected.isNotEmpty() -> r.rejected.values.first()
                        else -> null
                    },
                )
            }
        }

        override val pendingRestart: Set<String> get() = SettingsWriter.pendingRestart

        override fun restart(activity: Activity) {
            io.github.clearkit.starter.hook.runtime.HostRestart.restart(activity) { a ->
                HostToast.show(a, HostTheme.colors(a), "请手动重开【宿主】", "从最近任务里关掉再打开", tone = HostToastTone.WARN)
            }
        }

        override fun openApp(activity: Activity, route: String?) = ModuleLauncher.open(activity, route ?: "home")
    }
}

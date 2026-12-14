package io.github.clearkit.starter.hook.features.module

import android.app.Activity
import io.github.clearkit.starter.hook.features.entries.HostSettingsSheet
import io.github.clearkit.starter.hook.runtime.Feature
import io.github.clearkit.starter.hook.runtime.FeatureRuntime
import io.github.clearkit.starter.hook.runtime.FeatureScope
import io.github.clearkit.starter.hook.runtime.HostActivities
import io.github.clearkit.starter.hook.ui.AdaptCard
import io.github.clearkit.starter.model.adapt.AdaptCardText
import io.github.clearkit.starter.model.settings.Settings
import io.github.clearkit.starter.model.settings.SettingsReader
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 启动提示（6.13）：【宿主】第一个稳定前台页面出来后，在顶部卡片里说一行——
 * 若首屏闪屏页在 1.5s 内结束，不会提前消耗“已展示”标记，后续真实首页进入前台时照常展示。
 */
object LoadedInfoFeature : Feature("module.loadedInfo", "提示模块运行信息") {
    override val switches = listOf(Settings.Module.showInfo)
    override val keepInSafeMode = true

    /** 关了提示也要装：出问题时仍要告诉用户。 */
    override fun isOn(settings: SettingsReader): Boolean = true

    private val shown = AtomicBoolean(false)
    private val pending = AtomicBoolean(false)

    override fun FeatureScope.install() {
        onActivityResumed { activity ->
            if (shown.get() || !pending.compareAndSet(false, true)) return@onActivityResumed
            val ref = WeakReference(activity)
            activity.window?.decorView?.postDelayed({
                pending.set(false)
                val target = ref.get()?.takeIf { !it.isFinishing && !it.isDestroyed }
                    ?: HostActivities.foreground()?.takeIf { !it.isFinishing && !it.isDestroyed }
                    ?: return@postDelayed
                show(target, settings[Settings.Module.showInfo])
            }, 1500) ?: pending.set(false)
        }
    }

    private fun show(activity: Activity, showInfo: Boolean) {
        if (activity.isFinishing || activity.isDestroyed || AdaptCard.showing) return
        val runtime = FeatureRuntime.current ?: return
        if (!shown.compareAndSet(false, true)) return
        val report = runtime.adaptReport()
        val first = runtime.consumeFirstForVersion()
        val (line, warn) = AdaptCardText.loadedLine(report, first)
        if (!showInfo && !warn) return
        AdaptCard.loaded(activity, "【模块】 ${runtime.moduleVersionName} 已加载", line, warn, if (warn) "看看" else "设置") {
            val live = HostActivities.foreground()?.takeIf { !it.isFinishing && !it.isDestroyed }
                ?: HostActivities.resumed()?.takeIf { !it.isFinishing && !it.isDestroyed }
                ?: return@loaded
            if (warn) AdaptCard.result(live, report) else HostSettingsSheet.open(live)
        }
    }
}

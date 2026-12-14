package io.github.clearkit.starter.hook.features.cleanup.adsdk

import android.hardware.SensorEventListener
import android.hardware.SensorManager
import io.github.clearkit.starter.hook.features.module.Evidence
import io.github.clearkit.starter.hook.runtime.Feature
import io.github.clearkit.starter.hook.runtime.FeatureScope
import io.github.clearkit.starter.hook.runtime.ModuleLog
import io.github.clearkit.starter.model.adsdk.AdSdks
import io.github.clearkit.starter.model.settings.Settings

/**
 * 通用去广告：“摇一摇打开广告”。广告 SDK 注册传感器监听时（监听器是 SDK 的类，或调用栈里有 SDK），
 * 直接返回 `false`（符合 `SensorManager.registerListener` 契约）跳过真实硬件注册，既不触发摇一摇广告又彻底消除加速度计耗电泄漏；
 * 宿主自身的摇一摇（调用栈与监听器均不属于广告 SDK）照常放行。
 */
object ShakeAdFeature : Feature("cleanup.shakeJump", "摇一摇不跳转广告") {
    override val switches = listOf(Settings.Cleanup.shakeJump)

    override fun FeatureScope.install() {
        val targets = SensorManager::class.java.declaredMethods.filter { m ->
            m.name == "registerListener" &&
                m.returnType == Boolean::class.javaPrimitiveType &&
                m.parameterTypes.size >= 2 &&
                m.parameterTypes[0] == SensorEventListener::class.java
        }
        targets.forEach { m ->
            hook(m) { call ->
                val listener = call.arg(0) ?: return@hook call.proceed()
                if (!settings[Settings.Cleanup.shakeJump]) return@hook call.proceed()
                val fromAd = AdSdks.isAdClass(listener.javaClass.name) ||
                    AdSdks.adCaller(Throwable().stackTrace.map { it.className }) != null
                if (!fromAd) return@hook call.proceed()
                ModuleLog.i("shake listener from ad sdk skipped: ${listener.javaClass.name}")
                Evidence.acted(this@ShakeAdFeature, settings)
                false
            }
        }
    }
}

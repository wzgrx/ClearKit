package io.github.clearkit.starter.hook.features.module

import io.github.clearkit.starter.hook.runtime.Feature
import io.github.clearkit.starter.model.settings.BoolSetting
import io.github.clearkit.starter.model.settings.SettingsReader
import java.util.concurrent.ConcurrentHashMap

/**
 * 起作用的证据（6.0）：功能真的改了一次东西（网络规则改了回复、拦下了一次弹窗……）就记一次，
 * 按周记在它开着的开关名下（`w<年周>.ev.<设置键>`），App 在开关下面写“这周起作用 N 次”。只记次数。
 * 使用单调时钟与 `compute` 原子节流：仅在实际接受记数时才刷新时间戳，避免持续高频命中发生节流饥饿。
 */
internal object Evidence {
    private const val THROTTLE_MS = 1_500L
    private val last = ConcurrentHashMap<String, Long>()

    private fun tryAcquire(id: String): Boolean {
        val now = System.nanoTime() / 1_000_000L
        var accepted = false
        last.compute(id) { _, prev ->
            if (prev == null || now - prev >= THROTTLE_MS) {
                accepted = true
                now
            } else {
                prev
            }
        }
        return accepted
    }

    fun acted(feature: Feature, settings: SettingsReader?) {
        val s = settings ?: return
        if (!tryAcquire(feature.id)) return
        val keys = feature.switches.filter { s[it] }.map { it.key } +
            feature.listSwitches.filter { s[it].isNotEmpty() }.map { it.key }
        keys.forEach { HostCounters.week("ev.$it") }
    }

    /** 没有开关列表的功能：直接记在给出的、开着的开关名下。 */
    fun actedFor(id: String, settings: SettingsReader?, vararg switches: BoolSetting) {
        val s = settings ?: return
        if (!tryAcquire(id)) return
        switches.filter { s[it] }.forEach { HostCounters.week("ev.${it.key}") }
    }
}

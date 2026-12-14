package io.github.clearkit.starter.app.ui.pages

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.clearkit.starter.app.ModuleApp
import io.github.clearkit.starter.model.settings.BoolSetting
import kotlinx.coroutines.flow.StateFlow

/** 读一项开关并在该项实际变化时才触发重组。 */
@Composable
fun boolSetting(setting: BoolSetting): Boolean {
    val valuesState = ModuleApp.instance.settings.values.collectAsStateWithLifecycle()
    return remember(setting) {
        derivedStateOf { (valuesState.value[setting.key] as? Boolean) ?: setting.default }
    }.value
}

@Composable
fun <T> collect(flow: StateFlow<T>): State<T> = flow.collectAsStateWithLifecycle()

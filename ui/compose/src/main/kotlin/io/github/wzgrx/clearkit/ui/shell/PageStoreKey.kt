package io.github.wzgrx.clearkit.ui.shell

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Immutable
import java.util.IdentityHashMap

/**
 * 页面级 ViewModelStore 结构化复合键（v2.8.0，CK28-10）：
 * 彻底取代 `"$namespace:$pageId"` 字符串前缀匹配，即使 `namespace` 或 `pageId` 自身包含冒号或为空字符串，
 * 清理 `home` 也绝不会误伤 `home:secondary`。
 */
@Immutable
internal data class PageStoreKey(
    val namespace: String,
    val pageId: String,
)

/**
 * 带对象身份环检测的 `ContextWrapper` 解包器（v2.8.0，CK28-10）：
 * 安全处理自引用、双向循环、未初始化 `baseContext == null` 与常规多层 `ContextThemeWrapper`，杜绝无限循环。
 */
internal fun findActivity(context: Context): Activity? {
    val visited = IdentityHashMap<Context, Boolean>()
    var cur: Context? = context
    while (cur != null) {
        if (cur is Activity) return cur
        if (visited.put(cur, true) != null) return null
        cur = if (cur is ContextWrapper) cur.baseContext else null
    }
    return null
}

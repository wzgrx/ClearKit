package io.github.clearkit.starter.hook.runtime

import java.lang.reflect.Field
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

/**
 * 按字段名读取宿主模型对象（Gson 模型保留字段名）：沿类继承链查找一次并缓存。
 * 外层使用 [WeakHashMap] 弱持有 `Class<*>`，避免动态加载类及其 ClassLoader 泄漏。
 */
object Reflect {
    private val cache = Collections.synchronizedMap(WeakHashMap<Class<*>, ConcurrentHashMap<String, Any>>())
    private val NONE = Any()

    fun field(cls: Class<*>, name: String): Field? {
        val classMap = synchronized(cache) {
            cache.getOrPut(cls) { ConcurrentHashMap() }
        }
        val hit = classMap.getOrPut(name) {
            var c: Class<*>? = cls
            var found: Field? = null
            while (c != null && c != Any::class.java && found == null) {
                found = try {
                    c.getDeclaredField(name).apply { isAccessible = true }
                } catch (_: Exception) {
                    null
                }
                c = c.superclass
            }
            found ?: NONE
        }
        return hit as? Field
    }

    fun get(obj: Any?, name: String): Any? = obj?.let { o ->
        field(o.javaClass, name)?.let { f ->
            try {
                f.get(o)
            } catch (_: Exception) {
                null
            }
        }
    }

    /** First non-null value among [names]. */
    fun first(obj: Any?, vararg names: String): Any? = names.firstNotNullOfOrNull { get(obj, it) }

    fun string(obj: Any?, vararg names: String): String? =
        names.firstNotNullOfOrNull { (get(obj, it) as? CharSequence)?.toString()?.takeIf(String::isNotBlank) }

    fun long(obj: Any?, vararg names: String): Long? = names.firstNotNullOfOrNull { (get(obj, it) as? Number)?.toLong() }

    fun list(obj: Any?, name: String): List<Any?> = when (val v = get(obj, name)) {
        is List<*> -> v
        is Array<*> -> v.toList()
        else -> emptyList()
    }
}

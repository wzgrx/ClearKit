package io.github.clearkit.starter.app.data

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.util.Log
import androidx.core.net.toUri
import io.github.clearkit.starter.hook.runtime.HostVersion
import io.github.clearkit.starter.model.HostBuild
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 重启 / 打开【宿主】：所有传给 Root Shell 的包名与组件名均经严格白名单校验与单引号转义，杜绝命令注入。 */
object HostControl {
    private const val TAG = "ClearHostControl"
    private val PACKAGE_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9_.]*$")
    private val COMPONENT_REGEX = Regex("^[a-zA-Z0-9_.$]+/[a-zA-Z0-9_.$]+$")
    private val RESUMED_PKG_REGEX = Regex("""\s([a-zA-Z][a-zA-Z0-9_.]*)/""")

    /** 校验 Android 包名格式（禁止空白、分号、反引号、美元符等任何 Shell 元字符）。 */
    fun isValidPackageName(packageName: String): Boolean =
        packageName.length in 1..128 && PACKAGE_REGEX.matches(packageName)

    /** 校验 `package/component` 组件名格式，杜绝从恶意目标应用清单注入 Shell 参数。 */
    fun isValidComponentName(component: String): Boolean =
        component.length in 3..256 && COMPONENT_REGEX.matches(component)

    /** POSIX 单引号安全转义。 */
    internal fun shellQuote(arg: String): String = "'" + arg.replace("'", "'\"'\"'") + "'"

    /** 装着的【宿主】。 */
    fun installed(context: Context): List<HostBuild.Channel> = HostBuild.Channel.entries.filter { c ->
        try {
            HostVersion.packageInfo(context.packageManager, c.packageName)
            true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * 有根权限时重启【宿主】：仅允许重启已知 [HostBuild.Channel] 宿主包；
     * [packageName] 强行停止后重新打开，其它运行中的宿主渠道一起强行停止；
     * 没有根权限时打开应用信息页让用户强行停止。返回是否经根权限成功重启。
     */
    suspend fun restart(context: Context, packageName: String): Boolean {
        if (!isValidPackageName(packageName) || HostBuild.channelOf(packageName) == null) {
            Log.w(TAG, "拒绝重启非法或未知宿主包名：$packageName")
            return false
        }
        val rooted = withContext(Dispatchers.IO) {
            val others = HostBuild.Channel.entries
                .map { it.packageName }
                .filter { it != packageName && isValidPackageName(it) }
            val safePkg = shellQuote(packageName)
            val launch = launchComponent(context, packageName)
            val script = buildString {
                append(stopIfRunning(others))
                append("am force-stop ").append(safePkg)
                if (launch != null) append(" && am start -n ").append(shellQuote(launch))
            }
            Root.exec(script)?.first == 0
        }
        if (!rooted) {
            try {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri())
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            } catch (e: ActivityNotFoundException) {
                Log.w(TAG, "无法打开应用详情页：$packageName", e)
            }
        }
        return rooted
    }

    /**
     * 离开【模块】后自动重开（要根权限，不弹任何页面）：在前台的【宿主】强行停止后重新打开，在后台运行的只强行停止，
     * 没运行的不动。返回 null = 没有根权限；否则是动过的客户端（可能为空）。
     */
    fun restartRunning(context: Context): List<String>? {
        if (!Root.granted) return null
        val packages = HostBuild.Channel.entries.map { it.packageName }.filter(::isValidPackageName)
        if (packages.isEmpty()) return emptyList()
        val probe = packages.joinToString("; ") { p ->
            val q = shellQuote(p)
            "pidof $q >/dev/null && printf '%s\\n' $q"
        }
        val running = Root.exec(probe, 10)?.second
            ?.lines()?.map { it.trim() }?.filter { it in packages } ?: return null
        if (running.isEmpty()) return emptyList()
        val top = foreground()
        val script = running.joinToString("; ") { p ->
            val q = shellQuote(p)
            val launch = if (p == top) launchComponent(context, p) else null
            if (launch != null) "am force-stop $q && am start -n ${shellQuote(launch)}" else "am force-stop $q"
        }
        return if (Root.exec(script)?.first == 0) running else null
    }

    /** 现在在前台的应用包名（读 dumpsys，要根权限）；读不到返回 null。 */
    private fun foreground(): String? {
        val out = Root.exec("dumpsys activity activities | grep -m 1 -E 'topResumedActivity|mResumedActivity'", 10)?.second ?: return null
        return RESUMED_PKG_REGEX.find(out)?.groupValues?.get(1)
    }

    private fun stopIfRunning(packages: List<String>) = packages.joinToString("") { p ->
        val q = shellQuote(p)
        "pidof $q >/dev/null && am force-stop $q; "
    }

    internal fun launchComponent(context: Context, packageName: String): String? {
        if (!isValidPackageName(packageName)) return null
        val component = try {
            context.packageManager.getLaunchIntentForPackage(packageName)?.component?.flattenToShortString()
        } catch (_: Exception) {
            null
        } ?: return null
        return component.takeIf(::isValidComponentName)
    }

    /** 有没有可用的根权限（还没问过的问一次，被拒绝过的直接返回 false）。不要在主线程调用。 */
    fun rootAvailable(): Boolean = Root.ensure()

    fun open(context: Context, packageName: String) {
        if (!isValidPackageName(packageName) || HostBuild.channelOf(packageName) == null) return
        val intent = try {
            context.packageManager.getLaunchIntentForPackage(packageName)
        } catch (_: Exception) {
            null
        } ?: return
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            Log.w(TAG, "打开宿主失败：$packageName", e)
        }
    }
}

package io.github.clearkit.starter.hook.runtime

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import io.github.wzgrx.dexadapt.android.HostApkInspector
import io.github.wzgrx.dexadapt.android.HostVersion as DexHostVersion

/**
 * 宿主版本与 APK 安装信息读取门面：委托给 DexAdapt v0.18.0 `dexadapt:android-runtime`
 * 的 [DexHostVersion] 与 [HostApkInspector]（自动兼容 Android 13–17 HiddenAPI 收紧与 Split-APK）。
 */
object HostVersion {
    fun read(packageName: String, context: Context? = null, fallbackSourceDir: String? = null): Long? =
        DexHostVersion.readVersionCode(packageName, context ?: DexHostVersion.ownContext(packageName), fallbackSourceDir)

    fun readName(packageName: String, context: Context? = null, fallbackSourceDir: String? = null): String? =
        DexHostVersion.readVersionName(packageName, context ?: DexHostVersion.ownContext(packageName), fallbackSourceDir)
            ?.takeIf { it.isNotBlank() }

    fun apkIdentity(packageName: String, context: Context? = null, fallbackSourceDir: String? = null): String? =
        DexHostVersion.apkIdentity(packageName, context ?: DexHostVersion.ownContext(packageName), fallbackSourceDir)

    fun ownContext(packageName: String? = null): Context? = DexHostVersion.ownContext(packageName)

    fun inspectInstalled(context: Context, packageName: String): HostApkInspector.InstalledHostInfo? =
        HostApkInspector.inspectInstalled(context, packageName)

    /** PackageInfoFlags 重载从 Android 13 起可用；旧系统（minSdk 28）回退 int 重载。 */
    fun packageInfo(pm: PackageManager, packageName: String): PackageInfo =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
        else @Suppress("DEPRECATION") pm.getPackageInfo(packageName, 0)

    fun archiveInfo(pm: PackageManager, path: String): PackageInfo? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) pm.getPackageArchiveInfo(path, PackageManager.PackageInfoFlags.of(0))
        else @Suppress("DEPRECATION") pm.getPackageArchiveInfo(path, 0)
}

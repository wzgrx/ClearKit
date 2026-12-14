package io.github.clearkit.starter.app.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import androidx.core.net.toUri
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * 模块更新（设计 035）：只在用户点“检查更新”时访问 GitHub 发布页。
 * - 强制校检下载地址及重定向终点的 HTTPS 协议与可信 GitHub 域名白名单；
 * - 预检 `Content-Length` 上限、限制响应体体积与总超时；
 * - 每次下载/选文件写入独立临时文件，不覆盖已有已核验 APK；
 * - 拒绝多签名 APK，严格比对完整 `apkContentsSigners` SHA-256 证书集合后才交给系统安装器。
 */
class Updater(context: Context) {
    private val appContext = context.applicationContext ?: context

    data class Release(
        val tag: String,
        val name: String,
        val notes: String,
        val prerelease: Boolean,
        val apkUrl: String?,
        val apkName: String?,
        val apkSize: Long,
        val publishedAt: String,
    )

    data class Verified(val file: File, val versionName: String, val versionCode: Long)

    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .callTimeout(180, TimeUnit.SECONDS)
            .build()
    }

    fun releases(includePre: Boolean): List<Release> {
        val req = Request.Builder()
            .url(API)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "ClearStarter")
            .build()
        val text = client.newCall(req).execute().use { r ->
            if (r.code == 403) error("GitHub 限制了访问频率，过一会儿再试")
            if (r.code == 404) error("看不到发布页：仓库现在没有公开。拿到新安装包后，用下面的“从文件安装”核对签名再装")
            if (!r.isSuccessful) error("GitHub 返回 ${r.code}")
            val body = r.body
            val declared = body.contentLength()
            if (declared > MAX_RELEASE_JSON) error("发布信息体积异常")
            body.byteStream().use { ins -> readLimitedUtf8(ins, MAX_RELEASE_JSON) }
        }
        return parse(text).filter { includePre || !it.prerelease }
    }

    fun download(release: Release, onProgress: (Long, Long) -> Unit): File {
        val url = release.apkUrl ?: error("这个版本没有安装包")
        require(isTrustedApkUrl(url)) { "下载地址不是可信的 HTTPS 发布链接" }
        val dir = File(appContext.cacheDir, "update").apply { mkdirs() }
        val safeName = (release.apkName ?: "update.apk").replace(Regex("[^A-Za-z0-9._-]"), "_")
        val out = Files.createTempFile(dir.toPath(), "dl-", "-$safeName").toFile()
        var succeeded = false
        try {
            val call = client.newCall(Request.Builder().url(url).header("User-Agent", "ClearStarter").build())
            call.execute().use { r ->
                if (!r.isSuccessful) error("下载失败（${r.code}）")
                require(isTrustedApkUrl(r.request.url.toString())) { "重定向后的下载地址不在可信域名内" }
                val body = r.body
                val total = body.contentLength()
                if (total > MAX_APK) error("安装包超过安全体积上限")
                var done = 0L
                body.byteStream().use { ins ->
                    out.outputStream().use { os ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            if (Thread.currentThread().isInterrupted) throw InterruptedException("下载已取消")
                            val n = ins.read(buf)
                            if (n < 0) break
                            done += n
                            if (done > MAX_APK) error("安装包太大")
                            os.write(buf, 0, n)
                            onProgress(done, total)
                        }
                        os.fd.sync()
                    }
                }
                if (total > 0 && done != total) error("下载不完整（$done / $total）")
            }
            succeeded = true
            return out
        } finally {
            if (!succeeded) out.delete()
        }
    }

    /** 用户选的安装包（文件管理器、聊天软件里收到的）：复制到独立临时文件再核对，失败时不覆盖之前已核验的包。 */
    fun fromFile(uri: Uri): Verified {
        val dir = File(appContext.cacheDir, "update").apply { mkdirs() }
        val out = Files.createTempFile(dir.toPath(), "picked-", ".apk").toFile()
        var verified: Verified? = null
        try {
            val ins = appContext.contentResolver.openInputStream(uri) ?: error("打不开这个文件")
            ins.use { i ->
                out.outputStream().use { os ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = i.read(buf)
                        if (n < 0) break
                        done += n
                        if (done > MAX_APK) error("安装包太大")
                        os.write(buf, 0, n)
                    }
                    os.fd.sync()
                }
            }
            verified = verify(out)
            pruneCache(dir, keep = out)
            return verified
        } finally {
            if (verified == null) out.delete()
        }
    }

    /** 核对下载的安装包：包名、版本号比现在新、禁止多签名、完整签名证书集合与已安装的一致。失败抛出原因。 */
    fun verify(file: File): Verified {
        val pm = appContext.packageManager
        val archive = getPackageArchiveInfoCompat(pm, file.path) ?: error("不是有效的安装包")
        if (archive.packageName != appContext.packageName) error("包名不对（${archive.packageName}）")
        val installed = getPackageInfoCompat(pm, appContext.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        val newCode = PackageInfoCompat.getLongVersionCode(archive)
        val oldCode = PackageInfoCompat.getLongVersionCode(installed)
        if (newCode <= oldCode) error("不比现在的新（$newCode ≤ $oldCode）")
        val archiveSigning = archive.signingInfo ?: error("安装包缺少签名信息")
        val installedSigning = installed.signingInfo ?: error("读取已安装签名信息失败")
        if (archiveSigning.hasMultipleSigners()) error("安装包包含多个签名证书，已拒绝")
        val archiveSigners = signerDigests(archive)
        val installedSigners = signerDigests(installed)
        if (archiveSigners.isEmpty() || archiveSigners != installedSigners) {
            error("签名证书和已安装的不一致，不能覆盖安装")
        }
        pruneCache(file.parentFile, keep = file)
        return Verified(file, archive.versionName.orEmpty(), newCode)
    }

    private fun signerDigests(info: PackageInfo): Set<String> {
        val signers = info.signingInfo?.apkContentsSigners.orEmpty()
        if (signers.isEmpty()) return emptySet()
        val md = MessageDigest.getInstance("SHA-256")
        return signers.map { sig ->
            md.reset()
            md.digest(sig.toByteArray()).joinToString("") { b -> "%02x".format(b) }
        }.toSet()
    }

    private fun pruneCache(dir: File?, keep: File) {
        if (dir == null || !dir.isDirectory) return
        val keepPath = try { keep.canonicalPath } catch (_: IOException) { keep.absolutePath }
        dir.listFiles().orEmpty().forEach { f ->
            val path = try { f.canonicalPath } catch (_: IOException) { f.absolutePath }
            if (path != keepPath) f.delete()
        }
    }

    /** 交给系统安装器；没有“安装未知应用”权限时先打开授权页，返回 false。 */
    fun install(v: Verified): Boolean {
        if (!appContext.packageManager.canRequestPackageInstalls()) {
            appContext.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${appContext.packageName}".toUri())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            return false
        }
        val uri = FileProvider.getUriForFile(appContext, "${appContext.packageName}.files", v.file)
        appContext.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        return true
    }

    fun installedVersion(): Pair<String, Long> {
        val info = getPackageInfoCompat(appContext.packageManager, appContext.packageName, 0)
        return info.versionName.orEmpty() to PackageInfoCompat.getLongVersionCode(info)
    }

    private fun getPackageInfoCompat(pm: PackageManager, packageName: String, flags: Int): PackageInfo =
        if (Build.VERSION.SDK_INT >= 33) {
            pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(packageName, flags)
        }

    private fun getPackageArchiveInfoCompat(pm: PackageManager, archivePath: String): PackageInfo? =
        if (Build.VERSION.SDK_INT >= 33) {
            pm.getPackageArchiveInfo(archivePath, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(archivePath, PackageManager.GET_SIGNING_CERTIFICATES)
        }

    private fun readLimitedUtf8(ins: java.io.InputStream, limit: Long): String {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0L
        while (true) {
            val n = ins.read(buf)
            if (n < 0) break
            total += n
            if (total > limit) error("响应内容超过安全上限")
            out.write(buf, 0, n)
        }
        return out.toString(Charsets.UTF_8.name())
    }

    companion object {
        const val REPO = "OWNER/ClearStarter"
        private const val API = "https://api.github.com/repos/$REPO/releases?per_page=10"
        private const val MAX_APK = 80L * 1024 * 1024
        private const val MAX_RELEASE_JSON = 2L * 1024 * 1024

        private val TRUSTED_HOSTS = setOf(
            "github.com",
            "objects.githubusercontent.com",
            "release-assets.githubusercontent.com",
            "github-releases.githubusercontent.com",
        )

        /** 校验更新包下载地址必须是 HTTPS 且属于可信 GitHub 发布域名白名单。 */
        fun isTrustedApkUrl(raw: String): Boolean {
            val url = raw.trim().toHttpUrlOrNull() ?: return false
            if (!url.isHttps) return false
            return url.host.lowercase(Locale.ROOT) in TRUSTED_HOSTS
        }

        fun parse(json: String): List<Release> {
            val arr = try {
                Json.parseToJsonElement(json) as? JsonArray
            } catch (_: Exception) {
                null
            } ?: return emptyList()
            return arr.mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                if ((o["draft"] as? JsonPrimitive)?.booleanOrNull == true) return@mapNotNull null
                fun s(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull.orEmpty()
                val apk = (o["assets"] as? JsonArray)
                    ?.mapNotNull { it as? JsonObject }
                    ?.firstOrNull { a -> (a["name"] as? JsonPrimitive)?.contentOrNull.orEmpty().endsWith(".apk") }
                val rawUrl = (apk?.get("browser_download_url") as? JsonPrimitive)?.contentOrNull
                val safeUrl = rawUrl?.takeIf(::isTrustedApkUrl)
                Release(
                    tag = s("tag_name"),
                    name = s("name").ifEmpty { s("tag_name") },
                    notes = s("body"),
                    prerelease = (o["prerelease"] as? JsonPrimitive)?.booleanOrNull == true,
                    apkUrl = safeUrl,
                    apkName = (apk?.get("name") as? JsonPrimitive)?.contentOrNull,
                    apkSize = (apk?.get("size") as? JsonPrimitive)?.longOrNull ?: 0L,
                    publishedAt = s("published_at").take(10),
                )
            }
        }
    }
}

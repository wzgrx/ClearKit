package io.github.wzgrx.clearkit.view

import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.channels.FileLock
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** 单个页面场景的悬浮胶囊停靠坐标（v2.5.0）。 */
data class HostFloatingPosition(
    val rightEdge: Boolean = true,
    val yFraction: Float = 0.62f,
)

/** 持久化位置快照：带单调递减防御的 `_reset` 修订号与按场景键索引的坐标表。 */
data class HostPositionSnapshot(
    val resetRevision: Long = 0L,
    val entries: Map<String, HostFloatingPosition> = emptyMap(),
)

/**
 * 多进程安全的悬浮胶囊位置原子持久化存储（v2.5.0，纯 JVM 可单测）：
 * - 通过伴随 `.lock` 文件的 `RandomAccessFile` + `FileChannel.lock()` 实现跨进程写互斥；
 * - 拒绝符号链接（`Files.isSymbolicLink`）与超大文件（封顶 [MAX_FILE_BYTES] = 64KiB）防恶意/异常污染；
 * - 维护 `_reset` 修订号：若用户执行过 [resetAll]，滞后旧快照的增量合并不会覆盖重置后的干净状态；
 * - 写入采用同目录临时文件 + `fd.sync()` + `ATOMIC_MOVE`（不支持原子移动时平滑回退 `REPLACE_EXISTING`）。
 */
class HostFloatingPositionStore(private val storeFile: File) {
    private val lockFile = File(storeFile.parentFile, "${storeFile.name}.lock")

    /** 读取当前磁盘快照；文件不存在、为符号链接、超限或损坏时安全回退空快照。 */
    fun load(): HostPositionSnapshot = withFileLock {
        readLocked()
    }

    /**
     * 增量合并写入若干场景位置：
     * 仅当磁盘当前 `_reset` 修订号 ≤ [expectedResetRevision] 时合并 `disk.entries + changed`；
     * 若磁盘已被另一进程重置（修订号更大），直接返回磁盘最新快照，绝不用陈旧缓存覆写重置结果。
     */
    @JvmOverloads
    fun mergeSave(
        changed: Map<String, HostFloatingPosition>,
        expectedResetRevision: Long = Long.MAX_VALUE,
    ): HostPositionSnapshot = withFileLock {
        val current = readLocked()
        if (current.resetRevision > expectedResetRevision) {
            return@withFileLock current
        }
        val merged = LinkedHashMap<String, HostFloatingPosition>(current.entries.size + changed.size)
        merged.putAll(current.entries)
        for ((k, pos) in changed) {
            val safeKey = sanitizeKey(k) ?: continue
            merged[safeKey] = HostFloatingPosition(
                rightEdge = pos.rightEdge,
                yFraction = if (pos.yFraction.isFinite()) pos.yFraction.coerceIn(0.05f, 0.95f) else 0.62f,
            )
        }
        val next = HostPositionSnapshot(resetRevision = current.resetRevision, entries = merged)
        writeLocked(next)
        next
    }

    /** 清空全部已保存位置并递增 `_reset` 修订号，阻止其他进程陈旧缓存回写。 */
    fun resetAll(): HostPositionSnapshot = withFileLock {
        val current = readLocked()
        val next = HostPositionSnapshot(resetRevision = current.resetRevision + 1L, entries = emptyMap())
        writeLocked(next)
        next
    }

    private fun readLocked(): HostPositionSnapshot {
        if (!storeFile.exists()) return HostPositionSnapshot()
        if (isSymlink(storeFile)) return HostPositionSnapshot()
        val len = storeFile.length()
        if (len <= 0L || len > MAX_FILE_BYTES) return HostPositionSnapshot()
        val raw = try {
            storeFile.readText(Charsets.UTF_8)
        } catch (_: Exception) {
            return HostPositionSnapshot()
        }
        return parseSnapshot(raw)
    }

    private fun writeLocked(snapshot: HostPositionSnapshot) {
        val parent = storeFile.parentFile
        if (parent != null && !parent.exists()) {
            parent.mkdirs()
        }
        if (isSymlink(storeFile)) {
            throw SecurityException("拒绝写入符号链接位置文件：${storeFile.name}")
        }
        val payload = formatSnapshot(snapshot).toByteArray(Charsets.UTF_8)
        if (payload.size > MAX_FILE_BYTES) {
            throw IllegalStateException("悬浮位置数据超出容量上限（${payload.size} > $MAX_FILE_BYTES）")
        }
        val tmp = File(storeFile.parentFile, "${storeFile.name}.${System.nanoTime()}.tmp")
        if (isSymlink(tmp)) {
            throw SecurityException("临时文件不可为符号链接：${tmp.name}")
        }
        try {
            FileOutputStream(tmp).use { fos ->
                fos.write(payload)
                fos.flush()
                fos.fd.sync()
            }
            moveAtomically(tmp, storeFile)
        } finally {
            if (tmp.exists()) {
                tmp.delete()
            }
        }
    }

    private fun moveAtomically(src: File, dst: File) {
        val srcPath = src.toPath()
        val dstPath = dst.toPath()
        try {
            Files.move(srcPath, dstPath, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: Exception) {
            Files.move(srcPath, dstPath, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun <T> withFileLock(block: () -> T): T {
        val parent = lockFile.parentFile
        if (parent != null && !parent.exists()) {
            parent.mkdirs()
        }
        if (isSymlink(lockFile)) {
            throw SecurityException("拒绝使用符号链接锁文件：${lockFile.name}")
        }
        val mutex = processLocks.computeIfAbsent(lockKey(lockFile)) { Any() }
        return synchronized(mutex) {
            RandomAccessFile(lockFile, "rw").use { raf ->
                var lock: FileLock? = null
                try {
                    lock = raf.channel.lock()
                    block()
                } finally {
                    try {
                        lock?.release()
                    } catch (_: Exception) {
                        // 锁释放异常忽略，避免掩盖主异常。
                    }
                }
            }
        }
    }

    private fun isSymlink(file: File): Boolean = try {
        Files.isSymbolicLink(file.toPath())
    } catch (_: Exception) {
        false
    }

    private fun sanitizeKey(raw: String): String? {
        val cleaned = raw.trim().replace('\n', '_').replace('\r', '_').replace('=', '_')
        if (cleaned.isEmpty() || cleaned == RESET_KEY) return null
        return cleaned.take(96)
    }

    internal fun parseSnapshot(text: String): HostPositionSnapshot {
        var resetRev = 0L
        val map = LinkedHashMap<String, HostFloatingPosition>()
        for (line in text.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
            val sep = trimmed.indexOf('=')
            if (sep <= 0) continue
            val key = trimmed.substring(0, sep).trim()
            val value = trimmed.substring(sep + 1).trim()
            if (key == RESET_KEY) {
                resetRev = value.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                continue
            }
            val comma = value.indexOf(',')
            if (comma <= 0) continue
            val side = value.substring(0, comma).trim()
            val y = value.substring(comma + 1).trim().toFloatOrNull() ?: continue
            if (!y.isFinite()) continue
            val rightEdge = side != "L"
            map[key] = HostFloatingPosition(rightEdge = rightEdge, yFraction = y.coerceIn(0.05f, 0.95f))
        }
        return HostPositionSnapshot(resetRevision = resetRev, entries = map)
    }

    internal fun formatSnapshot(snapshot: HostPositionSnapshot): String = buildString {
        append(RESET_KEY).append('=').append(snapshot.resetRevision).append('\n')
        for ((key, pos) in snapshot.entries) {
            val safeKey = sanitizeKey(key) ?: continue
            val side = if (pos.rightEdge) "R" else "L"
            val y = String.format(Locale.US, "%.4f", pos.yFraction.coerceIn(0.05f, 0.95f))
            append(safeKey).append('=').append(side).append(',').append(y).append('\n')
        }
    }

    companion object {
        const val MAX_FILE_BYTES = 65_536L
        const val RESET_KEY = "_reset"
        private val processLocks = ConcurrentHashMap<String, Any>()

        private fun lockKey(file: File): String = try {
            file.canonicalPath
        } catch (_: Exception) {
            file.absoluteFile.normalize().path
        }
    }
}

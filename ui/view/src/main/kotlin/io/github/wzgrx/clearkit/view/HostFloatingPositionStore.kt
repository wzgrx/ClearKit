package io.github.wzgrx.clearkit.view

import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.channels.FileLock
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale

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
 * - 通过伴随 `.lock` 文件的 `RandomAccessFile` + `FileChannel.lock()` 与固定 64 槽分段互斥锁实现进程内外写互斥；
 * - 拒绝符号链接（`Files.isSymbolicLink`）与超大文件（封顶 [MAX_FILE_BYTES] = 64KiB）防恶意/异常污染；
 * - 区分“文件首次不存在”与“已有文件读取/超容异常”：读异常绝不覆盖原文件；
 * - 场景键采用可逆百分号编码（`%` / `#` / `=` / `\r` / `\n`），完整保留 `#` 前缀键且杜绝 `a=b` 与 `a_b` 碰撞；
 * - 维护 `_reset` 修订号与 `Long.MAX_VALUE` 防溢出保护：若用户执行过 [resetAll]，滞后旧快照的增量合并不会覆盖重置后的干净状态；
 * - 写入采用同目录临时文件 + `fd.sync()` + `ATOMIC_MOVE`（不支持原子移动时平滑回退 `REPLACE_EXISTING`）。
 */
class HostFloatingPositionStore(private val storeFile: File) {
    private val lockFile = File(storeFile.parentFile, "${storeFile.name}.lock")

    /** 读取当前磁盘快照；文件不存在、为符号链接、超限或损坏时安全回退空快照且不破坏原文件。 */
    fun load(): HostPositionSnapshot = withFileLock {
        try {
            readLockedStrict()
        } catch (_: Exception) {
            HostPositionSnapshot()
        }
    }

    /**
     * 增量合并写入若干场景位置：
     * 仅当磁盘当前 `_reset` 修订号 ≤ [expectedResetRevision] 时合并 `disk.entries + changed`；
     * 若磁盘已被另一进程重置（修订号更大），直接返回磁盘最新快照，绝不用陈旧缓存覆写重置结果；
     * 若已有磁盘文件超容、为符号链接或读取失败，立即抛出异常中止写入，绝不覆盖原文件。
     */
    @JvmOverloads
    fun mergeSave(
        changed: Map<String, HostFloatingPosition>,
        expectedResetRevision: Long = Long.MAX_VALUE,
    ): HostPositionSnapshot = withFileLock {
        val current = readLockedStrict()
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

    /** 清空全部已保存位置并递增 `_reset` 修订号，阻止其他进程陈旧缓存回写（防 `Long.MAX_VALUE` 溢出）。 */
    fun resetAll(): HostPositionSnapshot = withFileLock {
        val current = readLockedStrict()
        check(current.resetRevision < Long.MAX_VALUE) {
            "悬浮位置重置版本已达到上限"
        }
        val next = HostPositionSnapshot(resetRevision = current.resetRevision + 1L, entries = emptyMap())
        writeLocked(next)
        next
    }

    private fun readLockedStrict(): HostPositionSnapshot {
        if (isSymlink(storeFile)) {
            throw SecurityException("拒绝读取符号链接位置文件：${storeFile.name}")
        }
        if (!storeFile.exists()) return HostPositionSnapshot()
        val len = storeFile.length()
        check(len in 1L..MAX_FILE_BYTES) {
            "悬浮位置文件长度异常（$len 字节，上限 $MAX_FILE_BYTES）"
        }
        val raw = storeFile.readText(Charsets.UTF_8)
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
        val mutex = mutexFor(lockFile)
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
        if (raw.isBlank() || raw != raw.trim()) return null
        if (raw == RESET_KEY || raw.length > MAX_KEY_LENGTH) return null
        return raw
    }

    internal fun parseSnapshot(text: String): HostPositionSnapshot {
        var resetRev = 0L
        var hasValidReset = false
        var encodedKeys = false
        var seenContent = false
        val map = LinkedHashMap<String, HostFloatingPosition>()
        for (line in text.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue
            if (trimmed.startsWith("#")) {
                // 仅带 v2 格式头的文件启用百分号解码；旧格式原样保留字面键（如 %41 不与 A 碰撞）
                if (!seenContent && trimmed == FORMAT_V2_HEADER) {
                    encodedKeys = true
                }
                continue
            }
            seenContent = true
            val sep = trimmed.indexOf('=')
            if (sep <= 0) continue
            val rawKey = trimmed.substring(0, sep).trim()
            val value = trimmed.substring(sep + 1).trim()
            if (rawKey == RESET_KEY) {
                val parsed = value.toLongOrNull()
                if (parsed != null && parsed >= 0L) {
                    if (!hasValidReset || parsed > resetRev) {
                        resetRev = parsed
                        hasValidReset = true
                    }
                }
                continue
            }
            val decodedKey = if (encodedKeys) decodeKey(rawKey) else rawKey
            if (decodedKey.isEmpty() || decodedKey == RESET_KEY || decodedKey.length > MAX_KEY_LENGTH) continue
            val comma = value.indexOf(',')
            if (comma <= 0) continue
            val side = value.substring(0, comma).trim()
            val rightEdge = when (side) {
                "L" -> false
                "R" -> true
                else -> continue
            }
            val y = value.substring(comma + 1).trim().toFloatOrNull() ?: continue
            if (!y.isFinite()) continue
            map[decodedKey] = HostFloatingPosition(rightEdge = rightEdge, yFraction = y.coerceIn(0.05f, 0.95f))
        }
        return HostPositionSnapshot(resetRevision = resetRev, entries = map)
    }

    internal fun formatSnapshot(snapshot: HostPositionSnapshot): String = buildString {
        append(FORMAT_V2_HEADER).append('\n')
        append(RESET_KEY).append('=').append(snapshot.resetRevision).append('\n')
        for ((key, pos) in snapshot.entries) {
            val safeKey = sanitizeKey(key) ?: continue
            val side = if (pos.rightEdge) "R" else "L"
            val y = String.format(Locale.US, "%.4f", pos.yFraction.coerceIn(0.05f, 0.95f))
            append(encodeKey(safeKey)).append('=').append(side).append(',').append(y).append('\n')
        }
    }

    companion object {
        const val MAX_FILE_BYTES = 65_536L
        const val MAX_KEY_LENGTH = 96
        const val RESET_KEY = "_reset"
        internal const val FORMAT_V2_HEADER = "# clearkit-pos-v2"
        private const val LOCK_STRIPES = 64
        private val processLocks = Array(LOCK_STRIPES) { Any() }

        private fun mutexFor(file: File): Any = processLocks[lockKey(file).hashCode() and (LOCK_STRIPES - 1)]

        private fun lockKey(file: File): String = try {
            file.canonicalPath
        } catch (_: Exception) {
            file.absoluteFile.normalize().path
        }

        internal fun encodeKey(key: String): String = buildString(key.length) {
            for (ch in key) {
                when (ch) {
                    '%' -> append("%25")
                    '#' -> append("%23")
                    '=' -> append("%3D")
                    '\n' -> append("%0A")
                    '\r' -> append("%0D")
                    else -> append(ch)
                }
            }
        }

        internal fun decodeKey(encoded: String): String {
            if ('%' !in encoded) return encoded
            val out = StringBuilder(encoded.length)
            var i = 0
            while (i < encoded.length) {
                val ch = encoded[i]
                if (ch == '%' && i + 2 < encoded.length) {
                    val hi = Character.digit(encoded[i + 1], 16)
                    val lo = Character.digit(encoded[i + 2], 16)
                    if (hi >= 0 && lo >= 0) {
                        out.append(((hi shl 4) or lo).toChar())
                        i += 3
                        continue
                    }
                }
                out.append(ch)
                i++
            }
            return out.toString()
        }
    }
}

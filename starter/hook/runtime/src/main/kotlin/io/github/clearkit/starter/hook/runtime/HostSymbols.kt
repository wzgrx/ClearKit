package io.github.clearkit.starter.hook.runtime

import io.github.clearkit.starter.symbols.SymbolCatalog
import io.github.libxposed.api.XposedInterface
import io.github.wzgrx.dexadapt.ClassSymbol
import io.github.wzgrx.dexadapt.FieldSymbol
import io.github.wzgrx.dexadapt.MethodSymbol
import io.github.wzgrx.dexadapt.Symbol
import io.github.wzgrx.dexadapt.SymbolTable
import io.github.wzgrx.dexadapt.android.RemoteFileTableChannel
import io.github.wzgrx.dexadapt.runtime.SymbolLinker
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.lang.reflect.Executable
import java.lang.reflect.Field

/**
 * 【宿主】进程里把符号表变成反射对象：委托 DexAdapt v0.18.0 的 [SymbolLinker] 与 [RemoteFileTableChannel]，
 * 按 `(packageName, channel, versionCode)` 隔离读取远程表并支持热替换。
 */
class HostSymbols(table: SymbolTable?, private val loader: ClassLoader) {
    // 推测的位置（本机适配解析不到时的分级回退）只给有契约的方法符号用：它们的 Hook 先观察，契约验证通过才起作用
    private val linker = SymbolLinker(
        table, loader, unsupported = "此版本【宿主】未适配", log = { ModuleLog.w(it) },
        useGuess = { id -> id in SymbolCatalog.catalog.contracts },
    )

    private val classSymbolsById: Map<String, ClassSymbol> by lazy {
        SymbolCatalog.all.filterIsInstance<ClassSymbol>().associateBy { it.id }
    }

    /** 类型化访问器（生成的 [io.github.clearkit.starter.hook.runtime.access.HostAccess]）：代替按名字反射，跟着换表。 */
    val access by lazy { io.github.clearkit.starter.hook.runtime.access.HostAccess(linker, SymbolCatalog.catalog) }

    /** 当前用的表；本机适配在【宿主】运行中完成时会被换成新表（[replace]）。 */
    val table: SymbolTable? get() = linker.table
    val supported: Boolean get() = linker.supported

    /** 换成新表（热适配）：连同按旧表查过的结果一起换掉。 */
    fun replace(newTable: SymbolTable) = linker.replace(newTable)

    fun clazz(symbol: ClassSymbol): Class<*> = linker.clazz(symbol)
    fun method(symbol: MethodSymbol): Executable = linker.method(symbol)
    fun methodOrNull(symbol: MethodSymbol): Executable? = linker.methodOrNull(symbol).also { if (it == null) MissRecorder.note(symbol.id) }
    fun field(symbol: FieldSymbol): Field = linker.field(symbol)
    fun available(symbol: Symbol): Boolean = linker.available(symbol).also { if (!it) MissRecorder.note(symbol.id) }

    /** [member]（[method] 等查出来的对象）是哪个符号。 */
    fun idOf(member: Any): String? = linker.idOf(member)

    /** 契约里的类型：`$id` 是类符号（O(1) 查表），否则是类名（按【宿主】的 ClassLoader 加载）。 */
    fun classOf(ref: String): Class<*>? {
        return try {
            if (ref.startsWith("$")) {
                val symbol = classSymbolsById[ref.removePrefix("$")] ?: return null
                clazz(symbol)
            } else {
                Class.forName(ref, false, loader)
            }
        } catch (_: Exception) {
            null
        } catch (_: LinkageError) {
            null
        }
    }

    /** Why [symbol] cannot be used, or null if it can. */
    fun problem(symbol: Symbol): String? = linker.problem(symbol)

    companion object {
        /**
         * 读 App 本机适配写进 LSPosed 远程文件的符号表：
         * 优先按 `(hostPackage, channel, versionCode)` 隔离文件名读取，兼容历史 `symbols-<versionCode>.json`；
         * 强制校验版本号与包名（非空时），防止多渠道同版本码互相覆盖。
         */
        fun loadRemote(
            xposed: XposedInterface,
            versionCode: Long,
            hostPackage: String = "",
            channel: String = "",
        ): SymbolTable? {
            val channelReader = RemoteFileTableChannel(
                object : RemoteFileTableChannel.Backend {
                    override fun listFiles(): List<String> = emptyList()
                    override fun readText(name: String): String? = readRemoteFile(xposed, name)
                },
            )
            val candidates = buildList {
                if (hostPackage.isNotBlank()) {
                    add(RemoteFileTableChannel.fileNameFor(hostPackage, versionCode, channel))
                }
                add(SymbolTable.remoteFileName(versionCode))
            }.distinct()
            for (name in candidates) {
                val parsed = channelReader.readRaw(name) ?: continue
                if (parsed.versionCode != versionCode) continue
                if (hostPackage.isNotBlank() && parsed.packageName.isNotEmpty() && parsed.packageName != hostPackage) continue
                return parsed
            }
            return null
        }

        private fun readRemoteFile(xposed: XposedInterface, name: String): String? = try {
            val pfd = xposed.openRemoteFile(name)
            pfd.use { descriptor ->
                FileInputStream(descriptor.fileDescriptor).bufferedReader(Charsets.UTF_8).use { reader ->
                    reader.readText()
                }
            }.takeIf { it.isNotBlank() }
        } catch (_: FileNotFoundException) {
            null
        } catch (e: Exception) {
            ModuleLog.w("adapted symbol table $name unreadable: ${e.message}")
            null
        }

        /** Loads the bundled table for [versionCode] from the module's own class path. */
        fun loadTable(versionCode: Long): SymbolTable? {
            val stream = HostSymbols::class.java.classLoader?.getResourceAsStream(SymbolTable.resourcePath(versionCode)) ?: return null
            return try {
                stream.bufferedReader(Charsets.UTF_8).use { SymbolTable.fromJson(it.readText()) }
            } catch (e: Exception) {
                ModuleLog.e("symbol table $versionCode unreadable", e)
                null
            }
        }
    }
}

/**
 * 安装功能时记下它想用、却在当前表里找不到的可选符号（[HostSymbols.methodOrNull]、[HostSymbols.available] 落空）。
 * 底层复用 DexAdapt [SymbolLinker.MissRecorder]；换上新表后这些符号找得到了，就把功能撤下重装（热适配）。
 */
object MissRecorder {
    private val sink = ThreadLocal<SymbolLinker.MissRecorder?>()

    fun note(id: String) {
        sink.get()?.record(id)
    }

    internal fun <T> recording(into: MutableSet<String>, block: () -> T): T {
        val previous = sink.get()
        val current = SymbolLinker.MissRecorder()
        sink.set(current)
        try {
            return block()
        } finally {
            val captured = current.snapshot()
            into.addAll(captured)
            if (previous != null) {
                captured.forEach(previous::record)
                sink.set(previous)
            } else {
                sink.remove()
            }
        }
    }
}

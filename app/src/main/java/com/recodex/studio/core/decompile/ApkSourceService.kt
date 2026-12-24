package com.recodex.studio.core.decompile

import com.recodex.studio.core.apk.ApkAnalyzer
import com.recodex.studio.core.dex.DexFileData
import com.recodex.studio.core.dex.DexParser
import com.recodex.studio.core.dex.SmaliDisassembler
import jadx.api.DecompilationMode
import jadx.api.JadxArgs
import jadx.api.JadxDecompiler
import java.io.File

data class DecompiledClass(
    val javaName: String,
    val javaSource: String,
    val methods: List<String>,
    val error: String? = null,
    val engine: String = "JADX ${JadxDecompiler.getVersion()}",
)

/**
 * On-demand source views for an imported APK:
 *  - Smali: RECODEX's own DEX disassembler.
 *  - Java: JADX, running fully on device.
 * All results are labelled reconstructed; they are never the original source.
 */
class ApkSourceService(private val apkFile: File, private val cacheDir: File) {
    private val dexCache = LinkedHashMap<String, DexFileData>()
    private val javaCache = LinkedHashMap<String, DecompiledClass>()
    private val lock = Any()

    fun reset() = synchronized(lock) {
        dexCache.clear()
        javaCache.clear()
    }

    fun dex(dexName: String): DexFileData = synchronized(lock) {
        dexCache[dexName]?.let {
            // refresh LRU order
            dexCache.remove(dexName)
            dexCache[dexName] = it
            return it
        }
        val bytes = ApkAnalyzer.readZipEntry(apkFile, dexName, 64 * 1024 * 1024)
            ?: throw IllegalStateException("$dexName is missing from the APK")
        val parsed = DexParser.parse(dexName, bytes)
        dexCache[dexName] = parsed
        if (dexCache.size > 2) dexCache.remove(dexCache.keys.first())
        parsed
    }

    fun smali(dexName: String, descriptor: String): String {
        val dex = dex(dexName)
        val cls = dex.findClass(descriptor) ?: throw IllegalStateException("Class $descriptor was not found in $dexName")
        return SmaliDisassembler.disassembleClass(dex, cls)
    }

    /** Returns the reconstructed Java view. JADX is loaded once per class and cached in memory. */
    fun java(javaName: String): DecompiledClass = synchronized(lock) {
        javaCache[javaName]?.let {
            javaCache.remove(javaName)
            javaCache[javaName] = it
            return it
        }
        val result = try {
            decompileWithJadx(javaName)
        } catch (e: Throwable) {
            DecompiledClass(
                javaName = javaName,
                javaSource = "// RECODEX could not reconstruct this class.\n// ${e.javaClass.simpleName}: ${e.message}\n",
                methods = emptyList(),
                error = e.message ?: e.javaClass.simpleName,
            )
        }
        javaCache[javaName] = result
        if (javaCache.size > 24) javaCache.remove(javaCache.keys.first())
        result
    }

    private fun decompileWithJadx(javaName: String): DecompiledClass {
        val workDir = File(cacheDir, "jadx_work").apply { mkdirs() }
        val args = JadxArgs().apply {
            setInputFile(apkFile)
            setOutDir(workDir)
            setSkipResources(true)
            setSkipSources(false)
            setThreadsCount(Runtime.getRuntime().availableProcessors().coerceIn(1, 4))
            // AUTO tries full restructuring first and only degrades when a method is inconsistent.
            setDecompilationMode(DecompilationMode.AUTO)
        }
        JadxDecompiler(args).use { decompiler ->
            decompiler.load()
            val cls = decompiler.searchJavaClassByOrigFullName(javaName)
                ?: decompiler.classes.firstOrNull { it.fullName == javaName }
                ?: return DecompiledClass(
                    javaName = javaName,
                    javaSource = "// RECODEX: JADX did not produce a class for $javaName.\n// The class may be synthetic, an inner class, or fully obfuscated.\n",
                    methods = emptyList(),
                    error = "Class not found by JADX",
                )
            val code = try {
                cls.code
            } catch (e: Throwable) {
                "// RECODEX: JADX failed to generate code for $javaName.\n// ${e.javaClass.simpleName}: ${e.message}\n"
            }
            val methods = try {
                cls.methods.map { m ->
                    val argsStr = m.arguments.joinToString(", ") { it.toString() }
                    "${m.name}($argsStr): ${m.returnType}"
                }
            } catch (_: Throwable) { emptyList() }
            return DecompiledClass(
                javaName = javaName,
                javaSource = code,
                methods = methods,
                error = if (code.startsWith("// RECODEX:")) "JADX code generation failed" else null,
            )
        }
    }

    /** Class-level summary used as a safe fallback when JADX is unavailable. */
    fun signatures(dexName: String, descriptor: String): String {
        val dex = dex(dexName)
        val cls = dex.findClass(descriptor) ?: return ""
        return buildString {
            append("// Reconstructed signatures only (fallback view)\n")
            append("class ").append(cls.javaName).append(" {\n")
            cls.fields.forEach { append("  ").append(it.type).append(' ').append(it.name).append(";\n") }
            cls.methods.forEach { m ->
                append("  ").append(m.returnType).append(' ').append(m.name).append('(')
                    .append(m.parameters.joinToString(", ")).append(");\n")
            }
            append("}\n")
        }
    }
}

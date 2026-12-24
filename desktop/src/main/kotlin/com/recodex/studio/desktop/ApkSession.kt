package com.recodex.studio.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.recodex.studio.core.apk.AnalyzeOptions
import com.recodex.studio.core.apk.ApkAnalyzer
import com.recodex.studio.core.apk.ApkReport
import com.recodex.studio.core.apk.ClassRef
import com.recodex.studio.core.decompile.ApkSourceService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class SourceMode(val label: String) {
    Java("Java · JADX"),
    Smali("Smali"),
    Signatures("Signatures"),
}

object AnalyzerTab {
    const val OVERVIEW = 0
    const val MANIFEST = 1
    const val PERMISSIONS = 2
    const val COMPONENTS = 3
    const val RESOURCES = 4
    const val ASSETS = 5
    const val SIGNATURES = 6
    const val DEX_CLASSES = 7
    const val RECONSTRUCT = 8

    val titles = listOf(
        "Overview", "Manifest", "Permissions", "Components", "Resources",
        "Assets", "Signatures", "DEX & Classes", "Reconstruct",
    )
}

private data class CachedSource(
    val text: String,
    val meta: String,
    val warning: String?,
    val methods: List<String>,
)

/**
 * Holds one opened APK session for the desktop app: the parsed report, the on-demand
 * source service (JADX for Java, built-in engine for Smali) and the currently viewed class.
 */
class ApkSession(
    private val scope: CoroutineScope,
    private val cacheDir: File,
    private val onAnalyzed: (File, ApkReport) -> Unit,
) {
    var file by mutableStateOf<File?>(null); private set
    var report by mutableStateOf<ApkReport?>(null); private set
    var running by mutableStateOf(false); private set
    var progress by mutableStateOf(0f); private set
    var stage by mutableStateOf(""); private set
    var error by mutableStateOf<String?>(null); private set

    var tab by mutableStateOf(AnalyzerTab.OVERVIEW)
    var classQuery by mutableStateOf("")
    var resourceQuery by mutableStateOf("")
    var permissionQuery by mutableStateOf("")

    var selectedClass by mutableStateOf<ClassRef?>(null); private set
    var sourceMode by mutableStateOf(SourceMode.Java); private set
    var sourceText by mutableStateOf(""); private set
    var sourceMeta by mutableStateOf(""); private set
    var sourceWarning by mutableStateOf<String?>(null); private set
    var sourceError by mutableStateOf<String?>(null); private set
    var sourceMethods by mutableStateOf<List<String>>(emptyList()); private set
    var sourceLoading by mutableStateOf(false); private set

    private var service: ApkSourceService? = null
    private val sourceCache = HashMap<String, CachedSource>()
    private var loadToken = 0

    fun open(f: File, startAnalysis: Boolean = true) {
        file = f
        report = null
        error = null
        running = false
        progress = 0f
        stage = ""
        tab = AnalyzerTab.OVERVIEW
        classQuery = ""
        resourceQuery = ""
        permissionQuery = ""
        selectedClass = null
        sourceMode = SourceMode.Java
        sourceCache.clear()
        clearSource()
        service = ApkSourceService(f, cacheDir)
        if (startAnalysis) analyze()
    }

    fun analyze() {
        val f = file ?: return
        if (running) return
        running = true
        error = null
        report = null
        selectedClass = null
        progress = 0f
        stage = "Starting…"
        sourceCache.clear()
        clearSource()
        service = ApkSourceService(f, cacheDir)
        scope.launch {
            val outcome = runCatching {
                withContext(Dispatchers.IO) {
                    ApkAnalyzer.analyze(
                        f,
                        AnalyzeOptions(onProgress = { p, s ->
                            progress = p
                            stage = s
                        }),
                    )
                }
            }
            outcome.fold(
                onSuccess = { r ->
                    report = r
                    selectedClass = null
                    if (r.classes.isNotEmpty()) {
                        // Pre-select nothing, but keep the query ready for the class list.
                    }
                    onAnalyzed(f, r)
                },
                onFailure = { e ->
                    error = e.message ?: e.javaClass.simpleName
                },
            )
            progress = 1f
            stage = if (error == null) "Done" else "Failed"
            running = false
        }
    }

    fun selectClass(cls: ClassRef) {
        selectedClass = cls
        tab = AnalyzerTab.RECONSTRUCT
        loadSource()
    }

    fun changeSourceMode(mode: SourceMode) {
        if (sourceMode == mode) return
        sourceMode = mode
        loadSource()
    }

    fun loadSource() {
        val cls = selectedClass ?: return
        val svc = service
        val token = ++loadToken
        if (svc == null) {
            sourceError = "Open and analyze an APK before loading a class."
            sourceLoading = false
            return
        }
        val mode = sourceMode
        val key = "${cls.dexName}|${cls.descriptor}|${mode.name}"
        sourceCache[key]?.let { view ->
            applySource(view)
            sourceLoading = false
            return
        }
        sourceLoading = true
        sourceError = null
        sourceWarning = null
        sourceText = ""
        sourceMeta = ""
        sourceMethods = emptyList()
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    when (mode) {
                        SourceMode.Java -> {
                            val r = svc.java(cls.className)
                            CachedSource(
                                text = r.javaSource,
                                meta = "Reconstructed Java · ${r.engine} · not the original source",
                                warning = r.error,
                                methods = r.methods,
                            )
                        }
                        SourceMode.Smali -> CachedSource(
                            text = svc.smali(cls.dexName, cls.descriptor),
                            meta = "Smali disassembly · RECODEX DEX engine",
                            warning = null,
                            methods = emptyList(),
                        )
                        SourceMode.Signatures -> CachedSource(
                            text = svc.signatures(cls.dexName, cls.descriptor),
                            meta = "Signatures only · RECODEX DEX engine",
                            warning = null,
                            methods = emptyList(),
                        )
                    }
                }
            }
            if (token != loadToken) return@launch
            outcome.fold(
                onSuccess = { view ->
                    sourceCache[key] = view
                    applySource(view)
                },
                onFailure = { e ->
                    sourceError = e.message ?: e.javaClass.simpleName
                },
            )
            sourceLoading = false
        }
    }

    private fun applySource(view: CachedSource) {
        sourceText = view.text
        sourceMeta = view.meta
        sourceWarning = view.warning
        sourceMethods = view.methods
        sourceError = null
    }

    private fun clearSource() {
        loadToken++
        sourceLoading = false
        sourceText = ""
        sourceMeta = ""
        sourceWarning = null
        sourceError = null
        sourceMethods = emptyList()
    }
}

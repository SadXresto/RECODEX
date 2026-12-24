package com.recodex.studio.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.recodex.studio.RecodexApplication
import com.recodex.studio.core.proto.ProtoParser
import com.recodex.studio.data.AnalysisEntity
import com.recodex.studio.data.CodeFileEntity
import com.recodex.studio.data.ProjectEntity
import com.recodex.studio.data.RecodexRepository
import com.recodex.studio.data.SafeNames
import com.recodex.studio.data.StorageUsage
import com.recodex.studio.data.TranslationEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ImportedText(val displayName: String, val text: String)

/** Shared workspace state for every RECODEX screen. All storage work stays on this device. */
class WorkspaceViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as RecodexApplication
    val repo: RecodexRepository = app.repository
    private val prefs = application.getSharedPreferences("recodex_settings", Context.MODE_PRIVATE)

    val projects: StateFlow<List<ProjectEntity>> = repo.observeProjects()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val recentAnalyses: StateFlow<List<AnalysisEntity>> = repo.observeRecentAnalyses(12)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val recentTranslations: StateFlow<List<TranslationEntity>> = repo.observeRecentTranslations(12)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val translations: StateFlow<List<TranslationEntity>> = repo.observeAllTranslations()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val codeFiles: StateFlow<List<CodeFileEntity>> = repo.observeCodeFiles()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _storage = MutableStateFlow(StorageUsage())
    val storage: StateFlow<StorageUsage> = _storage.asStateFlow()

    private val _lowRam = MutableStateFlow(prefs.getBoolean(KEY_LOW_RAM, false))
    val lowRam: StateFlow<Boolean> = _lowRam.asStateFlow()

    private val _busyLabel = MutableStateFlow<String?>(null)
    val busyLabel: StateFlow<String?> = _busyLabel.asStateFlow()

    private val _focusedProjectId = MutableStateFlow<Long?>(null)
    val focusedProjectId: StateFlow<Long?> = _focusedProjectId.asStateFlow()

    private val _focusedCodeFileId = MutableStateFlow<Long?>(null)
    val focusedCodeFileId: StateFlow<Long?> = _focusedCodeFileId.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    init {
        refreshStorage()
    }

    fun postMessage(text: String) {
        if (!_messages.tryEmit(text)) viewModelScope.launch { _messages.emit(text) }
    }

    fun focusProject(id: Long?) { _focusedProjectId.value = id }
    fun focusCodeFile(id: Long?) { _focusedCodeFileId.value = id }
    fun clearFocusedCodeFile() { _focusedCodeFileId.value = null }

    // ---------------------------------------------------------------- imports
    suspend fun importApk(uri: Uri): Long? {
        if (_busyLabel.value != null) return null
        _busyLabel.value = "Copying and validating APK…"
        val result = repo.importApk(uri, _lowRam.value)
        _busyLabel.value = null
        refreshStorage()
        return result.fold(
            onSuccess = { id ->
                postMessage("APK imported. Background analysis started.")
                id
            },
            onFailure = { e ->
                postMessage("Import failed: ${e.message ?: "unknown error"}")
                null
            },
        )
    }

    /** Imports and parses a .proto, validates it, then stores it as a PROTO project. */
    suspend fun importProto(uri: Uri): Long? {
        if (_busyLabel.value != null) return null
        _busyLabel.value = "Copying and validating .proto…"
        try {
            val imported = repo.importText(uri, setOf("proto")).getOrElse { e ->
                postMessage("Import failed: ${e.message ?: "unknown error"}")
                return null
            }
            val text = repo.readTextFile(imported.file.absolutePath).getOrElse { e ->
                imported.file.delete()
                postMessage("Could not read the imported file: ${e.message}")
                return null
            }
            try {
                ProtoParser(text, imported.displayName).parse()
            } catch (e: Exception) {
                imported.file.delete()
                postMessage("Proto parse error: ${e.message}")
                return null
            }
            val id = repo.createProtoProject(imported.displayName, imported, text)
            postMessage(".proto imported and parsed.")
            return id
        } finally {
            _busyLabel.value = null
            refreshStorage()
        }
    }

    suspend fun importSourceText(uri: Uri): ImportedText? {
        if (_busyLabel.value != null) return null
        _busyLabel.value = "Reading source file…"
        try {
            val allowed = setOf("kt", "kts", "java", "cpp", "cc", "cxx", "h", "hpp", "py", "js", "mjs")
            val imported = repo.importText(uri, allowed).getOrElse { e ->
                postMessage("Import failed: ${e.message ?: "unsupported file"}")
                return null
            }
            val text = repo.readTextFile(imported.file.absolutePath).getOrElse { e ->
                postMessage("Could not read the imported file: ${e.message}")
                return null
            }
            return ImportedText(imported.displayName, text)
        } finally {
            busyLabelReset()
            refreshStorage()
        }
    }

    private fun busyLabelReset() { _busyLabel.value = null }

    suspend fun readProtoProjectText(project: ProjectEntity): String? {
        return repo.readTextFile(project.originalPath).fold(
            onSuccess = { it },
            onFailure = { e -> postMessage("Could not open schema: ${e.message}"); null },
        )
    }

    // ---------------------------------------------------------------- exports
    suspend fun exportText(uri: Uri, content: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val stream = getApplication<Application>().contentResolver.openOutputStream(uri, "wt")
                ?: return@withContext false
            stream.use { it.write(content.toByteArray(Charsets.UTF_8)) }
            true
        } catch (e: Exception) {
            false
        }
    }

    // ---------------------------------------------------------------- project actions
    fun retryAnalysis(project: ProjectEntity) {
        viewModelScope.launch {
            if (repo.retryAnalysis(project.id, _lowRam.value)) postMessage("Analysis restarted.")
            else postMessage("Cannot retry: the stored APK copy is missing.")
        }
    }

    fun cancelAnalysis(projectId: Long) {
        repo.cancelAnalysis(projectId)
        postMessage("Cancellation requested.")
    }

    fun deleteProject(project: ProjectEntity) {
        viewModelScope.launch {
            repo.deleteProject(project)
            if (_focusedProjectId.value == project.id) _focusedProjectId.value = null
            refreshStorage()
            postMessage("Project '${project.name}' deleted (generated files and private copy removed).")
        }
    }

    fun renameProject(project: ProjectEntity, newName: String) {
        viewModelScope.launch {
            repo.renameProject(project, newName)
            postMessage("Project renamed.")
        }
    }

    fun saveCodeFile(file: CodeFileEntity) {
        viewModelScope.launch {
            repo.saveCodeFile(file)
            refreshStorage()
            postMessage("Document saved.")
        }
    }

    fun deleteTranslation(translation: TranslationEntity) {
        viewModelScope.launch {
            repo.db.translationDao().deleteById(translation.id)
            postMessage("Translation deleted from history.")
        }
    }

    // ---------------------------------------------------------------- storage & settings
    fun refreshStorage() {
        viewModelScope.launch {
            _storage.value = repo.storageUsage()
        }
    }

    fun setLowRam(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_LOW_RAM, enabled).apply()
        _lowRam.value = enabled
        postMessage(if (enabled) "Low-RAM mode on: APK import limit 160 MB." else "Low-RAM mode off: APK import limit 512 MB.")
    }

    fun clearGeneratedFiles() {
        viewModelScope.launch {
            val freed = repo.clearGenerated()
            refreshStorage()
            postMessage("Generated files cleared (${SafeNames.humanBytes(freed)} freed). Imported originals stay.")
        }
    }

    fun cleanTemporaryFiles() {
        viewModelScope.launch {
            val freed = repo.clearTemporaryFiles()
            refreshStorage()
            postMessage("Temporary files cleaned (${SafeNames.humanBytes(freed)} freed).")
        }
    }

    companion object {
        const val KEY_LOW_RAM = "low_ram"
        const val MAX_TEXT_IMPORT_MB = 2
    }
}

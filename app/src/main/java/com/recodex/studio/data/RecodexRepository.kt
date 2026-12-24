package com.recodex.studio.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.recodex.studio.core.apk.ApkReport
import com.recodex.studio.worker.ApkAnalysisWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.ZipFile

data class ImportedFile(val displayName: String, val file: File, val sizeBytes: Long)

data class StorageUsage(
    val importsBytes: Long = 0,
    val generatedBytes: Long = 0,
    val reportsBytes: Long = 0,
    val databaseBytes: Long = 0,
) {
    val totalBytes: Long get() = importsBytes + generatedBytes + reportsBytes + databaseBytes
}

class ImportException(message: String) : Exception(message)

/**
 * Owns app-private storage and database access. Originals are copied to files/imports and never
 * modified. Generated files go to files/generated/<project>. Reports go to files/reports.
 */
class RecodexRepository(private val context: Context, val db: RecodexDatabase) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    val filesDir: File = context.filesDir
    val importsDir = File(filesDir, "imports")
    val generatedDir = File(filesDir, "generated")
    val reportsDir = File(filesDir, "reports")
    val workManager: WorkManager get() = WorkManager.getInstance(context)

    companion object {
        const val MAX_APK_BYTES = 512L * 1024 * 1024
        const val MAX_APK_BYTES_LOW_RAM = 160L * 1024 * 1024
        const val MAX_TEXT_BYTES = 2L * 1024 * 1024
        const val WORK_PREFIX = "apk-analysis-"
        const val KEY_PROJECT_ID = "projectId"
        const val KEY_LOW_RAM = "lowRam"
        const val KEY_PROGRESS = "progress"
        const val KEY_STAGE = "stage"
        fun workName(projectId: Long) = "$WORK_PREFIX$projectId"
    }

    fun ensureDirectories() {
        listOf(importsDir, generatedDir, reportsDir).forEach { it.mkdirs() }
    }

    // ---------- Flows ----------
    fun observeProjects(): Flow<List<ProjectEntity>> = db.projectDao().observeAll()
    fun observeProject(id: Long): Flow<ProjectEntity?> = db.projectDao().observe(id)
    fun observeRecentAnalyses(limit: Int = 12): Flow<List<AnalysisEntity>> = db.analysisDao().observeRecent(limit)
    fun observeRecentTranslations(limit: Int = 12): Flow<List<TranslationEntity>> = db.translationDao().observeRecent(limit)
    fun observeAllTranslations(): Flow<List<TranslationEntity>> = db.translationDao().observeAll()
    fun observeCodeFiles(): Flow<List<CodeFileEntity>> = db.codeFileDao().observeAll()

    fun observeWork(projectId: Long): Flow<WorkInfo?> =
        workManager.getWorkInfosForUniqueWorkFlow(workName(projectId)).map { infos -> infos.lastOrNull() }

    // ---------- Import ----------
    private fun queryDisplayName(uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else null
            }
        } catch (_: Exception) { null }
    }

    private fun querySize(uri: Uri): Long? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (idx >= 0 && !cursor.isNull(idx)) cursor.getLong(idx) else null
                } else null
            }
        } catch (_: Exception) { null }
    }

    private fun copyUri(uri: Uri, displayName: String, maxBytes: Long, destinationName: String = displayName): ImportedFile {
        ensureDirectories()
        val safeName = SafeNames.sanitizeFileName(destinationName)
        val target = File(importsDir, "${UUID.randomUUID()}_$safeName")
        val part = File(importsDir, "${target.name}.part")
        val declared = querySize(uri)
        if (declared != null && declared > maxBytes) throw ImportException("File is larger than the ${maxBytes / (1024 * 1024)} MB import limit")
        try {
            val input = context.contentResolver.openInputStream(uri) ?: throw ImportException("Cannot open the selected file")
            input.use { stream ->
                FileOutputStream(part).use { out ->
                    val buffer = ByteArray(128 * 1024)
                    var total = 0L
                    while (true) {
                        val read = stream.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > maxBytes) throw ImportException("File is larger than the ${maxBytes / (1024 * 1024)} MB import limit")
                        out.write(buffer, 0, read)
                    }
                    if (total == 0L) throw ImportException("File is empty")
                }
            }
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
            return ImportedFile(displayName = SafeNames.sanitizeFileName(displayName), file = target, sizeBytes = target.length())
        } catch (e: Exception) {
            part.delete()
            target.delete()
            if (e is ImportException) throw e
            throw ImportException("Could not copy file: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    /**
     * Copies and validates an APK, inserts a project row, then schedules background analysis.
     * The original file is left untouched.
     */
    suspend fun importApk(uri: Uri, lowRam: Boolean): Result<Long> = withContext(Dispatchers.IO) {
        try {
            val name = queryDisplayName(uri) ?: uri.lastPathSegment ?: "import.apk"
            if (SafeNames.extensionOf(name) != "apk") throw ImportException("Only .apk files can be imported here")
            val max = if (lowRam) MAX_APK_BYTES_LOW_RAM else MAX_APK_BYTES
            val imported = copyUri(uri, name, max)
            val zipCheck = try {
                ZipFile(imported.file).use { zip ->
                    zip.getEntry("AndroidManifest.xml") != null
                }
            } catch (_: Exception) { false }
            if (!zipCheck) {
                imported.file.delete()
                throw ImportException("The selected file is not a valid APK (missing AndroidManifest.xml)")
            }
            val projectName = imported.displayName.removeSuffix(".apk").ifBlank { "APK project" }.take(80)
            val now = System.currentTimeMillis()
            val project = ProjectEntity(
                name = projectName,
                kind = ProjectEntity.KIND_APK,
                originalName = imported.displayName,
                originalPath = imported.file.absolutePath,
                sizeBytes = imported.sizeBytes,
                status = ProjectEntity.STATUS_ANALYZING,
                createdAt = now,
                lastOpenedAt = now,
            )
            val id = db.projectDao().insert(project)
            enqueueAnalysis(id, lowRam)
            Result.success(id)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun enqueueAnalysis(projectId: Long, lowRam: Boolean): UUID {
        ensureDirectories()
        val request = OneTimeWorkRequestBuilder<ApkAnalysisWorker>()
            .setInputData(workDataOf(KEY_PROJECT_ID to projectId, KEY_LOW_RAM to lowRam))
            .addTag(WORK_PREFIX + projectId)
            .build()
        workManager.enqueueUniqueWork(workName(projectId), ExistingWorkPolicy.REPLACE, request)
        return request.id
    }

    suspend fun retryAnalysis(projectId: Long, lowRam: Boolean): Boolean = withContext(Dispatchers.IO) {
        val project = db.projectDao().get(projectId) ?: return@withContext false
        if (project.kind != ProjectEntity.KIND_APK || !File(project.originalPath).exists()) return@withContext false
        db.projectDao().update(project.copy(status = ProjectEntity.STATUS_ANALYZING, error = null))
        enqueueAnalysis(projectId, lowRam)
        true
    }

    fun cancelAnalysis(projectId: Long) {
        workManager.cancelUniqueWork(workName(projectId))
    }

    /** Imports a text file (.proto or source). Returns the stored file and its content. */
    suspend fun importText(uri: Uri, allowedExtensions: Set<String>, maxBytes: Long = MAX_TEXT_BYTES): Result<ImportedFile> = withContext(Dispatchers.IO) {
        try {
            val name = queryDisplayName(uri) ?: uri.lastPathSegment ?: "file.txt"
            val ext = SafeNames.extensionOf(name)
            if (ext !in allowedExtensions) throw ImportException("Unsupported file type .$ext. Allowed: ${allowedExtensions.joinToString(", ") { ".$it" }}")
            val imported = copyUri(uri, name, maxBytes)
            Result.success(imported)
        } catch (e: Exception) { Result.failure(e) }
    }

    /** Imports a small binary blob (for protobuf decoding) without naming restrictions beyond size. */
    suspend fun importBinary(uri: Uri, maxBytes: Long = MAX_TEXT_BYTES): Result<ImportedFile> = withContext(Dispatchers.IO) {
        try {
            val name = queryDisplayName(uri) ?: uri.lastPathSegment ?: "message.bin"
            val imported = copyUri(uri, name, maxBytes)
            Result.success(imported)
        } catch (e: Exception) { Result.failure(e) }
    }

    suspend fun readTextFile(path: String, maxBytes: Long = MAX_TEXT_BYTES): Result<String> = withContext(Dispatchers.IO) {
        try {
            val file = File(path)
            if (!file.exists()) throw ImportException("File no longer exists")
            if (file.length() > maxBytes) throw ImportException("File is larger than the ${maxBytes / (1024 * 1024)} MB text limit")
            Result.success(file.readText())
        } catch (e: Exception) { Result.failure(e) }
    }

    suspend fun readBinaryFile(path: String, maxBytes: Long = MAX_TEXT_BYTES): Result<ByteArray> = withContext(Dispatchers.IO) {
        try {
            val file = File(path)
            if (!file.exists()) throw ImportException("File no longer exists")
            if (file.length() > maxBytes) throw ImportException("File is too large")
            Result.success(file.readBytes())
        } catch (e: Exception) { Result.failure(e) }
    }

    // ---------- Projects ----------
    suspend fun getProject(id: Long): ProjectEntity? = db.projectDao().get(id)

    suspend fun touchProject(id: Long) = db.projectDao().touch(id)

    suspend fun deleteProject(project: ProjectEntity) = withContext(Dispatchers.IO) {
        db.projectDao().deleteById(project.id)
        db.analysisDao().deleteForProject(project.id)
        db.codeFileDao().deleteForProject(project.id)
        // Remove app-private copies only. Never touch the user's original document.
        runCatching { File(project.originalPath).takeIf { it.canonicalPath.startsWith(importsDir.canonicalPath) }?.delete() }
        runCatching { File(generatedDir, SafeNames.sanitizeDirName("project_${project.id}")).deleteRecursively() }
        runCatching { reportFile(project.id).delete() }
    }

    suspend fun renameProject(project: ProjectEntity, newName: String) {
        val clean = newName.trim().take(80)
        if (clean.isNotEmpty()) db.projectDao().update(project.copy(name = clean))
    }

    suspend fun createProtoProject(name: String, imported: ImportedFile, schemaText: String): Long {
        val now = System.currentTimeMillis()
        val id = db.projectDao().insert(
            ProjectEntity(
                name = SafeNames.sanitizeFileName(name).removeSuffix(".proto").ifBlank { "proto_project" },
                kind = ProjectEntity.KIND_PROTO,
                originalName = imported.displayName,
                originalPath = imported.file.absolutePath,
                sizeBytes = imported.sizeBytes,
                status = ProjectEntity.STATUS_READY,
                summary = schemaText.lineSequence().firstOrNull { it.trim().startsWith("package ") }?.trim() ?: "Proto schema",
                createdAt = now,
                lastOpenedAt = now,
            )
        )
        db.analysisDao().insert(AnalysisEntity(projectId = id, title = "Proto schema: $name", summary = "Parsed and saved in Proto Studio", kind = "PROTO"))
        return id
    }

    // ---------- Reports ----------
    fun reportFile(projectId: Long): File = File(reportsDir, "project_$projectId.json")

    fun writeReport(projectId: Long, report: ApkReport) {
        ensureDirectories()
        val tmp = File(reportsDir, "project_$projectId.json.tmp")
        tmp.writeText(json.encodeToString(report))
        if (!tmp.renameTo(reportFile(projectId))) {
            tmp.copyTo(reportFile(projectId), overwrite = true)
            tmp.delete()
        }
    }

    fun readReport(projectId: Long): ApkReport? {
        val file = reportFile(projectId)
        if (!file.exists()) return null
        return try { json.decodeFromString<ApkReport>(file.readText()) } catch (_: Exception) { null }
    }

    // ---------- Generated files ----------
    fun projectGeneratedDir(projectId: Long): File = File(generatedDir, SafeNames.sanitizeDirName("project_$projectId"))

    fun writeGenerated(projectId: Long, relativeName: String, content: String): File {
        ensureDirectories()
        val base = projectGeneratedDir(projectId).apply { mkdirs() }
        val safe = SafeNames.sanitizeFileName(relativeName)
        val target = File(base, safe)
        if (!target.canonicalPath.startsWith(base.canonicalPath + File.separator)) throw ImportException("Invalid generated file name")
        target.writeText(content)
        return target
    }

    fun readGenerated(projectId: Long, relativeName: String): String? {
        val base = projectGeneratedDir(projectId)
        val target = File(base, SafeNames.sanitizeFileName(relativeName))
        if (!target.canonicalPath.startsWith(base.canonicalPath + File.separator)) return null
        return if (target.exists()) runCatching { target.readText() }.getOrNull() else null
    }

    fun listGenerated(projectId: Long): List<File> {
        val dir = projectGeneratedDir(projectId)
        return if (dir.exists()) dir.listFiles()?.filter { it.isFile }?.sortedBy { it.name }.orEmpty() else emptyList()
    }

    // ---------- Editor files ----------
    suspend fun saveCodeFile(file: CodeFileEntity): Long {
        return if (file.id == 0L) db.codeFileDao().insert(file) else { db.codeFileDao().update(file); file.id }
    }

    suspend fun deleteCodeFile(file: CodeFileEntity) = db.codeFileDao().delete(file)

    // ---------- Storage ----------
    suspend fun storageUsage(): StorageUsage = withContext(Dispatchers.IO) {
        val dbFile = context.getDatabasePath("recodex.db")
        StorageUsage(
            importsBytes = dirSize(importsDir),
            generatedBytes = dirSize(generatedDir),
            reportsBytes = dirSize(reportsDir),
            databaseBytes = listOf(dbFile, File(dbFile.path + "-wal"), File(dbFile.path + "-shm")).sumOf { if (it.exists()) it.length() else 0L },
        )
    }

    /** Deletes generated outputs only; imported originals and reports stay. Returns freed bytes. */
    suspend fun clearGenerated(): Long = withContext(Dispatchers.IO) {
        val freed = dirSize(generatedDir)
        generatedDir.listFiles()?.forEach { it.deleteRecursively() }
        freed
    }

    /** Deletes leftover temp/report files that are not linked to a project. */
    suspend fun clearTemporaryFiles(): Long = withContext(Dispatchers.IO) {
        var freed = 0L
        importsDir.listFiles()?.filter { it.name.endsWith(".part") || it.name.endsWith(".tmp") }?.forEach {
            freed += it.length(); it.delete()
        }
        reportsDir.listFiles()?.filter { it.name.endsWith(".tmp") }?.forEach {
            freed += it.length(); it.delete()
        }
        freed
    }

    private fun dirSize(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }
}

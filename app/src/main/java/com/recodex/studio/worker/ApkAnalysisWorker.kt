package com.recodex.studio.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.recodex.studio.core.apk.ApkAnalyzer
import com.recodex.studio.core.apk.AnalyzeOptions
import com.recodex.studio.data.AnalysisEntity
import com.recodex.studio.data.ProjectEntity
import com.recodex.studio.data.RecodexDatabase
import com.recodex.studio.data.RecodexRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.File

/** Runs APK analysis off the main thread and survives configuration changes. */
class ApkAnalysisWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val projectId = inputData.getLong(RecodexRepository.KEY_PROJECT_ID, -1L)
        val lowRam = inputData.getBoolean(RecodexRepository.KEY_LOW_RAM, false)
        if (projectId <= 0) return Result.failure(workDataOf("error" to "Missing project id"))
        val db = RecodexDatabase.get(applicationContext)
        val repo = RecodexRepository(applicationContext, db)
        val project = db.projectDao().get(projectId) ?: return Result.failure(workDataOf("error" to "Project not found"))
        db.projectDao().update(project.copy(status = ProjectEntity.STATUS_ANALYZING, error = null))

        try {
            val reportFile = File(project.originalPath)
            val report = ApkAnalyzer.analyze(
                file = reportFile,
                options = AnalyzeOptions(
                    lowRamMode = lowRam,
                    onProgress = { progress, stage ->
                        // setProgressAsync is safe from the analyzer's worker thread.
                        setProgressAsync(
                            workDataOf(
                                RecodexRepository.KEY_PROGRESS to (progress * 100).toInt(),
                                RecodexRepository.KEY_STAGE to stage,
                            )
                        )
                    },
                    shouldCancel = { isStopped },
                ),
            )
            repo.writeReport(projectId, report)
            val manifest = report.manifest
            val summary = buildString {
                append(manifest.packageName.ifBlank { "unknown package" })
                append(" · ").append(report.classes.size).append(" classes")
                append(" · ").append(report.dexFiles.size).append(" DEX")
                append(" · ").append(report.permissions.size).append(" permissions")
            }
            db.projectDao().update(
                project.copy(
                    status = ProjectEntity.STATUS_READY,
                    error = null,
                    packageName = manifest.packageName,
                    versionName = manifest.versionName,
                    versionCode = manifest.versionCode,
                    summary = summary,
                    reportPath = repo.reportFile(projectId).absolutePath,
                    lastOpenedAt = System.currentTimeMillis(),
                )
            )
            db.analysisDao().insert(
                AnalysisEntity(
                    projectId = projectId,
                    title = "APK analysis · ${project.name}",
                    summary = summary,
                    kind = "APK_ANALYSIS",
                )
            )
            return Result.success(workDataOf("projectId" to projectId))
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                db.projectDao().setStatus(projectId, ProjectEntity.STATUS_FAILED, "Analysis cancelled")
            }
            throw e
        } catch (e: OutOfMemoryError) {
            withContext(NonCancellable) {
                db.projectDao().setStatus(
                    projectId,
                    ProjectEntity.STATUS_FAILED,
                    "Out of memory while analyzing this APK. Turn on Low-RAM mode in Settings and retry.",
                )
            }
            return Result.failure(workDataOf("error" to "Out of memory"))
        } catch (e: Throwable) {
            withContext(NonCancellable) {
                db.projectDao().setStatus(projectId, ProjectEntity.STATUS_FAILED, e.message ?: "Analysis failed")
            }
            return Result.failure(workDataOf("error" to (e.message ?: "Analysis failed")))
        }
    }

}

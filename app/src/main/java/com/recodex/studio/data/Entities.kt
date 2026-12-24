package com.recodex.studio.data

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * A RECODEX project. An imported original file is copied into app-private storage and is never
 * modified. Generated artifacts live in a separate directory.
 */
@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val kind: String, // APK, PROTO, SOURCE
    val originalName: String,
    val originalPath: String,
    val packageName: String? = null,
    val versionName: String? = null,
    val versionCode: Long? = null,
    val sizeBytes: Long = 0,
    val status: String = STATUS_READY, // IMPORTING, ANALYZING, READY, FAILED
    val error: String? = null,
    val summary: String? = null,
    val reportPath: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val lastOpenedAt: Long = System.currentTimeMillis(),
) {
    companion object {
        const val KIND_APK = "APK"
        const val KIND_PROTO = "PROTO"
        const val KIND_SOURCE = "SOURCE"
        const val STATUS_IMPORTING = "IMPORTING"
        const val STATUS_ANALYZING = "ANALYZING"
        const val STATUS_READY = "READY"
        const val STATUS_FAILED = "FAILED"
    }
}

@Entity(tableName = "analyses")
data class AnalysisEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long? = null,
    val title: String,
    val summary: String,
    val kind: String,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "translations")
data class TranslationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long? = null,
    val title: String,
    val sourceLang: String,
    val targetLang: String,
    val sourceCode: String,
    val translatedCode: String,
    val notes: String,
    val createdAt: Long = System.currentTimeMillis(),
)

/** Persisted editor document. Original and generated documents are flagged, never merged. */
@Entity(tableName = "code_files")
data class CodeFileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long? = null,
    val name: String,
    val language: String,
    val content: String,
    val isOriginal: Boolean,
    val origin: String,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)

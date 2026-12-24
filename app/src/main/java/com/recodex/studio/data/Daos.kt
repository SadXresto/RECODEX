package com.recodex.studio.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ProjectDao {
    @Query("SELECT * FROM projects ORDER BY lastOpenedAt DESC")
    fun observeAll(): Flow<List<ProjectEntity>>

    @Query("SELECT * FROM projects WHERE id = :id")
    fun observe(id: Long): Flow<ProjectEntity?>

    @Query("SELECT * FROM projects WHERE id = :id")
    suspend fun get(id: Long): ProjectEntity?

    @Query("SELECT * FROM projects ORDER BY createdAt DESC")
    suspend fun getAll(): List<ProjectEntity>

    @Insert
    suspend fun insert(project: ProjectEntity): Long

    @Update
    suspend fun update(project: ProjectEntity)

    @Query("UPDATE projects SET lastOpenedAt = :time WHERE id = :id")
    suspend fun touch(id: Long, time: Long = System.currentTimeMillis())

    @Query("UPDATE projects SET status = :status, error = :error WHERE id = :id")
    suspend fun setStatus(id: Long, status: String, error: String? = null)

    @Query("DELETE FROM projects WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface AnalysisDao {
    @Query("SELECT * FROM analyses ORDER BY createdAt DESC LIMIT :limit")
    fun observeRecent(limit: Int = 12): Flow<List<AnalysisEntity>>

    @Query("SELECT * FROM analyses WHERE projectId = :projectId ORDER BY createdAt DESC")
    fun observeForProject(projectId: Long): Flow<List<AnalysisEntity>>

    @Insert
    suspend fun insert(analysis: AnalysisEntity): Long

    @Query("DELETE FROM analyses WHERE projectId = :projectId")
    suspend fun deleteForProject(projectId: Long)
}

@Dao
interface TranslationDao {
    @Query("SELECT * FROM translations ORDER BY createdAt DESC LIMIT :limit")
    fun observeRecent(limit: Int = 12): Flow<List<TranslationEntity>>

    @Query("SELECT * FROM translations ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<TranslationEntity>>

    @Query("SELECT * FROM translations WHERE id = :id")
    suspend fun get(id: Long): TranslationEntity?

    @Insert
    suspend fun insert(translation: TranslationEntity): Long

    @Query("DELETE FROM translations WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("UPDATE translations SET translatedCode = :code, notes = :notes WHERE id = :id")
    suspend fun updateResult(id: Long, code: String, notes: String)
}

@Dao
interface CodeFileDao {
    @Query("SELECT * FROM code_files ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<CodeFileEntity>>

    @Query("SELECT * FROM code_files WHERE projectId = :projectId ORDER BY updatedAt DESC")
    fun observeForProject(projectId: Long): Flow<List<CodeFileEntity>>

    @Query("SELECT * FROM code_files WHERE projectId = :projectId ORDER BY updatedAt DESC")
    suspend fun getForProject(projectId: Long): List<CodeFileEntity>

    @Query("SELECT * FROM code_files ORDER BY updatedAt DESC")
    suspend fun getAll(): List<CodeFileEntity>

    @Insert
    suspend fun insert(file: CodeFileEntity): Long

    @Update
    suspend fun update(file: CodeFileEntity)

    @Delete
    suspend fun delete(file: CodeFileEntity)

    @Query("DELETE FROM code_files WHERE projectId = :projectId")
    suspend fun deleteForProject(projectId: Long)
}

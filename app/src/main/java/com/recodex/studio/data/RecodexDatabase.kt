package com.recodex.studio.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ProjectEntity::class,
        AnalysisEntity::class,
        TranslationEntity::class,
        CodeFileEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class RecodexDatabase : RoomDatabase() {
    abstract fun projectDao(): ProjectDao
    abstract fun analysisDao(): AnalysisDao
    abstract fun translationDao(): TranslationDao
    abstract fun codeFileDao(): CodeFileDao

    companion object {
        @Volatile
        private var instance: RecodexDatabase? = null

        fun get(context: Context): RecodexDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    RecodexDatabase::class.java,
                    "recodex.db",
                ).fallbackToDestructiveMigration().build().also { instance = it }
            }
    }
}

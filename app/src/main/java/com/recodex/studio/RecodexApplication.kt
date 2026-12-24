package com.recodex.studio

import android.app.Application
import com.recodex.studio.data.RecodexDatabase
import com.recodex.studio.data.RecodexRepository

class RecodexApplication : Application() {
    val database: RecodexDatabase by lazy { RecodexDatabase.get(this) }
    val repository: RecodexRepository by lazy { RecodexRepository(this, database) }

    override fun onCreate() {
        super.onCreate()
        // Touch the repository so the workspace directories exist before the first import.
        repository.ensureDirectories()
    }
}

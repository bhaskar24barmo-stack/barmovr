package com.barmo.vr.core

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.barmo.vr.data.BarmoDao
import com.barmo.vr.data.BarmoDb
import com.barmo.vr.launcher.AppRepository
import com.barmo.vr.settings.BarmoSettings
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** Shared singletons for the single-activity app. Database work always runs on [io]. */
class AppServices(val context: Context) {
    val settings = BarmoSettings(context)
    val db: BarmoDb = BarmoDb.create(context)
    val dao: BarmoDao get() = db.dao()
    val io: ExecutorService = Executors.newSingleThreadExecutor()
    val main = Handler(Looper.getMainLooper())
    val apps = AppRepository(context)

    fun shutdown() {
        io.shutdown()
        db.close()
    }
}

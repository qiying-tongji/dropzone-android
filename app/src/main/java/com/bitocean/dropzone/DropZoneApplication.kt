// 进程级依赖容器只持有应用上下文，配置变化时复用数据库与服务。
package com.bitocean.dropzone

import android.app.Application
import androidx.work.*
import java.util.concurrent.TimeUnit

class DropZoneApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork("trash-expiry", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<TrashCleanupWorker>(12,TimeUnit.HOURS).build())
    }
    internal val container by lazy { AppContainer(this) }
}

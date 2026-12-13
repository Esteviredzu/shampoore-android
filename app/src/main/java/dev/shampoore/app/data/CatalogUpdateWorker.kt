package dev.shampoore.app.data

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit






class CatalogUpdateWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val settings = SettingsStore(applicationContext)
        val repository = ShrulesRepository(applicationContext)

        val geositeUrl = settings.geositeCatalogUrl.first()
        val geoipUrl = settings.geoipCatalogUrl.first()
        if (geositeUrl.isBlank() && geoipUrl.isBlank()) return Result.success()

        
        val draft = repository.readDraft()
        val needed = ShrulesCompiler.catalogKinds(draft)
        if (needed.isEmpty()) return Result.success()

        var failed = false
        if (geositeUrl.isNotBlank() && CatalogKind.GEOSITE in needed) {
            val result = repository.downloadCatalog(geositeUrl, CatalogKind.GEOSITE)
            if (result.error != null) failed = true
        }
        if (geoipUrl.isNotBlank() && CatalogKind.GEOIP in needed) {
            val result = repository.downloadCatalog(geoipUrl, CatalogKind.GEOIP)
            if (result.error != null) failed = true
        }
        if (failed) return Result.retry()

        
        runCatching { repository.compile(draft, apply = false) }
        return Result.success()
    }
}


object CatalogUpdateScheduler {
    private const val WORK_NAME = "shampoore_catalog_update"

    fun sync(context: Context, intervalHours: Int) {
        val workManager = WorkManager.getInstance(context)
        if (intervalHours <= 0) {
            workManager.cancelUniqueWork(WORK_NAME)
            return
        }
        val request = PeriodicWorkRequestBuilder<CatalogUpdateWorker>(
            intervalHours.toLong(),
            TimeUnit.HOURS
        )
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .build()
        workManager.enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }
}

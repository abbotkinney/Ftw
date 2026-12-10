package com.ftw.ring.camera

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

class StorageMaintenanceWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        val db = CameraDatabase.open(applicationContext)
        try {
            val policy = RetentionPolicyStore(applicationContext).read()
            LocalStorageEngine(applicationContext, db).retainWithinQuota(policy.quotaMb.toLong() * 1024 * 1024, policy.retentionDays)
            StorageHealthNotifier.notify(applicationContext, policy, db.events().all())
        } finally { db.close() }
        Result.success()
    } catch (_: Exception) { Result.retry() }
}

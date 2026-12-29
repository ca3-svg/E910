package com.example.core

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.R
import com.example.data.HealthRepository
import com.example.data.local.AppDatabase
import com.example.data.local.LocalBufferRepository
import com.example.data.providers.FirebaseAuthProvider
import com.example.data.providers.FirestoreCloudVaultAdapter
import com.google.firebase.firestore.FirebaseFirestore
import java.util.concurrent.TimeUnit

class HealthSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            val db = FirebaseFirestore.getInstance(applicationContext.getString(R.string.firestore_database_id))
            val localBuffer = LocalBufferRepository(AppDatabase.getInstance(applicationContext).localBufferDao())
            val coordinator = SyncCoordinator(
                context = applicationContext,
                localBuffer = localBuffer,
                authProvider = FirebaseAuthProvider(),
                cloudVault = FirestoreCloudVaultAdapter(HealthRepository(db))
            )
            coordinator.runFullSync(trigger = "background")
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "health_coach_periodic_sync"

        fun schedulePeriodic(context: Context, intervalHours: Long) {
            val safeHours = intervalHours.coerceIn(1L, 24L)
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = PeriodicWorkRequestBuilder<HealthSyncWorker>(safeHours, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        }
    }
}

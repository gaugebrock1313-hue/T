package com.example.core.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.R
import com.example.core.crypto.E2eeCryptoManager
import com.example.data.local.KindredDatabase
import com.example.data.preferences.BatteryNotificationTier
import com.example.data.preferences.UserSettingsStore
import com.example.data.repository.KindredRepository
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

object BatteryOptimizedNotifier {
    const val CHANNEL_ID = "kindred_encrypted_alerts"
    private const val SYNC_WORK_NAME = "kindred_battery_optimized_sync"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Encrypted Connections & Alerts",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Battery-optimized privacy-preserving alerts for new matches and encrypted messages."
            }
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    fun postPrivacyPreservingNotification(context: Context, title: String, body: String, notificationId: Int = 1001) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }
        ensureChannel(context)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher_round)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .build()
        runCatching {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        }
    }

    fun scheduleBatteryAwareSync(context: Context, tier: BatteryNotificationTier) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .setRequiresBatteryNotLow(tier != BatteryNotificationTier.REALTIME)
            .build()

        val request = PeriodicWorkRequestBuilder<KindredSyncWorker>(
            tier.intervalMinutes.coerceAtLeast(15L),
            TimeUnit.MINUTES
        )
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()

        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            SYNC_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    fun enqueueImmediateOutboxFlush(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = OneTimeWorkRequestBuilder<KindredSyncWorker>()
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(context.applicationContext).enqueue(request)
    }
}

class KindredSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val uid = Firebase.auth.currentUser?.uid ?: return Result.success()
        return runCatching {
            val dbId = applicationContext.getString(R.string.firestore_database_id)
            val firestore = FirebaseFirestore.getInstance(dbId)
            val dao = KindredDatabase.getInstance(applicationContext).kindredDao()
            val crypto = E2eeCryptoManager(applicationContext)
            val repo = KindredRepository(firestore, dao, crypto)
            val flushed = repo.flushPendingOutbox(uid)
            val prefs = UserSettingsStore(applicationContext).preferencesFlow.first()
            if (flushed > 0) {
                BatteryOptimizedNotifier.postPrivacyPreservingNotification(
                    applicationContext,
                    "Kindred Travel Sync Complete",
                    "$flushed queued encrypted action(s) synced securely (${prefs.batteryTier.label} mode)."
                )
            }
            Result.success()
        }.getOrElse {
            Result.retry()
        }
    }
}

package com.kaporvia.android.data.sync

import android.content.Context
import androidx.work.*
import com.kaporvia.android.auth.*
import com.kaporvia.android.data.WardrobeRules
import com.kaporvia.android.data.local.WardrobeDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.util.concurrent.TimeUnit

// WorkManager instantiates this class using the standard public constructor.
class WardrobeWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    companion object { private val gate = Mutex() }
    private fun failed(issue: String): Result {
        if (com.kaporvia.android.BuildConfig.DEBUG) android.util.Log.w("KaporviaSync", "Sync stopped: $issue")
        return Result.failure(workDataOf("issue" to issue, "completedAt" to System.currentTimeMillis()))
    }
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val owner = inputData.getString("owner") ?: return@withContext Result.failure()
        try {
            WardrobeRules.id(owner)
            gate.withLock {
                val db = WardrobeDatabase.open(applicationContext, owner)
                try {
                    val auth = AuthRepository.get(applicationContext)
                    val photos = com.kaporvia.android.data.photo.PhotoSync(
                        com.kaporvia.android.data.photo.PhotoFiles(applicationContext),
                        com.kaporvia.android.data.photo.AuthenticatedPhotoRemote(auth))
                    val sync = WardrobeSync(AuthenticatedWardrobeRemote(auth), db, owner, photos)
                    var clean = sync.run()
                    // Catch edits arriving during the upload without unbounded work on a busy account.
                    repeat(2) { if (clean && db.wardrobeDao().pending(owner).isNotEmpty()) clean = sync.run() }
                    runCatching { com.kaporvia.android.planner.ReminderWork.enqueueReconcile(applicationContext,owner) }
                    // A conflict is a completed run, not a transport retry; keep pending data.
                    if (clean) Result.success(workDataOf("completedAt" to System.currentTimeMillis()))
                    else Result.success(workDataOf("issue" to "conflict", "completedAt" to System.currentTimeMillis()))
                } finally { db.close() }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: SessionExpired) { failed("session") }
        catch (e: ApiFailure) {
            if (com.kaporvia.android.BuildConfig.DEBUG) android.util.Log.w("KaporviaSync", "HTTP ${e.status}")
            if (e.status == 429 || e.status >= 500) Result.retry()
            else failed("request")
        } catch (e: IOException) {
            if (OfflineAccess.isTransportFailure(e)) Result.retry()
            else failed("connection")
        } catch (e: Exception) {
            if (com.kaporvia.android.BuildConfig.DEBUG) android.util.Log.w("KaporviaSync", "Failure: ${e.javaClass.simpleName}")
            failed("sync")
        }
    }
}

internal object WardrobeWork {
    private val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
    fun name(owner: String) = "wardrobe-sync-$owner"
    fun periodic(owner: String) = "wardrobe-refresh-$owner"
    fun enqueue(context: Context, owner: String) {
        val manager = WorkManager.getInstance(context)
        val request = OneTimeWorkRequestBuilder<WardrobeWorker>().setConstraints(constraints)
            .setInputData(workDataOf("owner" to owner)).setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build()
        // Coalesce offline edits into one job. The worker drains up to three snapshots;
        // periodic work and launch/manual sync recover the narrow end-of-run scheduling race.
        manager.enqueueUniqueWork(name(owner), ExistingWorkPolicy.KEEP, request)
    }
    fun start(context: Context, owner: String) {
        val periodicRequest = PeriodicWorkRequestBuilder<WardrobeWorker>(15, TimeUnit.MINUTES)
            .setInitialDelay(15, TimeUnit.MINUTES).setConstraints(constraints)
            .setInputData(workDataOf("owner" to owner)).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(periodic(owner), ExistingPeriodicWorkPolicy.KEEP, periodicRequest)
        enqueue(context, owner)
        com.kaporvia.android.planner.ReminderWork.enqueueReconcile(context,owner)
    }
    fun stop(context: Context, owner: String) {
        WorkManager.getInstance(context).cancelUniqueWork(name(owner))
        WorkManager.getInstance(context).cancelUniqueWork(periodic(owner))
        com.kaporvia.android.planner.ReminderWork.stop(context,owner)
    }
}

package com.kaporvia.android.planner

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.*
import com.kaporvia.android.MainActivity
import com.kaporvia.android.R
import com.kaporvia.android.auth.AuthRepository
import com.kaporvia.android.data.PlannerRules
import com.kaporvia.android.data.WardrobeRules
import com.kaporvia.android.data.local.WardrobeDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.TimeUnit

internal object ReminderWork {
    private const val CHANNEL="outfit_reminders"
    fun tag(owner:String)="planner-reminders-$owner"
    fun name(owner:String,id:String)="planner-reminder-$owner-$id"
    fun marker(at:String)="planner-at-$at"
    fun channel(context:Context) {
        val manager=context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL,context.getString(R.string.planner_channel),NotificationManager.IMPORTANCE_DEFAULT))
    }
    fun allowed(context:Context):Boolean {
        channel(context)
        return (Build.VERSION.SDK_INT<33 || ContextCompat.checkSelfPermission(context,Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled() &&
            context.getSystemService(NotificationManager::class.java).getNotificationChannel(CHANNEL)?.importance!=NotificationManager.IMPORTANCE_NONE
    }
    fun enqueueReconcile(context:Context,owner:String) {
        val request=OneTimeWorkRequestBuilder<ReminderReconcileWorker>().setInputData(workDataOf("owner" to owner)).addTag(tag(owner)).build()
        WorkManager.getInstance(context).enqueueUniqueWork("planner-reconcile-$owner",ExistingWorkPolicy.APPEND_OR_REPLACE,request)
    }
    fun schedule(context:Context,owner:String,id:String,at:String):Operation {
        val delay=(Instant.parse(at).toEpochMilli()-System.currentTimeMillis()).coerceAtLeast(0L)
        val request=OneTimeWorkRequestBuilder<OutfitReminderWorker>().setInputData(workDataOf("owner" to owner,"plan" to id,"at" to at))
            .addTag(tag(owner)).addTag(marker(at)).setInitialDelay(delay,TimeUnit.MILLISECONDS).build()
        return WorkManager.getInstance(context).enqueueUniqueWork(name(owner,id),ExistingWorkPolicy.REPLACE,request)
    }
    fun stop(context:Context,owner:String) {
        WorkManager.getInstance(context).cancelAllWorkByTag(tag(owner))
        context.getSystemService(NotificationManager::class.java).cancelAll()
    }
    // WorkManager may delay delivery; only a generic reminder is shown, without private notes or outfit names.
    fun notify(context:Context,owner:String,id:String) {
        if(!allowed(context)) return
        val intent=Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val open=PendingIntent.getActivity(context,0,intent,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification=NotificationCompat.Builder(context,CHANNEL).setSmallIcon(R.drawable.ic_planner_notification)
            .setContentTitle(context.getString(R.string.planner_notification_title)).setContentText(context.getString(R.string.planner_notification_body))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setContentIntent(open).setAutoCancel(true).setOnlyAlertOnce(true).build()
        // Runtime permission can be revoked between the check and notify.
        try { context.getSystemService(NotificationManager::class.java).notify(name(owner,id),1,notification) } catch (_:SecurityException) { }
    }
}

class ReminderReconcileWorker(context:Context,params:WorkerParameters):CoroutineWorker(context,params) {
    override suspend fun doWork():Result=withContext(Dispatchers.IO) {
        val owner=inputData.getString("owner") ?: return@withContext Result.failure()
        try {
            WardrobeRules.id(owner)
            val auth=AuthRepository.get(applicationContext)
            if(auth.sessionOwner()!=owner || auth.invalidatedOwner.value==owner) return@withContext Result.success()
            val manager=WorkManager.getInstance(applicationContext)
            val db=WardrobeDatabase.open(applicationContext,owner)
            try {
                val dao=db.wardrobeDao()
                for(p in dao.allPlans(owner)) {
                    val name=ReminderWork.name(owner,p.id)
                    val at=p.reminderAt
                    val outfit=dao.findOutfit(owner,p.outfitId)
                    if(p.deletedAt!=null || !p.reminderEnabled || at==null || outfit==null || outfit.deletedAt!=null) {
                        manager.cancelUniqueWork(name)
                        applicationContext.getSystemService(NotificationManager::class.java).cancel(name,1)
                        continue
                    }
                    val due=Instant.parse(at)
                    val now=Instant.now()
                    val existing=manager.getWorkInfosForUniqueWork(name).get()
                    val matching=existing.any { !it.state.isFinished && ReminderWork.marker(at) in it.tags }
                    if(matching) continue
                    if(due<=now) { // Don't re-enqueue an already elapsed or delivered reminder.
                        if(existing.any { !it.state.isFinished }) manager.cancelUniqueWork(name)
                        continue
                    }
                    if(auth.sessionOwner()!=owner || auth.invalidatedOwner.value==owner) return@withContext Result.success()
                    ReminderWork.schedule(applicationContext,owner,p.id,at).result.get()
                }
            } finally { db.close() }
            Result.success()
        } catch(e:CancellationException) { throw e } catch(_:Exception) { Result.retry() }
    }
}

class OutfitReminderWorker(context:Context,params:WorkerParameters):CoroutineWorker(context,params) {
    override suspend fun doWork():Result=withContext(Dispatchers.IO) {
        val owner=inputData.getString("owner") ?: return@withContext Result.failure()
        val id=inputData.getString("plan") ?: return@withContext Result.failure()
        val at=inputData.getString("at") ?: return@withContext Result.failure()
        try {
            WardrobeRules.id(owner); WardrobeRules.id(id)
            val auth=AuthRepository.get(applicationContext)
            if(auth.sessionOwner()!=owner || auth.invalidatedOwner.value==owner) return@withContext Result.success()
            val db=WardrobeDatabase.open(applicationContext,owner)
            try {
                val dao=db.wardrobeDao()
                val plan=dao.findPlan(owner,id) ?: return@withContext Result.success()
                val outfit=dao.findOutfit(owner,plan.outfitId)
                val now=Instant.now()
                if(plan.reminderAt==at && plan.reminderEnabled && plan.deletedAt==null && now<Instant.parse(at)) return@withContext Result.retry()
                val hasPieces=dao.activeOutfitItems(owner,plan.outfitId).any { dao.findItem(owner,it.clothingItemId)?.let { item -> item.deletedAt==null }==true }
                if(hasPieces && PlannerRules.eligible(plan,outfit,owner,at,now,ZoneId.systemDefault()) && auth.sessionOwner()==owner && auth.invalidatedOwner.value!=owner) {
                    ReminderWork.notify(applicationContext,owner,id)
                }
                Result.success()
            } finally { db.close() }
        } catch(e:CancellationException) { throw e } catch(_:Exception) { Result.retry() }
    }
}

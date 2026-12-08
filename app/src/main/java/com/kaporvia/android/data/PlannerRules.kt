package com.kaporvia.android.data

import com.kaporvia.android.data.local.CalendarPlanEntity
import com.kaporvia.android.data.local.OutfitEntity
import java.time.*
import java.time.temporal.ChronoUnit

internal data class PlanDraft(val outfitId:String,val date:LocalDate,val note:String?=null,val reminder:Instant?=null)
internal object PlannerRules {
    fun normalize(d:PlanDraft,now:Instant,zone:ZoneId,previous:CalendarPlanEntity?=null):PlanDraft {
        WardrobeRules.id(d.outfitId)
        if(d.date.year !in 1900..9999) throw WardrobeFailure(WardrobeIssue.INVALID_FIELD)
        val time=d.reminder?.truncatedTo(ChronoUnit.MICROS)
        if(time!=null && ((time<=now && !(previous?.reminderEnabled==true && previous.reminderAt==time.toString())) || time.atZone(zone).toLocalDate()>d.date))
            throw WardrobeFailure(WardrobeIssue.INVALID_FIELD)
        return d.copy(note=WardrobeRules.optional(d.note,1000),reminder=time)
    }
    fun same(a:CalendarPlanEntity,b:CalendarPlanEntity)=a.copy(serverRevision=b.serverRevision,serverCreatedAt=b.serverCreatedAt,serverUpdatedAt=b.serverUpdatedAt)==b
    fun monthDays(month:YearMonth):List<LocalDate?> = List(month.atDay(1).dayOfWeek.value%7) { null } + (1..month.lengthOfMonth()).map { month.atDay(it) }
    fun active(owner:String,plans:List<CalendarPlanEntity>)=plans.filter { it.userId==owner && it.deletedAt==null }.sortedWith(compareBy<CalendarPlanEntity>{it.wearDate}.thenBy{it.id})
    fun eligible(plan:CalendarPlanEntity,outfit:OutfitEntity?,owner:String,expected:String,now:Instant,zone:ZoneId):Boolean {
        if(plan.userId!=owner || plan.deletedAt!=null || !plan.reminderEnabled || plan.reminderAt!=expected || outfit==null || outfit.userId!=owner || outfit.id!=plan.outfitId || outfit.deletedAt!=null) return false
        val due=runCatching { Instant.parse(expected) }.getOrNull() ?: return false
        val day=runCatching { LocalDate.parse(plan.wearDate) }.getOrNull() ?: return false
        return now>=due && now<due.plus(24,ChronoUnit.HOURS) && now.atZone(zone).toLocalDate()<=day
    }
}

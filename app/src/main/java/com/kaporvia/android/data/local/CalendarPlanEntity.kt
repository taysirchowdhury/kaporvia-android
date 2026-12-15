package com.kaporvia.android.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

@Entity(tableName="calendar_plans",primaryKeys=["userId","id"],
    foreignKeys=[ForeignKey(entity=OutfitEntity::class,parentColumns=["userId","id"],childColumns=["userId","outfitId"])],
    indices=[Index(value=["userId","outfitId"]),Index(value=["userId","wearDate"])])
internal data class CalendarPlanEntity(
    val userId:String,val id:String,val outfitId:String,val wearDate:String,val note:String?=null,
    val reminderEnabled:Boolean=false,val reminderAt:String?=null,val serverRevision:Int?=null,
    val serverCreatedAt:String?=null,val serverUpdatedAt:String?=null,val deletedAt:String?=null
)

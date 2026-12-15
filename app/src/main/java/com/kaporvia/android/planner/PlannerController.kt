package com.kaporvia.android.planner

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.switchmaterial.SwitchMaterial
import com.google.android.material.textfield.TextInputEditText
import com.kaporvia.android.R
import com.kaporvia.android.data.*
import com.kaporvia.android.data.local.CalendarPlanEntity
import com.kaporvia.android.data.local.OutfitEntity
import com.kaporvia.android.wardrobe.WardrobeState
import com.kaporvia.android.wardrobe.WardrobeViewModel
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale

internal class PlannerController(private val activity:AppCompatActivity,private val root:ViewGroup,private val model:WardrobeViewModel,
    private val accessRequired:()->Unit,private val requestPermission:()->Unit) {
    private val packing = PackingController(activity, root, model, accessRequired)
    private var owner:String?=null
    private var enabled=false
    private var plans:List<CalendarPlanEntity> = emptyList()
    private var outfits:List<OutfitEntity> = emptyList()
    private var eligible:List<OutfitEntity> = emptyList()
    private var day=LocalDate.now()
    private var month=YearMonth.from(day)
    private var dialog:AlertDialog?=null
    private var picker:android.app.Dialog?=null
    private var key:List<Any?> = emptyList()
    private fun text(id:Int)=root.findViewById<TextView>(id)
    private fun button(id:Int)=root.findViewById<MaterialButton>(id)
    private fun group(id:Int)=root.findViewById<LinearLayout>(id)
    private fun dateLabel(value:LocalDate)=value.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
    private fun timeLabel(value:Instant)=value.atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM,FormatStyle.SHORT))
    private fun selected()=plans.firstOrNull { it.wearDate==day.toString() }
    private fun title(p:CalendarPlanEntity)=outfits.firstOrNull { it.id==p.outfitId }?.title ?: activity.getString(R.string.planner_archived)
    private fun changeMonth(delta:Long) {
        if(!enabled) return
        val next=month.plusMonths(delta)
        if(next.year !in 1900..9999) return
        month=next; day=month.atDay(1); draw()
    }
    init {
        button(R.id.planner_prev).setOnClickListener { changeMonth(-1) }
        button(R.id.planner_next).setOnClickListener { changeMonth(1) }
        button(R.id.planner_edit).setOnClickListener { if(enabled) { packing.showCalendar(); edit(selected()) } }
        button(R.id.planner_delete).setOnClickListener { if(enabled) selected()?.let { confirmDelete(it) } }
        button(R.id.planner_permission).setOnClickListener { if(enabled) requestPermission() }
    }
    fun render(data:WardrobeState,account:String?,canEdit:Boolean) {
        val next=account?.takeIf { it==data.owner }
        if(owner!=next) { close(); day=LocalDate.now(); month=YearMonth.from(day) }
        owner=next; enabled=next!=null && canEdit
        packing.render(data, next, enabled)
        plans=if(next==null) emptyList() else PlannerRules.active(next,data.plans)
        outfits=if(next==null) emptyList() else data.outfits.filter { it.userId==next && it.deletedAt==null }
        val activeItems=data.items.filter { it.userId==next && it.deletedAt==null }.map { it.id }.toSet()
        val activeOutfits=data.outfitItems.filter { it.userId==next && it.deletedAt==null && it.clothingItemId in activeItems }.map { it.outfitId }.toSet()
        eligible=outfits.filter { it.id in activeOutfits }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER){it.title})
        val allowed=ReminderWork.allowed(activity)
        button(R.id.planner_permission).isVisible=!allowed
        button(R.id.planner_permission).isEnabled=enabled
        val nextKey=listOf(owner,enabled,plans,outfits,eligible,allowed,day,month)
        if(nextKey!=key) { key=nextKey; draw() }
        else {
            // MainActivity may have reset enabled states while rendering an auth change.
            updateButtons()
        }
    }
    private fun updateButtons() {
        button(R.id.planner_prev).isEnabled=enabled
        button(R.id.planner_next).isEnabled=enabled
        button(R.id.planner_edit).isEnabled=enabled
        button(R.id.planner_delete).isEnabled=enabled
        button(R.id.planner_permission).isEnabled=enabled
    }
    private fun draw() {
        text(R.id.planner_month).text=month.format(DateTimeFormatter.ofPattern("LLLL yyyy",Locale.getDefault()))
        val grid=group(R.id.planner_grid); grid.removeAllViews()
        val ink=ContextCompat.getColor(activity,R.color.ink)
        val accent=ContextCompat.getColor(activity,R.color.accent)
        val onAccent=ContextCompat.getColor(activity,R.color.on_accent)
        val planned=plans.map { it.wearDate }.toSet()
        val header=LinearLayout(activity)
        for(i in 0..6) header.addView(TextView(activity).apply {
            gravity=Gravity.CENTER; text=DayOfWeek.of(if(i==0) 7 else i).getDisplayName(TextStyle.SHORT,Locale.getDefault()); textSize=11f; setTextColor(ink)
        },LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f))
        grid.addView(header)
        val dates=PlannerRules.monthDays(month)
        for(week in dates.chunked(7)) {
            val row=LinearLayout(activity)
            for(i in 0..6) {
                val date=week.getOrNull(i)
                val cell=TextView(activity).apply {
                    gravity=Gravity.CENTER; textSize=14f; minHeight=(48*resources.displayMetrics.density).toInt()
                    text=if(date==null) "" else if(date.toString() in planned) "${date.dayOfMonth}\n•" else date.dayOfMonth.toString()
                    setTextColor(if(date==day) onAccent else ink)
                    if(date==day) setBackgroundColor(accent)
                    if(date!=null) {
                        contentDescription=activity.getString(if(date.toString() in planned) R.string.planner_day_planned else R.string.planner_day_plain,dateLabel(date))
                        isEnabled=enabled; isFocusable=enabled
                        setOnClickListener { if(enabled) { day=date; text(R.id.planner_error).isVisible=false; draw() } }
                    }
                }
                row.addView(cell,LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f))
            }
            grid.addView(row)
        }
        text(R.id.planner_day).text=dateLabel(day)
        val plan=selected()
        text(R.id.planner_detail).text=if(plan==null) activity.getString(R.string.planner_empty) else buildString {
            append(title(plan)); if(!plan.note.isNullOrBlank()) append("\n").append(plan.note)
            if(plan.reminderEnabled && plan.reminderAt!=null) append("\n").append(activity.getString(R.string.planner_reminder_label,timeLabel(Instant.parse(plan.reminderAt))))
        }
        button(R.id.planner_edit).setText(if(plan==null) R.string.planner_add else R.string.planner_edit)
        button(R.id.planner_delete).isVisible=plan!=null
        updateButtons()
        val list=group(R.id.planner_list); list.removeAllViews()
        val upcoming=plans.filter { it.wearDate>=LocalDate.now().toString() }
        if(upcoming.isEmpty()) list.addView(TextView(activity).apply { setText(R.string.planner_no_upcoming); setTextColor(ink) })
        for(p in upcoming.take(50)) list.addView(MaterialButton(activity,null,com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text=activity.getString(R.string.planner_upcoming_row,dateLabel(LocalDate.parse(p.wearDate)),title(p)); setAllCaps(false); isEnabled=enabled
            setOnClickListener { if(enabled) { day=LocalDate.parse(p.wearDate); month=YearMonth.from(day); draw() } }
        },LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT))
        if(upcoming.size>50) list.addView(TextView(activity).apply { setText(R.string.planner_more_upcoming); setTextColor(ink) })
    }
    private fun error(id:Int) { text(R.id.planner_error).setText(id); text(R.id.planner_error).isVisible=true }
    private fun done(failure:Int?,success:Int) {
        if(failure==null) { text(R.id.planner_error).isVisible=false; Toast.makeText(activity,success,Toast.LENGTH_SHORT).show() }
        else if(failure==R.string.wardrobe_access_required) accessRequired() else error(failure)
    }
    private fun pickDate(initial:LocalDate,action:(LocalDate)->Unit) {
        picker?.dismiss()
        picker=DatePickerDialog(activity,{_,y,m,d -> action(LocalDate.of(y,m+1,d))},initial.year,initial.monthValue-1,initial.dayOfMonth).also { it.show() }
    }
    private fun edit(expected:CalendarPlanEntity?) {
        val id=owner ?: return
        if(eligible.isEmpty()) { error(R.string.planner_no_outfits); return }
        val choices=eligible
        val form=activity.layoutInflater.inflate(R.layout.dialog_calendar_plan,null)
        val spinner=form.findViewById<Spinner>(R.id.plan_outfit)
        spinner.adapter=ArrayAdapter(activity,android.R.layout.simple_spinner_dropdown_item,choices.map { it.title })
        spinner.setSelection(choices.indexOfFirst { it.id==expected?.outfitId }.coerceAtLeast(0))
        val dateButton=form.findViewById<MaterialButton>(R.id.plan_date)
        val reminderButton=form.findViewById<MaterialButton>(R.id.plan_reminder_time)
        val remind=form.findViewById<SwitchMaterial>(R.id.plan_remind)
        val note=form.findViewById<TextInputEditText>(R.id.plan_note)
        val err=form.findViewById<TextView>(R.id.plan_form_error)
        var date=expected?.wearDate?.let(LocalDate::parse) ?: day
        var instant=expected?.reminderAt?.let(Instant::parse)
        remind.isChecked=expected?.reminderEnabled==true
        note.setText(expected?.note.orEmpty())
        fun labels() {
            dateButton.text=dateLabel(date)
            reminderButton.text=instant?.let { timeLabel(it) } ?: activity.getString(R.string.planner_reminder_time)
            reminderButton.isEnabled=remind.isChecked
        }
        labels()
        dateButton.setOnClickListener { pickDate(date) { date=it; labels() } }
        remind.setOnCheckedChangeListener { _,_ -> labels() }
        reminderButton.setOnClickListener {
            val zone=ZoneId.systemDefault()
            val initial=instant?.atZone(zone) ?: date.atTime(8,0).atZone(zone)
            pickDate(initial.toLocalDate()) { reminderDate ->
                picker=TimePickerDialog(activity,{_,h,m -> instant=reminderDate.atTime(h,m).atZone(zone).toInstant(); labels() },initial.hour,initial.minute,android.text.format.DateFormat.is24HourFormat(activity)).also { it.show() }
            }
        }
        dialog?.dismiss()
        val editDialog=MaterialAlertDialogBuilder(activity).setTitle(if(expected==null) R.string.planner_add else R.string.planner_edit)
            .setView(form).setNegativeButton(R.string.cancel,null).setPositiveButton(R.string.wardrobe_save,null).create()
        dialog=editDialog
        editDialog.setOnDismissListener { picker?.dismiss(); picker=null }
        editDialog.show()
        editDialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            if(owner!=id || !enabled || model.state.value.owner!=id) { editDialog.dismiss(); return@setOnClickListener }
            val choice=choices.getOrNull(spinner.selectedItemPosition) ?: return@setOnClickListener
            val draft=PlanDraft(choice.id,date,note.text?.toString(),if(remind.isChecked) instant else null)
            if(remind.isChecked && instant==null || runCatching { PlannerRules.normalize(draft,Instant.now(),ZoneId.systemDefault(),expected) }.isFailure) {
                err.setText(R.string.planner_invalid); err.isVisible=true; return@setOnClickListener
            }
            editDialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).isEnabled=false
            model.savePlan(id,expected,draft) { failure ->
                if(owner!=id) return@savePlan
                if(failure==null) {
                    day=date; month=YearMonth.from(day); editDialog.dismiss(); done(null,R.string.planner_saved); draw()
                } else if(failure==R.string.wardrobe_access_required) { editDialog.dismiss(); accessRequired() }
                else { err.setText(failure); err.isVisible=true; editDialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).isEnabled=true }
            }
        }
    }
    private fun confirmDelete(plan:CalendarPlanEntity) {
        val id=owner ?: return
        dialog?.dismiss()
        dialog=MaterialAlertDialogBuilder(activity).setTitle(R.string.planner_delete).setMessage(R.string.planner_delete_body)
            .setNegativeButton(R.string.cancel,null).setPositiveButton(R.string.wardrobe_delete) { _,_ ->
                if(owner==id && enabled) model.deletePlan(id,plan) { done(it,R.string.planner_deleted) }
            }.create().also { it.show() }
    }
    fun back(): Boolean = packing.back()
    fun close() { packing.close(); enabled=false; owner=null; dialog?.dismiss(); picker?.dismiss(); dialog=null; picker=null; plans=emptyList(); outfits=emptyList(); eligible=emptyList(); key=emptyList() }
}

package com.kaporvia.android.planner

import android.app.DatePickerDialog
import android.content.DialogInterface
import android.content.res.ColorStateList
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.button.MaterialButton
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.kaporvia.android.R
import com.kaporvia.android.data.PackingDraft
import com.kaporvia.android.data.PackingRules
import com.kaporvia.android.data.local.ClothingItemEntity
import com.kaporvia.android.data.local.PackingItemEntity
import com.kaporvia.android.data.local.PackingListEntity
import com.kaporvia.android.wardrobe.WardrobeState
import com.kaporvia.android.wardrobe.WardrobeViewModel
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Planner subpage; no new primary navigation destination or separate data store. */
internal class PackingController(private val activity: AppCompatActivity, private val root: ViewGroup,
    private val model: WardrobeViewModel, private val accessRequired: () -> Unit) {
    private var owner: String? = null
    private var enabled = false
    private var packing = false
    private var selected: String? = null
    private var data = WardrobeState()
    private var dialog: AlertDialog? = null
    private var picker: DatePickerDialog? = null
    private var key: List<Any?> = emptyList()
    private fun group(id: Int) = root.findViewById<LinearLayout>(id)
    private fun button(id: Int) = root.findViewById<MaterialButton>(id)
    private fun text(id: Int) = root.findViewById<TextView>(id)
    private fun dp(n: Int) = (n * activity.resources.displayMetrics.density + .5f).toInt()
    private fun color(id: Int) = ContextCompat.getColor(activity, id)
    private fun trips() = data.packingLists.filter { it.userId == owner && it.deletedAt == null }
    private fun clothing() = data.items.filter { it.userId == owner && it.deletedAt == null }
    private fun trip() = trips().firstOrNull { it.id == selected }
    private fun entries(id: String) = PackingRules.visible(requireNotNull(owner), id, data.packingItems, clothing().map { it.id }.toSet())
    private fun date(value: String) = LocalDate.parse(value).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
    private fun dates(trip: PackingListEntity): String = when {
        trip.startDate != null && trip.endDate != null -> activity.getString(R.string.packing_date_range, date(trip.startDate), date(trip.endDate))
        trip.startDate != null -> activity.getString(R.string.packing_start_only, date(trip.startDate))
        trip.endDate != null -> activity.getString(R.string.packing_end_only, date(trip.endDate))
        else -> activity.getString(R.string.packing_no_dates)
    }
    private fun progress(entries: List<PackingItemEntity>): String {
        val (packed, total) = PackingRules.progress(entries)
        return activity.getString(R.string.packing_progress_label, packed, total)
    }
    private fun percentage(entries: List<PackingItemEntity>): Int {
        val (packed, total) = PackingRules.progress(entries)
        return if (total == 0) 0 else (100L * packed / total).toInt()
    }
    init {
        button(R.id.planner_calendar_tab).setOnClickListener { if (enabled) showCalendar() }
        button(R.id.planner_packing_tab).setOnClickListener { if (enabled) { packing = true; selected = null; draw() } }
        button(R.id.packing_new).setOnClickListener { if (enabled) { packing = true; selected = null; draw(); edit(null) } }
        button(R.id.packing_back).setOnClickListener { if (enabled) { selected = null; draw() } }
        button(R.id.packing_edit).setOnClickListener { if (enabled) trip()?.let { edit(it) } }
        button(R.id.packing_delete).setOnClickListener { if (enabled) trip()?.let { delete(it) } }
        button(R.id.packing_add_clothing).setOnClickListener { if (enabled) trip()?.let { chooseClothing(it) } }
    }
    fun showCalendar() { packing = false; selected = null; draw() }
    fun back(): Boolean {
        if (!packing) return false
        if (selected != null) { selected = null; draw() } else showCalendar()
        return true
    }
    fun render(next: WardrobeState, account: String?, canEdit: Boolean) {
        if (owner != account) { close(); owner = account }
        data = if (account != null && next.owner == account) next else WardrobeState()
        enabled = account != null && canEdit
        if (selected != null && trip() == null) selected = null
        val nextKey = listOf(owner, enabled, data.loading, data.error, data.packingLists, data.packingItems, data.items, data.categories)
        if (key != nextKey) { key = nextKey; draw() }
        else updateButtons()
    }
    private fun updateButtons() {
        for (id in intArrayOf(R.id.planner_calendar_tab, R.id.planner_packing_tab, R.id.packing_new, R.id.packing_back, R.id.packing_edit, R.id.packing_delete, R.id.packing_add_clothing)) button(id).isEnabled = enabled
        for (id in intArrayOf(R.id.packing_trips, R.id.packing_entries)) setEnabled(group(id))
    }
    private fun setEnabled(view: android.view.View) {
        if (view is android.widget.Button || view.isClickable) view.isEnabled = enabled
        if (view is ViewGroup) for (i in 0 until view.childCount) setEnabled(view.getChildAt(i))
    }
    private fun styleTab(id: Int, active: Boolean) {
        button(id).apply {
            isSelected = active
            backgroundTintList = ColorStateList.valueOf(color(if (active) R.color.accent else R.color.surface))
            setTextColor(color(if (active) R.color.on_accent else R.color.ink))
        }
    }
    private fun label(value: CharSequence, headline: Boolean = false) = TextView(activity).apply {
        text = value; textSize = if (headline) 20f else 14f
        setTextColor(color(if (headline) R.color.ink else R.color.muted))
        if (headline) typeface = android.graphics.Typeface.SERIF
    }
    private fun panel() = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL; setBackgroundResource(R.drawable.surface_panel)
        setPadding(dp(12), dp(10), dp(12), dp(10))
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }
    }
    private fun smallButton(labelId: Int, action: () -> Unit) = MaterialButton(activity, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
        setText(labelId); isAllCaps = false; isEnabled = enabled; minHeight = dp(48)
        setOnClickListener { if (enabled) action() }
    }
    private fun draw() {
        styleTab(R.id.planner_calendar_tab, !packing); styleTab(R.id.planner_packing_tab, packing)
        group(R.id.planner_calendar_content).isVisible = !packing
        group(R.id.packing_content).isVisible = packing
        val trip = trip()
        group(R.id.packing_overview).isVisible = trip == null
        group(R.id.packing_detail).isVisible = trip != null
        val list = group(R.id.packing_trips); list.removeAllViews()
        val checklist = group(R.id.packing_entries); checklist.removeAllViews()
        if (packing && owner != null) {
            if (trip == null) {
                if (!data.loading && data.error == null && trips().isEmpty()) list.addView(label(activity.getString(R.string.packing_empty)))
                for (record in trips()) {
                    val entries = entries(record.id)
                    val card = panel()
                    card.addView(label(record.title, true)); card.addView(label(dates(record)))
                    card.addView(label(progress(entries)))
                    card.addView(LinearProgressIndicator(activity).apply { max = 100; setProgressCompat(percentage(entries), false) })
                    card.isFocusable = true; card.isClickable = true
                    card.setOnClickListener { if (enabled) { selected = record.id; draw() } }
                    list.addView(card)
                }
            } else {
                val links = entries(trip.id)
                text(R.id.packing_title).text = trip.title
                text(R.id.packing_dates).text = dates(trip)
                text(R.id.packing_notes).apply { text = trip.notes.orEmpty(); isVisible = !trip.notes.isNullOrBlank() }
                text(R.id.packing_progress_text).text = progress(links)
                root.findViewById<LinearProgressIndicator>(R.id.packing_progress).setProgressCompat(percentage(links), false)
                val items = clothing().associateBy { it.id }
                if (links.isEmpty()) checklist.addView(label(activity.getString(R.string.packing_empty_items)))
                if (links.groupBy { it.clothingItemId }.any { it.value.size > 1 }) checklist.addView(label(activity.getString(R.string.packing_conflicting_items)))
                for (entry in links.sortedWith(compareBy<PackingItemEntity> { items[it.clothingItemId]?.name.orEmpty().lowercase() }.thenBy { it.id })) {
                    val item = items[entry.clothingItemId] ?: continue
                    val row = panel(); row.orientation = LinearLayout.HORIZONTAL; row.gravity = Gravity.CENTER_VERTICAL
                    val check = MaterialCheckBox(activity).apply {
                        text = itemLabel(item); isChecked = entry.isPacked; isEnabled = enabled; minHeight = dp(48)
                        setOnCheckedChangeListener { _, checked ->
                            val id = owner
                            if (enabled && id != null) model.setPacked(id, entry, checked) { failure -> if (owner == id) { report(failure); draw() } }
                        }
                    }
                    row.addView(check, LinearLayout.LayoutParams(0, -2, 1f))
                    row.addView(smallButton(R.string.packing_remove) { remove(entry) }.apply { contentDescription = activity.getString(R.string.packing_remove_description, item.name) })
                    checklist.addView(row)
                }
            }
        }
        updateButtons()
    }
    private fun itemLabel(item: ClothingItemEntity): String = listOfNotNull(item.name,
        data.categories.firstOrNull { it.userId == owner && it.id == item.categoryId }?.name, item.primaryColor).joinToString(" · ")
    private fun report(failure: Int?) {
        if (failure == R.string.wardrobe_access_required) { dialog?.dismiss(); accessRequired() }
        else if (failure != null) Toast.makeText(activity, failure, Toast.LENGTH_LONG).show()
    }
    private fun form() = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), dp(8)) }
    private fun field(form: LinearLayout, hintRes: Int, value: String?, multiline: Boolean = false): TextInputEditText {
        val box = TextInputLayout(activity).apply { this.hint = activity.getString(hintRes) }
        val field = TextInputEditText(box.context).apply {
            inputType = InputType.TYPE_CLASS_TEXT or if (multiline) InputType.TYPE_TEXT_FLAG_MULTI_LINE else InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setText(value.orEmpty()); if (multiline) minLines = 2 else setSingleLine(true)
        }
        box.addView(field, LinearLayout.LayoutParams(-1, -2)); form.addView(box, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        return field
    }
    private fun dateField(form: LinearLayout, hint: Int, initial: String?): () -> String? {
        var value = initial
        form.addView(label(activity.getString(hint)))
        val row = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        val choose = smallButton(hint) {}
        fun refresh() { choose.text = value?.let { date(it) } ?: activity.getString(hint); choose.contentDescription = activity.getString(hint) + ": " + choose.text }
        choose.setOnClickListener {
            if (enabled) {
                val day = value?.let { LocalDate.parse(it) } ?: LocalDate.now()
                picker?.dismiss()
                picker = DatePickerDialog(activity, { _, year, month, dayOfMonth ->
                    value = LocalDate.of(year, month + 1, dayOfMonth).toString(); refresh()
                }, day.year, day.monthValue - 1, day.dayOfMonth).also { it.show() }
            }
        }
        refresh(); row.addView(choose, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(smallButton(R.string.packing_clear_date) { value = null; refresh() }.apply { contentDescription = activity.getString(R.string.packing_clear_date_for, activity.getString(hint)) })
        form.addView(row); return { value }
    }
    private fun edit(expected: PackingListEntity?) {
        val id = owner ?: return
        dialog?.dismiss()
        val form = form(); val title = field(form, R.string.packing_title_hint, expected?.title)
        val start = dateField(form, R.string.packing_start_hint, expected?.startDate)
        val end = dateField(form, R.string.packing_end_hint, expected?.endDate)
        val notes = field(form, R.string.packing_notes_hint, expected?.notes, true)
        val err = label("").apply { setTextColor(color(R.color.error)); isVisible = false; accessibilityLiveRegion = android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE }; form.addView(err)
        val edit = MaterialAlertDialogBuilder(activity).setTitle(if (expected == null) R.string.packing_new else R.string.packing_edit)
            .setView(ScrollView(activity).apply { addView(form) }).setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.save_changes, null).create()
        dialog = edit; edit.show()
        edit.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            if (!enabled || owner != id) return@setOnClickListener
            val draft = PackingDraft(title.text.toString(), start(), end(), notes.text.toString())
            edit.getButton(DialogInterface.BUTTON_POSITIVE).isEnabled = false
            model.savePackingList(id, expected, draft) { failure ->
                if (owner == id && dialog === edit && edit.isShowing) {
                    if (failure == null) { edit.dismiss(); Toast.makeText(activity, R.string.packing_saved, Toast.LENGTH_SHORT).show() }
                    else if (failure == R.string.wardrobe_access_required) report(failure)
                    else { err.setText(failure); err.isVisible = true; edit.getButton(DialogInterface.BUTTON_POSITIVE).isEnabled = true }
                }
            }
        }
    }
    private fun chooseClothing(trip: PackingListEntity) {
        val id = owner ?: return
        dialog?.dismiss()
        val existing = entries(trip.id).map { it.clothingItemId }.toSet()
        val available = clothing().filter { it.id !in existing }
        val chosen = mutableSetOf<String>()
        val form = form(); val search = field(form, R.string.packing_search_hint, null)
        val count = label(""); form.addView(count)
        val rows = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        form.addView(ScrollView(activity).apply { addView(rows) }, LinearLayout.LayoutParams(-1, dp(260)))
        val err = label("").apply { setTextColor(color(R.color.error)); isVisible = false }; form.addView(err)
        val select = MaterialAlertDialogBuilder(activity).setTitle(R.string.packing_add_clothing).setView(form)
            .setNegativeButton(R.string.cancel, null).setPositiveButton(R.string.packing_add_clothing, null).create()
        fun updateCount() { count.text = activity.getString(R.string.packing_selected, chosen.size); select.getButton(DialogInterface.BUTTON_POSITIVE)?.isEnabled = chosen.isNotEmpty() && enabled }
        fun drawRows() {
            rows.removeAllViews()
            val query = search.text.toString().trim()
            val visible = available.filter { itemLabel(it).contains(query, ignoreCase = true) }
            if (visible.isEmpty()) rows.addView(label(activity.getString(R.string.packing_no_available)))
            for (item in visible) rows.addView(MaterialCheckBox(activity).apply {
                text = itemLabel(item); minHeight = dp(48); isChecked = item.id in chosen
                setOnCheckedChangeListener { _, checked -> if (checked) chosen.add(item.id) else chosen.remove(item.id); updateCount() }
            })
            updateCount()
        }
        dialog = select; select.show(); drawRows(); search.doAfterTextChanged { drawRows() }
        select.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            if (!enabled || owner != id || chosen.isEmpty()) return@setOnClickListener
            select.getButton(DialogInterface.BUTTON_POSITIVE).isEnabled = false
            model.addPackingItems(id, trip.id, chosen.toSet()) { failure ->
                if (owner == id && dialog === select && select.isShowing) {
                    if (failure == null) select.dismiss()
                    else if (failure == R.string.wardrobe_access_required) report(failure)
                    else { err.setText(failure); err.isVisible = true; updateCount() }
                }
            }
        }
    }
    private fun delete(trip: PackingListEntity) {
        val id = owner ?: return
        dialog?.dismiss(); dialog = MaterialAlertDialogBuilder(activity).setTitle(R.string.packing_delete).setMessage(R.string.packing_delete_body)
            .setNegativeButton(R.string.cancel, null).setPositiveButton(R.string.wardrobe_delete) { _, _ ->
                if (owner == id && enabled) model.deletePackingList(id, trip) { failure -> if (owner == id) report(failure) }
            }.create().also { it.show() }
    }
    private fun remove(entry: PackingItemEntity) {
        val id = owner ?: return
        dialog?.dismiss(); dialog = MaterialAlertDialogBuilder(activity).setTitle(R.string.packing_remove).setMessage(R.string.packing_remove_body)
            .setNegativeButton(R.string.cancel, null).setPositiveButton(R.string.packing_remove) { _, _ ->
                if (owner == id && enabled) model.removePackingItem(id, entry) { failure -> if (owner == id) report(failure) }
            }.create().also { it.show() }
    }
    fun close() { enabled = false; owner = null; packing = false; selected = null; dialog?.dismiss(); picker?.dismiss(); dialog = null; picker = null; data = WardrobeState(); key = emptyList() }
}

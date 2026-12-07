package com.kaporvia.android.wardrobe

import android.content.DialogInterface
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.kaporvia.android.R
import com.kaporvia.android.data.ClothingDraft
import com.kaporvia.android.data.local.ClothingItemEntity
import com.kaporvia.android.data.local.ClothingCategoryEntity

/** Dialogs only send user input to the view-model; they never access Room or Supabase. */
internal class WardrobeDialogs(private val activity: AppCompatActivity, private val model: WardrobeViewModel,
                               private val accessRequired: () -> Unit) {
    private var current: AlertDialog? = null
    fun dismiss() { current?.dismiss(); current = null }
    private fun field(view: View, id: Int) = view.findViewById<TextInputEditText>(id)
    private fun value(view: View, id: Int) = field(view,id).text.toString()
    private fun spinner(view: View, id: Int, names: List<String>, selection: Int = 0): Spinner = view.findViewById<Spinner>(id).apply {
        adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_item, names).also {
            it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        if (names.isNotEmpty()) setSelection(selection.coerceIn(0, names.lastIndex))
    }
    private fun error(view: View, message: Int) {
        view.findViewById<TextView>(R.id.wardrobe_form_error).apply { setText(message); isVisible = true }
        if (message == R.string.wardrobe_access_required) { dismiss(); accessRequired() }
    }
    private fun show(dialog: AlertDialog) {
        dismiss()
        current = dialog
        dialog.setOnDismissListener { if (current === dialog) current = null }
        dialog.show()
    }
    private fun busy(dialog: AlertDialog, value: Boolean) {
        dialog.setCancelable(!value)
        for (button in listOf(DialogInterface.BUTTON_POSITIVE, DialogInterface.BUTTON_NEGATIVE, DialogInterface.BUTTON_NEUTRAL))
            dialog.getButton(button)?.isEnabled = !value
    }
    private val slots = listOf("top" to R.string.wardrobe_slot_top, "bottom" to R.string.wardrobe_slot_bottom,
        "footwear" to R.string.wardrobe_slot_footwear, "outerwear" to R.string.wardrobe_slot_outerwear,
        "accessory" to R.string.wardrobe_slot_accessory, "other" to R.string.wardrobe_slot_other)
    fun category(owner: String, firstItem: Boolean = false) {
        val view = activity.layoutInflater.inflate(R.layout.dialog_category, null)
        val slot = spinner(view, R.id.category_slot, slots.map { activity.getString(it.second) })
        val builder = MaterialAlertDialogBuilder(activity).setTitle(R.string.wardrobe_new_category).setView(view)
            .setNegativeButton(R.string.cancel, null).setPositiveButton(R.string.wardrobe_save, null)
        if (firstItem) builder.setMessage(R.string.wardrobe_category_first)
        val dialog = builder.create()
        show(dialog)
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            val index = slot.selectedItemPosition
            if (index !in slots.indices) return@setOnClickListener
            busy(dialog,true)
            model.category(owner, value(view,R.id.category_name), slots[index].first) { failure ->
                if (current === dialog) {
                    busy(dialog,false)
                    if (failure == null) dialog.dismiss() else error(view,failure)
                }
            }
        }
    }
    fun item(owner: String, item: ClothingItemEntity?, categories: List<ClothingCategoryEntity>) {
        if (item == null && categories.isEmpty()) {
            category(owner, firstItem = true)
            return
        }
        val view = activity.layoutInflater.inflate(R.layout.dialog_clothing, null)
        val selected = categories.indexOfFirst { it.id == item?.categoryId }
        // A previously archived category cannot be silently replaced on save.
        val options = listOf(activity.getString(R.string.wardrobe_choose_category)) + categories.map { it.name }
        val category = spinner(view,R.id.clothing_category,options,selected+1)
        field(view,R.id.clothing_name).setText(item?.name.orEmpty())
        field(view,R.id.clothing_color).setText(item?.primaryColor.orEmpty())
        field(view,R.id.clothing_hex).setText(item?.colorHex.orEmpty())
        field(view,R.id.clothing_occasion).setText(item?.occasion.orEmpty())
        field(view,R.id.clothing_brand).setText(item?.brand.orEmpty())
        field(view,R.id.clothing_notes).setText(item?.notes.orEmpty())
        val builder = MaterialAlertDialogBuilder(activity).setTitle(if(item == null) R.string.add_clothing else R.string.edit_clothing)
            .setView(view).setNegativeButton(R.string.cancel,null).setPositiveButton(R.string.wardrobe_save,null)
        if (item != null) builder.setNeutralButton(R.string.wardrobe_delete,null)
        val dialog = builder.create()
        show(dialog)
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            val index = category.selectedItemPosition-1
            if (index !in categories.indices) { error(view,R.string.wardrobe_category_missing); return@setOnClickListener }
            val draft = ClothingDraft(categories[index].id, value(view,R.id.clothing_name), value(view,R.id.clothing_color),
                value(view,R.id.clothing_hex), value(view,R.id.clothing_occasion), value(view,R.id.clothing_brand),value(view,R.id.clothing_notes))
            busy(dialog,true)
            model.save(owner,item,draft) { failure ->
                if (current === dialog) {
                    busy(dialog,false)
                    if (failure == null) dialog.dismiss() else error(view,failure)
                }
            }
        }
        if (item != null) dialog.getButton(DialogInterface.BUTTON_NEUTRAL).setOnClickListener {
            val confirm = MaterialAlertDialogBuilder(activity).setTitle(R.string.delete_clothing)
                .setMessage(R.string.delete_clothing_confirm).setNegativeButton(R.string.cancel,null)
                .setPositiveButton(R.string.wardrobe_delete,null).create()
            // Keep the editing form until deletion is confirmed; dismissal returns to the grid.
            show(confirm)
            confirm.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                busy(confirm,true)
                model.delete(owner,item) { failure ->
                    if (current === confirm) {
                        busy(confirm,false)
                        if (failure == null) confirm.dismiss()
                        else if (failure == R.string.wardrobe_access_required) { dismiss(); accessRequired() }
                        else confirm.setMessage(activity.getString(failure))
                    }
                }
            }
        }
    }
}

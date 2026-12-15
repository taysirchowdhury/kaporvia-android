package com.kaporvia.android.wardrobe

import android.content.DialogInterface
import android.widget.LinearLayout
import com.google.android.material.checkbox.MaterialCheckBox
import com.kaporvia.android.data.CollectionCard
import com.kaporvia.android.data.CollectionDraft
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.widget.ImageView
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.kaporvia.android.data.photo.*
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
import com.kaporvia.android.data.WardrobeFilter
import com.kaporvia.android.data.WardrobeSearch
import com.kaporvia.android.data.WardrobeSort
import com.kaporvia.android.data.local.ClothingItemEntity
import com.kaporvia.android.data.local.ClothingCategoryEntity

/** Dialogs only send user input to the view-model; they never access Room or Supabase. */
internal class WardrobeDialogs(private val activity: AppCompatActivity, private val model: WardrobeViewModel,
                               private val accessRequired: () -> Unit) {
    private val picker = PhotoPicker(activity)
    private val photos = PhotoFiles(activity)
    private var current: AlertDialog? = null
    private var palette: AlertDialog? = null
    private fun builder() = MaterialAlertDialogBuilder(activity).setBackground(GradientDrawable().apply {
        setColor(ContextCompat.getColor(activity,R.color.surface))
        cornerRadius = 28f * activity.resources.displayMetrics.density
    })
    fun dismiss() { palette?.dismiss(); palette = null; current?.dismiss(); current = null }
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
    fun collection(owner: String, card: CollectionCard?, items: List<ClothingItemEntity>) {
        val view = activity.layoutInflater.inflate(R.layout.dialog_collection, null)
        val snapshot = card?.snapshot
        field(view,R.id.collection_title_input).setText(snapshot?.collection?.title.orEmpty())
        field(view,R.id.collection_season_input).setText(snapshot?.collection?.seasonLabel.orEmpty())
        val selected = card?.items?.map { it.id }?.toSet().orEmpty()
        val list = view.findViewById<LinearLayout>(R.id.collection_choices)
        val choices = items.filter { it.userId == owner && it.deletedAt == null }.map { item ->
            val check = MaterialCheckBox(activity).apply {
                text = listOfNotNull(item.name,item.primaryColor).joinToString(" · ")
                setTextColor(ContextCompat.getColor(activity,R.color.ink))
                minHeight = (48 * resources.displayMetrics.density).toInt()
                isChecked = item.id in selected
            }
            list.addView(check, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            item.id to check
        }
        view.findViewById<View>(R.id.collection_no_items).isVisible = choices.isEmpty()
        val form = builder().setTitle(if (card == null) R.string.collection_new else R.string.collection_edit)
            .setView(view).setNegativeButton(R.string.cancel,null).setPositiveButton(R.string.wardrobe_save,null)
        if (snapshot != null) form.setNeutralButton(R.string.wardrobe_delete,null)
        val dialog = form.create()
        show(dialog)
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            val draft = CollectionDraft(value(view,R.id.collection_title_input),value(view,R.id.collection_season_input),
                choices.filter { it.second.isChecked }.map { it.first }.toSet())
            busy(dialog,true)
            model.saveCollection(owner,snapshot,draft) { failure ->
                if (current === dialog) { busy(dialog,false); if (failure == null) dialog.dismiss() else error(view,failure) }
            }
        }
        if (snapshot != null) dialog.getButton(DialogInterface.BUTTON_NEUTRAL).setOnClickListener {
            val confirm = builder().setTitle(R.string.collection_delete_title).setMessage(R.string.collection_delete_body)
                .setNegativeButton(R.string.cancel,null).setPositiveButton(R.string.wardrobe_delete,null).create()
            show(confirm)
            confirm.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                busy(confirm,true)
                model.deleteCollection(owner,snapshot) { failure ->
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
    private val slots = listOf("top" to R.string.wardrobe_slot_top, "bottom" to R.string.wardrobe_slot_bottom,
        "footwear" to R.string.wardrobe_slot_footwear, "outerwear" to R.string.wardrobe_slot_outerwear,
        "accessory" to R.string.wardrobe_slot_accessory, "other" to R.string.wardrobe_slot_other)
    fun manageCategories(owner: String, categories: List<ClothingCategoryEntity>) {
        val names = categories.map { it.name }.toTypedArray()
        val dialog = builder().setTitle(R.string.wardrobe_manage_categories)
            .setItems(names) { _, index -> category(owner, existing = categories[index]) }
            .setPositiveButton(R.string.wardrobe_new_category) { _, _ -> category(owner) }
            .setNegativeButton(R.string.cancel, null).create()
        show(dialog)
    }
    fun filters(owner: String, items: List<ClothingItemEntity>, filter: WardrobeFilter) {
        val view = activity.layoutInflater.inflate(R.layout.dialog_wardrobe_filters, null)
        val colors = WardrobeSearch.options(items.map { it.primaryColor } + filter.color)
        val occasions = WardrobeSearch.options(items.map { it.occasion } + filter.occasion)
        val color = spinner(view, R.id.filter_color, listOf(activity.getString(R.string.wardrobe_all_colors)) + colors,
            colors.indexOfFirst { WardrobeSearch.key(it) == WardrobeSearch.key(filter.color) } + 1)
        val occasion = spinner(view, R.id.filter_occasion, listOf(activity.getString(R.string.wardrobe_all_occasions)) + occasions,
            occasions.indexOfFirst { WardrobeSearch.key(it) == WardrobeSearch.key(filter.occasion) } + 1)
        val sorts = WardrobeSort.entries
        val sort = spinner(view, R.id.filter_sort, listOf(R.string.wardrobe_sort_az, R.string.wardrobe_sort_za, R.string.wardrobe_sort_category).map { activity.getString(it) }, sorts.indexOf(filter.sort))
        val dialog = builder().setTitle(R.string.wardrobe_filters).setView(view)
            .setNegativeButton(R.string.cancel, null).setPositiveButton(R.string.wardrobe_apply_filters) { _, _ ->
                model.filter(owner) { it.copy(color = colors.getOrNull(color.selectedItemPosition - 1),
                    occasion = occasions.getOrNull(occasion.selectedItemPosition - 1), sort = sorts.getOrElse(sort.selectedItemPosition) { WardrobeSort.NAME_ASC }) }
            }.create()
        show(dialog)
    }
    fun category(owner: String, firstItem: Boolean = false, existing: ClothingCategoryEntity? = null) {
        val view = activity.layoutInflater.inflate(R.layout.dialog_category, null)
        field(view, R.id.category_name).setText(existing?.name.orEmpty())
        val slot = spinner(view, R.id.category_slot, slots.map { activity.getString(it.second) }, slots.indexOfFirst { it.first == existing?.slotKind })
        val builder = builder().setTitle(if (existing == null) R.string.wardrobe_new_category else R.string.wardrobe_edit_category).setView(view)
            .setNegativeButton(R.string.cancel, null).setPositiveButton(R.string.wardrobe_save, null)
        if (firstItem) builder.setMessage(R.string.wardrobe_category_first)
        if (existing != null) builder.setNeutralButton(R.string.wardrobe_delete, null)
        val dialog = builder.create()
        show(dialog)
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            val index = slot.selectedItemPosition
            if (index !in slots.indices) return@setOnClickListener
            busy(dialog,true)
            val result: (Int?) -> Unit = { failure ->
                if (current === dialog) {
                    busy(dialog,false)
                    if (failure == null) dialog.dismiss() else error(view,failure)
                }
            }
            if (existing == null) model.category(owner, value(view,R.id.category_name), slots[index].first, result)
            else model.updateCategory(owner, existing, value(view,R.id.category_name), slots[index].first, result)
        }
        if (existing != null) dialog.getButton(DialogInterface.BUTTON_NEUTRAL).setOnClickListener {
            val confirmation = builder().setTitle(R.string.wardrobe_delete_category)
                .setMessage(R.string.wardrobe_delete_category_confirm).setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.wardrobe_delete, null).create()
            show(confirmation)
            confirmation.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                busy(confirmation, true)
                model.deleteCategory(owner, existing) { failure ->
                    if (current === confirmation) {
                        busy(confirmation, false)
                        if (failure == null) confirmation.dismiss()
                        else if (failure == R.string.wardrobe_access_required) { dismiss(); accessRequired() }
                        else confirmation.setMessage(activity.getString(failure))
                    }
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
        var hex = item?.colorHex
        var colorName = item?.primaryColor.orEmpty()
        val colorButton = view.findViewById<com.google.android.material.button.MaterialButton>(R.id.clothing_swatch)
        fun swatch(hex: String?): GradientDrawable? = hex?.let { value -> GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor(value))
                setStroke((1f*activity.resources.displayMetrics.density).toInt().coerceAtLeast(1),ContextCompat.getColor(activity,R.color.line))
                setSize((22f*activity.resources.displayMetrics.density).toInt(),(22f*activity.resources.displayMetrics.density).toInt())
            } }
        fun updateSwatch() {
            colorButton.iconTint = null
            colorButton.icon = swatch(hex)
        }
        updateSwatch()
        val labels = activity.resources.getStringArray(R.array.wardrobe_palette_names)
        val colors = activity.resources.getStringArray(R.array.wardrobe_palette_hex)
        colorButton.setOnClickListener {
            val choices = object : ArrayAdapter<String>(activity,android.R.layout.simple_list_item_1,labels) {
                override fun getView(position: Int, convertView: View?, parent: android.view.ViewGroup): View {
                    return (super.getView(position,convertView,parent) as TextView).apply {
                        setTextColor(ContextCompat.getColor(activity,R.color.ink))
                        compoundDrawablePadding = (12f*resources.displayMetrics.density).toInt()
                        setCompoundDrawablesRelativeWithIntrinsicBounds(swatch(colors[position].ifBlank { null }),null,null,null)
                    }
                }
            }
            palette = builder().setTitle(R.string.wardrobe_pick_color).setAdapter(choices) { _, which ->
                hex = colors[which].ifBlank { null }
                if (hex != null) { colorName = labels[which]; field(view,R.id.clothing_color).setText(colorName) }
                updateSwatch()
            }.setNegativeButton(R.string.cancel,null).show()
        }
        field(view,R.id.clothing_occasion).setText(item?.occasion.orEmpty())
        field(view,R.id.clothing_brand).setText(item?.brand.orEmpty())
        field(view,R.id.clothing_notes).setText(item?.notes.orEmpty())
        val builder = builder().setTitle(if(item == null) R.string.add_clothing else R.string.edit_clothing)
            .setView(view).setNegativeButton(R.string.cancel,null).setPositiveButton(R.string.wardrobe_save,null)
        if (item != null) builder.setNeutralButton(R.string.wardrobe_delete,null)
        val dialog = builder.create()
        show(dialog)
        var photoChange: PhotoChange = PhotoChange.Keep
        var importing = false
        val preview = view.findViewById<ImageView>(R.id.clothing_photo_preview)
        val hint = view.findViewById<TextView>(R.id.clothing_photo_hint)
        val remove = view.findViewById<View>(R.id.clothing_remove_photo)
        val gallery = view.findViewById<View>(R.id.clothing_gallery)
        val camera = view.findViewById<View>(R.id.clothing_camera)
        fun renderPhoto(bitmap: Bitmap?) {
            preview.setImageBitmap(bitmap)
            preview.isVisible = bitmap != null
            hint.isVisible = bitmap == null
            val hasPhoto = photoChange is PhotoChange.Replace || (photoChange == PhotoChange.Keep && item?.photoStoragePath != null)
            hint.setText(if (hasPhoto) R.string.wardrobe_photo_unavailable else R.string.wardrobe_no_photo)
            remove.isEnabled = hasPhoto && !importing
        }
        renderPhoto(null)
        if (item?.photoStoragePath != null) activity.lifecycleScope.launch {
            val bitmap = withContext(Dispatchers.IO) { photos.thumbnail(owner,item.id,item.photoStoragePath) }
            if (current === dialog && photoChange == PhotoChange.Keep) renderPhoto(bitmap)
        }
        fun pick(fromCamera: Boolean) {
            if (importing) return
            importing = true
            busy(dialog,true)
            gallery.isEnabled = false; camera.isEnabled = false; remove.isEnabled = false
            picker.choose(fromCamera) { bytes, failed ->
                if (current === dialog) {
                    importing = false
                    busy(dialog,false)
                    gallery.isEnabled = true; camera.isEnabled = true
                    if (failed) error(view,R.string.wardrobe_photo_invalid)
                    else if (bytes != null) {
                        val bitmap = PhotoCodec.thumbnail(bytes)
                        if (bitmap == null) error(view,R.string.wardrobe_photo_invalid)
                        else {
                            photoChange = PhotoChange.Replace(bytes)
                            renderPhoto(bitmap)
                        }
                    }
                    remove.isEnabled = photoChange is PhotoChange.Replace || (photoChange == PhotoChange.Keep && item?.photoStoragePath != null)
                }
            }
        }
        gallery.setOnClickListener { pick(false) }
        camera.setOnClickListener { pick(true) }
        remove.setOnClickListener { photoChange = PhotoChange.Remove; renderPhoto(null) }
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            val index = category.selectedItemPosition-1
            if (index !in categories.indices) { error(view,R.string.wardrobe_category_missing); return@setOnClickListener }
            val draft = ClothingDraft(categories[index].id, value(view,R.id.clothing_name), value(view,R.id.clothing_color),
                hex?.takeIf { value(view,R.id.clothing_color).trim() == colorName.trim() }, value(view,R.id.clothing_occasion), value(view,R.id.clothing_brand),value(view,R.id.clothing_notes))
            busy(dialog,true)
            gallery.isEnabled = false; camera.isEnabled = false; remove.isEnabled = false
            model.save(owner,item,draft,photoChange) { failure ->
                if (current === dialog) {
                    busy(dialog,false)
                    if (failure == null) dialog.dismiss() else {
                        gallery.isEnabled = true; camera.isEnabled = true
                        remove.isEnabled = photoChange is PhotoChange.Replace || (photoChange == PhotoChange.Keep && item?.photoStoragePath != null)
                        error(view,failure)
                    }
                }
            }
        }
        if (item != null) dialog.getButton(DialogInterface.BUTTON_NEUTRAL).setOnClickListener {
            val confirm = builder().setTitle(R.string.delete_clothing)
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

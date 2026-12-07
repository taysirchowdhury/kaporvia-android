package com.kaporvia.android.wardrobe

import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.FrameLayout
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.GridLayoutManager
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.kaporvia.android.R
import com.kaporvia.android.data.*
import com.kaporvia.android.data.local.ClothingItemEntity
import com.kaporvia.android.data.photo.PhotoFiles
import kotlinx.coroutines.*

internal class StudioController(private val activity: AppCompatActivity,private val root: ViewGroup,
    private val model: WardrobeViewModel,private val scope: CoroutineScope,private val accessRequired: ()->Unit) {
    private val title=root.findViewById<TextInputEditText>(R.id.studio_name)
    private val canvas=root.findViewById<OutfitCanvas>(R.id.studio_canvas)
    private val error=root.findViewById<TextView>(R.id.studio_error)
    private val photoFiles=PhotoFiles(activity)
    private var owner: String?=null
    private var enabled=false
    private var garments: Map<String,ClothingItemEntity> = emptyMap()
    private var snapshots: List<OutfitSnapshot> = emptyList()
    private var categories: Map<String,String> = emptyMap()
    private var photoKey: List<Any?> = emptyList()
    private var photos: Map<String,Bitmap> = emptyMap()
    private var photoJob: Job?=null
    private var dialog: AlertDialog?=null
    private var library: OutfitLibrary?=null
    private var updatingTitle=false
    private fun view(id:Int)=root.findViewById<View>(id)
    private fun text(id:Int)=root.findViewById<TextView>(id)
    private fun click(id:Int,action:()->Unit) { view(id).setOnClickListener { if (enabled) action() } }
    private fun edit(action:(StudioState)->StudioState) { owner?.let { if(enabled) model.editStudio(it,action) } }
    private var gestureRecorded=false
    private fun change(action:(StudioState)->StudioState) = edit { before -> StudioEdits.record(before,action(before)) }
    private fun gesture(action:(StudioState)->StudioState) {
        // StateFlow.update may retry on a concurrent Room emission: keep the lambda pure.
        val before=model.state.value.studio
        val after=action(before)
        if (before.draft.placements==after.draft.placements) return
        val record=!gestureRecorded
        edit { current -> if(record) StudioEdits.record(current,action(current)) else action(current) }
        gestureRecorded=true
    }
    private fun transform(dx:Double=0.0,dy:Double=0.0,scale:Double=1.0,angle:Double=0.0) = change { s ->
        s.selected?.let { s.copy(draft=OutfitRules.transform(s.draft,it,dx,dy,scale,angle)) } ?: s
    }
    private fun layers(direction:Int)=change { s -> s.selected?.let { s.copy(draft=OutfitRules.layer(s.draft,it,direction)) } ?: s }
    private fun removePiece()=change { s -> s.copy(draft=s.draft.copy(placements=s.draft.placements.filterNot { it.itemId==s.selected }),selected=null) }
    private fun clearCanvas()=show(MaterialAlertDialogBuilder(activity).setTitle(R.string.studio_reset)
        .setMessage(R.string.studio_reset_body).setNegativeButton(R.string.cancel,null)
        .setPositiveButton(R.string.studio_continue) { _,_ -> change { it.copy(draft=it.draft.copy(placements=emptyList()),selected=null) } })
    private fun menu(label:Int,actions:List<Pair<Int,()->Unit>>) {
        val account=owner
        show(MaterialAlertDialogBuilder(activity).setTitle(label)
            .setItems(actions.map { activity.getString(it.first) }.toTypedArray()) { _,which ->
                if(enabled && owner==account) actions[which].second.invoke()
            }.setNegativeButton(R.string.cancel,null))
    }
    private fun layerMenu() {
        val actions=mutableListOf<Pair<Int,()->Unit>>(R.string.studio_select to { chooseSelection() })
        if(model.state.value.studio.selected?.let { it in garments } == true) {
            actions.add(R.string.studio_front to { layers(1) }); actions.add(R.string.studio_back_layer to { layers(-1) })
        }
        menu(R.string.studio_layers,actions)
    }
    private fun toolsMenu() {
        val actions=mutableListOf<Pair<Int,()->Unit>>()
        if(model.state.value.studio.selected?.let { it in garments } == true) {
            actions.add(R.string.studio_smaller to { transform(scale=1.0/1.15) })
            actions.add(R.string.studio_larger to { transform(scale=1.15) })
            actions.add(R.string.studio_rotate_left to { transform(angle=-15.0) })
            actions.add(R.string.studio_rotate_right to { transform(angle=15.0) })
            actions.add(R.string.studio_nudge_left to { transform(dx=-0.03) })
            actions.add(R.string.studio_nudge_right to { transform(dx=0.03) })
            actions.add(R.string.studio_nudge_up to { transform(dy=-0.03) })
            actions.add(R.string.studio_nudge_down to { transform(dy=0.03) })
        }
        actions.add(R.string.studio_reset to { clearCanvas() })
        menu(R.string.studio_tools,actions)
    }
    private fun message(id:Int) { error.setText(id); error.isVisible=true }
    private fun result(failure:Int?,success:Int) {
        if (failure==null) { error.isVisible=false; Toast.makeText(activity,success,Toast.LENGTH_SHORT).show() }
        else if (failure==R.string.wardrobe_access_required) accessRequired() else message(failure)
    }
    private fun show(builder: MaterialAlertDialogBuilder) {
        dialog?.dismiss(); dialog=builder.create(); dialog?.show()
    }
    private fun confirmReset(action:()->Unit) {
        val studio=model.state.value.studio
        if (studio.draft.title.isBlank() && studio.draft.placements.isEmpty() && studio.expected==null) action()
        else show(MaterialAlertDialogBuilder(activity).setTitle(R.string.studio_discard)
            .setMessage(R.string.studio_discard_body).setNegativeButton(R.string.cancel,null)
            .setPositiveButton(R.string.studio_continue) { _,_ -> if(enabled) action() })
    }
    init {
        title.doAfterTextChanged { value -> if (!updatingTitle) edit { it.copy(draft=it.draft.copy(title=value?.toString().orEmpty())) } }
        canvas.select={ id -> edit { it.copy(selected=id) } }
        canvas.gestureStart={ gestureRecorded=false }
        canvas.gestureEnd={ gestureRecorded=false }
        canvas.move={ id,dx,dy -> gesture { s -> if(id in garments) s.copy(draft=OutfitRules.transform(s.draft,id,dx,dy)) else s } }
        canvas.pinch={ id,old,next -> gesture { s -> if(id in garments) s.copy(draft=StudioGestures.pair(s.draft,id,old,next)) else s } }
        canvas.resizeHandle={ id,old,next -> gesture { s -> if(id in garments) s.copy(draft=StudioGestures.handle(s.draft,id,old,next)) else s } }
        click(R.id.studio_add) { chooseGarment() }
        click(R.id.studio_layers) { layerMenu() }
        click(R.id.studio_tools) { toolsMenu() }
        click(R.id.studio_undo) { edit(StudioEdits::undo) }
        click(R.id.studio_redo) { edit(StudioEdits::redo) }
        click(R.id.studio_new) { confirmReset { owner?.let { model.openStudio(it,null) }; error.isVisible=false } }
        click(R.id.studio_open) { chooseSaved() }
        click(R.id.studio_library) { openLibrary() }
        click(R.id.studio_recommend) { chooseRecommendation() }
        click(R.id.studio_remove) { removePiece() }
        click(R.id.studio_save) { owner?.let { id ->
            // Read the editor's actual value before committing, even if a state collector is delayed.
            model.editStudio(id) { it.copy(draft=it.draft.copy(title=title.text.toString())) }
            error.isVisible=false; model.saveStudio(id) { result(it,R.string.studio_saved) }
        } }
        click(R.id.studio_delete) { val expected=model.state.value.studio.expected; val id=owner
            if (expected!=null && id!=null) show(MaterialAlertDialogBuilder(activity).setTitle(R.string.studio_delete)
                .setMessage(R.string.studio_delete_body).setNegativeButton(R.string.cancel,null)
                .setPositiveButton(R.string.wardrobe_delete) { _,_ -> if(enabled && owner==id) model.deleteStudio(id,expected) { result(it,R.string.studio_deleted) } })
        }
    }
    private fun chooseGarment() {
        val current=model.state.value.studio.draft.placements
        if(current.size>=OutfitRules.MAX_PIECES) { message(R.string.studio_limit); return }
        val choices=garments.values.filter { g -> current.none { it.itemId==g.id } }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
        if(choices.isEmpty()) { message(R.string.studio_no_garments); return }
        val id=owner
        val chooserJob=SupervisorJob(scope.coroutineContext[Job])
        val chooserScope=CoroutineScope(scope.coroutineContext+chooserJob)
        val list=RecyclerView(activity).apply { layoutManager=GridLayoutManager(activity,2) }
        val frame=FrameLayout(activity)
        val height=(minOf(420,activity.resources.configuration.screenHeightDp/2)*activity.resources.displayMetrics.density).toInt().coerceAtLeast(1)
        frame.addView(list,FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,height))
        val adapter=WardrobeAdapter(chooserScope,R.string.studio_choose_a11y) { item ->
            if(owner==id && item.id in garments) change { s -> s.copy(draft=OutfitRules.add(s.draft,item.id),selected=item.id) }
            dialog?.dismiss()
        }
        list.adapter=adapter
        adapter.submitList(choices.map { WardrobeCard(it,categories[it.categoryId].orEmpty(),photoFiles.ready(it.userId,it.id,it.photoStoragePath)) })
        show(MaterialAlertDialogBuilder(activity).setTitle(R.string.studio_add).setView(frame).setNegativeButton(R.string.cancel,null))
        dialog?.setOnDismissListener { chooserJob.cancel(); list.adapter=null }
    }
    private fun chooseSelection() {
        val choices=model.state.value.studio.draft.placements.sortedByDescending { it.layer }
        if(choices.isEmpty()) return
        show(MaterialAlertDialogBuilder(activity).setTitle(R.string.studio_select).setItems(choices.map { garments[it.itemId]?.name ?: activity.getString(R.string.studio_archived) }.toTypedArray()) { _,which ->
            edit { it.copy(selected=choices[which].itemId) }
        }.setNegativeButton(R.string.cancel,null))
    }
    private fun recommendations(data: WardrobeState, id: String, filter: RecommendationFilter) =
        RecommendationRules.generate(id,data.items,data.categories,data.collections,data.memberships,filter)
    private fun chooseRecommendation() {
        val id=owner ?: return
        val data=model.state.value
        if(data.owner!=id || !enabled) return
        val occasions=RecommendationRules.occasions(id,data.items)
        val collections=data.collections.filter { it.userId==id && it.deletedAt==null }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
        val form=activity.layoutInflater.inflate(R.layout.dialog_recommendations,null)
        fun choices(viewId:Int,labels:List<String>): android.widget.Spinner = form.findViewById<android.widget.Spinner>(viewId).apply {
            adapter=android.widget.ArrayAdapter(activity,android.R.layout.simple_spinner_dropdown_item,labels)
        }
        val occasion=choices(R.id.recommend_occasion,listOf(activity.getString(R.string.recommend_any_occasion))+occasions)
        val collection=choices(R.id.recommend_collection,listOf(activity.getString(R.string.recommend_all_wardrobe))+collections.map { c ->
            if(c.seasonLabel.isNullOrBlank()) c.title else activity.getString(R.string.recommend_collection_label,c.title,c.seasonLabel)
        })
        show(MaterialAlertDialogBuilder(activity).setTitle(R.string.recommend_title).setView(form)
            .setNegativeButton(R.string.cancel,null).setPositiveButton(R.string.recommend_generate) { _,_ ->
                if(owner!=id || !enabled || model.state.value.owner!=id) return@setPositiveButton
                val filter=RecommendationFilter(occasions.getOrNull(occasion.selectedItemPosition-1),collections.getOrNull(collection.selectedItemPosition-1)?.id)
                showRecommendations(id,filter)
            })
    }
    private fun showRecommendations(id:String,filter:RecommendationFilter) {
        val data=model.state.value
        if(owner!=id || data.owner!=id || !enabled) return
        val result=recommendations(data,id,filter)
        if(result.suggestions.isEmpty()) {
            val names=result.missingSlots.map { slot -> activity.getString(when(slot) {
                "top" -> R.string.recommend_top
                "bottom" -> R.string.recommend_bottom
                else -> R.string.recommend_footwear
            }) }
            show(MaterialAlertDialogBuilder(activity).setTitle(R.string.recommend_empty)
                .setMessage(activity.getString(R.string.recommend_missing,names.joinToString(", ")))
                .setPositiveButton(R.string.recommend_change_filters) { _,_ -> if(owner==id && enabled) chooseRecommendation() }
                .setNegativeButton(R.string.cancel,null))
            return
        }
        val labels=result.suggestions.map { suggestion -> suggestion.pieces.joinToString("  ·  ") { it.name } }
        show(MaterialAlertDialogBuilder(activity).setTitle(R.string.recommend_results).setItems(labels.toTypedArray()) { _,which ->
            val selected=result.suggestions[which]
            confirmReset {
                val current=model.state.value
                if(owner==id && current.owner==id && enabled) {
                    // Recompute against the current snapshot, so a sync or deletion cannot load an outdated recommendation.
                    val ids=selected.pieces.map { it.id }
                    val fresh=recommendations(current,id,filter).suggestions.firstOrNull { it.pieces.map { p -> p.id }==ids }
                    if(fresh==null) message(R.string.recommend_changed)
                    else { model.editStudio(id) { StudioState(draft=fresh.draft(activity.getString(R.string.recommend_draft_title))) }; error.isVisible=false }
                }
            }
        }.setNeutralButton(R.string.recommend_change_filters) { _,_ -> if(owner==id && enabled) chooseRecommendation() }
            .setNegativeButton(R.string.cancel,null))
    }
    private fun currentCard(id:String,record:String): SavedOutfitCard? {
        val data=model.state.value
        if(!enabled || owner!=id || data.owner!=id || data.busy || data.loading) return null
        return OutfitLibraryRules.cards(id,data.outfits,data.outfitItems,data.items).firstOrNull { it.snapshot.outfit.id==record }
    }
    private fun openLibrary() {
        val id=owner ?: return
        if(!enabled || model.state.value.owner!=id) return
        val form=activity.layoutInflater.inflate(R.layout.dialog_saved_outfits,null)
        val next=OutfitLibrary(activity,form,id,scope) { record -> libraryActions(id,record) }
        show(MaterialAlertDialogBuilder(activity).setTitle(R.string.library_title).setView(form).setPositiveButton(R.string.library_close,null))
        library=next
        dialog?.setOnDismissListener { next.close(); if(library===next) library=null }
        dialog?.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT)
        next.render(model.state.value)
    }
    private fun editFeedback(id:String,record:String) {
        val expected=currentCard(id,record)?.snapshot?.outfit ?: return
        val form=activity.layoutInflater.inflate(R.layout.dialog_outfit_feedback,null)
        val stars=form.findViewById<android.widget.RatingBar>(R.id.feedback_rating)
        val notes=form.findViewById<TextInputEditText>(R.id.feedback_notes)
        val status=form.findViewById<TextView>(R.id.feedback_status)
        fun updateRating() {
            val value=stars.rating.toInt()
            status.text=if(value==0) activity.getString(R.string.feedback_unrated) else activity.getString(R.string.feedback_stars,value)
        }
        stars.rating=(expected.rating ?: 0).toFloat()
        notes.setText(expected.notes.orEmpty())
        stars.setOnRatingBarChangeListener { _,_,_ -> updateRating() }
        form.findViewById<View>(R.id.feedback_clear_rating).setOnClickListener { stars.rating=0f; updateRating() }
        updateRating()
        show(MaterialAlertDialogBuilder(activity).setTitle(R.string.feedback_title).setView(form)
            .setNegativeButton(R.string.cancel,null).setPositiveButton(R.string.feedback_save,null))
        val editor=dialog ?: return
        editor.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            if(currentCard(id,record)==null) { editor.dismiss(); message(R.string.studio_missing); return@setOnClickListener }
            val feedback=try {
                OutfitFeedbackRules.normalize(OutfitFeedback(stars.rating.toInt().takeIf { it>0 },notes.text?.toString()))
            } catch (_:WardrobeFailure) {
                notes.error=activity.getString(R.string.feedback_invalid_notes,OutfitFeedbackRules.MAX_NOTES)
                return@setOnClickListener
            }
            editor.dismiss()
            model.saveOutfitFeedback(id,expected,feedback) { result(it,R.string.feedback_saved) }
        }
    }
    private fun libraryActions(id:String,record:String) {
        val card=currentCard(id,record) ?: return
        show(MaterialAlertDialogBuilder(activity).setTitle(card.draft.title)
            .setItems(intArrayOf(R.string.library_edit,R.string.library_duplicate,R.string.feedback_title,R.string.studio_delete).map { activity.getString(it) }.toTypedArray()) { _,which ->
                if(which==2) editFeedback(id,record)
                else if(which==3) {
                    show(MaterialAlertDialogBuilder(activity).setTitle(R.string.studio_delete)
                        .setMessage(R.string.library_delete_body).setNegativeButton(R.string.cancel,null)
                        .setPositiveButton(R.string.wardrobe_delete) { _,_ ->
                            if(currentCard(id,record)!=null) model.deleteSavedOutfit(id,card.snapshot) { result(it,R.string.studio_deleted) }
                        })
                } else confirmReset {
                    val fresh=currentCard(id,record)
                    if(fresh==null) message(R.string.studio_missing)
                    else if(fresh.draft.placements.size>OutfitRules.MAX_PIECES) message(R.string.studio_limit)
                    else if(which==0) { model.openStudio(id,fresh.snapshot); error.isVisible=false }
                    else if(fresh.draft.placements.isEmpty()) message(R.string.library_no_pieces)
                    else {
                        val duplicate=OutfitLibraryRules.duplicate(fresh,activity.getString(R.string.library_copy_suffix))
                        model.editStudio(id) { StudioState(draft=duplicate) }; error.isVisible=false
                    }
                }
            }.setNegativeButton(R.string.library_back) { _,_ -> if(owner==id && enabled) openLibrary() })
    }
    private fun chooseSaved() {
        val choices=snapshots
        if(choices.isEmpty()) { message(R.string.studio_no_saved); return }
        val id=owner
        show(MaterialAlertDialogBuilder(activity).setTitle(R.string.studio_open).setItems(choices.map { it.outfit.title }.toTypedArray()) { _,which ->
            val snapshot=choices[which]
            if (OutfitRules.open(snapshot,garments.values.toList()).placements.size>OutfitRules.MAX_PIECES) message(R.string.studio_limit)
            else confirmReset { if(owner==id) id?.let { model.openStudio(it,snapshot) }; error.isVisible=false }
        }.setNegativeButton(R.string.cancel,null))
    }
    fun render(data: WardrobeState,canEdit:Boolean,matching:Boolean) {
        val nextOwner=if(matching) data.owner else null
        if(owner!=nextOwner) { canvas.cancelInteraction(); dialog?.dismiss(); dialog=null; error.isVisible=false; photoJob?.cancel(); photos=emptyMap(); photoKey=emptyList() }
        if(!canEdit) canvas.cancelInteraction()
        owner=nextOwner; enabled=canEdit
        val s=if(matching) data.studio else StudioState()
        garments=if(matching) data.items.filter { it.userId==owner && it.deletedAt==null }.associateBy { it.id } else emptyMap()
        categories=if(matching) data.categories.associate { it.id to it.name } else emptyMap()
        snapshots=if(nextOwner!=null) OutfitRules.snapshots(nextOwner,data.outfits,data.outfitItems) else emptyList()
        if(title.text.toString()!=s.draft.title) { updatingTitle=true; title.setText(s.draft.title); title.setSelection(title.text?.length ?: 0); updatingTitle=false }
        title.isEnabled=enabled
        canvas.isEnabled=enabled
        val selected=s.draft.placements.firstOrNull { it.itemId==s.selected }
        text(R.id.studio_selected).text=if(selected==null) activity.getString(R.string.studio_none_selected) else garments[selected.itemId]?.name ?: activity.getString(R.string.studio_archived)
        text(R.id.studio_count).text=activity.resources.getQuantityString(R.plurals.wardrobe_pieces,s.draft.placements.size,s.draft.placements.size)
        val archived=s.draft.placements.any { it.itemId !in garments }
        view(R.id.studio_archived_notice).isVisible=archived
        for(id in listOf(R.id.studio_add,R.id.studio_new,R.id.studio_open,R.id.studio_library,R.id.studio_recommend,R.id.studio_tools,R.id.studio_save,R.id.studio_delete)) view(id).isEnabled=enabled
        view(R.id.studio_layers).isEnabled=enabled && s.draft.placements.isNotEmpty()
        view(R.id.studio_delete).isVisible=s.expected!=null
        view(R.id.studio_undo).isEnabled=enabled && s.history.undo.isNotEmpty()
        view(R.id.studio_redo).isEnabled=enabled && s.history.redo.isNotEmpty()
        view(R.id.studio_remove).isEnabled=enabled && selected!=null
        val photoItems=s.draft.placements.mapNotNull { garments[it.itemId] }.sortedBy { it.id }
        val key=listOf(owner)+photoItems.map { Triple(it.id,it.photoStoragePath,photoFiles.ready(it.userId,it.id,it.photoStoragePath)) }
        if(key!=photoKey) {
            photoKey=key; photoJob?.cancel(); photos=emptyMap()
            photoJob=scope.launch {
                val loaded=withContext(Dispatchers.IO) { photoItems.mapNotNull { item ->
                    ensureActive(); photoFiles.thumbnail(item.userId,item.id,item.photoStoragePath)?.let { item.id to it }
                }.toMap() }
                if(isActive && key==photoKey) { photos=loaded; canvas.display(model.state.value.studio.draft,garments,photos,model.state.value.studio.selected) }
            }
        }
        canvas.display(s.draft,garments,photos,s.selected)
        if(!enabled && library!=null) dialog?.dismiss() else library?.render(data)
    }
    fun close() { canvas.cancelInteraction(); enabled=false; owner=null; dialog?.dismiss(); dialog=null; photoJob?.cancel(); photoKey=emptyList(); photos=emptyMap(); canvas.display(OutfitDraft(),emptyMap(),emptyMap(),null) }
}

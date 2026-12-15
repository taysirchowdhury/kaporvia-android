package com.kaporvia.android.wardrobe

import android.graphics.Bitmap
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.textfield.TextInputEditText
import com.kaporvia.android.R
import com.kaporvia.android.data.*
import com.kaporvia.android.data.photo.PhotoFiles
import kotlinx.coroutines.*

/** Dialog-owned live library. Only this account's active records are rendered. */
internal class OutfitLibrary(private val activity: AppCompatActivity, val view: View, private val owner: String,
    parentScope: CoroutineScope, private val choose: (String)->Unit) {
    private val job=SupervisorJob(parentScope.coroutineContext[Job])
    private val scope=CoroutineScope(parentScope.coroutineContext+job)
    private val photos=PhotoFiles(activity)
    private val search=view.findViewById<TextInputEditText>(R.id.library_search)
    private val sort=view.findViewById<Spinner>(R.id.library_sort)
    private val highRated=view.findViewById<CheckBox>(R.id.library_high_rated)
    private val count=view.findViewById<TextView>(R.id.library_count)
    private val empty=view.findViewById<TextView>(R.id.library_empty)
    private val list=view.findViewById<RecyclerView>(R.id.library_list)
    private val adapter=LibraryAdapter(scope,photos,choose)
    private var data: WardrobeState?=null
    init {
        list.layoutManager=GridLayoutManager(activity,if(activity.resources.configuration.screenWidthDp>=600) 3 else 2)
        list.adapter=adapter
        sort.adapter=ArrayAdapter(activity,android.R.layout.simple_spinner_dropdown_item,listOf(
            R.string.library_name_asc,R.string.library_name_desc,R.string.library_most,R.string.library_fewest,R.string.feedback_highest).map { activity.getString(it) })
        sort.onItemSelectedListener=object: AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?,selected: View?,position: Int,id: Long) { refresh() }
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        search.doAfterTextChanged { refresh() }
        highRated.setOnCheckedChangeListener { _,_ -> refresh() }
    }
    fun render(next: WardrobeState) {
        if(next.owner!=owner) { data=null; adapter.submitList(emptyList()); return }
        data=next; refresh()
    }
    private fun refresh() {
        val current=data ?: return
        val cards=OutfitLibraryRules.cards(owner,current.outfits,current.outfitItems,current.items,search.text?.toString().orEmpty(),
            OutfitLibrarySort.entries.getOrElse(sort.selectedItemPosition) { OutfitLibrarySort.NAME_ASC }, highRated.isChecked)
        val total=current.outfits.count { it.userId==owner && it.deletedAt==null }
        count.text=activity.getString(R.string.library_count,cards.size,total)
        empty.isVisible=cards.isEmpty()
        empty.setText(if(total==0) R.string.library_empty else R.string.library_no_matches)
        adapter.submitList(cards.map { card -> LibraryRow(card,card.pieces.filter { photos.ready(it.userId,it.id,it.photoStoragePath) }.map { it.id }.toSet()) })
    }
    fun close() { job.cancel(); list.adapter=null; data=null }
}

private data class LibraryRow(val card: SavedOutfitCard,val ready: Set<String>)
private class LibraryAdapter(private val scope: CoroutineScope,private val files: PhotoFiles,private val choose:(String)->Unit):
    ListAdapter<LibraryRow,LibraryAdapter.Holder>(object: DiffUtil.ItemCallback<LibraryRow>() {
        override fun areItemsTheSame(a:LibraryRow,b:LibraryRow)=a.card.snapshot.outfit.let { it.id==b.card.snapshot.outfit.id && it.userId==b.card.snapshot.outfit.userId }
        override fun areContentsTheSame(a:LibraryRow,b:LibraryRow)=a==b
    }) {
    class Holder(v:View): RecyclerView.ViewHolder(v) {
        val preview=v.findViewById<OutfitCanvas>(R.id.library_preview)
        val title=v.findViewById<TextView>(R.id.library_title)
        val detail=v.findViewById<TextView>(R.id.library_detail)
        val rating=v.findViewById<TextView>(R.id.library_rating)
        val notes=v.findViewById<TextView>(R.id.library_notes)
        var load:Job?=null
        fun clear() { load?.cancel(); load=null; preview.display(OutfitDraft(),emptyMap(),emptyMap(),null) }
    }
    override fun onCreateViewHolder(parent:ViewGroup,viewType:Int)=Holder(LayoutInflater.from(parent.context).inflate(R.layout.saved_outfit_card,parent,false))
    override fun onViewRecycled(holder:Holder) { holder.clear(); holder.itemView.setOnClickListener(null); super.onViewRecycled(holder) }
    override fun onBindViewHolder(holder:Holder,position:Int) {
        val row=getItem(position); val card=row.card; val items=card.pieces.associateBy { it.id }
        holder.clear()
        holder.title.text=card.draft.title
        holder.detail.text=holder.itemView.resources.getQuantityString(R.plurals.wardrobe_pieces,card.pieces.size,card.pieces.size)
        val outfit=card.snapshot.outfit
        holder.rating.text=outfit.rating?.let { holder.itemView.context.getString(R.string.feedback_stars,it) }
            ?: holder.itemView.context.getString(R.string.feedback_unrated)
        holder.notes.text=outfit.notes.orEmpty()
        holder.notes.isVisible=!outfit.notes.isNullOrBlank()
        holder.preview.isEnabled=false
        holder.preview.display(card.draft,items,emptyMap(),null)
        holder.itemView.contentDescription=holder.itemView.context.getString(R.string.library_card_a11y,card.draft.title,holder.detail.text) + ", " + holder.rating.text
        holder.itemView.setOnClickListener { choose(card.snapshot.outfit.id) }
        holder.load=scope.launch {
            val loaded=withContext(Dispatchers.IO) {
                card.pieces.filter { it.id in row.ready }.mapNotNull { item ->
                    ensureActive()
                    files.thumbnail(item.userId,item.id,item.photoStoragePath)?.let { bitmap ->
                        val longest=maxOf(bitmap.width,bitmap.height)
                        val small=if(longest<=256) bitmap else Bitmap.createScaledBitmap(bitmap,(bitmap.width*256f/longest).toInt().coerceAtLeast(1),(bitmap.height*256f/longest).toInt().coerceAtLeast(1),true)
                        if(small!==bitmap) bitmap.recycle()
                        item.id to small
                    }
                }.toMap()
            }
            if(isActive) holder.preview.display(card.draft,items,loaded,null)
        }
    }
}

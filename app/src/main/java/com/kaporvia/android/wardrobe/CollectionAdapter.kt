package com.kaporvia.android.wardrobe

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.kaporvia.android.R
import com.kaporvia.android.data.CollectionCard
import com.kaporvia.android.data.photo.PhotoFiles
import com.kaporvia.android.data.local.ClothingItemEntity
import kotlinx.coroutines.*

internal data class CollectionTile(val card: CollectionCard, val cover: ClothingItemEntity?)
internal class CollectionAdapter(private val scope: CoroutineScope, private val edit: (CollectionCard) -> Unit) :
    ListAdapter<CollectionTile, CollectionAdapter.Holder>(object : DiffUtil.ItemCallback<CollectionTile>() {
        override fun areItemsTheSame(a: CollectionTile, b: CollectionTile) = a.card.snapshot.collection.let { it.userId to it.id } == b.card.snapshot.collection.let { it.userId to it.id }
        override fun areContentsTheSame(a: CollectionTile, b: CollectionTile) = a == b
    }) {
    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val title: TextView = view.findViewById(R.id.collection_card_title)
        val detail: TextView = view.findViewById(R.id.collection_card_detail)
        val members: TextView = view.findViewById(R.id.collection_card_members)
        val photo: ImageView = view.findViewById(R.id.collection_card_photo)
        val placeholder: View = view.findViewById(R.id.collection_card_placeholder)
        var job: Job? = null
        fun clear() { job?.cancel(); job = null; photo.setImageDrawable(null); photo.isVisible = false; placeholder.isVisible = true }
    }
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(LayoutInflater.from(parent.context).inflate(R.layout.collection_card, parent, false))
    override fun onViewRecycled(holder: Holder) { holder.clear(); super.onViewRecycled(holder) }
    override fun onBindViewHolder(holder: Holder, position: Int) {
        val tile = getItem(position)
        val c = tile.card.snapshot.collection
        val context = holder.itemView.context
        holder.clear()
        holder.title.text = c.title
        val count = context.resources.getQuantityString(R.plurals.wardrobe_pieces, tile.card.items.size, tile.card.items.size)
        holder.detail.text = listOfNotNull(c.seasonLabel, count).joinToString(" · ")
        holder.members.text = tile.card.items.take(3).joinToString(", ") { it.name }
        holder.members.isVisible = tile.card.items.isNotEmpty()
        holder.itemView.contentDescription = context.getString(R.string.collection_edit_a11y, c.title, count)
        holder.itemView.setOnClickListener { edit(tile.card) }
        tile.cover?.let { item -> holder.job = scope.launch {
            val image = withContext(Dispatchers.IO) { PhotoFiles(context).thumbnail(item.userId,item.id,item.photoStoragePath) }
            if (isActive && image != null) { holder.photo.setImageBitmap(image); holder.photo.isVisible = true; holder.placeholder.isVisible = false }
        } }
    }
}

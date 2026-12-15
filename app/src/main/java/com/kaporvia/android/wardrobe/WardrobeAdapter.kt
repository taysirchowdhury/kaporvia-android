package com.kaporvia.android.wardrobe

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.ImageView
import androidx.core.view.isVisible
import com.kaporvia.android.data.photo.PhotoFiles
import kotlinx.coroutines.*
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.kaporvia.android.R
import com.kaporvia.android.data.local.ClothingItemEntity

internal data class WardrobeCard(val item: ClothingItemEntity, val category: String, val photoReady: Boolean = false)
internal class WardrobeAdapter(private val scope: CoroutineScope, private val actionLabel: Int = R.string.wardrobe_edit_item_a11y, private val edit: (ClothingItemEntity) -> Unit) :
    ListAdapter<WardrobeCard, WardrobeAdapter.Holder>(object : DiffUtil.ItemCallback<WardrobeCard>() {
        override fun areItemsTheSame(a: WardrobeCard, b: WardrobeCard) = a.item.id == b.item.id && a.item.userId == b.item.userId
        override fun areContentsTheSame(a: WardrobeCard, b: WardrobeCard) = a == b
    }) {
    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val name: TextView = view.findViewById(R.id.item_card_name)
        val details: TextView = view.findViewById(R.id.item_card_details)
        val photo: ImageView = view.findViewById(R.id.item_photo)
        val placeholder: View = view.findViewById(R.id.item_placeholder)
        val hint: TextView = view.findViewById(R.id.item_photo_hint)
        var load: Job? = null
        fun clearPhoto() { load?.cancel(); load = null; photo.setImageDrawable(null); photo.isVisible = false; placeholder.isVisible = true; hint.isVisible = true }
    }
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(LayoutInflater.from(parent.context).inflate(R.layout.wardrobe_item_card, parent, false))
    override fun onViewRecycled(holder: Holder) { holder.clearPhoto(); super.onViewRecycled(holder) }
    override fun onBindViewHolder(holder: Holder, position: Int) {
        val card = getItem(position)
        holder.clearPhoto()
        holder.hint.setText(if (card.item.photoStoragePath == null) R.string.wardrobe_no_photo else R.string.wardrobe_photo_unavailable)
        if (card.photoReady) holder.load = scope.launch {
            val image = withContext(Dispatchers.IO) { PhotoFiles(holder.itemView.context).thumbnail(card.item.userId,card.item.id,card.item.photoStoragePath) }
            if (isActive && image != null) {
                holder.photo.setImageBitmap(image); holder.photo.isVisible = true
                holder.placeholder.isVisible = false; holder.hint.isVisible = false
            }
        }
        holder.name.text = card.item.name
        holder.details.text = listOfNotNull(card.category, card.item.primaryColor).joinToString(" · ")
        holder.itemView.contentDescription = holder.itemView.context.getString(actionLabel, card.item.name)
        holder.itemView.setOnClickListener { edit(card.item) }
    }
}

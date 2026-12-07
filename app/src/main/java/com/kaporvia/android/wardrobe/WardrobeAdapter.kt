package com.kaporvia.android.wardrobe

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.kaporvia.android.R
import com.kaporvia.android.data.local.ClothingItemEntity

internal data class WardrobeCard(val item: ClothingItemEntity, val category: String)
internal class WardrobeAdapter(private val edit: (ClothingItemEntity) -> Unit) :
    ListAdapter<WardrobeCard, WardrobeAdapter.Holder>(object : DiffUtil.ItemCallback<WardrobeCard>() {
        override fun areItemsTheSame(a: WardrobeCard, b: WardrobeCard) = a.item.id == b.item.id && a.item.userId == b.item.userId
        override fun areContentsTheSame(a: WardrobeCard, b: WardrobeCard) = a == b
    }) {
    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val name: TextView = view.findViewById(R.id.item_card_name)
        val details: TextView = view.findViewById(R.id.item_card_details)
    }
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(LayoutInflater.from(parent.context).inflate(R.layout.wardrobe_item_card, parent, false))
    override fun onBindViewHolder(holder: Holder, position: Int) {
        val card = getItem(position)
        holder.name.text = card.item.name
        holder.details.text = listOfNotNull(card.category, card.item.primaryColor).joinToString(" · ")
        holder.itemView.contentDescription = holder.itemView.context.getString(R.string.wardrobe_edit_item_a11y, card.item.name)
        holder.itemView.setOnClickListener { edit(card.item) }
    }
}

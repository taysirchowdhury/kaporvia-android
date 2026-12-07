package com.kaporvia.android.data

import com.kaporvia.android.data.local.*
import java.util.Locale
import kotlin.math.abs

internal data class RecommendationFilter(val occasion: String? = null, val collectionId: String? = null)
internal data class Recommendation(val pieces: List<ClothingItemEntity>, val harmony: Int) {
    fun draft(title: String): OutfitDraft = OutfitRules.normalize(OutfitDraft(title, pieces.mapIndexed { index, item ->
        OutfitPlacement(item.id, 0.5, listOf(0.22, 0.53, 0.83)[index], scale = 0.85, layer = index)
    }))
}
internal data class RecommendationResult(val suggestions: List<Recommendation>, val missingSlots: List<String>)

/** Local deterministic heuristic, not a fit prediction or machine-learning model. */
internal object RecommendationRules {
    private val required = listOf("top", "bottom", "footwear")
    private const val PER_SLOT_LIMIT = 16
    private const val RESULT_LIMIT = 6
    private fun key(value: String?) = value?.trim()?.lowercase(Locale.ROOT).orEmpty()
    fun occasions(owner: String, items: List<ClothingItemEntity>): List<String> = items
        .filter { it.userId == owner && it.deletedAt == null }.mapNotNull { it.occasion?.trim()?.takeIf(String::isNotEmpty) }
        .sortedWith(compareBy<String> { key(it) }.thenBy { it }).distinctBy { key(it) }
    private fun rgb(item: ClothingItemEntity): List<Int>? {
        val hex = item.colorHex ?: return null
        if (!Regex("#[0-9a-fA-F]{6}").matches(hex)) return null
        return (1..5 step 2).map { hex.substring(it,it+2).toInt(16) }
    }
    private fun neutral(item: ClothingItemEntity): Boolean {
        if (key(item.primaryColor) in setOf("black","white","gray","grey","beige","cream","brown","navy","ivory")) return true
        val rgb = rgb(item) ?: return false
        return rgb.max() - rgb.min() <= 32
    }
    private fun pair(a: ClothingItemEntity, b: ClothingItemEntity): Int {
        if (neutral(a) || neutral(b)) return 2
        val ca=rgb(a); val cb=rgb(b)
        if (ca != null && cb != null) return if (ca.zip(cb).sumOf { abs(it.first-it.second) } <= 120) 2 else 0
        return if (key(a.primaryColor).isNotEmpty() && key(a.primaryColor)==key(b.primaryColor)) 2 else 0
    }
    fun generate(owner: String, items: List<ClothingItemEntity>, categories: List<ClothingCategoryEntity>,
        collections: List<CollectionEntity>, links: List<CollectionItemEntity>, filter: RecommendationFilter = RecommendationFilter()): RecommendationResult {
        val categorySlots = categories.filter { it.userId == owner && it.deletedAt == null }.associate { it.id to it.slotKind }
        val allowed = filter.collectionId?.let { id ->
            if (collections.none { it.userId == owner && it.id == id && it.deletedAt == null }) emptySet()
            else links.filter { it.userId == owner && it.collectionId == id && it.deletedAt == null }.map { it.clothingItemId }.toSet()
        }
        val eligible = items.filter { it.userId == owner && it.deletedAt == null &&
            (allowed == null || it.id in allowed) && (filter.occasion == null || key(it.occasion)==key(filter.occasion)) }
            .distinctBy { it.id }
        val groups = required.map { slot -> eligible.filter { categorySlots[it.categoryId]==slot }
            .sortedWith(compareByDescending<ClothingItemEntity> { neutral(it) }.thenBy { key(it.name) }.thenBy { it.id }).take(PER_SLOT_LIMIT) }
        val missing = required.filterIndexed { i,_ -> groups[i].isEmpty() }
        if (missing.isNotEmpty()) return RecommendationResult(emptyList(),missing)
        val ranked = ArrayList<Recommendation>()
        for (a in groups[0]) for (b in groups[1]) for (c in groups[2]) {
            if (setOf(a.id,b.id,c.id).size != 3) continue
            ranked.add(Recommendation(listOf(a,b,c),pair(a,b)+pair(a,c)+pair(b,c)))
        }
        val ordered = ranked.sortedWith(compareByDescending<Recommendation> { it.harmony }.thenBy { it.pieces.joinToString("/") { p -> p.id } })
        // Prefer alternatives using different pieces, then fill the remaining slots by score.
        val diverse = mutableListOf<Recommendation>()
        for (candidate in ordered) {
            if (diverse.all { prior -> prior.pieces.map { it.id }.intersect(candidate.pieces.map { it.id }.toSet()).size <= 1 }) diverse.add(candidate)
            if (diverse.size == RESULT_LIMIT) break
        }
        for (candidate in ordered) {
            if (diverse.size == RESULT_LIMIT) break
            if (candidate !in diverse) diverse.add(candidate)
        }
        return RecommendationResult(diverse,emptyList())
    }
}

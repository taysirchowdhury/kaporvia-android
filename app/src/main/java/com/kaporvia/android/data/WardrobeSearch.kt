package com.kaporvia.android.data

import com.kaporvia.android.data.local.ClothingCategoryEntity
import com.kaporvia.android.data.local.ClothingItemEntity
import java.util.Locale

internal enum class WardrobeSort { NAME_ASC, NAME_DESC, CATEGORY }
internal data class WardrobeFilter(val query: String = "", val categoryId: String? = null,
    val color: String? = null, val occasion: String? = null, val sort: WardrobeSort = WardrobeSort.NAME_ASC) {
    val active: Boolean get() = query.isNotBlank() || categoryId != null || color != null || occasion != null
}
internal object WardrobeSearch {
    fun key(value: String?) = value.orEmpty().trim().lowercase(Locale.ROOT)
    fun options(values: List<String?>): List<String> = values.mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) }
        .distinctBy(::key).sortedBy(::key)
    fun select(items: List<ClothingItemEntity>, categories: List<ClothingCategoryEntity>, filter: WardrobeFilter): List<ClothingItemEntity> {
        val names = categories.filter { it.deletedAt == null }.associate { it.id to it.name }
        val tokens = key(filter.query).split(Regex("\\s+")).filter { it.isNotEmpty() }
        val matching = items.filter { item ->
            item.deletedAt == null && (filter.categoryId == null || item.categoryId == filter.categoryId) &&
                (filter.color == null || key(item.primaryColor) == key(filter.color)) &&
                (filter.occasion == null || key(item.occasion) == key(filter.occasion)) &&
                tokens.all { token -> listOf(item.name, names[item.categoryId], item.brand, item.primaryColor, item.occasion).any { key(it).contains(token) } }
        }
        val asc = compareBy<ClothingItemEntity> { key(it.name) }.thenBy { it.id }
        return matching.sortedWith(when (filter.sort) {
            WardrobeSort.NAME_ASC -> asc
            WardrobeSort.NAME_DESC -> compareByDescending<ClothingItemEntity> { key(it.name) }.thenBy { it.id }
            WardrobeSort.CATEGORY -> compareBy<ClothingItemEntity> { key(names[it.categoryId]) }.then(asc)
        })
    }
}

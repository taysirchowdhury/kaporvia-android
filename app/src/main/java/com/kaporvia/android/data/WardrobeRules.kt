package com.kaporvia.android.data

import java.util.Locale
import java.util.UUID

internal enum class WardrobeIssue { INVALID_NAME, INVALID_FIELD, INVALID_COLOR, INVALID_SLOT, INVALID_ID, DUPLICATE_CATEGORY, CATEGORY_MISSING, CATEGORY_IN_USE, ITEM_MISSING, STALE_ITEM, STALE_CATEGORY, DUPLICATE_COLLECTION, COLLECTION_MISSING, STALE_COLLECTION, INVALID_OUTFIT, OUTFIT_MISSING, STALE_OUTFIT, PLAN_MISSING, STALE_PLAN, PLAN_DATE_USED, INVALID_TRIP_DATE, PACKING_MISSING, PACKING_STALE }
internal class WardrobeFailure(val issue: WardrobeIssue) : IllegalArgumentException(issue.name)

internal data class ClothingDraft(
    val categoryId: String,
    val name: String,
    val primaryColor: String? = null,
    val colorHex: String? = null,
    val occasion: String? = null,
    val brand: String? = null,
    val notes: String? = null
)

internal object WardrobeRules {
    val slots = setOf("top", "bottom", "footwear", "outerwear", "accessory", "other")
    fun id(value: String): String {
        val canonical = runCatching { UUID.fromString(value).toString() }.getOrNull()
        if (canonical == null || canonical != value) throw WardrobeFailure(WardrobeIssue.INVALID_ID)
        return canonical
    }
    fun name(value: String, max: Int): String = value.trim().also {
        if (it.isEmpty() || it.codePointCount(0, it.length) > max || '\u0000' in it)
            throw WardrobeFailure(WardrobeIssue.INVALID_NAME)
    }
    fun slot(value: String): String = value.also {
        if (it !in slots) throw WardrobeFailure(WardrobeIssue.INVALID_SLOT)
    }
    internal fun optional(value: String?, max: Int? = null): String? = value?.trim()?.takeIf { it.isNotEmpty() }?.also {
        if ('\u0000' in it || (max != null && it.codePointCount(0, it.length) > max))
            throw WardrobeFailure(WardrobeIssue.INVALID_FIELD)
    }
    private fun hex(value: String?): String? = value?.trim()?.takeIf { it.isNotEmpty() }?.also {
        if (!Regex("#[0-9a-fA-F]{6}").matches(it)) throw WardrobeFailure(WardrobeIssue.INVALID_COLOR)
    }?.uppercase(Locale.ROOT)
    fun clothing(draft: ClothingDraft) = draft.copy(
        categoryId = id(draft.categoryId), name = name(draft.name, 120),
        primaryColor = optional(draft.primaryColor, 40), colorHex = hex(draft.colorHex),
        occasion = optional(draft.occasion, 40), brand = optional(draft.brand, 80),
        notes = optional(draft.notes)
    )
}

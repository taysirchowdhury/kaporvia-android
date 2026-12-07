package com.kaporvia.android.data

import com.kaporvia.android.data.local.OutfitEntity

internal data class OutfitFeedback(val rating: Int? = null, val notes: String? = null)
internal object OutfitFeedbackRules {
    const val MAX_NOTES = 1000
    fun normalize(value: OutfitFeedback): OutfitFeedback {
        if (value.rating != null && value.rating !in 1..5) throw WardrobeFailure(WardrobeIssue.INVALID_FIELD)
        return value.copy(notes=WardrobeRules.optional(value.notes,MAX_NOTES))
    }
    fun same(current: OutfitEntity, expected: OutfitEntity): Boolean =
        current.userId==expected.userId && current.id==expected.id && current.rating==expected.rating && current.notes==expected.notes
    // A composition update cannot overwrite feedback. It still rejects stale composition metadata and links.
    fun sameComposition(current: OutfitEntity, expected: OutfitEntity): Boolean =
        OutfitRules.sameContent(current.copy(rating=expected.rating,notes=expected.notes),expected)
}

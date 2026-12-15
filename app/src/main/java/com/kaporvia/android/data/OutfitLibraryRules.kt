package com.kaporvia.android.data

import com.kaporvia.android.data.local.*
import java.util.Locale

internal enum class OutfitLibrarySort { NAME_ASC, NAME_DESC, MOST_PIECES, FEWEST_PIECES, HIGHEST_RATING }
internal data class SavedOutfitCard(val snapshot: OutfitSnapshot,val draft: OutfitDraft,val pieces: List<ClothingItemEntity>)

internal object OutfitLibraryRules {
    fun cards(owner: String,outfits: List<OutfitEntity>,links: List<OutfitItemEntity>,items: List<ClothingItemEntity>,
              query: String = "",sort: OutfitLibrarySort = OutfitLibrarySort.NAME_ASC, highRatedOnly: Boolean = false): List<SavedOutfitCard> {
        val active=items.filter { it.userId==owner && it.deletedAt==null }.associateBy { it.id }
        val tokens=query.trim().lowercase(Locale.ROOT).split(Regex("\\s+")).filter { it.isNotBlank() }
        val cards=OutfitRules.snapshots(owner,outfits,links).map { snapshot ->
            val draft=OutfitRules.open(snapshot,active.values.toList())
            SavedOutfitCard(snapshot,draft,draft.placements.mapNotNull { active[it.itemId] })
        }.filter { card ->
            val searchable=(listOf(card.draft.title,card.snapshot.outfit.notes.orEmpty())+card.pieces.map { it.name }).joinToString(" ").lowercase(Locale.ROOT)
            tokens.all { it in searchable } && (!highRatedOnly || (card.snapshot.outfit.rating ?: 0)>=4)
        }
        val name=compareBy<SavedOutfitCard> { it.draft.title.lowercase(Locale.ROOT) }.thenBy { it.snapshot.outfit.id }
        return cards.sortedWith(when(sort) {
            OutfitLibrarySort.NAME_ASC -> name
            OutfitLibrarySort.NAME_DESC -> compareByDescending<SavedOutfitCard> { it.draft.title.lowercase(Locale.ROOT) }.thenBy { it.snapshot.outfit.id }
            OutfitLibrarySort.MOST_PIECES -> compareByDescending<SavedOutfitCard> { it.pieces.size }.then(name)
            OutfitLibrarySort.FEWEST_PIECES -> compareBy<SavedOutfitCard> { it.pieces.size }.then(name)
            OutfitLibrarySort.HIGHEST_RATING -> compareByDescending<SavedOutfitCard> { it.snapshot.outfit.rating ?: 0 }.then(name)
        })
    }
    // Copy the composition, not record IDs, sync metadata, or ratings. The editor saves explicitly.
    fun duplicate(card: SavedOutfitCard,suffix: String): OutfitDraft {
        val ending=" $suffix"
        val title=card.draft.title
        val max=(120-ending.codePointCount(0,ending.length)).coerceAtLeast(0)
        val end=title.offsetByCodePoints(0,minOf(max,title.codePointCount(0,title.length)))
        return card.draft.copy(title=title.substring(0,end).trimEnd()+ending)
    }
}

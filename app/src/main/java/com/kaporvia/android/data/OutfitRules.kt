package com.kaporvia.android.data

import com.kaporvia.android.data.local.*
import java.math.BigDecimal
import java.math.RoundingMode

/** Coordinates are normalized centers; dimensions scale relative to the shorter canvas side. */
internal data class OutfitPlacement(val itemId: String, val x: Double, val y: Double,
    val scale: Double = 1.0, val rotation: Double = 0.0, val layer: Int = 0)
internal data class OutfitDraft(val title: String = "", val placements: List<OutfitPlacement> = emptyList())
internal data class OutfitSnapshot(val outfit: OutfitEntity, val links: List<OutfitItemEntity>)
internal data class StudioState(val draft: OutfitDraft = OutfitDraft(), val expected: OutfitSnapshot? = null,
    val selected: String? = null, val history: StudioHistory = StudioHistory())

internal object OutfitRules {
    const val MAX_PIECES = 20
    // Match numeric scale in PostgreSQL; normalize negative zero as well.
    fun decimal(value: Double, places: Int): Double {
        if (!value.isFinite()) throw WardrobeFailure(WardrobeIssue.INVALID_FIELD)
        return BigDecimal.valueOf(value).setScale(places, RoundingMode.HALF_UP).toDouble()
    }
    fun normalize(draft: OutfitDraft): OutfitDraft {
        val title = WardrobeRules.name(draft.title,120)
        val pieces = draft.placements
        if (pieces.isEmpty() || pieces.size > MAX_PIECES || pieces.map { it.itemId }.distinct().size != pieces.size ||
            pieces.map { it.layer }.distinct().size != pieces.size || pieces.any { it.layer < 0 })
            throw WardrobeFailure(WardrobeIssue.INVALID_OUTFIT)
        return OutfitDraft(title,pieces.sortedBy { it.layer }.mapIndexed { index,p ->
            WardrobeRules.id(p.itemId)
            if (p.x !in 0.0..1.0 || p.y !in 0.0..1.0 || p.scale !in 0.1..5.0 || p.rotation !in -180.0..180.0)
                throw WardrobeFailure(WardrobeIssue.INVALID_OUTFIT)
            p.copy(x=decimal(p.x,6),y=decimal(p.y,6),scale=decimal(p.scale,4),rotation=decimal(p.rotation,2),layer=index)
        })
    }
    fun add(draft: OutfitDraft, id: String): OutfitDraft {
        WardrobeRules.id(id)
        if (draft.placements.any { it.itemId == id } || draft.placements.size >= MAX_PIECES) return draft
        val n = draft.placements.size
        val p = OutfitPlacement(id,0.24 + (n % 3)*0.26,0.23 + (n % 4)*0.18,layer=(draft.placements.maxOfOrNull { it.layer } ?: -1)+1)
        return draft.copy(placements=draft.placements+p)
    }
    fun transform(draft: OutfitDraft,id: String, dx: Double=0.0,dy: Double=0.0, scaleFactor: Double=1.0, angle: Double=0.0): OutfitDraft =
        draft.copy(placements=draft.placements.map { p -> if (p.itemId != id) p else p.copy(
            x=(p.x+dx).coerceIn(0.0,1.0),y=(p.y+dy).coerceIn(0.0,1.0),
            scale=(p.scale*scaleFactor).coerceIn(0.1,5.0),rotation=((p.rotation+angle+180.0)%360.0+360.0)%360.0-180.0) })
    fun layer(draft: OutfitDraft,id: String,direction: Int): OutfitDraft {
        val ordered=draft.placements.sortedBy { it.layer }.toMutableList()
        val index=ordered.indexOfFirst { it.itemId==id }
        val target=index+direction
        if (index < 0 || target !in ordered.indices) return draft
        val p=ordered.removeAt(index); ordered.add(target,p)
        return draft.copy(placements=ordered.mapIndexed { i,v -> v.copy(layer=i) })
    }
    fun snapshots(owner: String,outfits: List<OutfitEntity>,links: List<OutfitItemEntity>): List<OutfitSnapshot> {
        val byOutfit=links.filter { it.userId==owner && it.deletedAt==null }.groupBy { it.outfitId }
        return outfits.filter { it.userId==owner && it.deletedAt==null }.map { OutfitSnapshot(it,byOutfit[it.id].orEmpty()) }
    }
    fun open(snapshot: OutfitSnapshot, items: List<ClothingItemEntity>): OutfitDraft {
        val active=items.filter { it.userId==snapshot.outfit.userId && it.deletedAt==null }.map { it.id }.toSet()
        val links=snapshot.links.filter { it.userId==snapshot.outfit.userId && it.outfitId==snapshot.outfit.id && it.deletedAt==null && it.clothingItemId in active }
            .sortedWith(compareBy<OutfitItemEntity> { it.canvasLayer ?: it.slotPosition }.thenBy { it.id })
        return OutfitDraft(snapshot.outfit.title,links.distinctBy { it.clothingItemId }.mapIndexed { index,l ->
            OutfitPlacement(l.clothingItemId,l.canvasX ?: 0.5,l.canvasY ?: 0.5,l.canvasScale ?: 1.0,l.canvasRotation ?: 0.0,index)
        })
    }
    fun sameContent(current: OutfitEntity,expected: OutfitEntity) = current.copy(serverRevision=expected.serverRevision,
        serverCreatedAt=expected.serverCreatedAt,serverUpdatedAt=expected.serverUpdatedAt)==expected
    fun sameLinks(current: List<OutfitItemEntity>,expected: List<OutfitItemEntity>): Boolean {
        fun clean(l: OutfitItemEntity)=l.copy(serverRevision=null,serverCreatedAt=null,serverUpdatedAt=null)
        return current.map(::clean).toSet()==expected.map(::clean).toSet() && current.size==expected.size
    }
}

package com.kaporvia.android.data

import kotlin.math.*

/** Local draft history only. Saved records, owner and optimistic revision are never replayed. */
internal data class StudioFrame(val placements: List<OutfitPlacement>, val selected: String?)
internal data class StudioHistory(val undo: List<StudioFrame> = emptyList(), val redo: List<StudioFrame> = emptyList())
internal object StudioEdits {
    private const val LIMIT = 50
    private fun frame(s: StudioState) = StudioFrame(s.draft.placements, s.selected)
    fun record(before: StudioState, after: StudioState): StudioState {
        if (before.draft.placements == after.draft.placements) return after
        return after.copy(history = StudioHistory((before.history.undo + frame(before)).takeLast(LIMIT)))
    }
    fun undo(s: StudioState): StudioState {
        val f = s.history.undo.lastOrNull() ?: return s
        return s.copy(draft = s.draft.copy(placements = f.placements), selected = f.selected,
            history = StudioHistory(s.history.undo.dropLast(1), (s.history.redo + frame(s)).takeLast(LIMIT)))
    }
    fun redo(s: StudioState): StudioState {
        val f = s.history.redo.lastOrNull() ?: return s
        return s.copy(draft = s.draft.copy(placements = f.placements), selected = f.selected,
            history = StudioHistory((s.history.undo + frame(s)).takeLast(LIMIT), s.history.redo.dropLast(1)))
    }
}
internal data class CanvasPoint(val x: Double, val y: Double) {
    operator fun minus(b: CanvasPoint) = CanvasPoint(x-b.x,y-b.y)
    fun distance(b: CanvasPoint) = hypot(x-b.x,y-b.y)
}
internal data class FingerPair(val a: CanvasPoint, val b: CanvasPoint) {
    val center get() = CanvasPoint((a.x+b.x)/2,(a.y+b.y)/2)
    val span get() = a.distance(b)
    val angle get() = atan2(b.y-a.y,b.x-a.x)
}
/** Coordinates are normalized to the same square as OutfitRules. */
internal object StudioGestures {
    fun pair(draft: OutfitDraft, id: String, old: FingerPair, next: FingerPair): OutfitDraft {
        if (old.span < 0.015 || next.span < 0.015) return draft
        val p = draft.placements.firstOrNull { it.itemId == id } ?: return draft
        val scale = (p.scale * next.span / old.span).coerceIn(0.1,5.0) / p.scale
        val delta = next.angle-old.angle
        val offset = CanvasPoint(p.x-old.center.x,p.y-old.center.y)
        val x = next.center.x + scale*(offset.x*cos(delta)-offset.y*sin(delta))
        val y = next.center.y + scale*(offset.x*sin(delta)+offset.y*cos(delta))
        return OutfitRules.transform(draft,id,x-p.x,y-p.y,scale,Math.toDegrees(delta))
    }
    fun handle(draft: OutfitDraft, id: String, old: CanvasPoint, next: CanvasPoint): OutfitDraft {
        val p = draft.placements.firstOrNull { it.itemId == id } ?: return draft
        val center = CanvasPoint(p.x,p.y)
        val distance = old.distance(center)
        if (distance < 0.01) return draft
        return OutfitRules.transform(draft,id,scaleFactor=next.distance(center)/distance)
    }
}

package com.kaporvia.android

import com.kaporvia.android.data.*
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class StudioGesturesTest {
    private val id=UUID.randomUUID().toString()
    private val start=StudioState(OutfitDraft("Look",listOf(OutfitPlacement(id,0.5,0.5))),selected=id)
    private fun pair(ax:Double,ay:Double,bx:Double,by:Double)=FingerPair(CanvasPoint(ax,ay),CanvasPoint(bx,by))
    @Test fun pinchAndTwistAroundMidpoint() {
        val draft=StudioGestures.pair(start.draft,id,pair(0.4,0.5,0.6,0.5),pair(0.6,0.3,0.6,0.7))
        val p=draft.placements.single()
        assertEquals(2.0,p.scale,1e-9); assertEquals(90.0,p.rotation,1e-9)
        assertEquals(0.6,p.x,1e-9); assertEquals(0.5,p.y,1e-9)
    }
    @Test fun offCenterGestureTransformsAroundFingers() {
        val d=start.draft.copy(placements=listOf(start.draft.placements.single().copy(x=0.6,y=0.4)))
        val p=StudioGestures.pair(d,id,pair(0.3,0.4,0.5,0.4),pair(0.4,0.3,0.4,0.5)).placements.single()
        assertEquals(0.4,p.x,1e-9); assertEquals(0.6,p.y,1e-9)
        assertEquals(90.0,p.rotation,1e-9)
    }
    @Test fun closeFingersIgnoredAndScaleClamped() {
        assertEquals(start.draft,StudioGestures.pair(start.draft,id,pair(0.5,0.5,0.501,0.5),pair(0.2,0.5,0.8,0.5)))
        val draft=StudioGestures.pair(start.draft,id,pair(0.49,0.5,0.51,0.5),pair(0.0,0.5,1.0,0.5))
        assertEquals(5.0,draft.placements.single().scale,1e-9)
        assertEquals(0.1,StudioGestures.handle(start.draft,id,CanvasPoint(0.8,0.5),CanvasPoint(0.5,0.5)).placements.single().scale,1e-9)
    }
    @Test fun cornerResizeKeepsCenterAndAngle() {
        val p=StudioGestures.handle(start.draft,id,CanvasPoint(0.6,0.6),CanvasPoint(0.7,0.7)).placements.single()
        assertEquals(2.0,p.scale,1e-9); assertEquals(0.5,p.x,1e-9); assertEquals(0.5,p.y,1e-9); assertEquals(0.0,p.rotation,1e-9)
    }
    @Test fun historyGroupsContinuousGestureAndPreservesTitle() {
        val first=StudioEdits.record(start,start.copy(draft=OutfitRules.transform(start.draft,id,dx=0.1)))
        val end=first.copy(draft=OutfitRules.transform(first.draft,id,dx=0.1,angle=25.0).copy(title="Renamed"))
        val undone=StudioEdits.undo(end)
        assertEquals(start.draft.placements,undone.draft.placements); assertEquals("Renamed",undone.draft.title)
        assertEquals(end.draft,StudioEdits.redo(undone).draft)
        val newEdit=StudioEdits.record(undone,undone.copy(draft=OutfitRules.transform(undone.draft,id,dy=0.1)))
        assertTrue(newEdit.history.redo.isEmpty())
    }
    @Test fun undoAddRemoveClearAndBoundHistory() {
        val cleared=StudioEdits.record(start,start.copy(draft=start.draft.copy(placements=emptyList()),selected=null))
        assertEquals(start.draft,StudioEdits.undo(cleared).draft)
        val other=UUID.randomUUID().toString()
        val added=StudioEdits.record(start,start.copy(draft=OutfitRules.add(start.draft,other),selected=other))
        assertEquals(start.draft,StudioEdits.undo(added).draft)
        var state=start
        repeat(60) { state=StudioEdits.record(state,state.copy(draft=OutfitRules.transform(state.draft,id,angle=1.0))) }
        assertEquals(50,state.history.undo.size)
        assertEquals(state,StudioEdits.record(state,state))
    }
}

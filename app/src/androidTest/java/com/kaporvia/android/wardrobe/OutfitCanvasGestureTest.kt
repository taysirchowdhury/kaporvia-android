package com.kaporvia.android.wardrobe

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.kaporvia.android.data.*
import com.kaporvia.android.data.local.ClothingItemEntity
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class OutfitCanvasGestureTest {
    private class Fixture {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val id=UUID.randomUUID().toString()
        val garment=ClothingItemEntity(UUID.randomUUID().toString(),id,UUID.randomUUID().toString(),"QA Shirt")
        val view=OutfitCanvas(context)
        var draft=OutfitDraft("QA",listOf(OutfitPlacement(id,0.5,0.5)))
        var starts=0; var ends=0; var size=0
        val time=SystemClock.uptimeMillis()
        var eventTime=time
        init {
            size=600.coerceAtMost(context.resources.displayMetrics.widthPixels)
            val spec=View.MeasureSpec.makeMeasureSpec(size,View.MeasureSpec.EXACTLY)
            view.measure(spec,spec); view.layout(0,0,size,size)
            view.gestureStart={ starts++ }; view.gestureEnd={ ends++ }
            view.move={ item,dx,dy -> draft=OutfitRules.transform(draft,item,dx,dy); render() }
            view.pinch={ item,old,next -> draft=StudioGestures.pair(draft,item,old,next); render() }
            view.resizeHandle={ item,old,next -> draft=StudioGestures.handle(draft,item,old,next); render() }
            render()
        }
        fun render()=view.display(draft,mapOf(id to garment),emptyMap(),id)
        fun event(action:Int,vararg points:Triple<Int,Double,Double>) {
            val properties=Array(points.size) { i -> MotionEvent.PointerProperties().apply { id=points[i].first; toolType=MotionEvent.TOOL_TYPE_FINGER } }
            val coords=Array(points.size) { i -> MotionEvent.PointerCoords().apply { x=(points[i].second*this@Fixture.size).toFloat(); y=(points[i].third*this@Fixture.size).toFloat(); pressure=1f; this.size=1f } }
            val e=MotionEvent.obtain(time,++eventTime,action,points.size,properties,coords,0,0,1f,1f,0,0,InputDevice.SOURCE_TOUCHSCREEN,0)
            try { assertTrue(view.onTouchEvent(e)) } finally { e.recycle() }
        }
        fun p()=draft.placements.single()
    }
    @Test fun pinchTwistAndPointerHandoffDoNotJump() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val f=Fixture()
            val a=Triple(7,0.45,0.5); val b=Triple(11,0.55,0.5)
            f.event(MotionEvent.ACTION_DOWN,a)
            f.event(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),a,b)
            val c=Triple(7,0.5,0.4); val d=Triple(11,0.5,0.6)
            f.event(MotionEvent.ACTION_MOVE,c,d)
            assertEquals(2.0,f.p().scale,0.001); assertEquals(90.0,f.p().rotation,0.01)
            val before=f.p()
            f.event(MotionEvent.ACTION_POINTER_UP,c,d) // first pointer leaves; second continues
            f.event(MotionEvent.ACTION_MOVE,d)
            assertEquals(before,f.p())
            f.event(MotionEvent.ACTION_MOVE,Triple(11,0.6,0.6))
            assertEquals(0.6,f.p().x,0.001)
            f.event(MotionEvent.ACTION_UP,Triple(11,0.6,0.6))
            assertEquals(1,f.starts); assertEquals(1,f.ends)
        }
    }
    @Test fun cornerResizeAndCancelFinishGesture() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val f=Fixture()
            // Placeholder bounds: longest side=.34; aspect=.78, centered at .5.
            val x=0.5+0.17*0.78; val y=0.67
            f.event(MotionEvent.ACTION_DOWN,Triple(3,x,y))
            f.event(MotionEvent.ACTION_MOVE,Triple(3,0.5+(x-0.5)*1.5,0.5+(y-0.5)*1.5))
            assertEquals(1.5,f.p().scale,0.001); assertEquals(0.5,f.p().x,0.001)
            f.event(MotionEvent.ACTION_CANCEL,Triple(3,x,y))
            assertEquals(1,f.ends)
            f.event(MotionEvent.ACTION_DOWN,Triple(8,0.5,0.5))
            f.event(MotionEvent.ACTION_MOVE,Triple(8,0.4,0.5))
            assertEquals(0.4,f.p().x,0.001)
            f.event(MotionEvent.ACTION_UP,Triple(8,0.4,0.5))
            assertEquals(2,f.starts); assertEquals(2,f.ends)
        }
    }
}

package com.kaporvia.android.wardrobe

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.core.content.ContextCompat
import com.kaporvia.android.R
import com.kaporvia.android.data.OutfitDraft
import com.kaporvia.android.data.OutfitPlacement
import com.kaporvia.android.data.CanvasPoint
import com.kaporvia.android.data.FingerPair
import com.kaporvia.android.data.local.ClothingItemEntity
import kotlin.math.*

/** Square, resolution-independent collage. The controller supplies bounded cached thumbnails. */
class OutfitCanvas @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context,attrs) {
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val outlinePath=Path()
    private val emptyIconPath=Path()
    private val outlineRect=RectF()
    private val surface=ContextCompat.getColor(context,R.color.surface)
    private val ink=ContextCompat.getColor(context,R.color.ink)
    private val accent=ContextCompat.getColor(context,R.color.accent)
    private val line=ContextCompat.getColor(context,R.color.line)
    private val muted=ContextCompat.getColor(context,R.color.muted)
    private var placements: List<OutfitPlacement> = emptyList()
    private var garments: Map<String,ClothingItemEntity> = emptyMap()
    private var images: Map<String,Bitmap> = emptyMap()
    private var selected: String? = null
    private var dragId: String? = null
    private var first = -1
    private var second = -1
    private var previous: CanvasPoint? = null
    private var previousPair: FingerPair? = null
    private var handleMode = false
    private var moved = false
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val density = resources.displayMetrics.density
    internal var select: ((String?) -> Unit)? = null
    internal var gestureStart: (() -> Unit)? = null
    internal var gestureEnd: (() -> Unit)? = null
    internal var move: ((String,Double,Double) -> Unit)? = null
    internal var pinch: ((String,FingerPair,FingerPair) -> Unit)? = null
    internal var resizeHandle: ((String,CanvasPoint,CanvasPoint) -> Unit)? = null
    internal fun display(draft: OutfitDraft, items: Map<String,ClothingItemEntity>, photos: Map<String,Bitmap>, selection: String?) {
        placements=draft.placements.sortedBy { it.layer }
        garments=items; images=photos; selected=selection
        invalidate()
    }
    override fun onMeasure(widthMeasureSpec: Int,heightMeasureSpec: Int) {
        val w=MeasureSpec.getSize(widthMeasureSpec)
        val preferred = min(w,(resources.configuration.screenHeightDp*density*0.78f).toInt().coerceAtLeast(1))
        val h=resolveSize(preferred,heightMeasureSpec)
        setMeasuredDimension(w,h)
    }
    private fun side()=min(width,height).coerceAtLeast(1).toFloat()
    private fun left()=(width-side())/2f
    private fun top()=(height-side())/2f
    private fun bounds(p: OutfitPlacement): RectF {
        val bitmap=images[p.itemId]
        val longest=side()*0.34f*p.scale.toFloat()
        val ratio=if (bitmap==null) 0.78f else bitmap.width.toFloat()/bitmap.height.coerceAtLeast(1)
        val w=if (ratio>=1f) longest else longest*ratio
        val h=if (ratio>=1f) longest/ratio else longest
        return RectF(-w/2f,-h/2f,w/2f,h/2f)
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val side=side(); val left=left(); val top=top()
        val radius=min(12f*density,side/2f)
        outlineRect.set(left,top,left+side,top+side)
        outlinePath.reset()
        outlinePath.addRoundRect(outlineRect,radius,radius,Path.Direction.CW)
        canvas.save()
        canvas.clipPath(outlinePath)
        paint.style=Paint.Style.FILL; paint.color=surface
        canvas.drawRect(outlineRect,paint)
        paint.color=line; paint.alpha=76; paint.strokeWidth=density.coerceAtLeast(1f); paint.style=Paint.Style.STROKE
        for (i in 1..3) {
            val offset=side*i/4f
            canvas.drawLine(left+offset,top,left+offset,top+side,paint)
            canvas.drawLine(left,top+offset,left+side,top+offset,paint)
        }
        paint.alpha=255
        for (p in placements) {
            if (p.itemId !in garments) continue
            val rect=bounds(p)
            canvas.save()
            canvas.translate(left+p.x.toFloat()*side,top+p.y.toFloat()*side)
            canvas.rotate(p.rotation.toFloat())
            paint.style=Paint.Style.FILL
            val bitmap=images[p.itemId]
            if (bitmap!=null) canvas.drawBitmap(bitmap,null,rect,paint)
            else {
                paint.color=line; canvas.drawRoundRect(rect,8f,8f,paint)
                paint.color=ink; paint.textAlign=Paint.Align.CENTER; paint.textSize=(side*0.04f).coerceAtMost(18f)
                val label=garments[p.itemId]?.name.orEmpty()
                val count=paint.breakText(label,true,(rect.width()-8).coerceAtLeast(1f),null)
                canvas.drawText(label.take(count),0f,-(paint.ascent()+paint.descent())/2f,paint)
            }
            canvas.restore()
        }
        // Draw selection above all garments, even when the selected piece is behind another.
        placements.firstOrNull { it.itemId==selected && it.itemId in garments }?.let { p ->
            val rect=bounds(p)
            canvas.save()
            canvas.translate(left+p.x.toFloat()*side,top+p.y.toFloat()*side)
            canvas.rotate(p.rotation.toFloat())
            paint.style=Paint.Style.STROKE; paint.color=accent; paint.strokeWidth=2f*density
            canvas.drawRect(rect,paint)
            for ((x,y) in corners(rect)) {
                paint.style=Paint.Style.FILL; paint.color=surface
                canvas.drawCircle(x,y,5f*density,paint)
                paint.style=Paint.Style.STROKE; paint.color=accent
                canvas.drawCircle(x,y,5f*density,paint)
            }
            paint.style=Paint.Style.FILL
            canvas.restore()
        }
        if (placements.none { it.itemId in garments }) {
            // A small, theme-aware hanger above the existing localized empty-state label.
            val cx=left+side/2f; val cy=top+side/2f
            val unit=min(1.7f*density,side/34f)
            canvas.save()
            canvas.translate(cx,cy-13f*unit)
            canvas.scale(unit,unit)
            emptyIconPath.reset()
            emptyIconPath.moveTo(-3f,-7f)
            emptyIconPath.cubicTo(-3f,-11f,3f,-11f,3f,-7f)
            emptyIconPath.cubicTo(3f,-4f,0f,-4f,0f,-1f)
            emptyIconPath.lineTo(13f,6f)
            emptyIconPath.quadTo(16f,8f,13f,9f)
            emptyIconPath.lineTo(-13f,9f)
            emptyIconPath.quadTo(-16f,8f,-13f,6f)
            emptyIconPath.lineTo(0f,-1f)
            paint.style=Paint.Style.STROKE; paint.color=muted; paint.strokeWidth=1.25f
            paint.strokeCap=Paint.Cap.ROUND; paint.strokeJoin=Paint.Join.ROUND
            canvas.drawPath(emptyIconPath,paint)
            paint.strokeCap=Paint.Cap.BUTT; paint.strokeJoin=Paint.Join.MITER
            canvas.restore()
            paint.style=Paint.Style.FILL; paint.color=muted; paint.textSize=min(android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 14f, resources.displayMetrics),side*0.047f); paint.textAlign=Paint.Align.CENTER
            canvas.drawText(context.getString(R.string.studio_canvas_empty),cx,cy+12f*unit,paint)
        }
        // Draw the border inside the rounded clip; no change to the logical square coordinates.
        paint.style=Paint.Style.STROKE; paint.color=line; paint.alpha=160; paint.strokeWidth=2f*density
        canvas.drawPath(outlinePath,paint)
        paint.alpha=255; paint.style=Paint.Style.FILL
        canvas.restore()
    }
    private fun hit(x: Float,y: Float): String? = placements.asReversed().firstOrNull { p ->
        if (p.itemId !in garments) false else {
            val dx=x-left()-p.x.toFloat()*side(); val dy=y-top()-p.y.toFloat()*side()
            val a=Math.toRadians(-p.rotation); val px=(dx*cos(a)-dy*sin(a)).toFloat(); val py=(dx*sin(a)+dy*cos(a)).toFloat()
            bounds(p).contains(px,py)
        }
    }?.itemId
    private fun corners(rect: RectF) = listOf(rect.left to rect.top,rect.right to rect.top,rect.left to rect.bottom,rect.right to rect.bottom)
    private fun handleHit(x:Float,y:Float): String? {
        val p=placements.firstOrNull { it.itemId==selected && it.itemId in garments } ?: return null
        val rect=bounds(p)
        val radius=min(12f*density,min(rect.width(),rect.height())*0.24f)
        val angle=Math.toRadians(p.rotation)
        val cx=left()+p.x*side(); val cy=top()+p.y*side()
        return if(corners(rect).any { (hx,hy) ->
            hypot(x-cx-(hx*cos(angle)-hy*sin(angle)),y-cy-(hx*sin(angle)+hy*cos(angle))) <= radius
        }) p.itemId else null
    }
    private fun point(event: MotionEvent,id:Int): CanvasPoint? {
        if(id<0) return null
        val index=event.findPointerIndex(id)
        if(index<0) return null
        return CanvasPoint(((event.getX(index)-left())/side()).toDouble(),((event.getY(index)-top())/side()).toDouble())
    }
    private fun rebase(event:MotionEvent,excluded:Int=-1) {
        val ids=(0 until event.pointerCount).map { event.getPointerId(it) }.filter { it!=excluded }
        first=first.takeIf { it in ids } ?: ids.firstOrNull() ?: -1
        second=second.takeIf { it in ids && it!=first } ?: ids.firstOrNull { it!=first } ?: -1
        previous=point(event,first)
        previousPair=previous?.let { a -> point(event,second)?.let { b -> FingerPair(a,b) } }
    }
    internal fun cancelInteraction() {
        if(dragId!=null) gestureEnd?.invoke()
        dragId=null; first=-1; second=-1; previous=null; previousPair=null; handleMode=false; moved=false
        parent?.requestDisallowInterceptTouchEvent(false)
    }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) { cancelInteraction(); return false }
        when(event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cancelInteraction()
                val handle=handleHit(event.x,event.y)
                handleMode=handle!=null
                dragId=if (event.x in left()..(left()+side()) && event.y in top()..(top()+side())) handle ?: hit(event.x,event.y) else null
                select?.invoke(dragId)
                if(dragId!=null) {
                    gestureStart?.invoke(); rebase(event)
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if(dragId!=null) { handleMode=false; moved=true; rebase(event) }
                return true
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if(dragId!=null) { moved=true; rebase(event,event.getPointerId(event.actionIndex)) }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val id=dragId ?: return true
                val next=point(event,first) ?: return true
                val other=point(event,second)
                if(other!=null) {
                    val pair=FingerPair(next,other)
                    previousPair?.let { pinch?.invoke(id,it,pair) }
                    previousPair=pair; previous=next; moved=true
                } else {
                    val old=previous ?: next
                    if(!moved && old.distance(next)*side()<slop) return true
                    moved=true
                    if(handleMode) resizeHandle?.invoke(id,old,next)
                    else move?.invoke(id,next.x-old.x,next.y-old.y)
                    previous=next
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val click=event.actionMasked==MotionEvent.ACTION_UP && !moved
                cancelInteraction()
                if(click) performClick()
                return true
            }
        }
        return true
    }
    override fun onDetachedFromWindow() { cancelInteraction(); super.onDetachedFromWindow() }
    override fun performClick(): Boolean { super.performClick(); return true }
}

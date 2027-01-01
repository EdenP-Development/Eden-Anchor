package com.edenpractical.anchor

import android.graphics.*
import android.graphics.drawable.Drawable

/** Small, consistent line icons; labels remain visible and accessible. */
class AnchorIcon(private val kind:String, color:Int, private val size:Int, private val mood:Int=3):Drawable() {
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color=color;style=Paint.Style.STROKE;strokeWidth=1.8f
        strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND
    }
    override fun getIntrinsicWidth()=size
    override fun getIntrinsicHeight()=size
    override fun setAlpha(alpha:Int){paint.alpha=alpha;invalidateSelf()}
    override fun setColorFilter(filter:ColorFilter?){paint.colorFilter=filter;invalidateSelf()}
    @Suppress("DEPRECATION")
    override fun getOpacity()=PixelFormat.TRANSLUCENT
    override fun draw(canvas:Canvas) {
        canvas.save()
        canvas.translate(bounds.left.toFloat(),bounds.top.toFloat())
        canvas.scale(bounds.width()/24f,bounds.height()/24f)
        fun path(vararg points:Float) {
            val p=Path();p.moveTo(points[0],points[1])
            var index=2
            while(index<points.size){p.lineTo(points[index],points[index+1]);index+=2}
            canvas.drawPath(p,paint)
        }
        when(kind) {
            "Chevron" -> path(9f,5f,16f,12f,9f,19f)
            "ChevronDown" -> path(5f,9f,12f,16f,19f,9f)
            "ChevronUp" -> path(5f,15f,12f,8f,19f,15f)
            "Today" -> {
                canvas.drawRoundRect(4f,5f,20f,21f,2f,2f,paint)
                path(4f,10f,20f,10f);path(8f,3f,8f,7f);path(16f,3f,16f,7f)
                path(8f,15f,10f,17f,15f,13f)
            }
            "Settings" -> {
                path(4f,6f,20f,6f);path(4f,12f,20f,12f);path(4f,18f,20f,18f)
                path(8f,3f,8f,9f);path(16f,9f,16f,15f);path(10f,15f,10f,21f)
            }
            "Notebooks" -> {
                canvas.drawRoundRect(4f,3f,20f,21f,2f,2f,paint)
                path(8f,3f,8f,21f);path(11f,8f,17f,8f);path(11f,12f,17f,12f)
            }
            "History" -> {
                canvas.drawRoundRect(4f,3f,20f,21f,3f,3f,paint)
                path(8f,8f,16f,8f);path(8f,12f,16f,12f);path(8f,16f,13f,16f)
            }
            "Plan" -> {
                val p=Path();p.moveTo(12f,21f);p.cubicTo(9f,18f,3f,14f,3f,8f)
                p.cubicTo(3f,3f,9f,2f,12f,7f);p.cubicTo(15f,2f,21f,3f,21f,8f)
                p.cubicTo(21f,14f,15f,18f,12f,21f);canvas.drawPath(p,paint)
            }
            else -> {
                val selected=kind=="mood-selected"
                if(selected) {
                    canvas.save()
                    canvas.translate(-1f,-1f)
                    canvas.scale(.82f,.82f)
                }
                canvas.drawCircle(12f,12f,9f,paint)
                canvas.drawPoint(9f,9f,paint);canvas.drawPoint(15f,9f,paint)
                val p=Path();p.moveTo(8f,15f)
                p.quadTo(12f,15f+(mood-3)*2f,16f,15f)
                canvas.drawPath(p,paint)
                if(selected) {
                    canvas.restore()
                    // Separate tick remains recognizable without relying on the selected color.
                    path(14f,19f,17f,22f,23f,15f)
                }
            }
        }
        canvas.restore()
    }
}

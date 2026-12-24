package com.abhay.musedive
import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.View
import kotlin.math.*
/** Jarvis/Ultron style animated round orb — code-drawn, no image. */
class OrbView(ctx: Context) : View(ctx) {
    var active = false
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    init { setWillNotDraw(false) }
    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        val cx = width/2f; val cy = height/2f; val r = min(width,height)/2f
        val t = SystemClock.uptimeMillis()/1000f
        val pulse = 1f + 0.03f*sin(t*3f)
        // outer glow
        p.style = Paint.Style.FILL
        p.shader = RadialGradient(cx,cy,r, intArrayOf(Color.argb(90,0,229,255),Color.TRANSPARENT), floatArrayOf(.55f,1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx,cy,r,p); p.shader=null
        // dark core
        p.shader = RadialGradient(cx-r*.25f,cy-r*.3f,r*.85f, intArrayOf(Color.rgb(18,60,80),Color.rgb(3,10,18)), null, Shader.TileMode.CLAMP)
        c.drawCircle(cx,cy,r*.78f*pulse,p); p.shader=null
        // rotating dashed rings
        p.style = Paint.Style.STROKE
        for ((i,rr) in listOf(.92f,.80f,.64f).withIndex()) {
            p.strokeWidth = r*(if(i==1).035f else .022f)
            p.color = if(i==1) Color.rgb(255,70,70) else Color.rgb(0,229,255)
            p.alpha = if(active) 255 else 170
            p.pathEffect = DashPathEffect(floatArrayOf(r*.18f,r*.10f), (if(i%2==0) t else -t)*r*.35f)
            c.drawCircle(cx,cy,r*rr,p)
        }
        p.pathEffect=null
        // arc segments
        p.strokeWidth=r*.05f; p.color=Color.rgb(120,245,255); p.strokeCap=Paint.Cap.ROUND
        c.drawArc(RectF(cx-r*.72f,cy-r*.72f,cx+r*.72f,cy+r*.72f), (t*70)%360, 95f,false,p)
        p.color=Color.rgb(255,70,70)
        c.drawArc(RectF(cx-r*.72f,cy-r*.72f,cx+r*.72f,cy+r*.72f), (t*70+180)%360, 55f,false,p)
        // eye / core
        p.style=Paint.Style.FILL
        p.shader=RadialGradient(cx,cy,r*.34f,intArrayOf(Color.WHITE,Color.rgb(0,229,255),Color.rgb(0,70,110)),floatArrayOf(0f,.35f,1f),Shader.TileMode.CLAMP)
        c.drawCircle(cx,cy,r*.30f*pulse,p); p.shader=null
        p.color=Color.rgb(2,20,30); c.drawCircle(cx,cy,r*.13f,p)
        p.color=Color.WHITE; c.drawCircle(cx-r*.05f,cy-r*.06f,r*.035f,p)
        // orbiting dots
        for(i in 0 until 6){ val a=t*1.4f+i*PI/3; p.color=if(i%3==0)Color.rgb(255,80,80) else Color.rgb(0,229,255); c.drawCircle(cx+cos(a).toFloat()*r*.86f,cy+sin(a).toFloat()*r*.86f,r*.028f,p)}
        postInvalidateDelayed(33)
    }
}

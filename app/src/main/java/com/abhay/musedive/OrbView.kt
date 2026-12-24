package com.abhay.musedive
import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.View
import kotlin.math.*
/**
 * V12 Jarvis/Ultron orb — code-drawn animation, koi image nahi (size halka).
 * mode: 0 idle (cyan) · 1 listening (laal, tez pulse) · 2 speaking (wave) · 3 working (ghumta arc)
 */
class OrbView(ctx: Context) : View(ctx) {
    var active = false
    @Volatile var mode = 0
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    init { setWillNotDraw(false) }
    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        val cx = width/2f; val cy = height/2f; val r = min(width,height)/2f
        val t = SystemClock.uptimeMillis()/1000f
        val speed = when(mode){1->7f;2->5f;3->4f;else->3f}
        val pulse = 1f + (if(mode==1) .07f else .03f)*sin(t*speed)
        val main = when(mode){1->Color.rgb(255,60,60);2->Color.rgb(0,255,170);else->Color.rgb(0,229,255)}
        // ripple rings (listening me bahar phailti lehren)
        if (mode==1) for(i in 0..2){
            val ph=((t*0.9f)+i/3f)%1f
            p.style=Paint.Style.STROKE; p.strokeWidth=r*.02f
            p.color=Color.argb(((1-ph)*160).toInt(),255,60,60)
            c.drawCircle(cx,cy,r*(.55f+.45f*ph),p)
        }
        // outer glow
        p.style = Paint.Style.FILL
        p.shader = RadialGradient(cx,cy,r, intArrayOf(Color.argb(100,Color.red(main),Color.green(main),Color.blue(main)),Color.TRANSPARENT), floatArrayOf(.55f,1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx,cy,r,p); p.shader=null
        // dark core
        p.shader = RadialGradient(cx-r*.25f,cy-r*.3f,r*.85f, intArrayOf(Color.rgb(18,60,80),Color.rgb(3,10,18)), null, Shader.TileMode.CLAMP)
        c.drawCircle(cx,cy,r*.78f*pulse,p); p.shader=null
        // rotating dashed rings
        p.style = Paint.Style.STROKE
        for ((i,rr) in listOf(.92f,.80f,.64f).withIndex()) {
            p.strokeWidth = r*(if(i==1).035f else .022f)
            p.color = if(i==1) Color.rgb(255,70,70) else main
            p.alpha = if(active) 255 else 170
            p.pathEffect = DashPathEffect(floatArrayOf(r*.18f,r*.10f), (if(i%2==0) t else -t)*r*.5f)
            c.drawCircle(cx,cy,r*rr,p)
        }
        p.pathEffect=null
        // arc segments (working me tez)
        val arcSpeed = if(mode==3) 220f else 70f
        p.strokeWidth=r*.05f; p.color=Color.rgb(120,245,255); p.strokeCap=Paint.Cap.ROUND
        c.drawArc(RectF(cx-r*.72f,cy-r*.72f,cx+r*.72f,cy+r*.72f), (t*arcSpeed)%360, 95f,false,p)
        p.color=Color.rgb(255,70,70)
        c.drawArc(RectF(cx-r*.72f,cy-r*.72f,cx+r*.72f,cy+r*.72f), (t*arcSpeed+180)%360, 55f,false,p)
        // speaking wave bars
        if (mode==2) for(i in -3..3){
            val h=r*.16f*(0.4f+0.6f*abs(sin(t*9f+i*0.9f)))
            p.style=Paint.Style.STROKE; p.strokeWidth=r*.045f; p.color=Color.rgb(0,255,170)
            c.drawLine(cx+i*r*.11f,cy-h,cx+i*r*.11f,cy+h,p)
        }
        // eye / core
        p.style=Paint.Style.FILL
        p.shader=RadialGradient(cx,cy,r*.34f,intArrayOf(Color.WHITE,main,Color.rgb(0,70,110)),floatArrayOf(0f,.35f,1f),Shader.TileMode.CLAMP)
        c.drawCircle(cx,cy,r*.30f*pulse,p); p.shader=null
        p.color=Color.rgb(2,20,30); c.drawCircle(cx,cy,r*.13f,p)
        p.color=Color.WHITE; c.drawCircle(cx-r*.05f,cy-r*.06f,r*.035f,p)
        // orbiting dots + particles
        for(i in 0 until 10){ val a=t*1.6f+i*PI/5; p.color=if(i%3==0)Color.rgb(255,80,80) else main
            c.drawCircle(cx+cos(a).toFloat()*r*.86f,cy+sin(a).toFloat()*r*.86f,r*(.02f+.012f*sin(t*4+i)),p)}
        postInvalidateDelayed(16)
    }
}

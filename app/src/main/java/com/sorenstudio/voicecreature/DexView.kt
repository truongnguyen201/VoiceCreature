package com.sorenstudio.voicecreature

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Hàng 5 loài: loài đã gặp sáng màu của mình, loài chưa gặp chỉ là cái bóng. Chạm để xem gợi ý. */
@SuppressLint("ViewConstructor")
class DexView(c: Context, private val onPick: (Species) -> Unit) : View(c) {
    private val prefs = c.getSharedPreferences("dex", Context.MODE_PRIVATE)
    private val d = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2f * d; strokeCap = Paint.Cap.ROUND }
    private val path = Path()

    fun known(s: Species) = prefs.contains(s.name)

    /** Trả true nếu đây là lần đầu gặp loài này. */
    fun unlock(s: Species, rgb: FloatArray): Boolean {
        val fresh = !known(s)
        prefs.edit().putInt(s.name, Color.rgb((rgb[0] * 255).toInt(), (rgb[1] * 255).toInt(), (rgb[2] * 255).toInt())).apply()
        invalidate(); return fresh
    }

    override fun onDraw(c: Canvas) {
        val n = Species.entries.size
        for (s in Species.entries) {
            val x = width * (s.ordinal + .5f) / n; val y = height / 2f; val r = min(width / n * .42f, height * .46f)
            val on = known(s); val col = prefs.getInt(s.name, 0)
            fill.shader = null; fill.color = 0x3D0B1B3A; c.drawCircle(x, y, r, fill)
            if (on) {
                fill.color = Color.BLACK // RadialGradient dùng alpha của paint
                fill.shader = RadialGradient(x, y, r, intArrayOf(col and 0x8CFFFFFF.toInt(), col and 0x00FFFFFF), null, Shader.TileMode.CLAMP)
                c.drawCircle(x, y, r, fill); fill.shader = null
            }
            line.color = if (on) col else 0x40CFE4FF; line.strokeWidth = 1.4f * d; c.drawCircle(x, y, r, line)
            glyph(c, s, x, y, r * .56f, if (on) Color.WHITE else 0x4DCFE4FF)
        }
    }

    private fun glyph(c: Canvas, s: Species, x: Float, y: Float, r: Float, color: Int) {
        fill.color = color; line.color = color; line.strokeWidth = r * .15f
        path.reset()
        when (s) {
            Species.JELLY -> {
                path.moveTo(x - r * .8f, y); path.cubicTo(x - r * .8f, y - r * 1.25f, x + r * .8f, y - r * 1.25f, x + r * .8f, y); path.close(); c.drawPath(path, fill)
                for (i in -1..1) { path.reset(); path.moveTo(x + i * r * .45f, y + r * .15f); path.quadTo(x + i * r * .45f + r * .22f, y + r * .5f, x + i * r * .45f, y + r * .95f); c.drawPath(path, line) }
            }
            Species.RAY -> {
                path.moveTo(x, y - r * .7f); path.quadTo(x + r * .4f, y - r * .2f, x + r * 1.15f, y + r * .1f); path.quadTo(x + r * .4f, y + r * .15f, x, y + r * .55f)
                path.quadTo(x - r * .4f, y + r * .15f, x - r * 1.15f, y + r * .1f); path.quadTo(x - r * .4f, y - r * .2f, x, y - r * .7f); c.drawPath(path, fill)
                c.drawLine(x, y + r * .5f, x, y + r * 1.05f, line)
            }
            Species.PUFF -> {
                c.drawCircle(x, y, r * .45f, fill)
                for (i in 0 until 10) { val a = i * .6283f; c.drawLine(x + cos(a) * r * .6f, y + sin(a) * r * .6f, x + cos(a) * r, y + sin(a) * r, line) }
            }
            Species.EEL -> {
                line.strokeWidth = r * .34f
                path.moveTo(x - r * .3f, y - r * .9f); path.cubicTo(x + r * 1.1f, y - r * .5f, x - r * 1.1f, y + r * .35f, x + r * .4f, y + r * .95f); c.drawPath(path, line)
            }
            Species.COLONY -> { c.drawCircle(x, y - r * .55f, r * .45f, fill); c.drawCircle(x + r * .08f, y + r * .2f, r * .34f, fill); c.drawCircle(x, y + r * .8f, r * .24f, fill) }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_UP) onPick(Species.entries[(e.x / width * Species.entries.size).toInt().coerceIn(0, Species.entries.size - 1)])
        return true
    }
}

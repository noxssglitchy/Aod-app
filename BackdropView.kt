package com.example.lyricaod

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.View

/** Draws your picture (dimmed), or a built-in solar eclipse if you haven't picked one. */
class BackdropView(c: Context, private val bmp: Bitmap?) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(cv: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        cv.drawColor(Color.BLACK)
        if (bmp != null) {
            val s = maxOf(w / bmp.width, h / bmp.height)
            val dw = bmp.width * s
            val dh = bmp.height * s
            val dst = RectF((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2)
            p.alpha = 150
            cv.drawBitmap(bmp, null, dst, p)
            p.alpha = 255
        } else {
            val cx = w / 2
            val cy = h * 0.30f
            val r = w * 0.17f
            val outer = r * 1.9f
            p.shader = RadialGradient(
                cx, cy, outer,
                intArrayOf(Color.BLACK, Color.BLACK, 0xFFFFF1C2.toInt(), 0x66FF9A3C, Color.TRANSPARENT),
                floatArrayOf(0f, r / outer, 0.56f, 0.72f, 1f),
                Shader.TileMode.CLAMP
            )
            cv.drawCircle(cx, cy, outer, p)
            p.shader = null
        }
    }
}

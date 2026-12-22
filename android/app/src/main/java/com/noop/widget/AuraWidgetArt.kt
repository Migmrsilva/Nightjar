package com.noop.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb

/** FORK: the shapes Glance cannot draw, as small bitmaps (docs/FORK_CHANGES.md, FC-013). Text stays Glance text. */
internal object AuraWidgetArt {
    /** A ring filled clockwise from the top. [fraction] null draws the empty track. */
    fun ring(fraction: Float?, color: Color, track: Color, px: Int, stroke: Float = 0.10f): Bitmap {
        val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val w = px * stroke
        val box = RectF(w / 2, w / 2, px - w / 2, px - w / 2)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = w
            strokeCap = Paint.Cap.ROUND
        }
        canvas.drawArc(box, 0f, 360f, false, paint.apply { this.color = track.toArgb() })
        if (fraction != null && fraction > 0f) {
            canvas.drawArc(box, -90f, 360f * fraction.coerceIn(0f, 1f), false, paint.apply { this.color = color.toArgb() })
        }
        return bmp
    }

    /** One rounded bar per value, scaled to the highest. A day without a value gets a dot, not a zero bar. */
    fun bars(values: List<Int?>, color: Color, last: Color, empty: Color, width: Int, height: Int): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val top = (values.maxOfOrNull { it ?: 0 } ?: 0).coerceAtLeast(1)
        val slot = width / values.size.toFloat()
        val w = slot * 0.46f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        values.forEachIndexed { i, v ->
            val x = slot * i + (slot - w) / 2
            val h = if (v == null) w else (height * v / top.toFloat()).coerceAtLeast(w)
            paint.color = (if (v == null) empty else if (i == values.lastIndex) last else color).toArgb()
            canvas.drawRoundRect(RectF(x, height - h, x + w, height.toFloat()), w / 2, w / 2, paint)
        }
        return bmp
    }
}

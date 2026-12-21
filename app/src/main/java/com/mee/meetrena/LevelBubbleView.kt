package com.mee.meetrena

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import kotlin.math.min

/** Bolha de nível: anel fixo e ponto laranja que se move com a inclinação. */
class LevelBubbleView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    /** Deslocamento normalizado: -1..1 nos dois eixos. */
    var offsetX: Float = 0f
        set(value) { field = value.coerceIn(-1f, 1f); invalidate() }
    var offsetY: Float = 0f
        set(value) { field = value.coerceIn(-1f, 1f); invalidate() }

    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 4f * resources.displayMetrics.density
    }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(0xF2, 0x6B, 0x1D)
        style = Paint.Style.FILL
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val r = min(width, height) / 2f * 0.92f
        canvas.drawCircle(cx, cy, r, ring)
        canvas.drawCircle(cx, cy, r * 0.12f, ring)
        canvas.drawCircle(cx + offsetX * r * 0.8f, cy + offsetY * r * 0.8f, r * 0.16f, dot)
    }
}

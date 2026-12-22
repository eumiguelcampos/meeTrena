package com.mee.meetrena

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PointF
import android.util.AttributeSet
import android.view.View

/** Pontos discretos sobre os planos que o ARCore já detectou: mostra onde o app já enxergou. */
class MappedPointsView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0x99FFFFFF.toInt()
    }
    private var dots: List<PointF> = emptyList()

    fun setDots(list: List<PointF>) {
        dots = list
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val r = 2f * density
        for (d in dots) canvas.drawCircle(d.x, d.y, r, paint)
    }
}

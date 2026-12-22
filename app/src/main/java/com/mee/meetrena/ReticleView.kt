package com.mee.meetrena

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

/**
 * Mira 2D fixa no centro da tela: anel de 56 dp, ponto central de 6 dp.
 * Cinza translúcido sem hit válido; arco branco preenchendo enquanto o hit estabiliza;
 * anel branco fechado quando pronto. Nunca gira nem achata.
 */
class ReticleView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val density = resources.displayMetrics.density
    private var progress = 0f
    private var ready = false

    private val ringBase = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        color = COLOR_IDLE
        setShadowLayer(3f * density, 0f, 1f * density, SHADOW)
    }
    private val ringArc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
        color = COLOR_READY
        strokeCap = Paint.Cap.ROUND
        setShadowLayer(3f * density, 0f, 1f * density, SHADOW)
    }
    private val centerDot = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = COLOR_IDLE
        setShadowLayer(2f * density, 0f, 1f * density, SHADOW)
    }
    private val rect = RectF()

    /** [progress] de 0 a 1 (estabilização do hit); [ready] quando o hit está estável. */
    fun setAim(progress: Float, ready: Boolean) {
        val p = progress.coerceIn(0f, 1f)
        if (p == this.progress && ready == this.ready) return
        this.progress = p
        this.ready = ready
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val size = (DIAMETER_DP * density).toInt()
        setMeasuredDimension(size, size)
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = width / 2f - 4f * density

        ringBase.color = if (ready) COLOR_READY else COLOR_IDLE
        centerDot.color = if (ready) COLOR_READY else COLOR_IDLE
        canvas.drawCircle(cx, cy, r, ringBase)

        if (ready || progress > 0f) {
            rect.set(cx - r, cy - r, cx + r, cy + r)
            val sweep = if (ready) 360f else 360f * progress
            canvas.drawArc(rect, -90f, sweep, false, ringArc)
        }
        canvas.drawCircle(cx, cy, 3f * density, centerDot)
    }

    private companion object {
        const val DIAMETER_DP = 56f
        const val COLOR_IDLE = 0x99B8BCC4.toInt()
        const val COLOR_READY = 0xFFFFFFFF.toInt()
        const val SHADOW = 0x66000000
    }
}

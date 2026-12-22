package com.mee.meetrena

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup

/** Foto da medição: captura a câmera, desenha a poligonal e a etiqueta, salva na galeria. Sem marca d'água. */
object PhotoExporter {

    /** Captura o último quadro renderizado da superfície AR. [onResult] roda na thread principal. */
    fun capture(view: View, onResult: (Bitmap?) -> Unit) {
        val surface = findSurfaceView(view)
        if (surface == null || surface.width == 0 || surface.height == 0) {
            onResult(null)
            return
        }
        val bitmap = Bitmap.createBitmap(surface.width, surface.height, Bitmap.Config.ARGB_8888)
        PixelCopy.request(surface, bitmap, { result ->
            onResult(if (result == PixelCopy.SUCCESS) bitmap else null)
        }, Handler(Looper.getMainLooper()))
    }

    private fun findSurfaceView(view: View): SurfaceView? {
        if (view is SurfaceView) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findSurfaceView(view.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    /**
     * Cópia da foto com a poligonal [points] (pixels da foto), fechada se [closed],
     * e a etiqueta [label] no centro dos pontos. Linhas e pontos em branco.
     */
    fun drawPolyline(source: Bitmap, points: List<PointF>, closed: Boolean, label: String): Bitmap {
        val out = source.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(out)
        val s = out.width / 1080f

        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = WHITE
            strokeWidth = 4f * s
            strokeCap = Paint.Cap.ROUND
            style = Paint.Style.STROKE
        }
        for (i in 0 until points.size - 1) {
            val a = points[i]
            val b = points[i + 1]
            canvas.drawLine(a.x, a.y, b.x, b.y, line)
        }
        if (closed && points.size > 2) {
            val a = points.last()
            val b = points.first()
            canvas.drawLine(a.x, a.y, b.x, b.y, line)
        }

        val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = WHITE; style = Paint.Style.FILL }
        val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = GRAPHITE_SCRIM
            style = Paint.Style.STROKE
            strokeWidth = 2f * s
        }
        for (p in points) {
            canvas.drawCircle(p.x, p.y, 9f * s, dot)
            canvas.drawCircle(p.x, p.y, 9f * s, edge)
        }

        if (points.isNotEmpty() && label.isNotEmpty()) {
            val cx = points.map { it.x }.average().toFloat()
            val cy = points.map { it.y }.average().toFloat()
            val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 46f * s
                isFakeBoldText = true
                textAlign = Paint.Align.CENTER
            }
            val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = GRAPHITE_SCRIM; style = Paint.Style.FILL }
            val pad = 18f * s
            val fm = text.fontMetrics
            val textH = fm.descent - fm.ascent
            val w = text.measureText(label)
            val rect = RectF(cx - w / 2f - pad, cy - textH / 2f - pad, cx + w / 2f + pad, cy + textH / 2f + pad)
            canvas.drawRoundRect(rect, 18f * s, 18f * s, bg)
            canvas.drawText(label, cx, rect.centerY() - (fm.ascent + fm.descent) / 2f, text)
        }
        return out
    }

    /** Salva o JPEG em Pictures/meeTrena. Retorna a Uri ou nulo em caso de falha. */
    fun saveToGallery(context: Context, bitmap: Bitmap): Uri? {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "meeTrena_${System.currentTimeMillis()}.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/meeTrena")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        val written = resolver.openOutputStream(uri)?.use {
            bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it)
        } ?: false
        if (!written) {
            resolver.delete(uri, null, null)
            return null
        }
        values.clear()
        values.put(MediaStore.Images.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        return uri
    }

    private val WHITE = Color.WHITE
    private val GRAPHITE_SCRIM = Color.argb(0xB3, 0x1B, 0x1C, 0x1F)
}

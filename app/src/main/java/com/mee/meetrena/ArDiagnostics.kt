package com.mee.meetrena

/**
 * Estado de diagnóstico da sessão AR, atualizado pela [MeasureActivity] a cada frame
 * e lido pela tela de diagnóstico e pelo logcat (tag [TAG], uma linha por segundo).
 */
object ArDiagnostics {
    const val TAG = "MIRA_DIAG"

    @Volatile var trackingState: String = "—"
    @Volatile var trackingReason: String = "—"
    @Volatile var planesHorizontal: Int = 0
    @Volatile var planesVertical: Int = 0
    @Volatile var centerHits: String = "—"
    @Volatile var centerHitCount: Int = 0
    @Volatile var depthSupported: Boolean = false
    @Volatile var depthOn: Boolean = false
    @Volatile var configText: String = "—"
    @Volatile var viewSize: String = "—"
    @Volatile var aimStable: Boolean = false
    @Volatile var recentHitCount: Int = 0
    @Volatile var spreadCm: Float = 0f
    @Volatile var statusText: String = "—"

    fun snapshot(): String = buildString {
        append("track=").append(trackingState)
        append(" reason=").append(trackingReason)
        append(" planesH=").append(planesHorizontal)
        append(" planesV=").append(planesVertical)
        append(" hitsCentro=").append(centerHits)
        append(" depthSup=").append(depthSupported)
        append(" depthOn=").append(depthOn)
        append(" estável=").append(aimStable)
        append(" amostras=").append(recentHitCount)
        append(" espalhamento=").append(String.format("%.1fcm", spreadCm))
        append(" view=").append(viewSize)
        append(" status=").append(statusText)
        append(" | ").append(configText)
    }
}

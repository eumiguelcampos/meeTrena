package com.mee.meetrena

import android.content.Context

/** Preferências do app. Métrico por padrão; imperial só se o usuário ligar nas configurações. */
object AppPrefs {
    private const val NAME = "meetrena_prefs"
    private const val KEY_FEET_INCH = "unit_feet_inch"

    fun isFeetInch(context: Context): Boolean =
        context.getSharedPreferences(NAME, Context.MODE_PRIVATE).getBoolean(KEY_FEET_INCH, false)

    fun setFeetInch(context: Context, value: Boolean) {
        context.getSharedPreferences(NAME, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_FEET_INCH, value)
            .apply()
    }

    /**
     * Chaves de diagnóstico da sessão AR. Padrão = mesma configuração do StreetMeasure
     * original (Depth desligado, foco fixo) para o teste A/B; os planos verticais
     * ficam ligados porque o rodapé e a quina dependem deles.
     */
    private const val KEY_AR_DEPTH = "ar_depth"
    private const val KEY_AR_VERTICAL = "ar_vertical"
    private const val KEY_AR_FOCUS_AUTO = "ar_focus_auto"

    fun arDepthEnabled(context: Context): Boolean =
        context.getSharedPreferences(NAME, Context.MODE_PRIVATE).getBoolean(KEY_AR_DEPTH, false)

    fun arVerticalEnabled(context: Context): Boolean =
        context.getSharedPreferences(NAME, Context.MODE_PRIVATE).getBoolean(KEY_AR_VERTICAL, true)

    fun arFocusAuto(context: Context): Boolean =
        context.getSharedPreferences(NAME, Context.MODE_PRIVATE).getBoolean(KEY_AR_FOCUS_AUTO, false)

    private const val KEY_AR_OVERLAY = "ar_diag_overlay"

    fun arDiagOverlay(context: Context): Boolean =
        context.getSharedPreferences(NAME, Context.MODE_PRIVATE).getBoolean(KEY_AR_OVERLAY, false)

    fun setArDiagOverlay(context: Context, v: Boolean) = put(context, KEY_AR_OVERLAY, v)
    fun setArDepth(context: Context, v: Boolean) = put(context, KEY_AR_DEPTH, v)
    fun setArVertical(context: Context, v: Boolean) = put(context, KEY_AR_VERTICAL, v)
    fun setArFocusAuto(context: Context, v: Boolean) = put(context, KEY_AR_FOCUS_AUTO, v)

    private fun put(context: Context, key: String, v: Boolean) {
        context.getSharedPreferences(NAME, Context.MODE_PRIVATE).edit().putBoolean(key, v).apply()
    }

    /** Métrico: m com precisão de 1 cm. Imperial: pés e polegadas inteiras. */
    fun displayUnit(context: Context): MeasureDisplayUnit =
        if (isFeetInch(context)) MeasureDisplayUnitFeetInch(1) else MeasureDisplayUnitMeter(1)
}

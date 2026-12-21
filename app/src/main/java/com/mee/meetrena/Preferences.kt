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

    /** Métrico: m com precisão de 1 cm. Imperial: pés e polegadas inteiras. */
    fun displayUnit(context: Context): MeasureDisplayUnit =
        if (isFeetInch(context)) MeasureDisplayUnitFeetInch(1) else MeasureDisplayUnitMeter(1)
}

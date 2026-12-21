package com.mee.meetrena

import kotlin.math.sqrt

/** Ponto no espaço, em metros, no referencial do mundo do ARCore. */
data class Vec3(val x: Double, val y: Double, val z: Double) {
    operator fun minus(other: Vec3) = Vec3(x - other.x, y - other.y, z - other.z)
    fun length(): Double = sqrt(x * x + y * y + z * z)
}

object MeasureMath {
    /** Distância euclidiana entre dois pontos, em metros. */
    fun distance(a: Vec3, b: Vec3): Double = (a - b).length()

    /** Erro do app contra a trena, em cm. Positivo = o app mediu mais. */
    fun errorCm(appMeters: Double, realCm: Double): Double = appMeters * 100.0 - realCm

    /** Erro relativo em % da medida real. Nulo se a medida real não for positiva. */
    fun errorPercent(appMeters: Double, realCm: Double): Double? =
        if (realCm <= 0.0) null else errorCm(appMeters, realCm) / realCm * 100.0
}

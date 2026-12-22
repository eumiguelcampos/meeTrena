package com.mee.meetrena

import kotlin.math.abs
import kotlin.math.sqrt

/** Ponto no espaço, em metros, no referencial do mundo do ARCore. */
data class Vec3(val x: Double, val y: Double, val z: Double) {
    operator fun minus(other: Vec3) = Vec3(x - other.x, y - other.y, z - other.z)
    fun length(): Double = sqrt(x * x + y * y + z * z)
    fun cross(o: Vec3) = Vec3(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)
}

object MeasureMath {
    /** Distância euclidiana entre dois pontos, em metros. */
    fun distance(a: Vec3, b: Vec3): Double = (a - b).length()

    /** Erro do app contra a trena, em cm. Positivo = o app mediu mais. */
    fun errorCm(appMeters: Double, realCm: Double): Double = appMeters * 100.0 - realCm

    /** Erro relativo em % da medida real. Nulo se a medida real não for positiva. */
    fun errorPercent(appMeters: Double, realCm: Double): Double? =
        if (realCm <= 0.0) null else errorCm(appMeters, realCm) / realCm * 100.0

    /**
     * Área do polígono projetada no piso (plano X-Z), em m², pela fórmula de Gauss (shoelace).
     * Altura (Y) é ignorada de propósito: a área é do piso.
     */
    fun floorArea(points: List<Vec3>): Double {
        if (points.size < 3) return 0.0
        var sum = 0.0
        for (i in points.indices) {
            val a = points[i]
            val b = points[(i + 1) % points.size]
            sum += a.x * b.z - b.x * a.z
        }
        return abs(sum) / 2.0
    }

    /**
     * Comprimento de cada lado, em m. Com [closed], inclui o lado que volta ao primeiro ponto.
     */
    fun sides(points: List<Vec3>, closed: Boolean): List<Double> {
        val n = points.size
        if (n < 2) return emptyList()
        val count = if (closed) n else n - 1
        return (0 until count).map { i -> distance(points[i], points[(i + 1) % n]) }
    }

    /** Perímetro de polígono fechado, em m. */
    fun perimeter(points: List<Vec3>): Double = sides(points, closed = true).sum()

    /**
     * Largura e altura de um retângulo marcado por 4 cantos em ordem.
     * Cada dimensão é a média dos dois lados opostos, para suavizar erro de marcação.
     */
    fun rectangleSize(corners: List<Vec3>): Pair<Double, Double> {
        require(corners.size == 4) { "retângulo precisa de 4 cantos" }
        val s = sides(corners, closed = true)
        return Pair((s[0] + s[2]) / 2.0, (s[1] + s[3]) / 2.0)
    }

    /** Comprimento de uma polilinha aberta (ponto a ponto), em m. */
    fun polylineLength(points: List<Vec3>): Double = sides(points, closed = false).sum()

    /**
     * Circunferência, raio e diâmetro de um círculo que passa por 3 pontos marcados na borda.
     * Retorna null se os pontos forem colineares (não formam círculo).
     */
    data class Circle(val radius: Double, val diameter: Double, val circumference: Double)

    fun circleFrom3Points(a: Vec3, b: Vec3, c: Vec3): Circle? {
        val ab = distance(a, b)
        val bc = distance(b, c)
        val ca = distance(c, a)
        val twiceArea2 = (b - a).cross(c - a).length() // = 2 * área do triângulo
        if (twiceArea2 < 1e-9) return null
        // R = abc / (4 * área) = abc / (2 * twiceArea2)
        val r = ab * bc * ca / (2.0 * twiceArea2)
        return Circle(radius = r, diameter = 2 * r, circumference = 2 * Math.PI * r)
    }
}

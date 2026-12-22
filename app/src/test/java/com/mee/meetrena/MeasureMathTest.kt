package com.mee.meetrena

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MeasureMathTest {

    private val eps = 1e-9

    private fun p(x: Double, z: Double) = Vec3(x, 0.0, z)

    @Test
    fun distance_isEuclidean() {
        assertEquals(5.0, MeasureMath.distance(Vec3(0.0, 0.0, 0.0), Vec3(3.0, 4.0, 0.0)), eps)
    }

    @Test
    fun distance_isThreeDimensional() {
        assertEquals(Math.sqrt(3.0), MeasureMath.distance(Vec3(0.0, 0.0, 0.0), Vec3(1.0, 1.0, 1.0)), eps)
    }

    @Test
    fun distance_isSymmetricAndZeroForSamePoint() {
        val a = Vec3(1.2, -0.4, 3.3)
        val b = Vec3(-2.0, 0.5, 0.1)
        assertEquals(MeasureMath.distance(a, b), MeasureMath.distance(b, a), eps)
        assertEquals(0.0, MeasureMath.distance(a, a), eps)
    }

    @Test
    fun errorCm_positiveWhenAppMeasuresMore() {
        assertEquals(3.0, MeasureMath.errorCm(4.03, 400.0), 1e-6)
    }

    @Test
    fun errorCm_negativeWhenAppMeasuresLess() {
        assertEquals(-2.0, MeasureMath.errorCm(0.98, 100.0), 1e-6)
    }

    @Test
    fun errorPercent_relativeToRealValue() {
        assertEquals(0.75, MeasureMath.errorPercent(4.03, 400.0)!!, 1e-6)
    }

    @Test
    fun errorPercent_nullWhenRealIsNotPositive() {
        assertNull(MeasureMath.errorPercent(1.0, 0.0))
        assertNull(MeasureMath.errorPercent(1.0, -5.0))
    }

    @Test
    fun floorArea_square() {
        // quadrado de 2 m x 2 m
        assertEquals(4.0, MeasureMath.floorArea(listOf(p(0.0, 0.0), p(2.0, 0.0), p(2.0, 2.0), p(0.0, 2.0))), eps)
    }

    @Test
    fun floorArea_independentOfOrientation() {
        // mesmo retângulo 3 x 2, percorrido no sentido horário e anti-horário
        val ccw = listOf(p(0.0, 0.0), p(3.0, 0.0), p(3.0, 2.0), p(0.0, 2.0))
        assertEquals(6.0, MeasureMath.floorArea(ccw), eps)
        assertEquals(6.0, MeasureMath.floorArea(ccw.reversed()), eps)
    }

    @Test
    fun floorArea_lShape() {
        // L: 4x4 menos o recorte de 2x2 = 12
        val l = listOf(p(0.0, 0.0), p(4.0, 0.0), p(4.0, 2.0), p(2.0, 2.0), p(2.0, 4.0), p(0.0, 4.0))
        assertEquals(12.0, MeasureMath.floorArea(l), eps)
    }

    @Test
    fun floorArea_ignoresHeight() {
        // mesma base com pontos em alturas diferentes: área do piso não muda
        val flat = listOf(p(0.0, 0.0), p(2.0, 0.0), p(2.0, 2.0), p(0.0, 2.0))
        val raised = flat.map { Vec3(it.x, 1.5, it.z) }
        assertEquals(MeasureMath.floorArea(flat), MeasureMath.floorArea(raised), eps)
    }

    @Test
    fun floorArea_zeroForLessThanThreePoints() {
        assertEquals(0.0, MeasureMath.floorArea(listOf(p(0.0, 0.0), p(1.0, 0.0))), eps)
    }

    @Test
    fun sides_openHasNMinusOne_closedHasN() {
        val sq = listOf(p(0.0, 0.0), p(2.0, 0.0), p(2.0, 2.0), p(0.0, 2.0))
        assertEquals(3, MeasureMath.sides(sq, closed = false).size)
        assertEquals(4, MeasureMath.sides(sq, closed = true).size)
        assertEquals(8.0, MeasureMath.perimeter(sq), eps)
    }

    @Test
    fun rectangleSize_widthAndHeight() {
        val r = listOf(p(0.0, 0.0), p(2.10, 0.0), p(2.10, 1.20), p(0.0, 1.20))
        val (w, h) = MeasureMath.rectangleSize(r)
        assertEquals(2.10, w, eps)
        assertEquals(1.20, h, eps)
    }

    @Test
    fun rectangleSize_averagesOpposingSides() {
        // lados opostos com 2,00 e 2,04 m: largura média 2,02 m
        val r = listOf(p(0.0, 0.0), p(2.00, 0.0), p(2.04, 1.0), p(0.0, 1.0))
        val (w, _) = MeasureMath.rectangleSize(r)
        assertEquals(2.02, w, 1e-3)
    }

    @Test
    fun polylineLength_openPath() {
        // 1 m + 2 m = 3 m, sem fechar
        val pts = listOf(p(0.0, 0.0), p(1.0, 0.0), p(1.0, 2.0))
        assertEquals(3.0, MeasureMath.polylineLength(pts), eps)
    }

    @Test
    fun circle_fromThreePointsOnUnitCircle() {
        // pontos em (1,0), (0,1), (-1,0) do círculo de raio 1
        val c = MeasureMath.circleFrom3Points(Vec3(1.0, 0.0, 0.0), Vec3(0.0, 0.0, 1.0), Vec3(-1.0, 0.0, 0.0))!!
        assertEquals(1.0, c.radius, 1e-9)
        assertEquals(2.0, c.diameter, 1e-9)
        assertEquals(2 * Math.PI, c.circumference, 1e-9)
    }

    @Test
    fun circle_isIndependentOfOrderAndHeight() {
        val a = Vec3(0.5, 0.2, 0.0)
        val b = Vec3(0.0, 0.7, 2.5)
        val c = Vec3(-0.5, 0.2, 0.0)
        val c1 = MeasureMath.circleFrom3Points(a, b, c)!!
        val c2 = MeasureMath.circleFrom3Points(c, a, b)!!
        assertEquals(c1.radius, c2.radius, 1e-9)
    }

    @Test
    fun circle_nullForCollinearPoints() {
        assertNull(MeasureMath.circleFrom3Points(Vec3(0.0, 0.0, 0.0), Vec3(1.0, 0.0, 0.0), Vec3(2.0, 0.0, 0.0)))
    }
}

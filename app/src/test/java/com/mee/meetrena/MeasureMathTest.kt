package com.mee.meetrena

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MeasureMathTest {

    private val eps = 1e-9

    @Test
    fun distance_isEuclidean() {
        // 3-4-5
        assertEquals(5.0, MeasureMath.distance(Vec3(0.0, 0.0, 0.0), Vec3(3.0, 4.0, 0.0)), eps)
    }

    @Test
    fun distance_isThreeDimensional() {
        // 1 m em cada eixo: raiz de 3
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
    fun distance_halfMeter_isExact() {
        assertEquals(0.5, MeasureMath.distance(Vec3(0.0, 0.0, 0.0), Vec3(0.0, 0.0, 0.5)), eps)
    }

    @Test
    fun errorCm_positiveWhenAppMeasuresMore() {
        // app 4,03 m contra trena 400 cm: erro +3 cm
        assertEquals(3.0, MeasureMath.errorCm(4.03, 400.0), 1e-6)
    }

    @Test
    fun errorCm_negativeWhenAppMeasuresLess() {
        assertEquals(-2.0, MeasureMath.errorCm(0.98, 100.0), 1e-6)
    }

    @Test
    fun errorPercent_relativeToRealValue() {
        // +3 cm sobre 400 cm = 0,75 %
        assertEquals(0.75, MeasureMath.errorPercent(4.03, 400.0)!!, 1e-6)
    }

    @Test
    fun errorPercent_nullWhenRealIsNotPositive() {
        assertNull(MeasureMath.errorPercent(1.0, 0.0))
        assertNull(MeasureMath.errorPercent(1.0, -5.0))
    }
}

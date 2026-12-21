package com.mee.meetrena

import org.junit.Assert.assertEquals
import org.junit.Test

class MeasureDisplayUnitTest {

    private val eps = 1e-9

    @Test
    fun meter_cmPrecision_roundsToCentimeter() {
        val unit = MeasureDisplayUnitMeter(1)
        assertEquals(4.03, unit.getRounded(4.0272), eps)
        assertEquals(4.03, unit.getRounded(4.0251), eps)
    }

    @Test
    fun meter_tenCmPrecision_roundsToTenCentimeters() {
        // recomendado para largura de rua: 10 cm
        val unit = MeasureDisplayUnitMeter(10)
        assertEquals(4.00, unit.getRounded(4.03), eps)
        assertEquals(4.10, unit.getRounded(4.06), eps)
    }

    @Test
    fun meter_formatHasTwoDecimals() {
        // precisão de 1 cm mostra duas casas em metros
        assertEquals("1,00 m", MeasureDisplayUnitMeter(1).format(1.0).replace('.', ','))
    }

    @Test
    fun feetInch_oneFootIsTwelveInches() {
        val (feet, inches) = MeasureDisplayUnitFeetInch(1).getRounded(0.3048)
        assertEquals(1, feet)
        assertEquals(0, inches)
    }

    @Test
    fun feetInch_meterToFeetAndInches() {
        // 1 m = 3 pés e 3,37 polegadas -> 3 pés e 3 polegadas com passo de 1
        val (feet, inches) = MeasureDisplayUnitFeetInch(1).getRounded(1.0)
        assertEquals(3, feet)
        assertEquals(3, inches)
    }

    @Test
    fun feetInch_carriesWhenRoundingReachesTwelve() {
        // 0,3048 m - 0,1 polegada: arredonda para 12 e passa para o próximo pé
        val meters = 0.3048 * 1.0 - 0.1 * 0.0254
        val (feet, inches) = MeasureDisplayUnitFeetInch(1).getRounded(meters)
        assertEquals(1, feet)
        assertEquals(0, inches)
    }
}

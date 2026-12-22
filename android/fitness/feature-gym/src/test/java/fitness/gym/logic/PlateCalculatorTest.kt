package fitness.gym.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlateCalculatorTest {

    @Test
    fun `common loads on a 20 kg bar`() {
        assertEquals(listOf(25.0, 10.0, 2.5), PlateCalculator.load(95.0).perSideKg)
        assertEquals(listOf(20.0), PlateCalculator.load(60.0).perSideKg)
        assertEquals(listOf(25.0, 25.0, 25.0, 20.0, 1.25), PlateCalculator.load(212.5).perSideKg)
        val bar = PlateCalculator.load(20.0)
        assertEquals(emptyList<Double>(), bar.perSideKg)
        assertTrue(bar.exact)
    }

    @Test
    fun `the smallest step is two of the smallest plate`() {
        val load = PlateCalculator.load(22.5)
        assertEquals(listOf(1.25), load.perSideKg)
        assertEquals(22.5, load.totalKg, 0.0)
        assertTrue(load.exact)
    }

    @Test
    fun `a weight the plates cannot make loads as close as possible below it`() {
        val load = PlateCalculator.load(81.0)
        assertEquals(listOf(25.0, 5.0), load.perSideKg)
        assertEquals(80.0, load.totalKg, 0.0)
        assertEquals(1.0, load.shortKg, 1e-9)
        assertFalse(load.exact)
    }

    @Test
    fun `below the bar is flagged, not loaded`() {
        val load = PlateCalculator.load(15.0)
        assertTrue(load.belowBar)
        assertFalse(load.exact)
        assertEquals(emptyList<Double>(), load.perSideKg)
    }

    @Test
    fun `bar and plate set are configurable, in any order and with duplicates`() {
        val load = PlateCalculator.load(55.0, barKg = 15.0, platesKg = listOf(5.0, 20.0, 20.0, 0.0, -5.0))
        assertEquals(listOf(20.0), load.perSideKg)
        assertTrue(load.exact)
        // 2.5 kg steps with no float dust: 20 + 2 x (1.25 x 3) = 27.5
        assertEquals(listOf(1.25, 1.25, 1.25), PlateCalculator.load(27.5, platesKg = listOf(1.25)).perSideKg)
    }
}

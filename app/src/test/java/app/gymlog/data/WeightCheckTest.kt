package app.gymlog.data

import app.gymlog.data.WeightUnit.KG
import app.gymlog.data.WeightUnit.LB
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeightCheckTest {
    private fun set(weight: Double, unit: WeightUnit = KG, session: Long = 1, warmup: Boolean = false) =
        SetEntry(0, session, "x", 1, warmup, weight, unit, 8, 2, session * 1000, null)

    private fun warn(weight: Double, unit: WeightUnit, history: List<SetEntry>, step: Double = 2.5, assisted: Boolean = false) =
        WeightCheck.warning(weight, unit, history, step, assisted)

    @Test fun `a normal step is fine, a jump is not`() {
        val pulldown = listOf(set(75.0, LB, warmup = true), set(100.0, LB), set(115.0, LB))
        assertNull(warn(115.0, LB, pulldown, 10.0))
        assertNull(warn(125.0, LB, pulldown, 10.0))
        assertEquals("Check this: 30% more than your heaviest lately (115 lb).", warn(150.0, LB, pulldown, 10.0))
    }

    @Test fun `one step on a light weight is fine only up to a quarter`() {
        assertNull(warn(12.0, KG, listOf(set(10.0)), 2.0))
        assertTrue(warn(15.0, KG, listOf(set(10.0)), 5.0)!!.contains("50% more"))
    }

    @Test fun `kg and lb are compared as the same thing, and a mix-up shows`() {
        assertNull(warn(45.0, KG, listOf(set(100.0, LB))))
        assertTrue(warn(100.0, KG, listOf(set(100.0, LB)))!!.contains("120% more"))
        assertTrue(warn(45.0, LB, listOf(set(100.0, LB)))!!.contains("kg or lb?"))
    }

    @Test fun `only the last three sessions count, and not warm-ups`() {
        val history = listOf(set(100.0, session = 1), set(60.0, session = 2), set(60.0, session = 3), set(60.0, session = 4))
        assertTrue(warn(100.0, KG, history)!!.contains("heaviest lately (60 kg)"))
        assertTrue(warn(60.0, KG, listOf(set(60.0, warmup = true)))!!.startsWith("Never logged"))
    }

    @Test fun `assisted exercises turn round, and bodyweight says nothing`() {
        assertNull(warn(60.0, KG, listOf(set(40.0)), assisted = true))
        assertTrue(warn(20.0, KG, listOf(set(40.0)), assisted = true)!!.contains("50% less help"))
        assertNull(warn(0.0, KG, emptyList()))
    }

    @Test fun `weights go to what can be loaded, unless he has used them`() {
        assertEquals(65.0, WeightCheck.loadable(63.7, KG, "barbell", emptyList()), 0.0)
        assertEquals(62.5, WeightCheck.loadable(62.5, KG, "barbell", listOf(set(62.5))), 0.0)
        assertEquals(15.0, WeightCheck.loadable(15.0, KG, "barbell", emptyList()), 0.0)
        assertEquals(105.0, WeightCheck.loadable(103.0, LB, "cable", emptyList()), 0.0)
        assertEquals(17.5, WeightCheck.loadable(17.5, KG, "dumbbell", emptyList()), 0.0)
    }
}

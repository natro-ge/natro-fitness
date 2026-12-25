package app.gymlog.data

import app.gymlog.data.WeightUnit.LB
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** His hack squat: 160–170 lb at partial depth until 24 Dec, then 140 lb done right. */
class BaselinesTest {
    private fun set(session: Long, weight: Double, reps: Int, rir: Int, exercise: String = "Hack_Squat") =
        SetEntry(0, session, exercise, 1, false, weight, LB, reps, rir, session * 1000, null)

    private val old = listOf(set(9, 162.0, 10, 2), set(11, 170.0, 6, 0), set(16, 160.0, 12, 2))
    private val right = listOf(set(22, 140.0, 10, 2), set(22, 140.0, 8, 1), set(22, 140.0, 10, 1))
    private val bench = set(9, 100.0, 8, 1, "bench")
    private val baselines = mapOf("Hack_Squat" to 22_000L)

    @Test fun `sets before the baseline are left out, for that exercise only`() {
        assertEquals(listOf(bench) + right, Baselines.after(listOf(bench) + old + right, baselines))
        assertEquals(old + right, Baselines.after(old + right, emptyMap()))
    }

    @Test fun `the first set done right counts, to the millisecond`() {
        assertTrue(Baselines.counts(right[0], baselines))
        assertTrue(!Baselines.counts(right[0].copy(loggedAt = 21_999), baselines))
    }

    @Test fun `going back to the old weight is flagged only with the baseline`() {
        fun warn(history: List<SetEntry>) = WeightCheck.warning(170.0, LB, history, 10.0, assisted = false)
        assertNull(warn(old + right))
        assertEquals("Check this: 21% more than your heaviest lately (140 lb).", warn(Baselines.after(old + right, baselines)))
    }

    @Test fun `a small step up is a new best again`() {
        val next = set(23, 145.0, 10, 2).e1rmKg!!
        fun best(sets: List<SetEntry>) = sets.maxOf { it.e1rmKg!! }
        assertTrue(next < best(old + right))
        assertTrue(next > best(Baselines.after(old + right, baselines)))
    }
}

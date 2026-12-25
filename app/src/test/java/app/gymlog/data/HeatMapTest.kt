package app.gymlog.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** The same cases as Natro's server/tests/test_gym_heat.py, so the two maps agree. */
class HeatMapTest {
    @Test fun `split muscles follow the exercise`() {
        fun split(name: String, vararg credit: Pair<Muscle, Double>) = HeatMap.split(name, mapOf(*credit))
        assertEquals(mapOf(MapMuscle.UPPER_CHEST to 1.0, MapMuscle.LOWER_CHEST to 0.3), split("Incline Dumbbell Press", Muscle.CHEST to 1.0))
        assertEquals(mapOf(MapMuscle.LOWER_CHEST to 1.0, MapMuscle.UPPER_CHEST to 0.3), split("Barbell Bench Press", Muscle.CHEST to 1.0))
        assertEquals(mapOf(MapMuscle.LOWER_CHEST to 0.5), split("Weighted Dips", Muscle.CHEST to 0.5))
        assertEquals(mapOf(MapMuscle.TRAPS to 1.0), split("Barbell Shrug", Muscle.UPPER_BACK to 1.0))
        assertEquals(
            mapOf(MapMuscle.RHOMBOIDS to 1.0, MapMuscle.TRAPS to 0.5, MapMuscle.LATS to 0.5),
            split("Seated Cable Rows", Muscle.UPPER_BACK to 1.0, Muscle.LATS to 0.5),
        )
        assertEquals(mapOf(MapMuscle.OBLIQUES to 1.0), split("Russian Twist", Muscle.ABS to 1.0))
        assertEquals(mapOf(MapMuscle.ABDUCTORS to 1.0), split("Hip Abduction Machine", Muscle.GLUTES to 1.0))
    }

    @Test fun `targets come from the parent muscle`() {
        val t = HeatMap.targets(defaultTargets())
        assertEquals(Target(4.0, 8.0), t[MapMuscle.TRAPS])
        assertEquals(Target(6.0, 12.0), t[MapMuscle.UPPER_CHEST])
        assertEquals(Target(10.0, 20.0), t[MapMuscle.QUADS])
    }

    @Test fun `the colour is the week against the target`() {
        val t = Target(6.0, 12.0)
        assertEquals(
            listOf(HeatState.NONE, HeatState.UNDER_LOW, HeatState.UNDER_HIGH, HeatState.IN, HeatState.IN, HeatState.OVER),
            listOf(0.0, 2.9, 3.0, 6.0, 12.0, 12.5).map { HeatMap.state(it, t) },
        )
    }

    @Test fun `each of the 16 muscles opens one on the map`() {
        assertEquals(MapMuscle.RHOMBOIDS, MapMuscle.of(Muscle.UPPER_BACK))
        assertEquals(MapMuscle.ABS, MapMuscle.of(Muscle.ABS))
        Muscle.entries.forEach { assertEquals(it, MapMuscle.of(it).parent) }
    }
}

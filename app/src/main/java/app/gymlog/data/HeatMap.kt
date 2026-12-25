package app.gymlog.data

/**
 * The 20 muscles the Body tab's heat map shows: the same as Natro's Gym panel (its server/natro_agent/gym_heat.py),
 * so keep the two in step. The app itself still tracks 16 (credits, targets, the connector); the map splits four of
 * them by what the exercise is, and each split muscle's weekly target is its [parent]'s times [share].
 */
enum class MapMuscle(val label: String, val parent: Muscle, val share: Double = 1.0) {
    UPPER_CHEST("Upper chest", Muscle.CHEST, 0.6),
    LOWER_CHEST("Lower chest", Muscle.CHEST, 0.6),
    FRONT_DELTS("Front delts", Muscle.FRONT_DELTS),
    SIDE_DELTS("Side delts", Muscle.SIDE_DELTS),
    REAR_DELTS("Rear delts", Muscle.REAR_DELTS),
    TRAPS("Traps", Muscle.UPPER_BACK, 0.5),
    RHOMBOIDS("Rhomboids", Muscle.UPPER_BACK),
    LATS("Lats", Muscle.LATS),
    LOWER_BACK("Lower back", Muscle.LOWER_BACK),
    TRICEPS("Triceps", Muscle.TRICEPS),
    BICEPS("Biceps", Muscle.BICEPS),
    FOREARMS("Forearms", Muscle.FOREARMS),
    ABS("Abs", Muscle.ABS),
    OBLIQUES("Obliques", Muscle.ABS, 0.5),
    QUADS("Quads", Muscle.QUADS),
    HAMSTRINGS("Hamstrings", Muscle.HAMSTRINGS),
    GLUTES("Glutes", Muscle.GLUTES),
    ABDUCTORS("Outer hip", Muscle.GLUTES, 0.5),
    ADDUCTORS("Inner thigh", Muscle.ADDUCTORS),
    CALVES("Calves", Muscle.CALVES);

    val key: String get() = name.lowercase()

    companion object {
        fun of(key: String): MapMuscle? = entries.firstOrNull { it.key == key }

        /** The map's muscle to open for one of the app's 16 (the larger part of a split one). */
        fun of(muscle: Muscle): MapMuscle = entries.filter { it.parent == muscle }.maxBy { it.share }
    }
}

/** A muscle's colour on the map: its weekly sets against its target. */
enum class HeatState { NONE, UNDER_LOW, UNDER_HIGH, IN, OVER }

object HeatMap {

    fun state(perWeek: Double, target: Target): HeatState {
        val sets = Calc.r1(perWeek)
        return when {
            sets <= 0 -> HeatState.NONE
            sets > target.high -> HeatState.OVER
            sets >= target.low -> HeatState.IN
            sets < target.low / 2 -> HeatState.UNDER_LOW
            else -> HeatState.UNDER_HIGH
        }
    }

    fun targets(targets: Map<Muscle, Target>): Map<MapMuscle, Target> = MapMuscle.entries.associateWith { m ->
        val t = targets[m.parent] ?: Target(0.0, 0.0)
        Target(Calc.r1(t.low * m.share), Calc.r1(t.high * m.share))
    }

    /** An exercise's credit for the 16 muscles, as credit for the map's 20. */
    fun split(exerciseName: String, credit: Map<Muscle, Double>): Map<MapMuscle, Double> {
        val name = exerciseName.lowercase()
        fun has(vararg words: String) = words.any { it in name }
        val out = LinkedHashMap<MapMuscle, Double>()
        fun add(m: MapMuscle, v: Double) { if (v != 0.0) out[m] = (out[m] ?: 0.0) + v }
        for ((muscle, v) in credit) when (muscle) {
            Muscle.CHEST -> when {
                has("incline", "low to high", "low-to-high") -> {
                    add(MapMuscle.UPPER_CHEST, v); add(MapMuscle.LOWER_CHEST, v * 0.3)
                }
                has("decline", "dip", "high to low", "high-to-low") -> add(MapMuscle.LOWER_CHEST, v)
                else -> { add(MapMuscle.LOWER_CHEST, v); add(MapMuscle.UPPER_CHEST, v * 0.3) }
            }
            Muscle.UPPER_BACK ->
                if (has("shrug", "upright row")) add(MapMuscle.TRAPS, v)
                else { add(MapMuscle.RHOMBOIDS, v); if (has("row")) add(MapMuscle.TRAPS, v * 0.5) }
            Muscle.ABS -> add(
                if (has("oblique", "twist", "side bend", "woodchop", "wood chop", "side plank")) MapMuscle.OBLIQUES else MapMuscle.ABS, v,
            )
            Muscle.GLUTES -> add(if (has("abduct")) MapMuscle.ABDUCTORS else MapMuscle.GLUTES, v)
            else -> add(MapMuscle.of(muscle), v)
        }
        return out
    }
}

package app.gymlog.data

/** The 16 muscles the app tracks (heatmap, targets, stats). */
enum class Muscle(val label: String, val defaultLow: Double, val defaultHigh: Double) {
    CHEST("Chest", 10.0, 20.0),
    FRONT_DELTS("Front delts", 6.0, 12.0),
    SIDE_DELTS("Side delts", 10.0, 20.0),
    REAR_DELTS("Rear delts", 8.0, 16.0),
    TRICEPS("Triceps", 8.0, 16.0),
    BICEPS("Biceps", 8.0, 16.0),
    FOREARMS("Forearms", 4.0, 10.0),
    LATS("Lats", 10.0, 20.0),
    UPPER_BACK("Upper back", 8.0, 16.0),
    LOWER_BACK("Lower back", 4.0, 8.0),
    ABS("Abs", 6.0, 12.0),
    QUADS("Quads", 10.0, 20.0),
    HAMSTRINGS("Hamstrings", 8.0, 16.0),
    GLUTES("Glutes", 8.0, 16.0),
    ADDUCTORS("Adductors", 4.0, 10.0),
    CALVES("Calves", 8.0, 14.0);

    val key: String get() = name.lowercase()

    companion object {
        fun of(key: String): Muscle? = entries.firstOrNull { it.key == key || it.name == key }
    }
}

data class Target(val low: Double, val high: Double)

/**
 * How many sets each exercise credits to each muscle: the main muscle gets 1, helpers 0.5.
 * User overrides (Settings → Your data) replace the default for that exercise entirely.
 */
object MuscleCredit {

    private fun m(vararg pairs: Pair<Muscle, Double>) = pairs.toMap()

    private val PRESS = m(Muscle.CHEST to 1.0, Muscle.FRONT_DELTS to 0.5, Muscle.TRICEPS to 0.5)
    private val ROW = m(Muscle.UPPER_BACK to 1.0, Muscle.LATS to 0.5, Muscle.BICEPS to 0.5, Muscle.REAR_DELTS to 0.5)
    private val PULLDOWN = m(Muscle.LATS to 1.0, Muscle.BICEPS to 0.5)
    private val HACK = m(Muscle.QUADS to 1.0, Muscle.GLUTES to 0.5, Muscle.ADDUCTORS to 0.5)
    private val RDL = m(Muscle.HAMSTRINGS to 1.0, Muscle.GLUTES to 0.5, Muscle.LOWER_BACK to 0.5)
    private val HYPER = m(Muscle.LOWER_BACK to 1.0, Muscle.GLUTES to 0.5, Muscle.HAMSTRINGS to 0.5)
    private val SHOULDER_PRESS = m(Muscle.FRONT_DELTS to 1.0, Muscle.SIDE_DELTS to 0.5, Muscle.TRICEPS to 0.5)
    private val DIP = m(Muscle.TRICEPS to 1.0, Muscle.CHEST to 0.5, Muscle.FRONT_DELTS to 0.5)
    private val CURL = m(Muscle.BICEPS to 1.0, Muscle.FOREARMS to 0.5)

    /** Agreed mappings for the exercises in the user's log and plan. */
    private val explicit: Map<String, Map<Muscle, Double>> = mapOf(
        "Barbell_Bench_Press_-_Medium_Grip" to PRESS,
        "Smith_Machine_Bench_Press" to PRESS,
        "Smith_Machine_Incline_Bench_Press" to PRESS,
        "Incline_Dumbbell_Press" to PRESS,
        "Cable_Chest_Press" to PRESS,
        "Seated_Cable_Rows" to ROW,
        "Wide-Grip_Lat_Pulldown" to PULLDOWN,
        "Hack_Squat" to HACK,
        "Romanian_Deadlift" to RDL,
        "Hyperextensions_Back_Extensions" to HYPER,
        "Leverage_Shoulder_Press" to SHOULDER_PRESS,
        "Thigh_Adductor" to m(Muscle.ADDUCTORS to 1.0),
        "Barbell_Curl" to CURL,
        "Machine_Preacher_Curls" to CURL,
        "Standing_Inner-Biceps_Curl" to CURL,
        "Reverse_Machine_Flyes" to m(Muscle.REAR_DELTS to 1.0, Muscle.UPPER_BACK to 0.5),
        "Face_Pull" to m(Muscle.REAR_DELTS to 1.0, Muscle.UPPER_BACK to 0.5),
        "Side_Lateral_Raise" to m(Muscle.SIDE_DELTS to 1.0),
    )

    /** Default credit for an exercise, before user overrides. */
    fun defaults(ex: Exercise): Map<Muscle, Double> {
        explicit[ex.id]?.let { return it }
        val n = ex.name.lowercase()
        when {
            "dip" in n && "hip" !in n -> return DIP
            "curl" in n && "leg curl" !in n && "hamstring" !in n && "wrist" !in n -> return CURL
            "bench press" in n || ("incline" in n && "press" in n) -> if ("close-grip" !in n) return PRESS
            "calf" in n -> return m(Muscle.CALVES to 1.0)
            "leg curl" in n -> return m(Muscle.HAMSTRINGS to 1.0)
            "crunch" in n -> return m(Muscle.ABS to 1.0)
        }
        val out = LinkedHashMap<Muscle, Double>()
        fun add(dbMuscle: String, credit: Double) {
            val mus = fromDb(dbMuscle, n) ?: return
            out[mus] = maxOf(out[mus] ?: 0.0, credit)
        }
        ex.primaryMuscles.forEach { add(it, 1.0) }
        ex.secondaryMuscles.forEach { add(it, 0.5) }
        return out
    }

    /** free-exercise-db muscle name → tracked muscle. "shoulders" is split by exercise name. */
    fun fromDb(dbMuscle: String, exerciseNameLower: String = ""): Muscle? = when (dbMuscle) {
        "chest" -> Muscle.CHEST
        "shoulders" -> when {
            listOf("rear", "reverse fl", "face pull", "reverse pec", "back fly", "back flye").any { it in exerciseNameLower } -> Muscle.REAR_DELTS
            listOf("lateral raise", "side lateral", "side raise", "upright row", "lateral").any { it in exerciseNameLower } -> Muscle.SIDE_DELTS
            else -> Muscle.FRONT_DELTS
        }
        "triceps" -> Muscle.TRICEPS
        "biceps" -> Muscle.BICEPS
        "forearms" -> Muscle.FOREARMS
        "lats" -> Muscle.LATS
        "middle back", "traps" -> Muscle.UPPER_BACK
        "lower back" -> Muscle.LOWER_BACK
        "abdominals" -> Muscle.ABS
        "quadriceps" -> Muscle.QUADS
        "hamstrings" -> Muscle.HAMSTRINGS
        "glutes", "abductors" -> Muscle.GLUTES
        "adductors" -> Muscle.ADDUCTORS
        "calves" -> Muscle.CALVES
        else -> null
    }

    /** The muscle that gets the 1.0 credit (or the largest), for grouping. */
    fun main(credit: Map<Muscle, Double>): Muscle? = credit.maxByOrNull { it.value }?.key
}

/** Weekly hard-set targets per muscle, with user overrides. */
fun defaultTargets(): Map<Muscle, Target> = Muscle.entries.associateWith { Target(it.defaultLow, it.defaultHigh) }

package app.gymlog.data

/** User-facing muscle groups mapped to the muscle names used by free-exercise-db. */
object MuscleGroups {
    val map: Map<String, List<String>> = linkedMapOf(
        "Chest" to listOf("chest"),
        "Back" to listOf("lats", "middle back", "lower back", "traps"),
        "Shoulders" to listOf("shoulders"),
        "Biceps" to listOf("biceps"),
        "Triceps" to listOf("triceps"),
        "Quads" to listOf("quadriceps"),
        "Hamstrings" to listOf("hamstrings"),
        "Glutes" to listOf("glutes", "abductors", "adductors"),
        "Calves" to listOf("calves"),
        "Abs" to listOf("abdominals"),
        "Forearms" to listOf("forearms"),
    )

    val all: List<String> get() = map.keys.toList()

    fun musclesFor(groups: List<String>): Set<String> = groups.flatMap { map[it].orEmpty() }.toSet()

    fun groupOf(muscle: String): String? = map.entries.firstOrNull { muscle in it.value }?.key
}

object Splits {
    const val FREESTYLE = "Freestyle"

    val rotation = listOf("Push", "Pull", "Legs")

    val groups: Map<String, List<String>> = mapOf(
        "Push" to listOf("Chest", "Shoulders", "Triceps"),
        "Pull" to listOf("Back", "Biceps", "Forearms"),
        "Legs" to listOf("Quads", "Hamstrings", "Glutes", "Calves", "Abs"),
    )

    /** Next day in the rotation. Freestyle sessions never advance it, so pass the last non-freestyle split. */
    fun next(lastSplit: String?): String {
        val i = rotation.indexOf(lastSplit)
        return if (i < 0) rotation.first() else rotation[(i + 1) % rotation.size]
    }
}

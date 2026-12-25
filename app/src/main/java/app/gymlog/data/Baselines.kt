package app.gymlog.data

/**
 * Strength baselines: an exercise he used to do wrong (or on another machine) can count from a date on. Its older sets
 * stay in the log and still count for volume and recovery, as they were real work, but nothing about strength looks at
 * them: bests, estimated 1RM, progress, weight checks, the weight filled in, and what Claude and Natro plan from.
 */
object Baselines {
    fun counts(s: SetEntry, baselines: Map<String, Long>): Boolean = baselines[s.exerciseId].let { it == null || s.loggedAt >= it }

    fun after(sets: List<SetEntry>, baselines: Map<String, Long>): List<SetEntry> =
        if (baselines.isEmpty()) sets else sets.filter { counts(it, baselines) }
}

package app.gymlog.data

import kotlin.math.max

/**
 * How recovered each muscle is, worked out from the sets logged, so "I haven't rested chest" doesn't need saying.
 *
 * Each working set leaves fatigue on the muscles it credits (main muscle 1, helpers 0.5, as everywhere else),
 * weighted by effort: a hard set (RIR 0–2) 1, an easy one (RIR 3+) 0.5, unrated 0.75. The fatigue fades in a straight
 * line over the muscle's window: 72 h for the big ones, 48 h for the small ones. What's left now is the [load].
 */
object Recovery {

    enum class Status(val label: String) { READY("Ready"), RECOVERING("Recovering"), TIRED("Not recovered") }

    data class Row(
        val muscle: Muscle,
        /** Fatigue left now, in set-equivalents. */
        val load: Double,
        val status: Status,
        /** When it's back under the "recovering" line; null when it already is. */
        val readyAt: Long?,
        /** Last time a set credited it at all; null when never in the data. */
        val lastTrainedAt: Long?,
    )

    /** At or above this the muscle is still recovering; at or above [TIRED_AT] it isn't recovered. */
    const val RECOVERING_AT = 1.5
    const val TIRED_AT = 4.0

    private val BIG = setOf(
        Muscle.CHEST, Muscle.LATS, Muscle.UPPER_BACK, Muscle.LOWER_BACK,
        Muscle.QUADS, Muscle.HAMSTRINGS, Muscle.GLUTES,
    )

    fun windowHours(m: Muscle): Double = if (m in BIG) 72.0 else 48.0

    private fun effort(s: SetEntry): Double = when {
        s.warmup -> 0.0
        s.rir == null -> 0.75
        s.rir <= 2 -> 1.0
        else -> 0.5
    }

    fun of(d: TrainingData, now: Long = System.currentTimeMillis()): List<Row> {
        val since = now - 72 * 3_600_000L
        val recent = d.sets.filter { !it.warmup && it.loggedAt in since..now }
        val last = HashMap<Muscle, Long>()
        for (s in d.sets) if (!s.warmup && s.loggedAt <= now) for (m in d.credit(s.exerciseId).keys) {
            if ((last[m] ?: 0L) < s.loggedAt) last[m] = s.loggedAt
        }

        fun loadAt(m: Muscle, at: Long): Double = recent.sumOf { s ->
            val c = d.credit(s.exerciseId)[m] ?: return@sumOf 0.0
            val h = (at - s.loggedAt) / 3_600_000.0
            c * effort(s) * max(0.0, 1 - h / windowHours(m))
        }

        return Muscle.entries.map { m ->
            val load = loadAt(m, now)
            val status = when {
                load >= TIRED_AT -> Status.TIRED
                load >= RECOVERING_AT -> Status.RECOVERING
                else -> Status.READY
            }
            // Step forward an hour at a time until it's under the line (the load only falls).
            val readyAt = if (status == Status.READY) null else
                (1..96).map { now + it * 3_600_000L }.firstOrNull { loadAt(m, it) < RECOVERING_AT }
            Row(m, Calc.r1(load), status, readyAt, last[m])
        }
    }

    /** One line per muscle that isn't ready, for Claude: "Chest: not recovered (5.5 sets left, ready Fri 14:00)". */
    fun describe(rows: List<Row>, now: Long = System.currentTimeMillis()): String = buildString {
        val notReady = rows.filter { it.status != Status.READY }
        if (notReady.isEmpty()) { appendLine("Every muscle is recovered."); return@buildString }
        for (r in notReady.sortedByDescending { it.load }) {
            append("- ${r.muscle.label}: ${r.status.label.lowercase()} (${fmt1(r.load)} hard-set equivalents of fatigue left")
            r.lastTrainedAt?.let { append(", last trained ${hoursAgo(now, it)} h ago") }
            r.readyAt?.let { append(", ready ${Dates.withDow(it)} ${app.gymlog.vault.Markdown.time(it)}") }
            appendLine(")")
        }
        val ready = rows.filter { it.status == Status.READY }.map { it.muscle.label }
        if (ready.isNotEmpty()) appendLine("- Recovered: ${ready.joinToString(", ")}")
    }

    private fun hoursAgo(now: Long, at: Long) = ((now - at) / 3_600_000L).coerceAtLeast(0)
}

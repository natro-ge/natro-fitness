package app.gymlog.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import kotlin.math.max
import kotlin.math.round

// ------------------------------------------------------------------ filters (shared by Body, Progress, Stats)

sealed class RangeOption {
    data class Weeks(val n: Int) : RangeOption()
    data object All : RangeOption()
    data class Custom(val from: LocalDate, val to: LocalDate) : RangeOption()

    val label: String
        get() = when (this) {
            is Weeks -> if (n == 1) "Last 7 days" else "Last $n weeks"
            All -> "All time"
            is Custom -> "${Dates.short(from)} – ${Dates.short(to)}"
        }
}

data class Filters(
    val range: RangeOption = RangeOption.Weeks(4),
    /** true = only hard sets (RIR 0–2); false = all working sets. */
    val hardOnly: Boolean = true,
    /** null = all days. */
    val split: String? = null,
    /** null = all gyms. */
    val gym: String? = null,
)

/** One filter state for every chart, so a range picked on Body stays picked on Progress and Stats. */
object FilterState {
    var filters by mutableStateOf(Filters())
}

/** A resolved date range: [from, to] inclusive, in local days. */
data class Span(val from: LocalDate, val to: LocalDate) {
    val days: Int get() = (ChronoUnit.DAYS.between(from, to) + 1).toInt().coerceAtLeast(1)
    val weeks: Double get() = days / 7.0
    val fromMs: Long get() = Dates.startMs(from)
    val toMsExclusive: Long get() = Dates.startMs(to.plusDays(1))
    fun contains(ms: Long) = ms >= fromMs && ms < toMsExclusive
}

object Dates {
    val zone: ZoneId get() = ZoneId.systemDefault()
    fun day(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    fun startMs(d: LocalDate): Long = d.atStartOfDay(zone).toInstant().toEpochMilli()
    fun today(): LocalDate = LocalDate.now(zone)
    fun weekStart(d: LocalDate): LocalDate = d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    private val months = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
    private val dows = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    fun short(d: LocalDate) = "${d.dayOfMonth} ${months[d.monthValue - 1]}"
    fun dowShort(d: LocalDate) = dows[d.dayOfWeek.value - 1]
    fun withDow(d: LocalDate) = "${dowShort(d)} ${short(d)}"
    fun withDow(ms: Long) = withDow(day(ms))
}

// ------------------------------------------------------------------ data snapshot

/**
 * Everything the charts need, read once per change. Hidden sessions are dropped here,
 * so every chart, tile and list ignores them.
 */
class TrainingData(
    val sessions: List<Session>,
    val sets: List<SetEntry>,
    private val catalog: Catalog,
    private val overrides: Map<String, Map<Muscle, Double>>,
    val targets: Map<Muscle, Target>,
    /** Exercise id -> the first moment its sets count for strength (see [Baselines]). */
    val baselines: Map<String, Long> = emptyMap(),
) {
    /** The sets strength is judged by: bests, estimated 1RM, progress. Volume and recovery use all of [sets]. */
    val strengthSets: List<SetEntry> = Baselines.after(sets, baselines)

    val sessionById: Map<Long, Session> = sessions.associateBy { it.id }
    private val creditCache = HashMap<String, Map<Muscle, Double>>()

    fun exercise(id: String): Exercise? = catalog.byId(id)
    fun name(id: String): String = catalog.byId(id)?.name ?: id

    fun credit(exerciseId: String): Map<Muscle, Double> = creditCache.getOrPut(exerciseId) {
        overrides[exerciseId] ?: catalog.byId(exerciseId)?.let { MuscleCredit.defaults(it) } ?: emptyMap()
    }

    private val mapCreditCache = HashMap<String, Map<MapMuscle, Double>>()

    /** [credit], split into the heat map's 20 muscles. */
    fun mapCredit(exerciseId: String): Map<MapMuscle, Double> =
        mapCreditCache.getOrPut(exerciseId) { HeatMap.split(name(exerciseId), credit(exerciseId)) }

    val mapTargets: Map<MapMuscle, Target> = HeatMap.targets(targets)

    fun isAssisted(exerciseId: String) = name(exerciseId).lowercase().contains("assisted")

    /** Range covering all logged data (for "All time"). */
    fun firstDay(): LocalDate = sessions.minOfOrNull { it.startedAt }?.let { Dates.day(it) } ?: Dates.today()

    fun span(range: RangeOption): Span {
        val today = Dates.today()
        return when (range) {
            // Don't count days before the first logged session, or a new log looks under-trained.
            is RangeOption.Weeks -> Span(maxOf(today.minusDays(range.n * 7L - 1), minOf(firstDay(), today)), today)
            RangeOption.All -> Span(minOf(firstDay(), today), today)
            is RangeOption.Custom -> Span(range.from, range.to)
        }
    }

    /** Sessions passing the date/split/gym filters. */
    fun sessionsIn(f: Filters, span: Span = span(f.range)): List<Session> = sessions.filter { s ->
        span.contains(s.startedAt) &&
            (f.split == null || s.split == f.split) &&
            (f.gym == null || s.gym == f.gym)
    }

    /** Working sets (or hard sets) passing the filters. */
    fun setsIn(f: Filters, span: Span = span(f.range)): List<SetEntry> {
        val ids = sessionsIn(f, span).map { it.id }.toHashSet()
        return sets.filter { it.sessionId in ids && counts(it, f.hardOnly) }
    }

    val gyms: List<String> get() = sessions.mapNotNull { it.gym }.distinct().sorted()
    val splits: List<String> get() = (Splits.rotation + sessions.map { it.split }).distinct()

    companion object {
        fun isHard(s: SetEntry) = !s.warmup && s.rir != null && s.rir <= 2
        fun counts(s: SetEntry, hardOnly: Boolean) = !s.warmup && (!hardOnly || isHard(s))

        fun load(db: Db, catalog: Catalog): TrainingData {
            val sessions = db.allSessions().filter { !it.hidden }
            val ids = sessions.map { it.id }.toHashSet()
            val sets = db.allSets().filter { it.sessionId in ids }
            return TrainingData(sessions, sets, catalog, db.muscleOverrides(), db.targets(), db.baselines())
        }
    }
}

// ------------------------------------------------------------------ calculations

object Calc {

    fun r1(v: Double) = round(v * 10) / 10

    /** Total set credit per muscle. */
    fun muscleTotals(d: TrainingData, sets: List<SetEntry>): Map<Muscle, Double> {
        val out = Muscle.entries.associateWith { 0.0 }.toMutableMap()
        for (s in sets) for ((m, c) in d.credit(s.exerciseId)) out[m] = out[m]!! + c
        return out
    }

    /** Total set credit per muscle on the heat map. */
    fun mapTotals(d: TrainingData, sets: List<SetEntry>): Map<MapMuscle, Double> {
        val out = MapMuscle.entries.associateWith { 0.0 }.toMutableMap()
        for (s in sets) for ((m, c) in d.mapCredit(s.exerciseId)) out[m] = out[m]!! + c
        return out
    }

    /** Weekly figure = total × 7 / days in range. */
    fun weekly(total: Double, span: Span) = total * 7.0 / span.days

    /** Per-week totals for one muscle (Monday weeks) across the span. */
    fun weeklySeries(d: TrainingData, sets: List<SetEntry>, span: Span, muscle: MapMuscle?): List<Pair<LocalDate, Double>> {
        val weeks = generateSequence(Dates.weekStart(span.from)) { it.plusWeeks(1) }.takeWhile { !it.isAfter(span.to) }.toList()
        val out = LinkedHashMap<LocalDate, Double>().apply { weeks.forEach { put(it, 0.0) } }
        for (s in sets) {
            val w = Dates.weekStart(Dates.day(s.loggedAt))
            val c = if (muscle == null) 1.0 else d.mapCredit(s.exerciseId)[muscle] ?: 0.0
            if (c > 0 && w in out) out[w] = out[w]!! + c
        }
        return out.toList()
    }

    data class ExerciseShare(val exerciseId: String, val credit: Double, val sets: Int, val total: Double)

    /** Exercises that train [m], with how much they contributed in [sets]. */
    fun exercisesFor(d: TrainingData, m: Muscle, sets: List<SetEntry>) = shares(sets) { d.credit(it)[m] }

    fun exercisesFor(d: TrainingData, m: MapMuscle, sets: List<SetEntry>) = shares(sets) { d.mapCredit(it)[m] }

    private fun shares(sets: List<SetEntry>, credit: (String) -> Double?): List<ExerciseShare> =
        sets.groupBy { it.exerciseId }.mapNotNull { (id, ss) ->
            val c = credit(id) ?: return@mapNotNull null
            if (c <= 0) null else ExerciseShare(id, c, ss.size, c * ss.size)
        }.sortedByDescending { it.total }

    data class Lagging(val muscle: Muscle, val perWeek: Double, val target: Target)

    /** Muscles below the low end of their weekly hard-set target over the last [weeks] weeks. */
    fun underTarget(d: TrainingData, weeks: Int = 4): List<Lagging> {
        val f = Filters(range = RangeOption.Weeks(weeks), hardOnly = true)
        val span = d.span(f.range)
        val totals = muscleTotals(d, d.setsIn(f, span))
        return Muscle.entries.map { Lagging(it, weekly(totals[it]!!, span), d.targets[it]!!) }
            .filter { it.perWeek < it.target.low }
            .sortedBy { it.perWeek / it.target.low }
    }

    // ---------- sessions ----------

    fun minutes(s: Session, sets: List<SetEntry>): Long {
        val end = s.endedAt ?: sets.filter { it.sessionId == s.id }.maxOfOrNull { it.loggedAt } ?: s.startedAt
        return max(0, (end - s.startedAt) / 60000)
    }

    data class RirMix(val r0: List<SetEntry>, val r1: List<SetEntry>, val r2: List<SetEntry>, val r3: List<SetEntry>, val unknown: List<SetEntry>) {
        val rated: Int get() = r0.size + r1.size + r2.size + r3.size
    }

    fun rirMix(sets: List<SetEntry>): RirMix {
        val w = sets.filter { !it.warmup }
        return RirMix(
            w.filter { it.rir == 0 }, w.filter { it.rir == 1 }, w.filter { it.rir == 2 },
            w.filter { (it.rir ?: -1) >= 3 }, w.filter { it.rir == null },
        )
    }

    // ---------- personal records ----------

    data class Pr(val set: SetEntry, val e1rm: Double, val previous: Double?)

    /** Sets that beat the previous best estimated 1RM for their exercise, newest first. */
    fun prs(d: TrainingData): List<Pr> {
        val out = ArrayList<Pr>()
        for ((id, ss) in d.strengthSets.filter { !it.warmup }.groupBy { it.exerciseId }) {
            if (d.isAssisted(id)) continue
            var best: Double? = null
            for ((_, day) in ss.sortedBy { it.loggedAt }.groupBy { it.sessionId }) {
                val top = day.filter { it.e1rmKg != null }.maxByOrNull { it.e1rmKg!! } ?: continue
                val e = top.e1rmKg!!
                if (best == null || e > best + 0.05) {
                    if (best != null) out += Pr(top, e, best)
                    best = e
                }
            }
        }
        return out.sortedByDescending { it.set.loggedAt }
    }

    // ---------- strength series ----------

    enum class Measure(val label: String) { E1RM("Est. 1RM"), TOP("Top set"), VOLUME("Volume"), REPS("Reps") }

    data class Point(val day: LocalDate, val sessionId: Long, val value: Double, val pr: Boolean, val sets: List<SetEntry>, val label: String)

    fun strengthSeries(d: TrainingData, exerciseId: String, measure: Measure, fixedKg: Double? = null): List<Point> {
        val working = d.strengthSets.filter { it.exerciseId == exerciseId && !it.warmup }
        val out = ArrayList<Point>()
        var best = Double.NEGATIVE_INFINITY
        for ((sid, ss) in working.sortedBy { it.loggedAt }.groupBy { it.sessionId }) {
            val (value, label) = when (measure) {
                Measure.E1RM -> {
                    if (d.isAssisted(exerciseId)) continue
                    val top = ss.filter { it.e1rmKg != null }.maxByOrNull { it.e1rmKg!! } ?: continue
                    top.e1rmKg!! to "${top.short()} · est. ${fmt1(top.e1rmKg!!)} kg"
                }
                Measure.TOP -> {
                    val top = if (d.isAssisted(exerciseId)) ss.minByOrNull { it.weightKg } else ss.maxByOrNull { it.weightKg * 1000 + it.reps }
                    if (top == null) continue
                    top.weightKg to top.short()
                }
                Measure.VOLUME -> ss.sumOf { it.volumeKg } to "${ss.size} sets · ${fmt(r1(ss.sumOf { it.volumeKg }))} kg"
                Measure.REPS -> {
                    val w = fixedKg ?: continue
                    val at = ss.filter { kotlin.math.abs(it.weightKg - w) < 0.3 }.maxByOrNull { it.reps } ?: continue
                    at.reps.toDouble() to at.short()
                }
            }
            val pr = value > best + 1e-6 && out.isNotEmpty()
            if (value > best) best = value
            out += Point(Dates.day(ss.first().loggedAt), sid, value, pr, ss, label)
        }
        return out
    }

    /** Weights (kg, rounded) this exercise was done at, most used first — for "reps at a fixed weight". */
    fun weightsUsed(d: TrainingData, exerciseId: String): List<Pair<Double, String>> =
        d.strengthSets.filter { it.exerciseId == exerciseId && !it.warmup }
            .groupBy { r1(it.weightKg) }
            .entries.sortedByDescending { it.value.size }
            .map { (kg, ss) -> kg to "${fmt(ss.first().weight)} ${ss.first().unit.label}" }

    /**
     * Strength index: for each exercise, best e1RM per session relative to its first session (= 100),
     * counted from its strength baseline when it has one.
     * On each day the index is the average of every exercise's latest ratio, so one missed lift
     * doesn't drag the line down.
     */
    fun strengthIndex(d: TrainingData, exerciseIds: Collection<String>): List<Pair<LocalDate, Double>> {
        val perEx = exerciseIds.filter { !d.isAssisted(it) }.associateWith { id ->
            d.strengthSets.filter { it.exerciseId == id && !it.warmup && it.e1rmKg != null }
                .groupBy { Dates.day(it.loggedAt) }
                .mapValues { (_, ss) -> ss.maxOf { it.e1rmKg!! } }
                .toSortedMap()
        }.filterValues { it.size >= 1 }
        if (perEx.isEmpty()) return emptyList()
        val days = perEx.values.flatMap { it.keys }.distinct().sorted()
        val latest = HashMap<String, Double>()
        return days.map { day ->
            for ((id, m) in perEx) m[day]?.let { latest[id] = it / m.values.first() * 100 }
            day to latest.values.average()
        }
    }

    // ---------- grouping for Stats ----------

    data class Row(val label: String, val value: Double, val target: Target?, val sets: List<SetEntry>, val suffix: String = "")
}

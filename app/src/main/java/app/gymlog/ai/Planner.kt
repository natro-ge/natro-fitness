package app.gymlog.ai

import android.content.Context
import app.gymlog.data.Calc
import app.gymlog.data.DayTemplates
import app.gymlog.data.Dates
import app.gymlog.data.Filters
import app.gymlog.data.Muscle
import app.gymlog.data.RangeOption
import app.gymlog.data.TrainingData
import app.gymlog.data.WeightCheck
import app.gymlog.data.WeightUnit
import app.gymlog.data.fmt
import app.gymlog.data.fmt1
import app.gymlog.data.rirLabel
import app.gymlog.session.PlanTarget
import app.gymlog.session.SessionController
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class Warmup(val weight: Double, val unit: WeightUnit, val reps: Int)

data class PlannedExercise(
    val exerciseId: String,
    val name: String,
    val sets: Int,
    val repsLow: Int,
    val repsHigh: Int,
    val rirTarget: String,
    val weight: Double,
    val unit: WeightUnit,
    val warmups: List<Warmup>,
    val cue: String,
    val reason: String,
) {
    /** With weights that can be loaded (see [WeightCheck.loadable]). */
    fun loadable(): PlannedExercise {
        val c = SessionController
        val equipment = c.catalog.byId(exerciseId)?.equipment
        val history = c.db.strengthSets(exerciseId)
        return copy(
            weight = WeightCheck.loadable(weight, unit, equipment, history),
            warmups = warmups.map { it.copy(weight = WeightCheck.loadable(it.weight, it.unit, equipment, history)) },
        )
    }

    /** A line when the weight is far from what he lifted lately, else null. */
    fun weightWarning(): String? {
        val c = SessionController
        val ex = c.catalog.byId(exerciseId) ?: return null
        return WeightCheck.warning(weight, unit, c.db.strengthSets(exerciseId), c.stepFor(ex, unit),
            assisted = ex.name.lowercase().contains("assisted"))
    }

    fun toTarget() = PlanTarget(exerciseId, sets, repsLow, repsHigh, weight, unit, rirTarget, cue, reason)

    fun toJson(): JSONObject = JSONObject()
        .put("exercise_id", exerciseId).put("name", name).put("sets", sets)
        .put("reps_low", repsLow).put("reps_high", repsHigh).put("rir_target", rirTarget)
        .put("weight", weight).put("unit", unit.label)
        .put("warmups", JSONArray().apply { warmups.forEach { put(JSONObject().put("weight", it.weight).put("unit", it.unit.label).put("reps", it.reps)) } })
        .put("cue", cue).put("reason", reason)

    companion object {
        fun fromJson(o: JSONObject): PlannedExercise {
            val w = o.optJSONArray("warmups") ?: JSONArray()
            return PlannedExercise(
                exerciseId = o.getString("exercise_id"),
                name = o.optString("name", o.getString("exercise_id")),
                sets = o.optInt("sets", 3).coerceIn(1, 10),
                repsLow = o.optInt("reps_low", 8).coerceIn(1, 50),
                repsHigh = o.optInt("reps_high", o.optInt("reps_low", 10)).coerceIn(1, 50),
                rirTarget = o.optString("rir_target", "1–2"),
                weight = o.optDouble("weight", 0.0).takeIf { !it.isNaN() } ?: 0.0,
                unit = unitOf(o.optString("unit")),
                warmups = (0 until w.length()).map { i ->
                    val x = w.getJSONObject(i)
                    Warmup(x.optDouble("weight", 0.0), unitOf(x.optString("unit")), x.optInt("reps", 8))
                },
                cue = o.optString("cue"),
                reason = o.optString("reason"),
            )
        }

        private fun unitOf(s: String) = if (s.equals("lb", true) || s.equals("lbs", true)) WeightUnit.LB else WeightUnit.KG
    }
}

data class DayPlan(
    val split: String,
    val exercises: List<PlannedExercise>,
    val note: String,
    val createdAt: Long,
    val weeksUsed: Int,
    /** True when the user changed it after Claude made it. */
    val edited: Boolean = false,
    /** His note to Claude for this plan ("left knee hurts"), empty when none. */
    val asked: String = "",
) {
    fun toJson(): JSONObject = JSONObject().put("split", split).put("note", note).put("created_at", createdAt)
        .put("weeks", weeksUsed).put("edited", edited).put("asked", asked)
        .put("exercises", JSONArray().apply { exercises.forEach { put(it.toJson()) } })

    companion object {
        fun fromJson(o: JSONObject): DayPlan {
            val arr = o.getJSONArray("exercises")
            return DayPlan(
                split = o.getString("split"),
                exercises = (0 until arr.length()).map { PlannedExercise.fromJson(arr.getJSONObject(it)) },
                note = o.optString("note", o.optString("plan_note")),
                createdAt = o.optLong("created_at", System.currentTimeMillis()),
                weeksUsed = o.optInt("weeks", 4),
                edited = o.optBoolean("edited", false),
                asked = o.optString("asked"),
            )
        }
    }
}

/** Saves the last plan per day, so it opens offline at the gym. */
class PlanCache(context: Context) {
    private val dir = File(context.filesDir, "plans").apply { mkdirs() }
    private fun file(split: String) = File(dir, split.lowercase().replace(Regex("[^a-z0-9]"), "_") + ".json")

    fun load(split: String): DayPlan? = try {
        file(split).takeIf { it.exists() }?.readText()?.let { DayPlan.fromJson(JSONObject(it)) }
    } catch (_: Exception) {
        null
    }

    fun save(plan: DayPlan) {
        file(plan.split).writeText(plan.toJson().toString())
    }

    fun delete(split: String) {
        file(split).delete()
    }
}

/** Builds Claude's input from the app's own data. Pure text; no network. */
object PlanPrompt {

    const val SYSTEM = """You are a strength coach planning one gym session for a lifter who logs every set in an app.
Use the training history to pick today's working weights: progress a lift when the last session's sets were at or above the top of the rep range with 2+ reps in reserve, hold it when the lifter was close to the limit, and reduce it if reps dropped or effort hit failure early.
Respect the lifter's current plan for today's day: keep its exercises and order unless there is a clear reason (an under-trained muscle, a stalled lift), and say why in "reason" when you change something.
Weights must be in the unit the lifter uses on that machine (shown in the history) and must be loadable: barbell lifts use a 20 kg bar with plates of 25, 20, 15, 10, 5 and 2.5 kg per side; dumbbells usually go up in 2–2.5 kg steps; lb machines in 5–10 lb steps.
Effort is reps in reserve (RIR): 0 = failure, 3 = three or more left. Compound sets target RIR 1–2; isolation work RIR 0–1.
Give 1–3 warm-up sets for the first heavy compound lifts (none for isolation work). Keep cues to one short sentence and reasons to one sentence that cites the numbers from the history.
Plan around what the lifter tells you. Limits in force (injuries, "no overhead pressing") are hard rules: leave out or replace whatever they rule out, and say so in "reason". A note for today ("short on time", "chest is sore", "skip legs") outranks the usual plan. Never include an exercise the gym doesn't have.
Recovery is worked out from the logged sets: give a muscle that isn't recovered no direct work today (swap or drop that exercise, or cut it to one lighter set if it's only a helper), and go easier on one that's still recovering. A muscle that's recovered and under its weekly target is a good place for the freed-up sets.
Use only exercise_id values from the list provided. The plan note is one or two sentences on the main focus of today's session, and names what you changed for the lifter's note, limits or recovery."""

    /** JSON schema for structured output: every plan parses. */
    val schema: JSONObject by lazy {
        fun obj(props: JSONObject, required: List<String>) = JSONObject()
            .put("type", "object").put("properties", props)
            .put("required", JSONArray(required)).put("additionalProperties", false)
        fun t(type: String) = JSONObject().put("type", type)
        val unit = JSONObject().put("type", "string").put("enum", JSONArray(listOf("kg", "lb")))
        val warm = obj(JSONObject().put("weight", t("number")).put("unit", unit).put("reps", t("integer")), listOf("weight", "unit", "reps"))
        val ex = obj(
            JSONObject()
                .put("exercise_id", t("string")).put("name", t("string"))
                .put("sets", t("integer")).put("reps_low", t("integer")).put("reps_high", t("integer"))
                .put("rir_target", t("string"))
                .put("weight", t("number")).put("unit", unit)
                .put("warmups", JSONObject().put("type", "array").put("items", warm))
                .put("cue", t("string")).put("reason", t("string")),
            listOf("exercise_id", "name", "sets", "reps_low", "reps_high", "rir_target", "weight", "unit", "warmups", "cue", "reason"),
        )
        obj(
            JSONObject().put("plan_note", t("string")).put("exercises", JSONObject().put("type", "array").put("items", ex)),
            listOf("plan_note", "exercises"),
        )
    }

    data class Input(val text: String, val weeks: Int)

    /** What's true today besides the history: his note, the gym he's at (or last used), limits and recovery. */
    data class Today(
        val note: String = "",
        val gym: String? = null,
        val limits: List<app.gymlog.data.Limit> = emptyList(),
        val missing: List<app.gymlog.data.Missing> = emptyList(),
    ) {
        val missingIds: Set<String> get() = missing.map { it.exerciseId }.toSet()

        companion object {
            /** Read from the app's own data. Call on the main thread. */
            fun now(note: String = ""): Today {
                val c = SessionController
                val gym = c.currentGym()
                return Today(note.trim(), gym, c.db.limits(), gym?.let { c.db.missingAt(it) }.orEmpty())
            }
        }
    }

    /** The parts both the day plan and a mid-workout change send: limits, today's gym, recovery. */
    fun appendToday(sb: StringBuilder, d: TrainingData, t: Today) {
        if (t.limits.isNotEmpty()) {
            sb.appendLine("## Limits in force (hard rules)")
            t.limits.forEach { l ->
                sb.appendLine("- ${l.text}" + (l.untilMs?.let { " (until ${Dates.withDow(it)})" } ?: " (until he removes it)"))
            }
            sb.appendLine()
        }
        if (t.gym != null) {
            sb.appendLine("## Gym: ${t.gym}")
            if (t.missing.isEmpty()) sb.appendLine("Nothing marked as unavailable here.")
            else {
                sb.appendLine("Not available here (never plan these):")
                t.missing.forEach { m -> sb.appendLine("- ${d.name(m.exerciseId)} [${m.exerciseId}]" + (m.note?.let { " — $it" } ?: "")) }
            }
            sb.appendLine()
        }
        sb.appendLine("## Recovery now (from logged sets: hard set 1, easy 0.5, fading over 72 h for big muscles, 48 h for small)")
        sb.append(app.gymlog.data.Recovery.describe(app.gymlog.data.Recovery.of(d)))
        sb.appendLine()
    }

    /**
     * Exercises Claude may use: the day templates, everything he has logged, and catalog alternatives for the muscles
     * those train (so a limit or a missing machine has somewhere to go), minus what this gym doesn't have.
     */
    fun allowed(d: TrainingData, base: Collection<String>, t: Today, extraPerMuscle: Int = 6): List<String> {
        val c = SessionController
        val usage = c.db.usageCounts()
        val known = (base + d.sets.map { it.exerciseId } + listOf("Face_Pull")).distinct().filter { c.catalog.byId(it) != null }
        val muscles = known.mapNotNull { c.catalog.byId(it) }.flatMap { it.primaryMuscles }.toSet()
        val common = setOf("barbell", "dumbbell", "cable", "machine", "body only", "e-z curl bar")
        val extra = muscles.flatMap { m ->
            c.catalog.rank(c.catalog.all.filter { m in it.primaryMuscles && (it.custom || it.equipment in common) }, usage)
                .take(extraPerMuscle).map { it.id }
        }
        return (known + extra).distinct().filter { it !in t.missingIds }
    }

    fun describeAllowed(sb: StringBuilder, d: TrainingData, ids: List<String>) {
        val c = SessionController
        sb.appendLine("## Allowed exercise_id values")
        ids.forEach { id ->
            val ex = c.catalog.byId(id)
            sb.appendLine("- $id: ${d.name(id)}" + (ex?.equipment?.let { e -> " ($e" } ?: " (") +
                (ex?.primaryMuscles?.takeIf { it.isNotEmpty() }?.let { ", ${it.joinToString("/")}" } ?: "") + ")")
        }
    }

    fun build(split: String, d: TrainingData, today: Today = Today()): Input {
        val c = SessionController
        val p = c.prefs
        val since = Dates.today().minusWeeks(8)
        val recent = d.sessions.filter { !Dates.day(it.startedAt).isBefore(since) }
        val firstDay = recent.minOfOrNull { Dates.day(it.startedAt) }
        val weeks = if (firstDay == null) 4 else ((java.time.temporal.ChronoUnit.DAYS.between(firstDay, Dates.today()) / 7) + 1).toInt().coerceIn(4, 8)

        val sb = StringBuilder()
        sb.appendLine("Today: ${Dates.withDow(Dates.today())}. Plan today's \"$split\" day.")
        sb.appendLine()
        sb.appendLine("## Lifter")
        sb.appendLine("Goal: ${p.goal}. Trains ${p.daysPerWeek} days a week. Bodyweight ${fmt1(p.bodyweightKg)} kg, height ${p.heightCm} cm. Level: ${p.experience}. Injuries: ${p.injuries}.")
        sb.appendLine("Gym has both kg and lb equipment; free barbell and dumbbells available.")
        if (today.note.isNotBlank()) {
            sb.appendLine()
            sb.appendLine("## The lifter's note for today's plan")
            sb.appendLine(today.note)
        }
        sb.appendLine()
        sb.appendLine("## Current plan (three full-body days named Push/Pull/Legs)")
        sb.append(DayTemplates.describe())
        sb.appendLine()

        val f = Filters(range = RangeOption.Weeks(4), hardOnly = true)
        val span = d.span(f.range)
        val totals = Calc.muscleTotals(d, d.setsIn(f, span))
        sb.appendLine("## Weekly hard sets per muscle, last 4 weeks (hard = RIR 0–2; main muscle 1 set, helpers 0.5)")
        for (m in Muscle.entries) {
            val t = d.targets[m]!!
            val w = Calc.weekly(totals[m]!!, span)
            sb.appendLine("- ${m.label}: ${fmt1(w)} / week (target ${fmt(t.low)}–${fmt(t.high)})" + if (w < t.low) " UNDER TARGET" else "")
        }
        sb.appendLine()
        appendToday(sb, d, today)

        sb.appendLine("## Sets from the last $weeks weeks (weight unit as entered; @n = reps in reserve, 3 = 3 or more; W = warm-up)")
        for (s in recent) {
            val ss = d.sets.filter { it.sessionId == s.id }
            if (ss.isEmpty()) continue
            sb.appendLine("${Dates.withDow(s.startedAt)} · ${s.split}" + (s.gym?.let { " · $it" } ?: "") + " · ${Calc.minutes(s, ss)} min")
            for ((id, es) in app.gymlog.data.Baselines.after(ss, d.baselines).groupBy { it.exerciseId }) {
                sb.append("  ${d.name(id)} [$id]: ")
                sb.appendLine(es.joinToString(", ") { x ->
                    (if (x.warmup) "W " else "") + "${fmt(x.weight)}${x.unit.label}×${x.reps}" + (x.rir?.let { "@${rirLabel(it)}" } ?: "")
                })
            }
        }
        sb.appendLine()
        sb.appendLine("## Data notes")
        sb.appendLine("- Assisted Triceps Dip logs the counterweight: less weight is harder.")
        for ((id, from) in d.baselines) if (d.sets.any { it.exerciseId == id }) {
            sb.appendLine("- ${d.name(id)} [$id]: strength counts from ${Dates.withDow(from)}. Earlier sets were done with different form or on another machine and are left out above, so don't plan from heavier weights he may mention from before; the weekly volume and recovery still include them.")
        }
        sb.appendLine()

        describeAllowed(sb, d, allowed(d, DayTemplates.days.values.flatten().map { it.exerciseId }, today))
        return Input(sb.toString(), weeks)
    }
}

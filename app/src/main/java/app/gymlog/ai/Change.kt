package app.gymlog.ai

import app.gymlog.data.Dates
import app.gymlog.data.TrainingData
import app.gymlog.data.fmt
import app.gymlog.data.rirLabel
import app.gymlog.session.PlanTarget
import app.gymlog.session.SessionController
import org.json.JSONArray
import org.json.JSONObject

/** What Claude made of a mid-workout request: the rest of the session, what this gym lacks, and a line on why. */
data class WorkoutChange(val rest: List<PlannedExercise>, val missingHere: List<String>, val note: String)

/**
 * "The hack squat machine isn't here", "my shoulder's acting up", "only 20 minutes left": typed during a workout,
 * answered with a new list for the exercises not started yet. What's done stays done.
 */
object ChangePrompt {

    const val SYSTEM = """You are a strength coach adjusting a gym session that is already under way. The lifter logs every set in an app and has just told you something: a machine isn't there or is taken, something hurts, time is short, or they want something different.
Return the exercises for the REST of the session only, in order: the ones not started yet, changed as the request needs. Leave out anything already started; it stays as logged.
Change as little as the request needs. A missing or taken machine: replace that exercise with the closest alternative for the same main muscle and movement (a press for a press, a hinge for a hinge), using equipment that is there. Pain: avoid loading the area and say so. Short on time: keep the most important lifts and drop or cut the rest.
Weights: start a swapped-in exercise from the lifter's own history on it if there is any, otherwise from a similar lift, conservatively. Use the unit of that equipment. Keep the original targets for exercises you don't change.
"missing_here" lists exercise_id values the lifter said this gym doesn't have (not ones that are only busy right now). Leave it empty when unsure.
Respect the limits in force and recovery as given. Use only exercise_id values from the allowed list. "note" is one or two sentences telling the lifter what you changed and why."""

    val schema: JSONObject by lazy {
        val ex = PlanPrompt.schema.getJSONObject("properties").getJSONObject("exercises")
        JSONObject().put("type", "object")
            .put(
                "properties", JSONObject()
                    .put("exercises", ex)
                    .put("missing_here", JSONObject().put("type", "array").put("items", JSONObject().put("type", "string")))
                    .put("note", JSONObject().put("type", "string")),
            )
            .put("required", JSONArray(listOf("exercises", "missing_here", "note")))
            .put("additionalProperties", false)
    }

    /** Call on the main thread: reads the live session. */
    fun build(request: String, d: TrainingData, today: PlanPrompt.Today): String {
        val c = SessionController
        val s = c.db.activeSession() ?: throw PlanException("No workout is running.")
        val sets = c.db.setsForSession(s.id)
        val sb = StringBuilder()
        sb.appendLine("Now: ${Dates.withDow(System.currentTimeMillis())} ${app.gymlog.vault.Markdown.time(System.currentTimeMillis())}. " +
            "Session \"${s.split}\" started ${(System.currentTimeMillis() - s.startedAt) / 60000} min ago.")
        sb.appendLine()
        sb.appendLine("## The lifter says")
        sb.appendLine(request.trim())
        sb.appendLine()
        sb.appendLine("## Lifter")
        sb.appendLine("Goal: ${c.prefs.goal}. Level: ${c.prefs.experience}. Standing injuries: ${c.prefs.injuries}.")
        sb.appendLine()
        PlanPrompt.appendToday(sb, d, today)

        sb.appendLine("## This session so far (in queue order; @n = reps in reserve, W = warm-up)")
        s.queue.forEachIndexed { i, id ->
            val es = sets.filter { it.exerciseId == id }
            val t = c.state.targets[id]
            val mark = if (i == s.currentIndex) " ← current" else ""
            val target = t?.let { " target ${it.sets}×${it.repsLabel()} at ${fmt(it.weight)}${it.unit.label}, RIR ${it.rir}" } ?: ""
            if (es.isEmpty()) sb.appendLine("${i + 1}. ${d.name(id)} [$id]: not started;$target$mark")
            else sb.appendLine("${i + 1}. ${d.name(id)} [$id]: STARTED — " + es.joinToString(", ") { x ->
                (if (x.warmup) "W " else "") + "${fmt(x.weight)}${x.unit.label}×${x.reps}" + (x.rir?.let { "@${rirLabel(it)}" } ?: "")
            } + ";$target$mark")
        }
        sb.appendLine()

        // History of everything that might come up: what's queued and the alternatives.
        val allowed = PlanPrompt.allowed(d, s.queue, today, extraPerMuscle = 10)
        sb.appendLine("## Last time on each allowed exercise (working sets)")
        for (id in allowed) {
            val last = c.db.lastTimeSets(id, s.id).filter { !it.warmup }
            if (last.isEmpty()) continue
            sb.appendLine("- ${d.name(id)} [$id] ${Dates.withDow(last.first().loggedAt)}: " + last.joinToString(", ") { it.short() })
        }
        sb.appendLine()
        PlanPrompt.describeAllowed(sb, d, allowed)
        return sb.toString()
    }
}

object ChangeClient {
    /** Call from the main thread. Doesn't apply anything: see [apply]. */
    suspend fun ask(apiKey: String, request: String): WorkoutChange {
        val c = SessionController
        val data = TrainingData.load(c.db, c.catalog)
        val today = PlanPrompt.Today.now()
        val text = ChangePrompt.build(request, data, today)
        val json = PlanClient.ask(apiKey, ChangePrompt.SYSTEM, ChangePrompt.schema, text)
        val arr = json.getJSONArray("exercises")
        val rest = (0 until arr.length()).map { PlannedExercise.fromJson(arr.getJSONObject(it)) }
            .filter { c.catalog.byId(it.exerciseId) != null }
            .map { it.loadable() }
        val missing = json.optJSONArray("missing_here")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
        return WorkoutChange(rest, missing, json.optString("note"))
    }

    fun apply(change: WorkoutChange, request: String): Boolean =
        SessionController.replaceRest(change.rest.map { it.toTarget() }, change.missingHere, request.trim().take(200))
}

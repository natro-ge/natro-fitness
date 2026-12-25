package app.gymlog.connect

import app.gymlog.ai.DayPlan
import app.gymlog.ai.PlannedExercise
import app.gymlog.data.Baselines
import app.gymlog.data.Calc
import app.gymlog.data.Dates
import app.gymlog.data.Filters
import app.gymlog.data.Muscle
import app.gymlog.data.RangeOption
import app.gymlog.data.Recovery
import app.gymlog.data.Session
import app.gymlog.data.SetEntry
import app.gymlog.data.TrainingData
import app.gymlog.data.WeightUnit
import app.gymlog.session.SessionController
import app.gymlog.ui.PlanStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** A call the connector refuses, with a message for whoever asked (shown to Natro as the tool's error). */
class ConnectError(message: String) : Exception(message)

/**
 * What Natro can read and change, as JSON in and JSON out (docs/CONNECT.md is the contract: fields are only added).
 * Everything runs on the main thread (ConnectProvider sees to it), through the same code the screens use, so a change
 * shows on the screen at once. Every write answers with an "undo" token for [undo].
 */
object Connector {
    const val VERSION = 1

    fun handle(op: String, args: JSONObject): JSONObject = when (op) {
        "about" -> JSONObject().put("version", VERSION).put("ops", JSONArray(OPS))
        "summary" -> summary(args)
        "history" -> history(args)
        "exercises" -> exercises(args)
        "live" -> live()
        "plan" -> plan(args)
        "edit_set" -> editSet(args)
        "add_set" -> addSet(args)
        "delete_set" -> deleteSet(args)
        "edit_session" -> editSession(args)
        "plan_day" -> planDay(args)
        "replace_rest" -> replaceRest(args)
        "add_limit" -> addLimit(args)
        "remove_limit" -> removeLimit(args)
        "set_missing" -> setMissing(args)
        "undo" -> undo(args)
        "export" -> export(args)
        else -> throw ConnectError("Unknown operation \"$op\".")
    }

    val OPS = listOf(
        "about", "summary", "history", "exercises", "live", "plan",
        "edit_set", "add_set", "delete_set", "edit_session", "plan_day", "replace_rest",
        "add_limit", "remove_limit", "set_missing", "undo", "export",
    )

    private val c get() = SessionController
    private fun data() = TrainingData.load(c.db, c.catalog)

    /**
     * Everything Natro's server keeps a copy of, compact (docs/CONNECT.md, "export"): the sessions that count (hidden
     * ones left out, as every chart does), their sets as rows, each exercise's name and muscle credit (his overrides
     * included), and his weekly targets. "fingerprint" is a hash of all that: given the one it has as "known", the
     * answer is just {"same": true}, so a copy that's up to date costs nothing to check.
     */
    private fun export(a: JSONObject): JSONObject {
        val d = data()
        val sessions = JSONArray()
        d.sessions.sortedBy { it.startedAt }.forEach { s ->
            sessions.put(JSONArray().put(s.id).put(s.startedAt).put(s.endedAt ?: JSONObject.NULL).put(s.split).put(s.gym ?: JSONObject.NULL))
        }
        val sets = JSONArray()
        d.sets.sortedWith(compareBy({ it.sessionId }, { it.loggedAt })).forEach { x ->
            sets.put(
                JSONArray().put(x.sessionId).put(x.exerciseId).put(Calc.r1(x.weightKg)).put(x.reps)
                    .put(x.rir ?: JSONObject.NULL).put(if (x.warmup) 1 else 0).put(x.loggedAt)
            )
        }
        val exercises = JSONObject()
        d.sets.map { it.exerciseId }.distinct().sorted().forEach { id ->
            val credit = JSONObject()
            d.credit(id).entries.sortedBy { it.key.key }.forEach { (m, v) -> credit.put(m.key, v) }
            exercises.put(id, JSONObject().put("name", d.name(id)).put("credit", credit))
        }
        val targets = JSONObject()
        Muscle.entries.forEach { m ->
            val t = d.targets[m]
            targets.put(m.key, JSONArray().put(t?.low ?: m.defaultLow).put(t?.high ?: m.defaultHigh))
        }
        val body = JSONObject().put("sessions", sessions).put("sets", sets).put("exercises", exercises).put("targets", targets)
        val fingerprint = java.security.MessageDigest.getInstance("SHA-1").digest(body.toString().toByteArray())
            .joinToString("") { "%02x".format(it) }
        if (a.optString("known") == fingerprint) return JSONObject().put("same", true).put("fingerprint", fingerprint)
        return body.put("fingerprint", fingerprint).put("version", VERSION)
    }

    // ------------------------------------------------------------------ shapes

    private val isoF = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")
    fun iso(ms: Long): String = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), Dates.zone).format(isoF)
    private fun day(ms: Long): String = Dates.day(ms).toString()

    private fun parseTime(s: String): Long = try {
        if (s.length <= 10) Dates.startMs(LocalDate.parse(s))
        else LocalDateTime.parse(s.take(16), isoF).atZone(Dates.zone).toInstant().toEpochMilli()
    } catch (e: Exception) {
        throw ConnectError("\"$s\" isn't a date (2026-12-10) or a time (2026-12-10T18:30).")
    }

    private fun unitOf(s: String): WeightUnit = when (s.lowercase()) {
        "kg" -> WeightUnit.KG
        "lb", "lbs" -> WeightUnit.LB
        else -> throw ConnectError("Unit must be kg or lb, not \"$s\".")
    }

    private fun setJson(s: SetEntry, d: TrainingData? = null): JSONObject = JSONObject()
        .put("id", s.id).put("session_id", s.sessionId)
        .put("exercise_id", s.exerciseId).put("exercise", d?.name(s.exerciseId) ?: c.catalog.byId(s.exerciseId)?.name ?: s.exerciseId)
        .put("set_no", s.setNo).put("warmup", s.warmup)
        .put("weight", s.weight).put("unit", s.unit.label).put("reps", s.reps)
        .put("rir", s.rir ?: JSONObject.NULL).put("at", iso(s.loggedAt)).put("note", s.note ?: JSONObject.NULL)
        .put("text", s.short())
        .apply { if (d != null && !Baselines.counts(s, d.baselines)) put("before_baseline", true) }

    private fun sessionJson(s: Session): JSONObject = JSONObject()
        .put("id", s.id).put("started", iso(s.startedAt)).put("ended", s.endedAt?.let { iso(it) } ?: JSONObject.NULL)
        .put("split", s.split).put("gym", s.gym ?: JSONObject.NULL).put("note", s.note ?: JSONObject.NULL)
        .put("hidden", s.hidden).put("minutes", s.durationMin)

    private fun setFromJson(o: JSONObject): SetEntry = SetEntry(
        id = o.getLong("id"), sessionId = o.getLong("session_id"), exerciseId = o.getString("exercise_id"),
        setNo = o.getInt("set_no"), warmup = o.getBoolean("warmup"), weight = o.getDouble("weight"),
        unit = unitOf(o.getString("unit")), reps = o.getInt("reps"),
        rir = if (o.isNull("rir")) null else o.getInt("rir"),
        loggedAt = if (o.has("at_ms")) o.getLong("at_ms") else parseTime(o.getString("at")), note = if (o.isNull("note")) null else o.getString("note"),
    )

    private fun exerciseOrThrow(id: String) = c.catalog.byId(id)
        ?: throw ConnectError("No exercise with id \"$id\". Find ids with the exercises operation.")

    // ------------------------------------------------------------------ reads

    /** Volume per muscle against targets, recovery, lifts' progress, PRs, effort, bodyweight, limits, the gym. */
    private fun summary(a: JSONObject): JSONObject {
        val d = data()
        val weeks = a.optInt("weeks", 4).coerceIn(1, 52)
        val hard = Filters(range = RangeOption.Weeks(weeks), hardOnly = true)
        val span = d.span(hard.range)
        val hardSets = d.setsIn(hard, span)
        val totals = Calc.muscleTotals(d, hardSets)
        val recovery = Recovery.of(d).associateBy { it.muscle }
        val sessions = d.sessionsIn(hard, span)

        val muscles = JSONArray()
        for (m in Muscle.entries) {
            val t = d.targets[m]!!
            val w = Calc.weekly(totals[m]!!, span)
            val r = recovery[m]!!
            muscles.put(
                JSONObject().put("muscle", m.key).put("label", m.label)
                    .put("hard_sets_per_week", Calc.r1(w)).put("target_low", t.low).put("target_high", t.high)
                    .put("volume", if (w < t.low) "under" else if (w > t.high) "over" else "in range")
                    .put("recovery", r.status.label.lowercase()).put("fatigue", r.load)
                    .put("ready_at", r.readyAt?.let { iso(it) } ?: JSONObject.NULL)
                    .put("last_trained", r.lastTrainedAt?.let { iso(it) } ?: JSONObject.NULL)
                    .put("top_exercises", JSONArray(Calc.exercisesFor(d, m, hardSets).take(3).map { d.name(it.exerciseId) })),
            )
        }

        val lifts = JSONArray()
        val working = d.setsIn(Filters(range = RangeOption.Weeks(weeks), hardOnly = false), span)
        for (id in working.map { it.exerciseId }.distinct()) {
            val pts = Calc.strengthSeries(d, id, if (d.isAssisted(id)) Calc.Measure.TOP else Calc.Measure.E1RM)
                .filter { span.contains(Dates.startMs(it.day)) }
            if (pts.isEmpty()) continue
            val first = pts.first(); val last = pts.last()
            lifts.put(
                JSONObject().put("exercise_id", id).put("exercise", d.name(id)).put("sessions", pts.size)
                    .put("measure", if (d.isAssisted(id)) "counterweight kg (less is stronger)" else "estimated 1RM kg")
                    .put("first", JSONObject().put("date", first.day.toString()).put("value", Calc.r1(first.value)).put("best_set", first.label))
                    .put("last", JSONObject().put("date", last.day.toString()).put("value", Calc.r1(last.value)).put("best_set", last.label))
                    .put("change_pct", if (first.value > 0) Calc.r1((last.value - first.value) / first.value * 100) else 0.0)
                    .apply { d.baselines[id]?.let { put("counted_from", day(it)) } },
            )
        }

        val prs = JSONArray()
        Calc.prs(d).filter { span.contains(it.set.loggedAt) }.take(10).forEach { p ->
            prs.put(JSONObject().put("date", day(p.set.loggedAt)).put("exercise", d.name(p.set.exerciseId)).put("set", p.set.short())
                .put("e1rm_kg", Calc.r1(p.e1rm)).put("previous_kg", p.previous?.let { Calc.r1(it) } ?: JSONObject.NULL))
        }

        val mix = Calc.rirMix(working)
        val bw = JSONArray()
        c.db.bodyweights().takeLast(10).forEach { bw.put(JSONObject().put("date", day(it.at)).put("kg", it.kg)) }

        val gym = c.currentGym()
        return JSONObject()
            .put("today", Dates.today().toString()).put("weeks", weeks)
            .put("range", JSONObject().put("from", span.from.toString()).put("to", span.to.toString()))
            .put("sessions", JSONObject().put("count", sessions.size).put("per_week", Calc.r1(sessions.size / span.weeks))
                .put("last", sessions.maxByOrNull { it.startedAt }?.let { JSONObject().put("date", day(it.startedAt)).put("split", it.split) } ?: JSONObject.NULL))
            .put("muscles", muscles)
            .put("lifts", lifts)
            .put("prs", prs)
            .put("effort", JSONObject().put("rir_0", mix.r0.size).put("rir_1", mix.r1.size).put("rir_2", mix.r2.size)
                .put("rir_3_plus", mix.r3.size).put("unrated", mix.unknown.size))
            .put("bodyweight", bw)
            .put("profile", JSONObject().put("goal", c.prefs.goal).put("days_per_week", c.prefs.daysPerWeek)
                .put("experience", c.prefs.experience).put("standing_injuries", c.prefs.injuries))
            .put("limits", limitsJson())
            .put("gym", gym ?: JSONObject.NULL)
            .put("missing_here", missingJson(gym))
            .put("live", if (c.db.activeSession() != null) live() else JSONObject.NULL)
            .put("notes", JSONArray(listOf(
                "Hard set = RIR 0–2. Per week = total × 7 / days in range. A main muscle gets 1 set, helpers 0.5.",
                "Recovery: hard set 1, easy 0.5, unrated 0.75 of fatigue, fading over 72 h (big muscles) or 48 h (small).",
                "Assisted exercises log the counterweight: less weight is harder.",
                "A lift with counted_from was done wrong or on another machine before that date: its older sets (before_baseline in history) say nothing about his strength, so never plan or compare from them. They still count for volume and recovery.",
            )))
    }

    /** Sessions with their sets (and ids, for editing), newest first. */
    private fun history(a: JSONObject): JSONObject {
        val d = data()
        val from = a.optString("from").takeIf { it.isNotBlank() }?.let { parseTime(it) }
        val to = a.optString("to").takeIf { it.isNotBlank() }?.let { parseTime(it) + if (it.length <= 10) 86_400_000L else 0 }
        val ex = a.optString("exercise_id").takeIf { it.isNotBlank() }
        val limit = a.optInt("limit", 10).coerceIn(1, 60)
        val withHidden = a.optBoolean("include_hidden", false)
        val all = c.db.allSessions().filter { withHidden || !it.hidden }
            .filter { (from == null || it.startedAt >= from) && (to == null || it.startedAt < to) }
            .sortedByDescending { it.startedAt }
        val out = JSONArray()
        for (s in all) {
            var sets = c.db.setsForSession(s.id)
            if (ex != null) sets = sets.filter { it.exerciseId == ex }
            if (ex != null && sets.isEmpty()) continue
            out.put(sessionJson(s).put("sets", JSONArray(sets.map { setJson(it, d) })))
            if (out.length() >= limit) break
        }
        return JSONObject().put("sessions", out)
    }

    /** The catalog: by words in the name, muscle or equipment; with how often he's done each and his last sets. */
    private fun exercises(a: JSONObject): JSONObject {
        val q = a.optString("query").lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
        val muscle = a.optString("muscle").lowercase().takeIf { it.isNotBlank() }
        val equipment = a.optString("equipment").lowercase().takeIf { it.isNotBlank() }
        val limit = a.optInt("limit", 20).coerceIn(1, 60)
        val usage = c.db.usageCounts()
        val gym = c.currentGym()
        val missing = gym?.let { c.db.missingAt(it).map { m -> m.exerciseId }.toSet() }.orEmpty()
        val pool = c.catalog.all.filter { e ->
            q.all { w -> w in e.name.lowercase() || w in e.id.lowercase() } &&
                (muscle == null || (e.primaryMuscles + e.secondaryMuscles).any { muscle in it } ||
                    Muscle.of(muscle)?.let { m -> app.gymlog.data.MuscleCredit.defaults(e).containsKey(m) } == true) &&
                (equipment == null || (e.equipment ?: "").contains(equipment))
        }
        val out = JSONArray()
        c.catalog.rank(pool, usage).take(limit).forEach { e ->
            val last = c.db.lastTimeSets(e.id, -1).filter { !it.warmup }
            out.put(
                JSONObject().put("id", e.id).put("name", e.name).put("equipment", e.equipment ?: JSONObject.NULL)
                    .put("primary", JSONArray(e.primaryMuscles)).put("secondary", JSONArray(e.secondaryMuscles))
                    .put("custom", e.custom).put("sessions_done", usage[e.id] ?: 0)
                    .put("last", if (last.isEmpty()) JSONObject.NULL else JSONObject().put("date", day(last.first().loggedAt))
                        .put("sets", JSONArray(last.map { it.short() })))
                    .put("missing_here", e.id in missing),
            )
        }
        return JSONObject().put("exercises", out).put("gym", gym ?: JSONObject.NULL)
    }

    /** The workout under way: each queued exercise, done or not, with its target; null fields when none is running. */
    private fun live(): JSONObject {
        val s = c.db.activeSession() ?: return JSONObject().put("running", false)
        val sets = c.db.setsForSession(s.id)
        val targets = c.state.targets
        val queue = JSONArray()
        s.queue.forEachIndexed { i, id ->
            val es = sets.filter { it.exerciseId == id }
            val t = targets[id]
            queue.put(
                JSONObject().put("index", i).put("exercise_id", id).put("exercise", c.catalog.byId(id)?.name ?: id)
                    .put("current", i == s.currentIndex)
                    .put("state", when {
                        es.isEmpty() -> "not started"
                        t != null && es.count { !it.warmup } >= t.sets -> "done"
                        else -> "started"
                    })
                    .put("sets", JSONArray(es.map { setJson(it) }))
                    .put("target", t?.let {
                        JSONObject().put("sets", it.sets).put("reps", it.repsLabel()).put("weight", it.weight)
                            .put("unit", it.unit.label).put("rir", it.rir).put("cue", it.cue).put("reason", it.reason)
                    } ?: JSONObject.NULL),
            )
        }
        return JSONObject().put("running", true).put("session", sessionJson(s))
            .put("minutes_so_far", (System.currentTimeMillis() - s.startedAt) / 60000)
            .put("queue", queue).put("can_undo_change", c.canUndoChange)
    }

    /** The saved plan for a day, as the Plan screen shows it. */
    private fun plan(a: JSONObject): JSONObject {
        val split = a.optString("split").ifBlank { c.suggestedSplit() }
        val p = PlanStore.get(split)
        return JSONObject().put("split", split).put("suggested_next", c.suggestedSplit())
            .put("plan", p?.let { it.toJson().put("created", iso(it.createdAt)) } ?: JSONObject.NULL)
    }

    // ------------------------------------------------------------------ writes

    private fun editSet(a: JSONObject): JSONObject {
        val id = a.getLong("set_id")
        val before = c.db.set(id) ?: throw ConnectError("No set with id $id.")
        val after = before.copy(
            exerciseId = a.optString("exercise_id").takeIf { it.isNotBlank() }?.also { exerciseOrThrow(it) } ?: before.exerciseId,
            weight = if (a.has("weight")) a.getDouble("weight") else before.weight,
            unit = a.optString("unit").takeIf { it.isNotBlank() }?.let { unitOf(it) } ?: before.unit,
            reps = if (a.has("reps")) a.getInt("reps").coerceAtLeast(0) else before.reps,
            rir = if (a.has("rir")) (if (a.isNull("rir")) null else a.getInt("rir").coerceIn(0, 3)) else before.rir,
            warmup = if (a.has("warmup")) a.getBoolean("warmup") else before.warmup,
            note = if (a.has("note")) (if (a.isNull("note")) null else a.getString("note")) else before.note,
        )
        c.editSet(after)
        val token = Undo.add("Edited set $id", JSONObject().put("kind", "set_restore").put("set", rawSet(before)))
        return JSONObject().put("before", setJson(before)).put("after", setJson(after)).put("undo", token)
    }

    private fun addSet(a: JSONObject): JSONObject {
        val sid = a.getLong("session_id")
        val s = c.db.session(sid) ?: throw ConnectError("No session with id $sid.")
        val ex = exerciseOrThrow(a.getString("exercise_id"))
        val existing = c.db.setsForSession(sid).filter { it.exerciseId == ex.id }
        val at = a.optString("at").takeIf { it.isNotBlank() }?.let { parseTime(it) }
            ?: (existing.maxOfOrNull { it.loggedAt }?.plus(60_000) ?: (s.startedAt + 60_000))
        val entry = SetEntry(
            id = 0, sessionId = sid, exerciseId = ex.id, setNo = existing.size + 1,
            warmup = a.optBoolean("warmup", false), weight = a.getDouble("weight"), unit = unitOf(a.getString("unit")),
            reps = a.getInt("reps"), rir = if (!a.has("rir") || a.isNull("rir")) null else a.getInt("rir").coerceIn(0, 3),
            loggedAt = at, note = a.optString("note").takeIf { it.isNotBlank() },
        )
        val id = c.db.insertSet(entry)
        c.dataChanged()
        if (s.queue.isNotEmpty() && ex.id !in s.queue && s.endedAt == null) c.addExercise(ex.id)
        val token = Undo.add("Added a set", JSONObject().put("kind", "set_delete").put("id", id))
        return JSONObject().put("added", setJson(entry.copy(id = id))).put("undo", token)
    }

    private fun deleteSet(a: JSONObject): JSONObject {
        val id = a.getLong("set_id")
        val before = c.db.set(id) ?: throw ConnectError("No set with id $id.")
        c.deleteSet(id)
        val token = Undo.add("Deleted set $id", JSONObject().put("kind", "set_insert").put("set", rawSet(before)))
        return JSONObject().put("deleted", setJson(before)).put("undo", token)
    }

    private fun editSession(a: JSONObject): JSONObject {
        val id = a.getLong("session_id")
        val before = c.db.session(id) ?: throw ConnectError("No session with id $id.")
        val after = before.copy(
            split = a.optString("split").ifBlank { before.split },
            gym = if (a.has("gym")) (if (a.isNull("gym")) null else a.getString("gym")) else before.gym,
            note = if (a.has("note")) (if (a.isNull("note")) null else a.getString("note")) else before.note,
            startedAt = a.optString("started").takeIf { it.isNotBlank() }?.let { parseTime(it) } ?: before.startedAt,
        )
        c.updateSessionMeta(after)
        if (a.has("hidden") && a.getBoolean("hidden") != before.hidden) c.setHidden(id, a.getBoolean("hidden"))
        val token = Undo.add("Edited session $id", JSONObject().put("kind", "session_restore").put("session", rawSession(before)))
        return JSONObject().put("before", sessionJson(before)).put("after", sessionJson(c.db.session(id)!!)).put("undo", token)
    }

    /** Saves a day plan as the Plan screen's, to start from the app ("Start this"). */
    private fun planDay(a: JSONObject): JSONObject {
        val split = a.getString("split")
        val arr = a.getJSONArray("exercises")
        val exercises = (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val ex = exerciseOrThrow(o.getString("exercise_id"))
            PlannedExercise.fromJson(o.put("name", o.optString("name").ifBlank { ex.name })).loadable()
        }
        if (exercises.isEmpty()) throw ConnectError("A plan needs at least one exercise.")
        val before = PlanStore.get(split)
        val plan = DayPlan(split, exercises, a.optString("note"), System.currentTimeMillis(), a.optInt("weeks", 4),
            asked = a.optString("asked").ifBlank { "Made by Natro" })
        PlanStore.put(plan)
        val token = Undo.add("Plan for $split", JSONObject().put("kind", "plan_restore").put("split", split)
            .put("plan", before?.toJson() ?: JSONObject.NULL))
        return JSONObject().put("saved", plan.toJson()).put("undo", token).put("check_weights", weightWarnings(exercises))
            .put("running_session", c.db.activeSession() != null)
    }

    /** The exercises not started yet in the live workout, replaced (a missing machine, pain, short on time). */
    private fun replaceRest(a: JSONObject): JSONObject {
        if (c.db.activeSession() == null) throw ConnectError("No workout is running. Use plan_day for the next one.")
        val arr = a.getJSONArray("exercises")
        val exercises = (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val ex = exerciseOrThrow(o.getString("exercise_id"))
            PlannedExercise.fromJson(o.put("name", o.optString("name").ifBlank { ex.name })).loadable()
        }
        val missing = a.optJSONArray("missing_here")?.let { m -> (0 until m.length()).map { m.getString(it) } }.orEmpty()
        if (!c.replaceRest(exercises.map { it.toTarget() }, missing, a.optString("note").ifBlank { null })) throw ConnectError("No workout is running.")
        val token = Undo.add("Changed the workout", JSONObject().put("kind", "change"))
        return live().put("undo", token).put("check_weights", weightWarnings(exercises))
    }

    /** Weights far from what he lifted lately, so the coach can fix or mention them. */
    private fun weightWarnings(exercises: List<PlannedExercise>) =
        JSONArray(exercises.mapNotNull { e -> e.weightWarning()?.let { "${e.name}: $it" } })

    private fun limitsJson(): JSONArray = JSONArray(c.db.limits().map {
        JSONObject().put("id", it.id).put("text", it.text).put("since", iso(it.createdAt))
            .put("until", it.untilMs?.let { u -> iso(u) } ?: JSONObject.NULL)
    })

    private fun missingJson(gym: String?): JSONArray = JSONArray(gym?.let { g ->
        c.db.missingAt(g).map { m ->
            JSONObject().put("exercise_id", m.exerciseId).put("exercise", c.catalog.byId(m.exerciseId)?.name ?: m.exerciseId)
                .put("since", iso(m.at)).put("note", m.note ?: JSONObject.NULL)
        }
    }.orEmpty())

    private fun addLimit(a: JSONObject): JSONObject {
        val text = a.getString("text").trim().ifEmpty { throw ConnectError("A limit needs its text.") }
        val until = when {
            a.optString("until").isNotBlank() -> parseTime(a.getString("until"))
            a.has("days") && !a.isNull("days") -> System.currentTimeMillis() + a.getInt("days").coerceIn(1, 365) * 86_400_000L
            else -> null
        }
        val id = c.db.insertLimit(text, until)
        c.dataChanged()
        val token = Undo.add("Added a limit", JSONObject().put("kind", "limit_delete").put("id", id))
        return JSONObject().put("limits", limitsJson()).put("undo", token)
    }

    private fun removeLimit(a: JSONObject): JSONObject {
        val id = a.getLong("id")
        val l = c.db.limits().firstOrNull { it.id == id } ?: throw ConnectError("No limit with id $id in force.")
        c.db.deleteLimit(id)
        c.dataChanged()
        val token = Undo.add("Removed a limit", JSONObject().put("kind", "limit_insert").put("text", l.text)
            .put("until_ms", l.untilMs ?: JSONObject.NULL))
        return JSONObject().put("limits", limitsJson()).put("undo", token)
    }

    private fun setMissing(a: JSONObject): JSONObject {
        val gym = a.optString("gym").ifBlank { null } ?: c.currentGym() ?: throw ConnectError("No gym known yet: name one.")
        val ex = exerciseOrThrow(a.getString("exercise_id"))
        val wanted = a.optBoolean("missing", true)
        val was = c.db.missingAt(gym).any { it.exerciseId == ex.id }
        if (wanted) c.db.setMissing(gym, ex.id, a.optString("note").ifBlank { null }) else c.db.clearMissing(gym, ex.id)
        c.dataChanged()
        val token = Undo.add("Marked ${ex.name}", JSONObject().put("kind", "missing").put("gym", gym).put("exercise_id", ex.id).put("was", was))
        return JSONObject().put("gym", gym).put("missing_here", missingJson(gym)).put("undo", token)
    }

    // ------------------------------------------------------------------ undo

    private fun rawSet(s: SetEntry) = setJson(s).put("at_ms", s.loggedAt)

    private fun rawSession(s: Session) = JSONObject().put("id", s.id).put("started_ms", s.startedAt)
        .put("ended_ms", s.endedAt ?: JSONObject.NULL).put("split", s.split).put("gym", s.gym ?: JSONObject.NULL)
        .put("note", s.note ?: JSONObject.NULL).put("hidden", s.hidden)

    private fun undo(a: JSONObject): JSONObject {
        val token = if (a.has("token") && !a.isNull("token")) a.getLong("token") else Undo.latest()
            ?: throw ConnectError("There's nothing to undo.")
        val e = Undo.take(token) ?: throw ConnectError("Nothing to undo for $token (already undone, or too old).")
        val u = e.getJSONObject("undo")
        when (u.getString("kind")) {
            "set_restore" -> c.editSet(setFromJson(u.getJSONObject("set")))
            "set_insert" -> { c.db.insertSet(setFromJson(u.getJSONObject("set"))); c.dataChanged() }
            "set_delete" -> c.deleteSet(u.getLong("id"))
            "session_restore" -> {
                val o = u.getJSONObject("session")
                val s = c.db.session(o.getLong("id")) ?: throw ConnectError("That session is gone.")
                c.updateSessionMeta(s.copy(
                    startedAt = o.getLong("started_ms"), endedAt = if (o.isNull("ended_ms")) null else o.getLong("ended_ms"),
                    split = o.getString("split"), gym = if (o.isNull("gym")) null else o.getString("gym"),
                    note = if (o.isNull("note")) null else o.getString("note"),
                ))
                if (o.getBoolean("hidden") != s.hidden) c.setHidden(s.id, o.getBoolean("hidden"))
            }
            "plan_restore" -> {
                val split = u.getString("split")
                if (u.isNull("plan")) PlanStore.remove(split) else PlanStore.put(DayPlan.fromJson(u.getJSONObject("plan")))
            }
            "change" -> if (!c.undoChange()) throw ConnectError("The workout changed again or ended since; nothing undone.")
            "limit_delete" -> { c.db.deleteLimit(u.getLong("id")); c.dataChanged() }
            "limit_insert" -> { c.db.insertLimit(u.getString("text"), if (u.isNull("until_ms")) null else u.getLong("until_ms")); c.dataChanged() }
            "missing" -> {
                val gym = u.getString("gym"); val id = u.getString("exercise_id")
                if (u.getBoolean("was")) c.db.setMissing(gym, id, null) else c.db.clearMissing(gym, id)
                c.dataChanged()
            }
            else -> throw ConnectError("Can't undo that.")
        }
        return JSONObject().put("undone", e.getString("what"))
    }

    /** The last 30 writes' undos, kept in a file so they outlive the app's process. */
    object Undo {
        private val file: File get() = File(app.gymlog.GymApp.instance.filesDir, "connect_undo.json")
        private const val KEEP = 30

        private fun load(): JSONArray = try { JSONArray(file.readText()) } catch (_: Exception) { JSONArray() }

        fun add(what: String, undo: JSONObject): Long {
            val arr = load()
            val token = (0 until arr.length()).maxOfOrNull { arr.getJSONObject(it).getLong("token") }?.plus(1) ?: 1L
            arr.put(JSONObject().put("token", token).put("what", what).put("at", iso(System.currentTimeMillis())).put("undo", undo))
            val kept = JSONArray().apply { for (i in maxOf(0, arr.length() - KEEP) until arr.length()) put(arr.get(i)) }
            file.writeText(kept.toString())
            return token
        }

        fun latest(): Long? = load().let { arr -> if (arr.length() == 0) null else arr.getJSONObject(arr.length() - 1).getLong("token") }

        fun take(token: Long): JSONObject? {
            val arr = load()
            var found: JSONObject? = null
            val kept = JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                if (o.getLong("token") == token) found = o else kept.put(o)
            }
            if (found != null) file.writeText(kept.toString())
            return found
        }
    }
}

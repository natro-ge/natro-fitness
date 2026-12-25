package app.gymlog.vault

import app.gymlog.data.Baselines
import app.gymlog.data.Catalog
import app.gymlog.data.Exercise
import app.gymlog.data.MuscleGroups
import app.gymlog.data.Session
import app.gymlog.data.SetEntry
import app.gymlog.data.fmt
import app.gymlog.data.fmt1
import app.gymlog.data.rirLabel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** Renders vault files. Pure functions: database rows in, text out. */
object Markdown {
    private val zone: ZoneId get() = ZoneId.systemDefault()
    private val dateF = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US)
    private val timeF = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
    private val timeSecF = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.US)
    private val titleF = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.US)
    private val dowF = DateTimeFormatter.ofPattern("EEE", Locale.US)

    private fun at(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone)
    fun date(ms: Long): String = dateF.format(at(ms))
    fun time(ms: Long): String = timeF.format(at(ms))
    fun year(ms: Long): String = at(ms).year.toString()

    fun sessionBaseName(s: Session) = "${date(s.startedAt)} ${s.split}"
    fun sessionLink(s: Session) = "[[${s.vaultFile?.removeSuffix(".md") ?: sessionBaseName(s)}]]"

    fun exerciseFileName(ex: Exercise) = ex.name.replace(Regex("""[\\/:*?"<>|#^\[\]]"""), "-").trim()
    fun exerciseLink(ex: Exercise) = "[[${exerciseFileName(ex)}]]"

    private fun q(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
    private fun cell(s: String?) = (s ?: "").replace("|", "\\|").replace("\n", " ")
    private fun thousands(v: Double) = String.format(Locale.US, "%,d", v.roundToLong())
    private fun yamlList(items: List<String>) = items.joinToString(", ", "[", "]") { q(it) }
    private fun weightStr(s: SetEntry) = "${fmt(s.weight)} ${s.unit.label}"
    private fun mmss(sec: Long) = "%d:%02d".format(sec / 60, sec % 60)

    /** Seconds since the previous set in the same session (any exercise). */
    private fun restMap(sessionSets: List<SetEntry>): Map<Long, Long> {
        val sorted = sessionSets.sortedBy { it.loggedAt }
        return sorted.zipWithNext().associate { (a, b) -> b.id to (b.loggedAt - a.loggedAt) / 1000 }
    }

    // ------------------------------------------------------------------ session note

    fun sessionNote(
        s: Session,
        sets: List<SetEntry>,
        historyByExercise: Map<String, List<SetEntry>>,
        lastTimeByExercise: Map<String, List<SetEntry>>,
        catalog: Catalog,
    ): String {
        val working = sets.filter { !it.warmup }
        val end = s.endedAt ?: sets.maxOfOrNull { it.loggedAt } ?: s.startedAt
        val durationMin = ((end - s.startedAt) / 60000.0).roundToInt()
        val rest = restMap(sets)
        val order = sets.map { it.exerciseId }.distinct()

        val prs = mutableListOf<String>()
        val prExercises = mutableSetOf<String>()
        for (id in order) {
            val before = historyByExercise[id].orEmpty().filter { it.loggedAt < s.startedAt }.mapNotNull { it.e1rmKg }.maxOrNull()
            val best = sets.filter { it.exerciseId == id }.filter { it.e1rmKg != null }.maxByOrNull { it.e1rmKg!! } ?: continue
            if (before != null && best.e1rmKg!! > before + 0.05) {
                prExercises += id
                prs += "${catalog.byId(id)?.name ?: id} ${best.short()} (e1RM ${fmt1(best.e1rmKg!!)} kg)"
            }
        }

        val sb = StringBuilder()
        sb.appendLine("---")
        sb.appendLine("type: gym-session")
        sb.appendLine("session_id: ${s.id}")
        sb.appendLine("date: ${date(s.startedAt)}")
        sb.appendLine("weekday: ${dowF.format(at(s.startedAt))}")
        sb.appendLine("start: ${q(time(s.startedAt))}")
        sb.appendLine("end: ${s.endedAt?.let { q(time(it)) } ?: "null"}")
        sb.appendLine("duration_min: $durationMin")
        sb.appendLine("status: ${if (s.endedAt == null) "in_progress" else "complete"}")
        sb.appendLine("split: ${s.split}")
        sb.appendLine("muscle_groups: ${yamlList(s.muscleGroups)}")
        s.gym?.let { sb.appendLine("gym: ${q(it)}") }
        sb.appendLine("exercises: ${yamlList(order.mapNotNull { catalog.byId(it) }.map { exerciseLink(it) })}")
        sb.appendLine("working_sets: ${working.size}")
        sb.appendLine("warmup_sets: ${sets.size - working.size}")
        sb.appendLine("total_reps: ${working.sumOf { it.reps }}")
        sb.appendLine("total_volume_kg: ${working.sumOf { it.volumeKg }.roundToLong()}")
        sb.appendLine("avg_rir: ${working.mapNotNull { it.rir }.takeIf { it.isNotEmpty() }?.let { fmt1(it.average()) } ?: "null"}")
        sb.appendLine("prs: ${yamlList(prs)}")
        s.note?.let { sb.appendLine("note: ${q(it)}") }
        sb.appendLine("---")
        sb.appendLine("# ${s.split} — ${titleF.format(at(s.startedAt))}")
        sb.appendLine()
        sb.appendLine(
            "${time(s.startedAt)}–${s.endedAt?.let { time(it) } ?: "…"} · $durationMin min · " +
                "${working.size} working sets · ${thousands(working.sumOf { it.volumeKg })} kg volume"
        )
        if (prs.isNotEmpty()) {
            sb.appendLine()
            prs.forEach { sb.appendLine("> 🏆 PR: $it") }
        }
        s.note?.let { sb.appendLine(); sb.appendLine("> 📝 $it") }

        for (id in order) {
            val ex = catalog.byId(id)
            val exSets = sets.filter { it.exerciseId == id }
            val exWorking = exSets.filter { !it.warmup }
            sb.appendLine()
            sb.appendLine("## ${ex?.let { exerciseLink(it) } ?: id}${if (id in prExercises) " 🏆" else ""}")
            sb.appendLine("| # | Type | Weight | kg | Reps | RIR | Rest | e1RM kg | Note |")
            sb.appendLine("|---|------|--------|----|------|-----|------|---------|------|")
            exSets.forEachIndexed { i, st ->
                sb.appendLine(
                    "| ${i + 1} | ${if (st.warmup) "warmup" else "work"} | ${weightStr(st)} | ${fmt1(st.weightKg)} | ${st.reps} | " +
                        "${st.rir?.let { rirLabel(it) } ?: "–"} | ${rest[st.id]?.let { mmss(it) } ?: "–"} | " +
                        "${st.e1rmKg?.let { fmt1(it) } ?: "–"} | ${cell(st.note)} |"
                )
            }
            val best = exWorking.mapNotNull { it.e1rmKg }.maxOrNull()
            val last = lastTimeByExercise[id].orEmpty().filter { !it.warmup }
            sb.appendLine()
            sb.append("**Working:** ${exWorking.size} sets · ${exWorking.sumOf { it.reps }} reps · ${thousands(exWorking.sumOf { it.volumeKg })} kg")
            best?.let { sb.append(" · best e1RM ${fmt1(it)} kg") }
            if (last.isNotEmpty()) {
                val lastBest = last.mapNotNull { it.e1rmKg }.maxOrNull()
                sb.append(" · last time (${date(last.first().loggedAt)}): ${last.joinToString(", ") { "${fmt(it.weight)}${it.unit.label}×${it.reps}" }}")
                if (best != null && lastBest != null) {
                    val diff = best - lastBest
                    sb.append(" (e1RM ${if (diff >= 0) "+" else ""}${fmt1(diff)} kg)")
                }
            }
            sb.appendLine()
        }
        return sb.toString()
    }

    // ------------------------------------------------------------------ exercise note

    fun exerciseNote(ex: Exercise, sets: List<SetEntry>, sessions: List<Session>, imageName: String?, strengthFrom: Long? = null): String {
        val working = sets.filter { !it.warmup && (strengthFrom == null || it.loggedAt >= strengthFrom) }
        val best = working.filter { it.e1rmKg != null }.maxByOrNull { it.e1rmKg!! }
        val heaviest = working.maxByOrNull { it.weightKg }
        val group = ex.primaryMuscles.firstNotNullOfOrNull { MuscleGroups.groupOf(it) }
        val sessionById = sessions.associateBy { it.id }
        val bySession = sets.groupBy { it.sessionId }.toList().sortedByDescending { (_, v) -> v.first().loggedAt }

        val sb = StringBuilder()
        sb.appendLine("---")
        sb.appendLine("type: gym-exercise")
        sb.appendLine("exercise_id: ${q(ex.id)}")
        sb.appendLine("name: ${q(ex.name)}")
        sb.appendLine("muscle_group: ${group ?: "null"}")
        sb.appendLine("primary_muscles: ${yamlList(ex.primaryMuscles)}")
        sb.appendLine("secondary_muscles: ${yamlList(ex.secondaryMuscles)}")
        sb.appendLine("equipment: ${ex.equipment?.let { q(it) } ?: "null"}")
        sb.appendLine("custom: ${ex.custom}")
        sb.appendLine("sessions: ${bySession.size}")
        sb.appendLine("first_done: ${sets.minOfOrNull { it.loggedAt }?.let { date(it) } ?: "null"}")
        sb.appendLine("last_done: ${sets.maxOfOrNull { it.loggedAt }?.let { date(it) } ?: "null"}")
        sb.appendLine("best_e1rm_kg: ${best?.e1rmKg?.let { fmt1(it) } ?: "null"}")
        sb.appendLine("best_set: ${best?.let { q(it.short()) } ?: "null"}")
        sb.appendLine("heaviest_kg: ${heaviest?.let { fmt1(it.weightKg) } ?: "null"}")
        strengthFrom?.let { sb.appendLine("strength_from: ${date(it)}") }
        sb.appendLine("---")
        sb.appendLine("# ${ex.name}")
        sb.appendLine()
        imageName?.let { sb.appendLine("![[$it|240]]"); sb.appendLine() }
        sb.appendLine("**Equipment:** ${ex.equipment ?: "–"} · **Muscles:** ${(ex.primaryMuscles + ex.secondaryMuscles.map { "$it (secondary)" }).joinToString(", ")}")
        sb.appendLine()
        strengthFrom?.let {
            sb.appendLine("**Strength counts from ${date(it)}.** Earlier sessions (marked *old*) were done with different form or on another machine: they count for volume, not for bests or progression.")
            sb.appendLine()
        }
        sb.appendLine("## History")
        sb.appendLine("| Date | Session | Working sets | Best e1RM kg | Volume kg |")
        sb.appendLine("|------|---------|--------------|--------------|-----------|")
        for ((sid, ss) in bySession) {
            val w = ss.filter { !it.warmup }
            val sess = sessionById[sid]
            sb.appendLine(
                "| ${date(ss.first().loggedAt)}${if (strengthFrom != null && ss.first().loggedAt < strengthFrom) " *old*" else ""} | ${sess?.let { sessionLink(it) } ?: "–"} | " +
                    "${cell(w.joinToString(", ") { it.short() })} | ${w.mapNotNull { it.e1rmKg }.maxOrNull()?.let { fmt1(it) } ?: "–"} | " +
                    "${thousands(w.sumOf { it.volumeKg })} |"
            )
        }
        return sb.toString()
    }

    // ------------------------------------------------------------------ CSV

    private fun csv(v: Any?): String {
        val s = v?.toString() ?: ""
        return if (s.any { it == ',' || it == '"' || it == '\n' }) "\"" + s.replace("\"", "\"\"") + "\"" else s
    }

    fun setsCsv(sets: List<SetEntry>, sessions: Map<Long, Session>, catalog: Catalog, baselines: Map<String, Long> = emptyMap()): String {
        val sb = StringBuilder("session_id,date,time,split,exercise_id,exercise,muscle_group,set_no,type,weight,unit,weight_kg,reps,rir,rest_s,e1rm_kg,volume_kg,note,before_baseline\n")
        for ((sid, ss) in sets.groupBy { it.sessionId }) {
            val rest = restMap(ss)
            for (st in ss.sortedBy { it.loggedAt }) {
                val ex = catalog.byId(st.exerciseId)
                val row = listOf(
                    sid, date(st.loggedAt), timeSecF.format(at(st.loggedAt)), sessions[sid]?.split,
                    st.exerciseId, ex?.name, ex?.primaryMuscles?.firstNotNullOfOrNull { MuscleGroups.groupOf(it) },
                    st.setNo, if (st.warmup) "warmup" else "work", fmt(st.weight), st.unit.label, fmt1(st.weightKg),
                    st.reps, st.rir, rest[st.id], st.e1rmKg?.let { fmt1(it) }, fmt1(st.volumeKg), st.note,
                    if (Baselines.counts(st, baselines)) 0 else 1,
                )
                sb.append(row.joinToString(",") { csv(it) }).append('\n')
            }
        }
        return sb.toString()
    }

    fun sessionsCsv(sessions: List<Session>, setsBySession: Map<Long, List<SetEntry>>): String {
        val sb = StringBuilder("session_id,date,start,end,duration_min,split,gym,muscle_groups,working_sets,warmup_sets,total_reps,volume_kg,avg_rir,status,note,hidden\n")
        for (s in sessions) {
            val ss = setsBySession[s.id].orEmpty()
            if (ss.isEmpty()) continue
            val w = ss.filter { !it.warmup }
            val end = s.endedAt ?: ss.maxOf { it.loggedAt }
            val row = listOf(
                s.id, date(s.startedAt), time(s.startedAt), s.endedAt?.let { time(it) },
                ((end - s.startedAt) / 60000.0).roundToInt(), s.split, s.gym, s.muscleGroups.joinToString(";"),
                w.size, ss.size - w.size, w.sumOf { it.reps }, w.sumOf { it.volumeKg }.roundToLong(),
                w.mapNotNull { it.rir }.takeIf { it.isNotEmpty() }?.let { fmt1(it.average()) },
                if (s.endedAt == null) "in_progress" else "complete", s.note, if (s.hidden) 1 else 0,
            )
            sb.append(row.joinToString(",") { csv(it) }).append('\n')
        }
        return sb.toString()
    }

    // ------------------------------------------------------------------ static files

    fun claudeMd(): String = """
        # Gym log vault — guide for Claude

        This vault is written automatically by the GymLog Android app. Treat it as **read-only data**:
        the app regenerates these files from its own database, so manual edits get overwritten.

        ## Files
        - `Data/sets.csv` — **one row per set, complete history. Use this for any numeric analysis.**
        - `Data/sessions.csv` — one row per session (totals, gym name when detected). `hidden` = 1 marks
          sessions the user hid from stats (test entries); **exclude them from analysis.**
        - `Sessions/YYYY/YYYY-MM-DD <Split>.md` — human-readable session notes (YAML frontmatter + one table per exercise).
        - `Exercises/<Name>.md` — per-exercise summary and history, newest first.
        - `Dashboard.md` — Dataview queries for Obsidian (needs the Dataview plugin).

        ## sets.csv columns
        | column | meaning |
        |---|---|
        | session_id | joins to sessions.csv |
        | date, time | local time the set was logged (time = when the set was finished) |
        | split | Push / Pull / Legs / Freestyle |
        | exercise_id | stable id (free-exercise-db id, or `custom_…`) |
        | muscle_group | Chest, Back, Shoulders, Biceps, Triceps, Quads, Hamstrings, Glutes, Calves, Abs, Forearms |
        | set_no | order within the exercise in that session (warm-ups included) |
        | type | `work` or `warmup`. **Exclude warm-ups from volume, progression and PR analysis.** |
        | weight, unit | exactly as entered — the gym has both kg and lb equipment |
        | weight_kg | normalized to kg (1 lb = 0.45359237 kg). **Always compare using this.** |
        | reps | completed reps |
        | rir | reps in reserve, self-rated: 0 = failure, 1, 2, 3 = three **or more**. Empty for warm-ups |
        | rest_s | seconds since the previous set in the session (any exercise); empty for the first set |
        | e1rm_kg | RIR-adjusted Epley estimate: weight_kg × (1 + (reps + rir) / 30); empty if reps + rir > 15 |
        | volume_kg | weight_kg × reps for working sets, 0 for warm-ups |
        | note | free-text note attached to the set |
        | before_baseline | 1 = done with different form or on another machine, before he reset that exercise's strength baseline. **Exclude from progression, PR and strength analysis**; keep for volume |

        ## Conventions
        - Bodyweight exercises are logged with weight 0 (or the added weight for weighted variants).
        - The split rotation is Push → Pull → Legs. Freestyle sessions are extra and don't advance the rotation.
        - The app suggests +1 weight step when every working set last time had RIR ≥ 2 (double progression).
        - A session with `status: in_progress` is still running.
        - Hard sets = working sets at RIR 0–2 (RIR 3 means "3 or more", so it doesn't count as hard).
        - Assisted exercises (e.g. Assisted Triceps Dip) log the counterweight: less weight is harder,
          so their e1rm_kg is meaningless.

        ## Useful analyses
        - Progression per exercise: max e1rm_kg per session over time; flag exercises that stalled for 3+ sessions.
        - Weekly working sets per muscle_group (hypertrophy target is usually ~10–20 hard sets/week).
        - Effort: share of sets at RIR 0–1 vs 3+; RIR trend at a fixed weight shows strength gains before weight goes up.
        - Rest times vs performance on the following set.
        - Session frequency, duration, and gaps in the Push/Pull/Legs rotation.
    """.trimIndent() + "\n"

    fun dashboardMd(): String = """
        # 🏋 Gym dashboard
        Requires the **Dataview** community plugin.

        ## Recent sessions
        ```dataview
        TABLE date, split, duration_min AS "min", working_sets AS "sets", total_volume_kg AS "volume kg", avg_rir AS "avg RIR", prs AS "PRs"
        FROM "Sessions"
        WHERE type = "gym-session"
        SORT date DESC
        LIMIT 20
        ```

        ## Exercise bests
        ```dataview
        TABLE muscle_group AS "group", best_set AS "best set", best_e1rm_kg AS "e1RM kg", sessions, last_done AS "last"
        FROM "Exercises"
        WHERE type = "gym-exercise"
        SORT muscle_group ASC, best_e1rm_kg DESC
        ```
    """.trimIndent() + "\n"
}

package app.gymlog.session

import app.gymlog.connect.Changes
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.gymlog.auto.GymDetector
import app.gymlog.data.AppPrefs
import app.gymlog.data.Catalog
import app.gymlog.data.Dates
import app.gymlog.data.DayTemplates
import app.gymlog.data.Db
import app.gymlog.data.SecureStore
import app.gymlog.data.Exercise
import app.gymlog.data.ImageStore
import app.gymlog.data.LB_TO_KG
import app.gymlog.data.Session
import app.gymlog.data.SetEntry
import app.gymlog.data.Splits
import app.gymlog.data.WeightUnit
import app.gymlog.vault.VaultWriter
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.max
import kotlin.math.round

/** The values about to be logged for the next set. */
data class Draft(val weight: Double, val unit: WeightUnit, val reps: Int, val warmup: Boolean)

/** What a plan (Claude's or edited) asks for one exercise; pre-fills the logger. */
data class PlanTarget(
    val exerciseId: String,
    val sets: Int,
    val repsLow: Int,
    val repsHigh: Int,
    val weight: Double,
    val unit: WeightUnit,
    val rir: String,
    /** Coach's one-line cue and reason from the generated plan; empty for hand-made targets. */
    val cue: String = "",
    val reason: String = "",
) {
    /** The RIR values the target accepts, e.g. "1–2" -> {1, 2}, "0-1" -> {0, 1}, "2" -> {2}. */
    val rirValues: Set<Int>
        get() {
            val n = Regex("""\d""").findAll(rir).map { it.value.toInt().coerceIn(0, 3) }.toList()
            return when {
                n.isEmpty() -> emptySet()
                n.size == 1 -> setOf(n[0])
                else -> (minOf(n[0], n[1])..maxOf(n[0], n[1])).toSet()
            }
        }

    fun repsLabel(): String = if (repsLow == repsHigh) "$repsLow" else "$repsLow–$repsHigh"

    fun toJson(): JSONObject = JSONObject().put("id", exerciseId).put("sets", sets).put("lo", repsLow).put("hi", repsHigh)
        .put("w", weight).put("u", unit.name).put("rir", rir).put("cue", cue).put("why", reason)

    companion object {
        fun fromJson(o: JSONObject) = PlanTarget(
            o.getString("id"), o.getInt("sets"), o.getInt("lo"), o.getInt("hi"),
            o.getDouble("w"), WeightUnit.valueOf(o.getString("u")), o.optString("rir"),
            o.optString("cue"), o.optString("why"),
        )
    }
}

data class UiState(
    val session: Session? = null,
    val exercise: Exercise? = null,
    val image: Bitmap? = null,
    val setsThisExercise: List<SetEntry> = emptyList(),
    val sessionSets: List<SetEntry> = emptyList(),
    val draft: Draft? = null,
    val targetSets: Int = 3,
    val lastTime: List<SetEntry> = emptyList(),
    val restEndsAt: Long? = null,
    val restTotalSec: Int = 0,
    val nextExercise: Exercise? = null,
    val banner: String? = null,
    /** The plan's ask for the current exercise, if the session was started from a plan. */
    val planTarget: PlanTarget? = null,
    /** Every exercise's plan target in this session (empty unless started from a generated plan). */
    val targets: Map<String, PlanTarget> = emptyMap(),
    /** True while the draft still holds the plan's suggested values, untouched by the lifter. */
    val draftFromPlan: Boolean = false,
    val version: Long = 0,
) {
    val workingDone: Int get() = setsThisExercise.count { !it.warmup }
    val isLastInQueue: Boolean get() = session != null && session.currentIndex >= session.queue.size - 1
    val plannedDone: Boolean get() = isLastInQueue && workingDone >= targetSets
}

/**
 * All workout logic lives here. Both the notification (SessionService) and the app UI
 * call into this object and render [state].
 */
object SessionController {
    lateinit var db: Db; private set
    lateinit var catalog: Catalog; private set
    lateinit var prefs: AppPrefs; private set
    lateinit var images: ImageStore; private set
    lateinit var vault: VaultWriter; private set
    lateinit var secure: SecureStore; private set

    var state by mutableStateOf(UiState())
        private set

    /** Bumped after any edit to logged data (import, edits, hide, mapping), so charts reload. */
    var dataVersion by mutableStateOf(0L)
        private set

    private val listeners = CopyOnWriteArrayList<(UiState) -> Unit>()

    // Transient (not persisted) bits of the live session.
    private var draftOverride: Draft? = null
    private var restEndsAt: Long? = null
    private var restTotal: Int = 0
    private var banner: String? = null

    private lateinit var app: Context

    fun init(context: Context) {
        app = context.applicationContext
        db = Db(app)
        db.onWrite = { Changes.soon(app) }
        catalog = Catalog(app, db)
        prefs = AppPrefs(app)
        images = ImageStore(app) { refresh() }
        vault = VaultWriter(app, db, catalog, prefs, images)
        secure = SecureStore(prefs)
        loadPlan()
        migrateV02()
        refresh()
    }

    /** One-time: hide the two 19 Nov 2026 test sessions from stats (they stay in the vault). */
    private fun migrateV02() {
        if (prefs.v02Migrated) return
        db.allSessions().filter { isTestSession(it) }.forEach { db.setHidden(it.id, true) }
        prefs.v02Migrated = true
    }

    /** The 19 Nov 2026 entries were tests: a couple of minutes long. */
    fun isTestSession(s: Session): Boolean {
        val d = Dates.day(s.startedAt)
        return d.year == 2026 && d.monthValue == 11 && d.dayOfMonth == 19 &&
            ((s.endedAt ?: s.startedAt) - s.startedAt) < 5 * 60_000L
    }

    // ------------------------------------------------------------------ active plan (from "Start this")

    private var planSessionId: Long = -1
    private var plan: Map<String, PlanTarget> = emptyMap()
    private val planFile: File get() = File(app.filesDir, "active_plan.json")

    private fun loadPlan() {
        try {
            if (!planFile.exists()) return
            val o = JSONObject(planFile.readText())
            planSessionId = o.getLong("session")
            val arr = o.getJSONArray("targets")
            plan = (0 until arr.length()).map { PlanTarget.fromJson(arr.getJSONObject(it)) }.associateBy { it.exerciseId }
        } catch (_: Exception) {
            plan = emptyMap()
        }
    }

    private fun savePlan(sessionId: Long, targets: List<PlanTarget>) {
        planSessionId = sessionId
        plan = targets.associateBy { it.exerciseId }
        val arr = JSONArray().apply { targets.forEach { put(it.toJson()) } }
        planFile.writeText(JSONObject().put("session", sessionId).put("targets", arr).toString())
    }

    private fun planFor(sessionId: Long, exerciseId: String): PlanTarget? =
        if (sessionId == planSessionId) plan[exerciseId] else null

    /** Bump [dataVersion] and rewrite the whole vault so Obsidian matches the database. */
    fun dataChanged() {
        dataVersion++
        refresh()
        vault.writeAllAsync()
    }

    fun addListener(l: (UiState) -> Unit) = listeners.add(l)
    fun removeListener(l: (UiState) -> Unit) = listeners.remove(l)

    // ------------------------------------------------------------------ queries

    fun suggestedSplit(): String = Splits.next(db.lastRotationSplit())

    fun refresh() {
        val s = db.activeSession()
        if (s == null) {
            publish(UiState(version = state.version + 1))
            return
        }
        val ex = s.queue.getOrNull(s.currentIndex)?.let { catalog.byId(it) }
        val all = db.setsForSession(s.id)
        val setsEx = if (ex == null) emptyList() else all.filter { it.exerciseId == ex.id }
        val last = if (ex == null) emptyList() else db.lastTimeSets(ex.id, s.id)
        val pt = ex?.let { planFor(s.id, it.id) }
        val target = pt?.sets ?: last.count { !it.warmup }.takeIf { it > 0 } ?: 3
        val draft = ex?.let { draftOverride ?: computeDraft(it, setsEx, last, pt) }
        val next = s.queue.getOrNull(s.currentIndex + 1)?.let { catalog.byId(it) }
        publish(
            UiState(
                session = s,
                exercise = ex,
                image = ex?.let { images.bitmap(it) },
                setsThisExercise = setsEx,
                sessionSets = all,
                draft = draft,
                targetSets = target,
                lastTime = last,
                restEndsAt = restEndsAt,
                restTotalSec = restTotal,
                nextExercise = next,
                banner = banner,
                planTarget = pt,
                targets = if (s.id == planSessionId) plan else emptyMap(),
                draftFromPlan = pt != null && draftOverride == null && setsEx.none { !it.warmup },
                version = state.version + 1,
            )
        )
    }

    private fun publish(s: UiState) {
        state = s
        listeners.forEach { it(s) }
    }

    /**
     * Pre-fill: carry the weight you are using today, take target reps from the same set number
     * last time, and suggest +1 step when every working set last time had 2+ reps in reserve.
     */
    private fun computeDraft(ex: Exercise, setsEx: List<SetEntry>, last: List<SetEntry>, pt: PlanTarget? = null): Draft {
        val lastWorking = last.filter { !it.warmup }
        val doneWorking = setsEx.count { !it.warmup }

        // Started from a plan: its weight and the low end of its rep range, until something is logged.
        if (pt != null && setsEx.none { !it.warmup }) return Draft(pt.weight, pt.unit, pt.repsLow, false)

        val progressed: Draft? = lastWorking.firstOrNull()?.let { first ->
            val sameUnit = lastWorking.filter { it.unit == first.unit }
            val top = sameUnit.maxOf { it.weight }
            val easy = lastWorking.all { (it.rir ?: 0) >= 2 }
            val w = if (easy && top > 0) top + stepFor(ex, first.unit) else top
            Draft(roundW(w), first.unit, sameUnit.first { it.weight == top }.reps, false)
        }

        val lastLogged = setsEx.lastOrNull()
        if (lastLogged != null && !lastLogged.warmup) {
            val reps = lastWorking.getOrNull(doneWorking)?.reps ?: lastLogged.reps
            return Draft(lastLogged.weight, lastLogged.unit, reps, false)
        }
        if (lastLogged != null) { // only warm-ups so far: jump to the working weight if known
            return progressed ?: Draft(lastLogged.weight, lastLogged.unit, lastLogged.reps, false)
        }
        if (progressed != null) return progressed

        // First time ever doing this exercise.
        val unit = db.prefs(ex.id).unit ?: prefs.defaultUnit
        val w = when {
            ex.isBodyweight -> 0.0
            ex.equipment == "barbell" -> if (unit == WeightUnit.KG) 20.0 else 45.0
            else -> if (unit == WeightUnit.KG) 10.0 else 20.0
        }
        return Draft(w, unit, 10, false)
    }

    fun stepFor(ex: Exercise, unit: WeightUnit): Double {
        db.prefs(ex.id).step?.let { return it }
        val kg = unit == WeightUnit.KG
        return when (ex.equipment) {
            "dumbbell", "kettlebells" -> if (kg) 2.0 else 5.0
            "machine", "cable" -> if (kg) 5.0 else 10.0
            else -> if (kg) 2.5 else 5.0
        }
    }

    private fun roundW(w: Double) = round(w * 100) / 100

    // ------------------------------------------------------------------ session lifecycle

    /** Starts a session. For a split day the queue is the exercise order from the last time you did that day. */
    fun startSession(split: String, groups: List<String>, gym: String? = null) {
        if (db.activeSession() != null) return
        // The current plan's day template; otherwise the order you did that day last time.
        val queue = when {
            split == Splits.FREESTYLE -> emptyList()
            DayTemplates.queue(split, catalog).isNotEmpty() -> DayTemplates.queue(split, catalog)
            else -> db.lastSessionOfSplit(split, -1)?.let { s -> db.setsForSession(s.id).map { it.exerciseId }.distinct() }.orEmpty()
        }
        db.insertSession(System.currentTimeMillis(), split, groups, queue, gym ?: GymDetector.gymByWifi(app)?.name)
        draftOverride = null; restEndsAt = null; banner = null
        refresh()
        images.prefetch(queue.mapNotNull { catalog.byId(it) })
    }

    /** "Start this" on a plan: its exercise order, and weights/reps/sets pre-filled from the plan. */
    fun startSessionWithPlan(split: String, targets: List<PlanTarget>, gym: String? = null) {
        if (db.activeSession() != null) return
        val queue = targets.map { it.exerciseId }.filter { catalog.byId(it) != null }.distinct()
        val id = db.insertSession(System.currentTimeMillis(), split, Splits.groups[split].orEmpty(), queue, gym ?: GymDetector.gymByWifi(app)?.name)
        savePlan(id, targets)
        draftOverride = null; restEndsAt = null; banner = null
        refresh()
        images.prefetch(queue.mapNotNull { catalog.byId(it) })
    }

    fun finish() {
        val s = state.session ?: return
        if (db.setsForSession(s.id).isEmpty()) {
            db.deleteSession(s.id) // nothing logged: don't litter the vault
        } else {
            db.updateSession(s.copy(endedAt = System.currentTimeMillis()))
            vault.writeAsync(s.id, final = true)
        }
        draftOverride = null; restEndsAt = null; banner = null; lastChange = null
        refresh()
    }

    // ------------------------------------------------------------------ draft editing

    fun adjustWeight(dir: Int) {
        val d = state.draft ?: return
        val ex = state.exercise ?: return
        draftOverride = d.copy(weight = max(0.0, roundW(d.weight + dir * stepFor(ex, d.unit))))
        refresh()
    }

    fun adjustReps(dir: Int) {
        val d = state.draft ?: return
        draftOverride = d.copy(reps = max(0, d.reps + dir))
        refresh()
    }

    /** Switch kg <-> lb, converting and snapping to the nearest step of the new unit. */
    fun toggleUnit() {
        val d = state.draft ?: return
        val ex = state.exercise ?: return
        val nu = d.unit.other()
        val converted = if (nu == WeightUnit.LB) d.weight / LB_TO_KG else d.weight * LB_TO_KG
        val step = stepFor(ex, nu)
        draftOverride = d.copy(weight = roundW(round(converted / step) * step), unit = nu)
        db.setPrefUnit(ex.id, nu)
        refresh()
    }

    fun toggleWarmup() {
        val d = state.draft ?: return
        draftOverride = d.copy(warmup = !d.warmup)
        refresh()
    }

    fun setDraft(weight: Double?, unit: WeightUnit?, reps: Int?) {
        val d = state.draft ?: return
        draftOverride = d.copy(
            weight = weight?.let { roundW(it) } ?: d.weight,
            unit = unit ?: d.unit,
            reps = reps ?: d.reps,
        )
        refresh()
    }

    /** Free text from the notification "Type" action: "60x8", "135lb 5", "x10", "62.5". */
    fun applyTyped(text: String) {
        val d = state.draft ?: return
        val t = text.lowercase().replace(',', '.').trim()
        val unit = when {
            Regex("lbs?").containsMatchIn(t) -> WeightUnit.LB
            t.contains("kg") -> WeightUnit.KG
            else -> null
        }
        val nums = Regex("""\d+(?:\.\d+)?""").findAll(t).map { it.value }.toList()
        if (nums.isEmpty()) return
        if (t.startsWith("x") || t.startsWith("×")) {
            setDraft(null, unit, nums[0].toDouble().toInt())
        } else {
            setDraft(nums[0].toDouble(), unit, nums.getOrNull(1)?.toDouble()?.toInt() ?: d.reps)
        }
    }

    // ------------------------------------------------------------------ logging

    /** Logs the draft as a set. [rir] = reps in reserve (3 = 3 or more); ignored for warm-ups. */
    fun logSet(rir: Int?) {
        val s = state.session ?: return
        val ex = state.exercise ?: return
        val d = state.draft ?: return
        val now = System.currentTimeMillis()
        val entry = SetEntry(
            id = 0, sessionId = s.id, exerciseId = ex.id,
            setNo = state.setsThisExercise.size + 1,
            warmup = d.warmup, weight = d.weight, unit = d.unit, reps = d.reps,
            rir = if (d.warmup) null else rir,
            loggedAt = now, note = null,
        )

        banner = null
        if (!d.warmup && !ex.name.lowercase().contains("assisted")) {
            val prevBest = db.setsForExercise(ex.id).mapNotNull { it.e1rmKg }.maxOrNull()
            val e = entry.e1rmKg
            if (e != null && prevBest != null && e > prevBest + 0.05) banner = "🏆 New best: ${entry.short()}"
        }
        db.insertSet(entry)
        db.setPrefUnit(ex.id, d.unit)
        draftOverride = null

        restTotal = if (d.warmup) 60 else db.prefs(ex.id).restSec ?: prefs.restSec
        restEndsAt = now + restTotal * 1000L

        val workingAfter = state.workingDone + if (d.warmup) 0 else 1
        if (!d.warmup && workingAfter >= state.targetSets && s.currentIndex < s.queue.size - 1) {
            db.updateSession(s.copy(currentIndex = s.currentIndex + 1))
            banner = listOfNotNull(banner, "✓ ${ex.name} done").joinToString(" · ")
        }
        refresh()
        vault.writeAsync(s.id, final = false)
    }

    /** Removes the most recent set of the session and puts its values back into the draft. */
    fun undo() {
        val s = state.session ?: return
        val lastSet = state.sessionSets.maxByOrNull { it.loggedAt } ?: return
        db.deleteSet(lastSet.id)
        val idx = s.queue.indexOf(lastSet.exerciseId)
        if (idx >= 0 && idx != s.currentIndex) db.updateSession(s.copy(currentIndex = idx))
        draftOverride = Draft(lastSet.weight, lastSet.unit, lastSet.reps, lastSet.warmup)
        restEndsAt = null
        banner = "↶ Removed ${lastSet.short()}"
        refresh()
        vault.writeAsync(s.id, final = false)
    }

    fun addNote(text: String) {
        val s = state.session ?: return
        val clean = text.trim().ifEmpty { return }
        val lastSet = state.sessionSets.maxByOrNull { it.loggedAt }
        if (lastSet != null) {
            db.updateSetNote(lastSet.id, listOfNotNull(lastSet.note, clean).joinToString("; "))
        } else {
            db.updateSession(s.copy(note = listOfNotNull(s.note, clean).joinToString("; ")))
        }
        banner = "📝 Note saved"
        refresh()
        vault.writeAsync(s.id, final = false)
    }

    // ------------------------------------------------------------------ navigation

    fun next() {
        val s = state.session ?: return
        moveTo(s.currentIndex + 1)
    }

    fun prev() {
        val s = state.session ?: return
        moveTo(s.currentIndex - 1)
    }

    fun moveTo(index: Int) {
        val s = state.session ?: return
        if (index !in s.queue.indices || index == s.currentIndex) return
        db.updateSession(s.copy(currentIndex = index))
        draftOverride = null; banner = null
        refresh()
    }

    /** Adds an exercise and makes it the current one (or jumps to it if already queued). */
    fun addExercise(id: String) {
        val s = state.session ?: return
        val existing = s.queue.indexOf(id)
        if (existing >= 0) { moveTo(existing); return }
        val q = s.queue.toMutableList()
        val currentUntouched = state.exercise != null && state.setsThisExercise.isEmpty()
        val insertAt = when {
            q.isEmpty() -> 0
            currentUntouched -> s.currentIndex   // push the untouched one back
            else -> s.currentIndex + 1
        }
        q.add(insertAt, id)
        db.updateSession(s.copy(queue = q, currentIndex = insertAt))
        draftOverride = null; banner = null
        catalog.byId(id)?.let { images.prefetch(listOf(it)) }
        refresh()
    }

    /** Replaces the current exercise (e.g. machine taken). Keeps it if you already logged sets on it. */
    fun swapCurrent(id: String) {
        val s = state.session ?: return
        if (state.exercise == null || state.setsThisExercise.isNotEmpty() || id in s.queue) { addExercise(id); return }
        val q = s.queue.toMutableList()
        q[s.currentIndex] = id
        db.updateSession(s.copy(queue = q))
        draftOverride = null; banner = null
        catalog.byId(id)?.let { images.prefetch(listOf(it)) }
        refresh()
    }

    fun removeFromQueue(index: Int) {
        val s = state.session ?: return
        val id = s.queue.getOrNull(index) ?: return
        if (state.sessionSets.any { it.exerciseId == id }) return // keep anything with logged sets
        val q = s.queue.toMutableList().apply { removeAt(index) }
        val cur = when {
            index < s.currentIndex -> s.currentIndex - 1
            else -> s.currentIndex.coerceAtMost(max(0, q.size - 1))
        }
        db.updateSession(s.copy(queue = q, currentIndex = cur))
        draftOverride = null
        refresh()
    }

    // ------------------------------------------------------------------ changing the rest of the workout

    /** The gym this is about: the live session's, the one whose Wi-Fi we're on, or the last one trained at. */
    fun currentGym(): String? =
        db.activeSession()?.gym ?: GymDetector.gymByWifi(app)?.name ?: db.recentSessions(1).firstOrNull()?.gym

    /** What [replaceRest] changed, so one tap puts it back. Only the latest change; gone when the session ends. */
    private data class Change(
        val sessionId: Long,
        val queue: List<String>,
        val currentIndex: Int,
        val planSessionId: Long,
        val plan: Map<String, PlanTarget>,
        val gym: String?,
        val markedMissing: List<String>,
    )

    private var lastChange: Change? = null

    val canUndoChange: Boolean get() = lastChange?.sessionId == state.session?.id && lastChange != null

    /**
     * Replaces the exercises not started yet with [targets], in order (what Claude or Natro made of "the hack squat
     * isn't here"). Exercises with logged sets stay where they are; the current one stays if it has sets and isn't
     * done. [missing] are marked as not available at this session's gym. Returns false with no live session.
     */
    fun replaceRest(targets: List<PlanTarget>, missing: List<String> = emptyList(), note: String? = null): Boolean {
        val s = db.activeSession() ?: return false
        val sets = db.setsForSession(s.id)
        val started = s.queue.filter { id -> sets.any { it.exerciseId == id } }
        val fresh = targets.filter { catalog.byId(it.exerciseId) != null && it.exerciseId !in started }
            .distinctBy { it.exerciseId }
        val gym = s.gym
        val newlyMissing = if (gym == null) emptyList() else {
            val already = db.missingAt(gym).map { it.exerciseId }.toSet()
            missing.filter { it !in already && catalog.byId(it) != null }.distinct()
        }
        lastChange = Change(s.id, s.queue, s.currentIndex, planSessionId, plan, gym, newlyMissing)
        if (gym != null) newlyMissing.forEach { db.setMissing(gym, it, note) }

        val queue = started + fresh.map { it.exerciseId }
        // Stay on the current exercise if it's under way and not finished; otherwise go to the first new one.
        val cur = s.queue.getOrNull(s.currentIndex)
        val curSets = sets.count { it.exerciseId == cur && !it.warmup }
        val curTarget = cur?.let { planFor(s.id, it)?.sets } ?: 3
        val index = when {
            cur != null && cur in started && curSets < curTarget -> queue.indexOf(cur)
            fresh.isNotEmpty() -> started.size
            else -> (queue.size - 1).coerceAtLeast(0)
        }
        val merged = (if (s.id == planSessionId) plan else emptyMap()) + fresh.associateBy { it.exerciseId }
        savePlan(s.id, merged.values.toList())
        db.updateSession(s.copy(queue = queue, currentIndex = index))
        draftOverride = null
        banner = "↻ Workout changed"
        refresh()
        images.prefetch(fresh.mapNotNull { catalog.byId(it.exerciseId) })
        vault.writeAsync(s.id, final = false)
        return true
    }

    /** Puts back the queue, targets and gym marks from before the last [replaceRest]. */
    fun undoChange(): Boolean {
        val ch = lastChange ?: return false
        val s = db.activeSession()?.takeIf { it.id == ch.sessionId } ?: return false
        lastChange = null
        if (ch.gym != null) ch.markedMissing.forEach { db.clearMissing(ch.gym, it) }
        if (ch.planSessionId == s.id) savePlan(s.id, ch.plan.values.toList())
        else { planSessionId = ch.planSessionId; plan = ch.plan; planFile.delete() }
        db.updateSession(s.copy(queue = ch.queue, currentIndex = ch.currentIndex.coerceIn(0, (ch.queue.size - 1).coerceAtLeast(0))))
        draftOverride = null
        banner = "↶ Change undone"
        refresh()
        vault.writeAsync(s.id, final = false)
        return true
    }

    // ------------------------------------------------------------------ rest timer

    fun addRest(sec: Int) {
        val end = restEndsAt ?: System.currentTimeMillis()
        restEndsAt = end + sec * 1000L
        restTotal += sec
        refresh()
    }

    fun skipRest() {
        restEndsAt = null
        refresh()
    }

    /** Called by the service when the countdown hits zero. */
    fun restFinished() {
        if (restEndsAt == null) return
        restEndsAt = null
        if (banner?.startsWith("🏆") != true) banner = null
        refresh()
    }

    // ------------------------------------------------------------------ editing logged data

    fun editSet(entry: SetEntry) {
        db.updateSet(entry)
        dataChanged()
    }

    fun deleteSet(id: Long) {
        db.deleteSet(id)
        dataChanged()
    }

    fun setHidden(sessionId: Long, hidden: Boolean) {
        db.setHidden(sessionId, hidden)
        dataChanged()
    }

    fun updateSessionMeta(s: Session) {
        db.updateSessionMeta(s.id, s.startedAt, s.endedAt, s.split, s.gym, s.note)
        dataChanged()
    }

    /** Deletes a finished session, its sets and its vault note. */
    fun deleteSession(id: Long) {
        val s = db.session(id) ?: return
        if (s.endedAt == null && state.session?.id == id) return // finish or discard the live one instead
        vault.deleteSessionNoteAsync(s)
        db.deleteSession(id)
        dataChanged()
    }
}

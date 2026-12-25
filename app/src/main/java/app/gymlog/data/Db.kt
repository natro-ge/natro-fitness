package app.gymlog.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** Source of truth. The Obsidian vault is regenerated from this. */
class Db(context: Context) : SQLiteOpenHelper(context, "gymlog.db", null, 5) {

    /** Called on every write (Changes.kt tells Natro, so its copy follows). */
    var onWrite: (() -> Unit)? = null

    /** The database for a write: every write goes through here, so none is missed. */
    private val written: SQLiteDatabase get() = writableDatabase.also { onWrite?.invoke() }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE sessions(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                started_at INTEGER NOT NULL,
                ended_at INTEGER,
                split TEXT NOT NULL,
                groups_csv TEXT NOT NULL,
                gym TEXT,
                queue TEXT NOT NULL DEFAULT '',
                current_index INTEGER NOT NULL DEFAULT 0,
                vault_file TEXT,
                note TEXT,
                hidden INTEGER NOT NULL DEFAULT 0)"""
        )
        db.execSQL(
            """CREATE TABLE sets(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                session_id INTEGER NOT NULL,
                exercise_id TEXT NOT NULL,
                set_no INTEGER NOT NULL,
                warmup INTEGER NOT NULL,
                weight REAL NOT NULL,
                unit TEXT NOT NULL,
                reps INTEGER NOT NULL,
                rir INTEGER,
                logged_at INTEGER NOT NULL,
                note TEXT)"""
        )
        db.execSQL("CREATE INDEX sets_session ON sets(session_id)")
        db.execSQL("CREATE INDEX sets_exercise ON sets(exercise_id)")
        db.execSQL(
            """CREATE TABLE exercise_prefs(
                exercise_id TEXT PRIMARY KEY,
                unit TEXT,
                step REAL,
                rest_s INTEGER)"""
        )
        db.execSQL(
            """CREATE TABLE custom_exercises(
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                muscles TEXT NOT NULL,
                equipment TEXT)"""
        )
        createGyms(db)
        createV3(db)
        createV4(db)
        createV5(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createGyms(db)
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE sessions ADD COLUMN hidden INTEGER NOT NULL DEFAULT 0")
            createV3(db)
        }
        if (oldVersion < 4) createV4(db)
        if (oldVersion < 5) createV5(db)
    }

    /**
     * Strength baselines (see [Baselines]). He did these two wrong until 24 Dec 2026 (squats at partial depth), so the
     * heavier weights logged before then don't count. Set here, so it also holds after restoring an older backup.
     */
    private fun createV5(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE baselines(exercise_id TEXT PRIMARY KEY, from_ms INTEGER NOT NULL)")
        val from = Dates.startMs(java.time.LocalDate.of(2026, 12, 24))
        for (id in listOf("Hack_Squat", "custom_iso_lateral_kneeling_leg_curl_56970")) {
            db.insert("baselines", null, ContentValues().apply { put("exercise_id", id); put("from_ms", from) })
        }
    }

    /** v0.3: limits with an end date ("left knee hurts" for a week) and what a gym doesn't have. */
    private fun createV4(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE limits(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                text TEXT NOT NULL,
                created_at INTEGER NOT NULL,
                until_ms INTEGER)"""
        )
        db.execSQL(
            """CREATE TABLE gym_missing(
                gym TEXT NOT NULL,
                exercise_id TEXT NOT NULL,
                at INTEGER NOT NULL,
                note TEXT,
                PRIMARY KEY(gym, exercise_id))"""
        )
    }

    /** v0.2: muscle-credit overrides, weekly targets, bodyweight log. */
    private fun createV3(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE muscle_map(
                exercise_id TEXT NOT NULL,
                muscle TEXT NOT NULL,
                credit REAL NOT NULL,
                PRIMARY KEY(exercise_id, muscle))"""
        )
        db.execSQL("CREATE TABLE targets(muscle TEXT PRIMARY KEY, low REAL NOT NULL, high REAL NOT NULL)")
        db.execSQL(
            """CREATE TABLE bodyweight(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                at INTEGER NOT NULL,
                kg REAL NOT NULL,
                waist_cm REAL,
                chest_cm REAL,
                arm_cm REAL,
                thigh_cm REAL,
                note TEXT)"""
        )
    }

    private fun createGyms(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE gyms(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                lat REAL NOT NULL,
                lng REAL NOT NULL,
                radius_m REAL NOT NULL,
                ssid TEXT)"""
        )
    }

    // ---------- gyms ----------

    fun gyms(): List<Gym> = readableDatabase.rawQuery("SELECT * FROM gyms ORDER BY id", null).use { c ->
        val out = ArrayList<Gym>()
        while (c.moveToNext()) out += Gym(
            id = c.getLong(c.getColumnIndexOrThrow("id")),
            name = c.getString(c.getColumnIndexOrThrow("name")),
            lat = c.getDouble(c.getColumnIndexOrThrow("lat")),
            lng = c.getDouble(c.getColumnIndexOrThrow("lng")),
            radiusM = c.getFloat(c.getColumnIndexOrThrow("radius_m")),
            ssid = c.stringOrNull("ssid"),
        )
        out
    }

    fun gym(id: Long): Gym? = gyms().firstOrNull { it.id == id }

    fun insertGym(name: String, lat: Double, lng: Double, radiusM: Float, ssid: String?): Long =
        written.insert("gyms", null, ContentValues().apply {
            put("name", name); put("lat", lat); put("lng", lng); put("radius_m", radiusM); put("ssid", ssid)
        })

    fun deleteGym(id: Long) {
        written.delete("gyms", "id=?", arrayOf(id.toString()))
    }

    // ---------- sessions ----------

    fun insertSession(startedAt: Long, split: String, groups: List<String>, queue: List<String>, gym: String?): Long =
        written.insert("sessions", null, ContentValues().apply {
            put("started_at", startedAt)
            put("gym", gym)
            put("split", split)
            put("groups_csv", groups.joinToString(","))
            put("queue", queue.joinToString("\n"))
            put("current_index", 0)
        })

    fun updateSession(s: Session) {
        written.update("sessions", ContentValues().apply {
            put("ended_at", s.endedAt)
            put("queue", s.queue.joinToString("\n"))
            put("current_index", s.currentIndex)
            put("vault_file", s.vaultFile)
            put("note", s.note)
            put("split", s.split)
            put("groups_csv", s.muscleGroups.joinToString(","))
        }, "id=?", arrayOf(s.id.toString()))
    }

    /** Only touches vault_file, so the background vault writer never races the live session state. */
    fun setVaultFile(id: Long, name: String) {
        written.update("sessions", ContentValues().apply { put("vault_file", name) }, "id=?", arrayOf(id.toString()))
    }

    fun session(id: Long): Session? = querySessions("SELECT * FROM sessions WHERE id=?", id.toString()).firstOrNull()

    fun activeSession(): Session? =
        querySessions("SELECT * FROM sessions WHERE ended_at IS NULL ORDER BY id DESC LIMIT 1").firstOrNull()

    fun allSessions(): List<Session> = querySessions("SELECT * FROM sessions ORDER BY started_at")

    fun recentSessions(limit: Int): List<Session> =
        querySessions("SELECT * FROM sessions WHERE ended_at IS NOT NULL ORDER BY started_at DESC LIMIT $limit")

    fun lastSessionOfSplit(split: String, excludeId: Long): Session? = querySessions(
        """SELECT * FROM sessions WHERE split=? AND id<>?
           AND EXISTS(SELECT 1 FROM sets WHERE sets.session_id = sessions.id)
           ORDER BY started_at DESC LIMIT 1""",
        split, excludeId.toString()
    ).firstOrNull()

    fun lastRotationSplit(): String? {
        val placeholders = Splits.rotation.joinToString(",") { "?" }
        readableDatabase.rawQuery(
            "SELECT split FROM sessions WHERE split IN ($placeholders) ORDER BY started_at DESC LIMIT 1",
            Splits.rotation.toTypedArray()
        ).use { c -> return if (c.moveToFirst()) c.getString(0) else null }
    }

    fun deleteSession(id: Long) {
        written.delete("sets", "session_id=?", arrayOf(id.toString()))
        written.delete("sessions", "id=?", arrayOf(id.toString()))
    }

    fun setHidden(id: Long, hidden: Boolean) {
        written.update("sessions", ContentValues().apply { put("hidden", if (hidden) 1 else 0) }, "id=?", arrayOf(id.toString()))
    }

    /** Edits made after the fact (Session detail screen). */
    fun updateSessionMeta(id: Long, startedAt: Long, endedAt: Long?, split: String, gym: String?, note: String?) {
        written.update("sessions", ContentValues().apply {
            put("started_at", startedAt)
            if (endedAt == null) putNull("ended_at") else put("ended_at", endedAt)
            put("split", split)
            put("gym", gym)
            put("note", note)
        }, "id=?", arrayOf(id.toString()))
    }

    /** Insert a finished session with known times (vault import). */
    fun insertImportedSession(s: Session): Long = written.insert("sessions", null, ContentValues().apply {
        put("started_at", s.startedAt)
        put("ended_at", s.endedAt)
        put("split", s.split)
        put("groups_csv", s.muscleGroups.joinToString(","))
        put("gym", s.gym)
        put("queue", s.queue.joinToString("\n"))
        put("current_index", 0)
        put("note", s.note)
        put("hidden", if (s.hidden) 1 else 0)
    })

    private fun querySessions(sql: String, vararg args: String): List<Session> =
        readableDatabase.rawQuery(sql, args).use { c ->
            val out = ArrayList<Session>()
            while (c.moveToNext()) out += c.toSession()
            out
        }

    private fun Cursor.toSession() = Session(
        id = getLong(getColumnIndexOrThrow("id")),
        startedAt = getLong(getColumnIndexOrThrow("started_at")),
        endedAt = longOrNull("ended_at"),
        split = getString(getColumnIndexOrThrow("split")),
        muscleGroups = getString(getColumnIndexOrThrow("groups_csv")).split(",").filter { it.isNotBlank() },
        gym = stringOrNull("gym"),
        queue = getString(getColumnIndexOrThrow("queue")).split("\n").filter { it.isNotBlank() },
        currentIndex = getInt(getColumnIndexOrThrow("current_index")),
        vaultFile = stringOrNull("vault_file"),
        note = stringOrNull("note"),
        hidden = getInt(getColumnIndexOrThrow("hidden")) == 1,
    )

    // ---------- sets ----------

    fun insertSet(s: SetEntry): Long = written.insert("sets", null, ContentValues().apply {
        put("session_id", s.sessionId)
        put("exercise_id", s.exerciseId)
        put("set_no", s.setNo)
        put("warmup", if (s.warmup) 1 else 0)
        put("weight", s.weight)
        put("unit", s.unit.name)
        put("reps", s.reps)
        if (s.rir == null) putNull("rir") else put("rir", s.rir)
        put("logged_at", s.loggedAt)
        put("note", s.note)
    })

    fun updateSet(s: SetEntry) {
        written.update("sets", ContentValues().apply {
            put("exercise_id", s.exerciseId)
            put("set_no", s.setNo)
            put("warmup", if (s.warmup) 1 else 0)
            put("weight", s.weight)
            put("unit", s.unit.name)
            put("reps", s.reps)
            if (s.rir == null) putNull("rir") else put("rir", s.rir)
            put("logged_at", s.loggedAt)
            put("note", s.note)
        }, "id=?", arrayOf(s.id.toString()))
    }

    fun set(id: Long): SetEntry? = querySets("SELECT * FROM sets WHERE id=?", id.toString()).firstOrNull()

    fun updateSetNote(id: Long, note: String?) {
        written.update("sets", ContentValues().apply { put("note", note) }, "id=?", arrayOf(id.toString()))
    }

    fun deleteSet(id: Long) {
        written.delete("sets", "id=?", arrayOf(id.toString()))
    }

    fun setsForSession(sessionId: Long): List<SetEntry> =
        querySets("SELECT * FROM sets WHERE session_id=? ORDER BY logged_at", sessionId.toString())

    fun setsForExercise(exerciseId: String): List<SetEntry> =
        querySets("SELECT * FROM sets WHERE exercise_id=? ORDER BY logged_at", exerciseId)

    fun allSets(): List<SetEntry> = querySets("SELECT * FROM sets ORDER BY logged_at")

    /** [setsForExercise] from its strength baseline on: what weights, bests and suggestions are judged against. */
    fun strengthSets(exerciseId: String): List<SetEntry> = Baselines.after(setsForExercise(exerciseId), baselines())

    /**
     * All sets of [exerciseId] from the most recent session (other than [excludeSessionId]) that included it, unless
     * that's before its strength baseline.
     */
    fun lastTimeSets(exerciseId: String, excludeSessionId: Long): List<SetEntry> {
        val sets = strengthSets(exerciseId).filter { it.sessionId != excludeSessionId }
        val sid = sets.lastOrNull()?.sessionId ?: return emptyList()
        return sets.filter { it.sessionId == sid }
    }

    /** exercise id -> number of sessions it appeared in. */
    fun usageCounts(): Map<String, Int> =
        readableDatabase.rawQuery(
            "SELECT exercise_id, COUNT(DISTINCT session_id) FROM sets GROUP BY exercise_id", null
        ).use { c ->
            val m = HashMap<String, Int>()
            while (c.moveToNext()) m[c.getString(0)] = c.getInt(1)
            m
        }

    private fun querySets(sql: String, vararg args: String): List<SetEntry> =
        readableDatabase.rawQuery(sql, args).use { c ->
            val out = ArrayList<SetEntry>()
            while (c.moveToNext()) out += SetEntry(
                id = c.getLong(c.getColumnIndexOrThrow("id")),
                sessionId = c.getLong(c.getColumnIndexOrThrow("session_id")),
                exerciseId = c.getString(c.getColumnIndexOrThrow("exercise_id")),
                setNo = c.getInt(c.getColumnIndexOrThrow("set_no")),
                warmup = c.getInt(c.getColumnIndexOrThrow("warmup")) == 1,
                weight = c.getDouble(c.getColumnIndexOrThrow("weight")),
                unit = WeightUnit.valueOf(c.getString(c.getColumnIndexOrThrow("unit"))),
                reps = c.getInt(c.getColumnIndexOrThrow("reps")),
                rir = c.intOrNull("rir"),
                loggedAt = c.getLong(c.getColumnIndexOrThrow("logged_at")),
                note = c.stringOrNull("note"),
            )
            out
        }

    // ---------- prefs per exercise ----------

    data class ExercisePrefs(val unit: WeightUnit?, val step: Double?, val restSec: Int?)

    fun prefs(exerciseId: String): ExercisePrefs =
        readableDatabase.rawQuery("SELECT * FROM exercise_prefs WHERE exercise_id=?", arrayOf(exerciseId)).use { c ->
            if (!c.moveToFirst()) return ExercisePrefs(null, null, null)
            ExercisePrefs(
                unit = c.stringOrNull("unit")?.let { WeightUnit.valueOf(it) },
                step = c.doubleOrNull("step"),
                restSec = c.intOrNull("rest_s"),
            )
        }

    fun setPrefUnit(exerciseId: String, unit: WeightUnit) {
        val db = written
        db.execSQL("INSERT OR IGNORE INTO exercise_prefs(exercise_id) VALUES(?)", arrayOf(exerciseId))
        db.execSQL("UPDATE exercise_prefs SET unit=? WHERE exercise_id=?", arrayOf(unit.name, exerciseId))
    }

    // ---------- strength baselines ----------

    /** exercise id -> the first moment its sets count for strength (see [Baselines]). */
    fun baselines(): Map<String, Long> =
        readableDatabase.rawQuery("SELECT exercise_id, from_ms FROM baselines", null).use { c ->
            val out = HashMap<String, Long>()
            while (c.moveToNext()) out[c.getString(0)] = c.getLong(1)
            out
        }

    /** Null counts every set again. */
    fun setBaseline(exerciseId: String, fromMs: Long?) {
        if (fromMs == null) written.delete("baselines", "exercise_id=?", arrayOf(exerciseId))
        else written.insertWithOnConflict("baselines", null, ContentValues().apply {
            put("exercise_id", exerciseId); put("from_ms", fromMs)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    // ---------- custom exercises ----------

    fun insertCustomExercise(e: Exercise) {
        written.insert("custom_exercises", null, ContentValues().apply {
            put("id", e.id)
            put("name", e.name)
            put("muscles", e.primaryMuscles.joinToString(","))
            put("equipment", e.equipment)
        })
    }

    /** Keeps the given id (vault import of a custom exercise from another install). */
    fun insertCustomExerciseIfMissing(e: Exercise) {
        written.insertWithOnConflict("custom_exercises", null, ContentValues().apply {
            put("id", e.id)
            put("name", e.name)
            put("muscles", e.primaryMuscles.joinToString(","))
            put("equipment", e.equipment)
        }, SQLiteDatabase.CONFLICT_IGNORE)
    }

    fun customExercises(): List<Exercise> =
        readableDatabase.rawQuery("SELECT * FROM custom_exercises ORDER BY name", null).use { c ->
            val out = ArrayList<Exercise>()
            while (c.moveToNext()) out += Exercise(
                id = c.getString(c.getColumnIndexOrThrow("id")),
                name = c.getString(c.getColumnIndexOrThrow("name")),
                primaryMuscles = c.getString(c.getColumnIndexOrThrow("muscles")).split(",").filter { it.isNotBlank() },
                secondaryMuscles = emptyList(),
                equipment = c.stringOrNull("equipment"),
                category = "strength",
                image = null,
                custom = true,
            )
            out
        }

    // ---------- muscle credit overrides ----------

    fun muscleOverrides(): Map<String, Map<Muscle, Double>> =
        readableDatabase.rawQuery("SELECT exercise_id, muscle, credit FROM muscle_map", null).use { c ->
            val out = HashMap<String, MutableMap<Muscle, Double>>()
            while (c.moveToNext()) {
                val m = Muscle.of(c.getString(1)) ?: continue
                out.getOrPut(c.getString(0)) { LinkedHashMap() }[m] = c.getDouble(2)
            }
            out
        }

    /** Replaces the mapping for one exercise. Null restores the default. */
    fun setMuscleOverride(exerciseId: String, credit: Map<Muscle, Double>?) {
        val db = written
        db.beginTransaction()
        try {
            db.delete("muscle_map", "exercise_id=?", arrayOf(exerciseId))
            credit?.filterValues { it > 0 }?.forEach { (m, v) ->
                db.insert("muscle_map", null, ContentValues().apply {
                    put("exercise_id", exerciseId); put("muscle", m.key); put("credit", v)
                })
            }
            // An empty override ("trains nothing") is stored as a marker row so it isn't mistaken for "default".
            if (credit != null && credit.values.none { it > 0 }) {
                db.insert("muscle_map", null, ContentValues().apply {
                    put("exercise_id", exerciseId); put("muscle", "none"); put("credit", 0.0)
                })
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun overriddenExercises(): Set<String> =
        readableDatabase.rawQuery("SELECT DISTINCT exercise_id FROM muscle_map", null).use { c ->
            val out = HashSet<String>(); while (c.moveToNext()) out += c.getString(0); out
        }

    // ---------- weekly targets ----------

    fun targets(): Map<Muscle, Target> {
        val out = defaultTargets().toMutableMap()
        readableDatabase.rawQuery("SELECT muscle, low, high FROM targets", null).use { c ->
            while (c.moveToNext()) Muscle.of(c.getString(0))?.let { out[it] = Target(c.getDouble(1), c.getDouble(2)) }
        }
        return out
    }

    fun setTarget(m: Muscle, t: Target?) {
        if (t == null) written.delete("targets", "muscle=?", arrayOf(m.key))
        else written.insertWithOnConflict("targets", null, ContentValues().apply {
            put("muscle", m.key); put("low", t.low); put("high", t.high)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    // ---------- bodyweight ----------

    fun bodyweights(): List<BodyEntry> =
        readableDatabase.rawQuery("SELECT * FROM bodyweight ORDER BY at", null).use { c ->
            val out = ArrayList<BodyEntry>()
            while (c.moveToNext()) out += BodyEntry(
                id = c.getLong(c.getColumnIndexOrThrow("id")),
                at = c.getLong(c.getColumnIndexOrThrow("at")),
                kg = c.getDouble(c.getColumnIndexOrThrow("kg")),
                waistCm = c.doubleOrNull("waist_cm"),
                chestCm = c.doubleOrNull("chest_cm"),
                armCm = c.doubleOrNull("arm_cm"),
                thighCm = c.doubleOrNull("thigh_cm"),
                note = c.stringOrNull("note"),
            )
            out
        }

    fun insertBodyweight(e: BodyEntry): Long = written.insert("bodyweight", null, ContentValues().apply {
        put("at", e.at); put("kg", e.kg)
        put("waist_cm", e.waistCm); put("chest_cm", e.chestCm); put("arm_cm", e.armCm); put("thigh_cm", e.thighCm)
        put("note", e.note)
    })

    fun deleteBodyweight(id: Long) {
        written.delete("bodyweight", "id=?", arrayOf(id.toString()))
    }

    // ---------- limits ----------

    /** Limits still in force at [now]: no end date, or ending later. */
    fun limits(now: Long = System.currentTimeMillis()): List<Limit> =
        readableDatabase.rawQuery(
            "SELECT * FROM limits WHERE until_ms IS NULL OR until_ms > ? ORDER BY created_at",
            arrayOf(now.toString()),
        ).use { c ->
            val out = ArrayList<Limit>()
            while (c.moveToNext()) out += Limit(
                id = c.getLong(c.getColumnIndexOrThrow("id")),
                text = c.getString(c.getColumnIndexOrThrow("text")),
                createdAt = c.getLong(c.getColumnIndexOrThrow("created_at")),
                untilMs = c.longOrNull("until_ms"),
            )
            out
        }

    fun insertLimit(text: String, untilMs: Long?): Long = written.insert("limits", null, ContentValues().apply {
        put("text", text); put("created_at", System.currentTimeMillis()); put("until_ms", untilMs)
    })

    fun deleteLimit(id: Long) {
        written.delete("limits", "id=?", arrayOf(id.toString()))
    }

    // ---------- what a gym doesn't have ----------

    fun missingAt(gym: String): List<Missing> =
        readableDatabase.rawQuery("SELECT * FROM gym_missing WHERE gym=? ORDER BY at", arrayOf(gym)).use { c ->
            val out = ArrayList<Missing>()
            while (c.moveToNext()) out += Missing(
                gym = c.getString(c.getColumnIndexOrThrow("gym")),
                exerciseId = c.getString(c.getColumnIndexOrThrow("exercise_id")),
                at = c.getLong(c.getColumnIndexOrThrow("at")),
                note = c.stringOrNull("note"),
            )
            out
        }

    fun setMissing(gym: String, exerciseId: String, note: String?) {
        written.insertWithOnConflict("gym_missing", null, ContentValues().apply {
            put("gym", gym); put("exercise_id", exerciseId); put("at", System.currentTimeMillis()); put("note", note)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun clearMissing(gym: String, exerciseId: String) {
        written.delete("gym_missing", "gym=? AND exercise_id=?", arrayOf(gym, exerciseId))
    }

    // ---------- cursor helpers ----------

    private fun Cursor.stringOrNull(col: String): String? {
        val i = getColumnIndexOrThrow(col); return if (isNull(i)) null else getString(i)
    }

    private fun Cursor.longOrNull(col: String): Long? {
        val i = getColumnIndexOrThrow(col); return if (isNull(i)) null else getLong(i)
    }

    private fun Cursor.intOrNull(col: String): Int? {
        val i = getColumnIndexOrThrow(col); return if (isNull(i)) null else getInt(i)
    }

    private fun Cursor.doubleOrNull(col: String): Double? {
        val i = getColumnIndexOrThrow(col); return if (isNull(i)) null else getDouble(i)
    }
}

package app.gymlog.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** Source of truth. The Obsidian vault is regenerated from this. */
class Db(context: Context) : SQLiteOpenHelper(context, "gymlog.db", null, 2) {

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
                note TEXT)"""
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
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createGyms(db)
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
        writableDatabase.insert("gyms", null, ContentValues().apply {
            put("name", name); put("lat", lat); put("lng", lng); put("radius_m", radiusM); put("ssid", ssid)
        })

    fun deleteGym(id: Long) {
        writableDatabase.delete("gyms", "id=?", arrayOf(id.toString()))
    }

    // ---------- sessions ----------

    fun insertSession(startedAt: Long, split: String, groups: List<String>, queue: List<String>, gym: String?): Long =
        writableDatabase.insert("sessions", null, ContentValues().apply {
            put("started_at", startedAt)
            put("gym", gym)
            put("split", split)
            put("groups_csv", groups.joinToString(","))
            put("queue", queue.joinToString("\n"))
            put("current_index", 0)
        })

    fun updateSession(s: Session) {
        writableDatabase.update("sessions", ContentValues().apply {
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
        writableDatabase.update("sessions", ContentValues().apply { put("vault_file", name) }, "id=?", arrayOf(id.toString()))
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
        writableDatabase.delete("sets", "session_id=?", arrayOf(id.toString()))
        writableDatabase.delete("sessions", "id=?", arrayOf(id.toString()))
    }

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
    )

    // ---------- sets ----------

    fun insertSet(s: SetEntry): Long = writableDatabase.insert("sets", null, ContentValues().apply {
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

    fun updateSetNote(id: Long, note: String?) {
        writableDatabase.update("sets", ContentValues().apply { put("note", note) }, "id=?", arrayOf(id.toString()))
    }

    fun deleteSet(id: Long) {
        writableDatabase.delete("sets", "id=?", arrayOf(id.toString()))
    }

    fun setsForSession(sessionId: Long): List<SetEntry> =
        querySets("SELECT * FROM sets WHERE session_id=? ORDER BY logged_at", sessionId.toString())

    fun setsForExercise(exerciseId: String): List<SetEntry> =
        querySets("SELECT * FROM sets WHERE exercise_id=? ORDER BY logged_at", exerciseId)

    fun allSets(): List<SetEntry> = querySets("SELECT * FROM sets ORDER BY logged_at")

    /** All sets of [exerciseId] from the most recent session (other than [excludeSessionId]) that included it. */
    fun lastTimeSets(exerciseId: String, excludeSessionId: Long): List<SetEntry> {
        val sid = readableDatabase.rawQuery(
            "SELECT session_id FROM sets WHERE exercise_id=? AND session_id<>? ORDER BY logged_at DESC LIMIT 1",
            arrayOf(exerciseId, excludeSessionId.toString())
        ).use { c -> if (c.moveToFirst()) c.getLong(0) else return emptyList() }
        return querySets(
            "SELECT * FROM sets WHERE exercise_id=? AND session_id=? ORDER BY logged_at",
            exerciseId, sid.toString()
        )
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
        val db = writableDatabase
        db.execSQL("INSERT OR IGNORE INTO exercise_prefs(exercise_id) VALUES(?)", arrayOf(exerciseId))
        db.execSQL("UPDATE exercise_prefs SET unit=? WHERE exercise_id=?", arrayOf(unit.name, exerciseId))
    }

    // ---------- custom exercises ----------

    fun insertCustomExercise(e: Exercise) {
        writableDatabase.insert("custom_exercises", null, ContentValues().apply {
            put("id", e.id)
            put("name", e.name)
            put("muscles", e.primaryMuscles.joinToString(","))
            put("equipment", e.equipment)
        })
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

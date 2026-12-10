package app.gymlog.vault

import app.gymlog.data.Catalog
import app.gymlog.data.Db
import app.gymlog.data.Exercise
import app.gymlog.data.MuscleGroups
import app.gymlog.data.Session
import app.gymlog.data.SetEntry
import app.gymlog.data.WeightUnit
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * "Import history from vault": reads Data/sessions.csv and Data/sets.csv (the format [Markdown] writes)
 * and merges them into the database. Running it twice adds nothing the second time:
 * a session is matched by any set logged at the same second for the same exercise and set number, or by split +
 * start minute, and a set is matched by exercise + logged second + set number.
 */
class VaultImporter(private val db: Db, private val catalog: Catalog) {

    data class Result(val sessionsAdded: Int, val sessionsMerged: Int, val setsAdded: Int, val setsSkipped: Int, val exercisesAdded: Int) {
        val summary: String
            get() = if (sessionsAdded == 0 && setsAdded == 0) "Already up to date: $setsSkipped sets were already in the app."
            else "Added $sessionsAdded sessions and $setsAdded sets" +
                (if (sessionsMerged > 0) " ($sessionsMerged existing sessions completed)" else "") +
                (if (setsSkipped > 0) ". $setsSkipped sets were already there." else ".")
    }

    private val zone get() = ZoneId.systemDefault()

    fun import(sessionsCsv: String?, setsCsv: String, isTest: (Session) -> Boolean): Result {
        val setRows = Csv.parse(setsCsv)
        val sessionRows = sessionsCsv?.let { Csv.parse(it) }.orEmpty().associateBy { it["session_id"].orEmpty() }

        // Custom exercises from another install: recreate them with the same id.
        var exercisesAdded = 0
        for (r in setRows.distinctBy { it["exercise_id"] }) {
            val id = r["exercise_id"].orEmpty()
            if (id.isBlank() || catalog.byId(id) != null) continue
            val muscle = MuscleGroups.map[r["muscle_group"].orEmpty()]?.firstOrNull()
            db.insertCustomExerciseIfMissing(
                Exercise(id, r["exercise"].orEmpty().ifBlank { id }, listOfNotNull(muscle), emptyList(), null, "strength", null, custom = true)
            )
            exercisesAdded++
        }
        if (exercisesAdded > 0) catalog.invalidateCustom()

        // Index what's already in the database.
        val existingSessions = db.allSessions()
        val setKey = HashMap<String, Long>() // set key -> session id
        val bySession = HashMap<Long, MutableSet<String>>()
        for (s in db.allSets()) {
            val k = key(s)
            setKey[k] = s.sessionId
            bySession.getOrPut(s.sessionId) { HashSet() } += k
        }

        var sAdded = 0; var sMerged = 0; var setsAdded = 0; var skipped = 0
        val usedNames = HashSet<String>()

        val grouped = setRows.groupBy { it["session_id"].orEmpty() }
            .mapValues { (_, rows) -> rows.mapNotNull { row -> parseSet(row)?.let { row to it } } }
            .filterValues { it.isNotEmpty() }
            .toList()
            .sortedBy { (_, rows) -> rows.minOf { it.second.loggedAt } }

        for ((vaultSid, rows) in grouped) {
            val meta = sessionRows[vaultSid]
            val first = rows.minOf { it.second.loggedAt }
            val last = rows.maxOf { it.second.loggedAt }
            val split = meta?.get("split")?.ifBlank { null } ?: rows.first().first["split"].orEmpty().ifBlank { "Freestyle" }
            val start = meta?.let { parseTime(it["date"], it["start"]) } ?: first
            val keys = rows.map { key(it.second) }

            // Match: a set we already have, else the same split started in the same minute.
            val matchId = keys.firstNotNullOfOrNull { setKey[it] }
                ?: existingSessions.firstOrNull { it.split == split && kotlin.math.abs(it.startedAt - start) < 60_000 }?.id

            val sessionId: Long
            if (matchId != null) {
                sessionId = matchId
                if (keys.any { it !in bySession[matchId].orEmpty() }) sMerged++
            } else {
                val end = meta?.let { m ->
                    parseTime(m["date"], m["end"])?.let { e -> if (e < start) e + 86_400_000L else e }
                        ?: m["duration_min"]?.toIntOrNull()?.let { start + it * 60_000L }
                } ?: last
                val base = "${Markdown.date(start)} $split"
                var name = "$base.md"; var n = 2
                while (!usedNames.add(name)) name = "$base (${n++}).md"
                val s = Session(
                    id = 0, startedAt = start, endedAt = maxOf(end, last), split = split,
                    muscleGroups = meta?.get("muscle_groups").orEmpty().split(";").filter { it.isNotBlank() },
                    gym = meta?.get("gym")?.ifBlank { null },
                    queue = rows.map { it.second.exerciseId }.distinct(),
                    currentIndex = 0, vaultFile = null, note = meta?.get("note")?.ifBlank { null },
                    hidden = false,
                )
                val hidden = meta?.get("hidden") == "1" || isTest(s)
                sessionId = db.insertImportedSession(s.copy(hidden = hidden))
                db.setVaultFile(sessionId, name) // keep the note's existing file name instead of writing a "(2)" copy
                sAdded++
            }

            val have = bySession.getOrPut(sessionId) { HashSet() }
            for ((_, set) in rows) {
                val k = key(set)
                if (k in have) { skipped++; continue }
                db.insertSet(set.copy(sessionId = sessionId))
                have += k
                setKey[k] = sessionId
                setsAdded++
            }
        }
        return Result(sAdded, sMerged, setsAdded, skipped, exercisesAdded)
    }

    /** Same exercise, same second, same set number = the same set. */
    private fun key(s: SetEntry) = "${s.exerciseId}|${s.loggedAt / 1000}|${s.setNo}"

    private fun parseSet(r: Map<String, String>): SetEntry? {
        val at = parseTime(r["date"], r["time"]) ?: return null
        return SetEntry(
            id = 0, sessionId = 0,
            exerciseId = r["exercise_id"]?.ifBlank { null } ?: return null,
            setNo = r["set_no"]?.toIntOrNull() ?: 1,
            warmup = r["type"] == "warmup",
            weight = r["weight"]?.toDoubleOrNull() ?: 0.0,
            unit = if (r["unit"].equals("lb", true)) WeightUnit.LB else WeightUnit.KG,
            reps = r["reps"]?.toIntOrNull() ?: 0,
            rir = if (r["type"] == "warmup") null else r["rir"]?.toIntOrNull(),
            loggedAt = at,
            note = r["note"]?.ifBlank { null },
        )
    }

    private fun parseTime(date: String?, time: String?): Long? = try {
        val d = LocalDate.parse(date ?: return null)
        val t = LocalTime.parse(time?.ifBlank { null } ?: return null)
        d.atTime(t).atZone(zone).toInstant().toEpochMilli()
    } catch (_: Exception) {
        null
    }
}

/** Minimal RFC 4180 reader: quoted fields, doubled quotes, newlines inside quotes. */
object Csv {
    fun parse(text: String): List<Map<String, String>> {
        val rows = ArrayList<List<String>>()
        var field = StringBuilder()
        var row = ArrayList<String>()
        var quoted = false
        var i = 0
        val t = text.removePrefix("﻿")
        while (i < t.length) {
            val ch = t[i]
            if (quoted) {
                if (ch == '"') {
                    if (i + 1 < t.length && t[i + 1] == '"') { field.append('"'); i++ } else quoted = false
                } else field.append(ch)
            } else when (ch) {
                '"' -> quoted = true
                ',' -> { row += field.toString(); field = StringBuilder() }
                '\r' -> {}
                '\n' -> { row += field.toString(); rows += row; row = ArrayList(); field = StringBuilder() }
                else -> field.append(ch)
            }
            i++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) { row += field.toString(); rows += row }
        if (rows.isEmpty()) return emptyList()
        val header = rows.first()
        return rows.drop(1).filter { r -> r.any { it.isNotBlank() } }.map { r -> header.indices.associate { header[it] to r.getOrElse(it) { "" } } }
    }
}

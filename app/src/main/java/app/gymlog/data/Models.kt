package app.gymlog.data

import kotlin.math.round

enum class WeightUnit {
    KG, LB;

    val label: String get() = name.lowercase()
    fun other(): WeightUnit = if (this == KG) LB else KG
}

const val LB_TO_KG = 0.45359237

fun toKg(weight: Double, unit: WeightUnit): Double = if (unit == WeightUnit.KG) weight else weight * LB_TO_KG

/** Formats 32.5 -> "32.5", 30.0 -> "30". */
fun fmt(v: Double): String {
    val r = round(v * 100) / 100
    return if (r == r.toLong().toDouble()) r.toLong().toString() else r.toString().trimEnd('0').trimEnd('.')
}

fun fmt1(v: Double): String = fmt(round(v * 10) / 10)

data class Exercise(
    val id: String,
    val name: String,
    val primaryMuscles: List<String>,
    val secondaryMuscles: List<String>,
    val equipment: String?,
    val category: String,
    /** Relative image path inside free-exercise-db, e.g. "Barbell_Bench_Press/0.jpg". Null for custom ones. */
    val image: String?,
    val custom: Boolean = false,
) {
    val isBodyweight: Boolean get() = equipment == "body only"
}

data class SetEntry(
    val id: Long,
    val sessionId: Long,
    val exerciseId: String,
    val setNo: Int,
    val warmup: Boolean,
    val weight: Double,
    val unit: WeightUnit,
    val reps: Int,
    /** Reps in reserve. 3 means "3 or more". Null when unknown. */
    val rir: Int?,
    val loggedAt: Long,
    val note: String?,
) {
    val weightKg: Double get() = toKg(weight, unit)
    val volumeKg: Double get() = if (warmup) 0.0 else weightKg * reps

    /** RIR-adjusted Epley estimate: weight * (1 + (reps + rir) / 30). Only for working sets with <= 15 effective reps. */
    val e1rmKg: Double?
        get() {
            if (warmup || reps <= 0 || weightKg <= 0) return null
            val effective = reps + (rir ?: 0)
            if (effective > 15) return null
            return weightKg * (1 + effective / 30.0)
        }

    fun short(): String = "${fmt(weight)}${unit.label}×$reps" + (rir?.let { " @${rirLabel(it)}" } ?: "")
}

fun rirLabel(rir: Int): String = if (rir >= 3) "3+" else rir.toString()

data class Gym(
    val id: Long,
    val name: String,
    val lat: Double,
    val lng: Double,
    val radiusM: Float,
    /** Gym Wi-Fi name, used to confirm arrival faster than GPS. */
    val ssid: String?,
)

data class Session(
    val id: Long,
    val startedAt: Long,
    val endedAt: Long?,
    val split: String,
    val muscleGroups: List<String>,
    val gym: String?,
    /** Planned / chosen exercise ids, in order. */
    val queue: List<String>,
    val currentIndex: Int,
    val vaultFile: String?,
    val note: String?,
    /** Hidden from stats and charts (test entries). Still written to the vault. */
    val hidden: Boolean = false,
) {
    val durationMin: Long get() = ((endedAt ?: startedAt) - startedAt) / 60000
}

data class BodyEntry(
    val id: Long,
    val at: Long,
    val kg: Double,
    val waistCm: Double? = null,
    val chestCm: Double? = null,
    val armCm: Double? = null,
    val thighCm: Double? = null,
    val note: String? = null,
)

/** Something to plan around, e.g. "left knee hurts: no deep knee bends". Null [untilMs] = until removed. */
data class Limit(val id: Long, val text: String, val createdAt: Long, val untilMs: Long?)

/** An exercise this gym can't do (no machine, broken), keyed by the gym's name as sessions store it. */
data class Missing(val gym: String, val exerciseId: String, val at: Long, val note: String?)

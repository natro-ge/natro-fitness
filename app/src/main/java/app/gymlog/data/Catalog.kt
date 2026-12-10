package app.gymlog.data

import android.content.Context
import org.json.JSONArray

/** Exercise library: bundled free-exercise-db (public domain) + user's custom exercises. */
class Catalog(private val context: Context, private val db: Db) {

    private val bundled: List<Exercise> by lazy { loadBundled() }
    private var customCache: List<Exercise>? = null

    val all: List<Exercise>
        get() = bundled + custom()

    private val byIdCache = HashMap<String, Exercise>()

    fun byId(id: String): Exercise? {
        byIdCache[id]?.let { return it }
        val found = all.firstOrNull { it.id == id } ?: return null
        byIdCache[id] = found
        return found
    }

    fun custom(): List<Exercise> = customCache ?: db.customExercises().also { customCache = it }

    /** After custom exercises were added outside [addCustom] (vault import). */
    fun invalidateCustom() {
        customCache = null
        byIdCache.clear()
    }

    fun addCustom(name: String, group: String, equipment: String): Exercise {
        val id = "custom_" + name.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_') + "_" + System.currentTimeMillis() % 100000
        val muscles = MuscleGroups.map[group].orEmpty().take(1)
        val ex = Exercise(id, name.trim(), muscles, emptyList(), equipment, "strength", null, custom = true)
        db.insertCustomExercise(ex)
        customCache = null
        return ex
    }

    /** Exercises hitting any of the given groups (primary muscle), ranked by personal usage, then common equipment. */
    fun forGroups(groups: List<String>, usage: Map<String, Int>): List<Exercise> {
        val muscles = MuscleGroups.musclesFor(groups)
        val pool = if (muscles.isEmpty()) all else all.filter { ex -> ex.primaryMuscles.any { it in muscles } }
        return rank(pool, usage)
    }

    fun rank(pool: List<Exercise>, usage: Map<String, Int>): List<Exercise> {
        val equipRank = mapOf("barbell" to 0, "dumbbell" to 1, "cable" to 2, "machine" to 3, "body only" to 4, "e-z curl bar" to 5)
        return pool.sortedWith(
            compareByDescending<Exercise> { usage[it.id] ?: 0 }
                .thenBy { if (it.custom) 0 else 1 }
                .thenBy { equipRank[it.equipment] ?: 9 }
                .thenBy { it.name }
        )
    }

    private fun loadBundled(): List<Exercise> {
        val text = context.assets.open("exercises.json").bufferedReader().use { it.readText() }
        val arr = JSONArray(text)
        val skip = setOf("stretching", "cardio")
        val out = ArrayList<Exercise>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val category = o.optString("category")
            if (category in skip) continue
            val images = o.optJSONArray("images")
            out += Exercise(
                id = o.getString("id"),
                name = o.getString("name"),
                primaryMuscles = o.optJSONArray("primaryMuscles").strings(),
                secondaryMuscles = o.optJSONArray("secondaryMuscles").strings(),
                equipment = o.optString("equipment").takeIf { it.isNotBlank() && it != "null" },
                category = category,
                image = if (images != null && images.length() > 0) images.getString(0) else null,
            )
        }
        return out
    }

    private fun JSONArray?.strings(): List<String> {
        if (this == null) return emptyList()
        return (0 until length()).map { getString(it) }
    }
}

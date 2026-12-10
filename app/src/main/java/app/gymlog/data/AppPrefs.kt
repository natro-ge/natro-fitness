package app.gymlog.data

import android.content.Context

class AppPrefs(context: Context) {
    private val sp = context.getSharedPreferences("gymlog", Context.MODE_PRIVATE)

    var vaultUri: String?
        get() = sp.getString("vault_uri", null)
        set(v) = sp.edit().putString("vault_uri", v).apply()

    var defaultUnit: WeightUnit
        get() = WeightUnit.valueOf(sp.getString("default_unit", WeightUnit.KG.name)!!)
        set(v) = sp.edit().putString("default_unit", v.name).apply()

    /** When we last asked "start a session?" — avoids nagging on GPS jitter. */
    var lastArrivalPromptAt: Long
        get() = sp.getLong("last_arrival_prompt", 0)
        set(v) = sp.edit().putLong("last_arrival_prompt", v).apply()

    /** "Not now" pressed: stay quiet until we leave the gym. */
    var arrivalSnoozed: Boolean
        get() = sp.getBoolean("arrival_snoozed", false)
        set(v) = sp.edit().putBoolean("arrival_snoozed", v).apply()

    /** Time we left the gym geofence during an active session (0 = not left). */
    var leftGymAt: Long
        get() = sp.getLong("left_gym_at", 0)
        set(v) = sp.edit().putLong("left_gym_at", v).apply()

    /** Default rest between working sets, seconds. */
    var restSec: Int
        get() = sp.getInt("rest_sec", 120)
        set(v) = sp.edit().putInt("rest_sec", v.coerceIn(30, 600)).apply()

    // ---------- profile (Claude input) ----------

    var goal: String
        get() = sp.getString("goal", "Build muscle")!!
        set(v) = sp.edit().putString("goal", v).apply()

    var daysPerWeek: Int
        get() = sp.getInt("days_per_week", 3)
        set(v) = sp.edit().putInt("days_per_week", v.coerceIn(1, 7)).apply()

    var bodyweightKg: Double
        get() = sp.getFloat("bodyweight_kg", 68f).toDouble()
        set(v) = sp.edit().putFloat("bodyweight_kg", v.toFloat()).apply()

    var heightCm: Int
        get() = sp.getInt("height_cm", 174)
        set(v) = sp.edit().putInt("height_cm", v).apply()

    var experience: String
        get() = sp.getString("experience", "Intermediate")!!
        set(v) = sp.edit().putString("experience", v).apply()

    var injuries: String
        get() = sp.getString("injuries", "None")!!
        set(v) = sp.edit().putString("injuries", v).apply()

    /** Encrypted Anthropic API key (Base64 of IV + AES-GCM ciphertext; the key lives in Android Keystore). */
    var apiKeyCipher: String?
        get() = sp.getString("api_key_cipher", null)
        set(v) = sp.edit().putString("api_key_cipher", v).apply()

    // ---------- layout ----------

    /** Card order and hidden cards per screen, e.g. "next,week,under,recent". */
    fun cardOrder(screen: String, default: List<String>): List<String> {
        val saved = sp.getString("cards_$screen", null)?.split(",")?.filter { it in default } ?: return default
        return saved + default.filter { it !in saved }
    }

    fun setCardOrder(screen: String, order: List<String>) = sp.edit().putString("cards_$screen", order.joinToString(",")).apply()

    fun hiddenCards(screen: String): Set<String> = sp.getStringSet("hidden_cards_$screen", emptySet())!!.toSet()

    fun setHiddenCards(screen: String, hidden: Set<String>) = sp.edit().putStringSet("hidden_cards_$screen", hidden).apply()

    /** One-time v0.2 data fixes (hide the 19 Nov test sessions). */
    var v02Migrated: Boolean
        get() = sp.getBoolean("v02_migrated", false)
        set(v) = sp.edit().putBoolean("v02_migrated", v).apply()
}

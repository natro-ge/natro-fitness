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
}

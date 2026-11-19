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

    /** Default rest between working sets, seconds. */
    var restSec: Int
        get() = sp.getInt("rest_sec", 120)
        set(v) = sp.edit().putInt("rest_sec", v.coerceIn(30, 600)).apply()
}

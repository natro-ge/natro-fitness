package app.gymlog.auto

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.net.wifi.WifiManager
import androidx.core.content.ContextCompat
import app.gymlog.data.Gym
import app.gymlog.session.SessionController
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource

/**
 * Location side of auto-start: registers a geofence per saved gym with Play Services.
 * Geofencing is battery-cheap (the OS batches it with other location users).
 */
object GymDetector {
    /** Inside the fence this long before we ask — ignores driving past. */
    const val DWELL_MS = 3 * 60 * 1000

    @Volatile var lastError: String? = null; private set

    fun hasFine(ctx: Context) = granted(ctx, Manifest.permission.ACCESS_FINE_LOCATION)
    fun hasBackground(ctx: Context) = granted(ctx, Manifest.permission.ACCESS_BACKGROUND_LOCATION)

    private fun granted(ctx: Context, p: String) =
        ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED

    private fun pendingIntent(ctx: Context): PendingIntent = PendingIntent.getBroadcast(
        ctx, 0,
        Intent(ctx, AutoReceiver::class.java).setAction(AutoReceiver.A_GEOFENCE),
        // Play Services fills in the event extras, so this one must be mutable.
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
    )

    /** (Re)registers geofences for all saved gyms. Safe to call any time. */
    @SuppressLint("MissingPermission")
    fun register(ctx: Context) {
        val app = ctx.applicationContext
        if (!hasFine(app) || !hasBackground(app)) {
            lastError = "Location 'Allow all the time' not granted"
            return
        }
        val gyms = SessionController.db.gyms()
        val client = LocationServices.getGeofencingClient(app)
        val pi = pendingIntent(app)
        client.removeGeofences(pi).addOnCompleteListener {
            if (gyms.isEmpty()) return@addOnCompleteListener
            val fences = gyms.map { g ->
                Geofence.Builder()
                    .setRequestId("gym_${g.id}")
                    .setCircularRegion(g.lat, g.lng, g.radiusM)
                    .setExpirationDuration(Geofence.NEVER_EXPIRE)
                    .setTransitionTypes(Geofence.GEOFENCE_TRANSITION_ENTER or Geofence.GEOFENCE_TRANSITION_DWELL or Geofence.GEOFENCE_TRANSITION_EXIT)
                    .setLoiteringDelay(DWELL_MS)
                    .setNotificationResponsiveness(60_000)
                    .build()
            }
            val req = GeofencingRequest.Builder()
                .setInitialTrigger(GeofencingRequest.INITIAL_TRIGGER_DWELL)
                .addGeofences(fences)
                .build()
            try {
                client.addGeofences(req, pi)
                    .addOnSuccessListener { lastError = null }
                    .addOnFailureListener { lastError = it.message ?: "Geofence registration failed" }
            } catch (e: SecurityException) {
                lastError = e.message
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun currentLocation(ctx: Context, cb: (Location?) -> Unit) {
        if (!hasFine(ctx)) { cb(null); return }
        LocationServices.getFusedLocationProviderClient(ctx)
            .getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, CancellationTokenSource().token)
            .addOnSuccessListener { cb(it) }
            .addOnFailureListener { cb(null) }
    }

    /** Name of the connected Wi-Fi, or null. Needs location permission to be readable. */
    fun currentSsid(ctx: Context): String? {
        val wm = ctx.applicationContext.getSystemService(WifiManager::class.java) ?: return null
        @Suppress("DEPRECATION")
        val raw = wm.connectionInfo?.ssid ?: return null
        val s = raw.trim('"')
        return s.takeIf { it.isNotBlank() && it != "<unknown ssid>" }
    }

    fun gymByWifi(ctx: Context): Gym? {
        val ssid = currentSsid(ctx) ?: return null
        return SessionController.db.gyms().firstOrNull { it.ssid == ssid }
    }
}

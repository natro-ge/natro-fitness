package app.gymlog.auto

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.gymlog.session.SessionController
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingEvent

/** Internal events: geofence transitions, prompt buttons, auto-end alarm. Not exported. */
class AutoReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.action) {
            A_GEOFENCE -> onGeofence(ctx, intent)
            A_SNOOZE -> {
                SessionController.prefs.arrivalSnoozed = true
                Arrival.clearPrompts(ctx)
            }
            A_KEEP -> {
                SessionController.prefs.leftGymAt = 0
                Arrival.clearPrompts(ctx)
                AutoEnd.schedule(ctx)
            }
            A_IDLE_CHECK -> AutoEnd.check(ctx)
        }
    }

    private fun onGeofence(ctx: Context, intent: Intent) {
        val ev = GeofencingEvent.fromIntent(intent) ?: return
        if (ev.hasError()) return
        val ids = ev.triggeringGeofences.orEmpty().mapNotNull { it.requestId.removePrefix("gym_").toLongOrNull() }
        val gym = ids.firstNotNullOfOrNull { SessionController.db.gym(it) } ?: return
        when (ev.geofenceTransition) {
            Geofence.GEOFENCE_TRANSITION_ENTER -> {
                val wifi = gym.ssid != null && GymDetector.currentSsid(ctx) == gym.ssid
                Arrival.onEnter(ctx, gym, wifiConfirmed = wifi)
            }
            Geofence.GEOFENCE_TRANSITION_DWELL -> {
                SessionController.prefs.leftGymAt = 0
                Arrival.prompt(ctx, gym)
            }
            Geofence.GEOFENCE_TRANSITION_EXIT -> Arrival.onExit(ctx, gym)
        }
    }

    companion object {
        const val A_GEOFENCE = "app.gymlog.GEOFENCE"
        const val A_SNOOZE = "app.gymlog.SNOOZE"
        const val A_KEEP = "app.gymlog.KEEP"
        const val A_IDLE_CHECK = "app.gymlog.IDLE_CHECK"
    }
}

/** Geofences are wiped on reboot and app update — put them back. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            GymDetector.register(ctx)
            AutoEnd.schedule(ctx)
        }
    }
}

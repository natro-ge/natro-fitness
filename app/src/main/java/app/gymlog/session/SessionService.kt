package app.gymlog.session

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.RemoteInput
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.gymlog.auto.Arrival
import app.gymlog.data.Splits

/**
 * Keeps the workout notification alive (foreground service) and turns its button taps
 * into SessionController calls. Also runs the rest timer and buzzes when rest is over.
 */
class SessionService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var scheduledRestEnd: Long? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var foreground = false

    private val listener: (UiState) -> Unit = { render(it) }

    private val restDone = Runnable {
        vibrate()
        releaseWakeLock()
        scheduledRestEnd = null
        SessionController.restFinished()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Notifs.ensureChannels(this)
        SessionController.addListener(listener)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Always promote first: required within seconds of startForegroundService().
        goForeground(SessionController.state)
        handle(intent)
        if (SessionController.state.session == null) stop()
        return START_STICKY
    }

    private fun handle(intent: Intent?) {
        val c = SessionController
        when (intent?.action) {
            Notifs.A_START -> {
                val split = intent.getStringExtra(Notifs.EXTRA_SPLIT) ?: c.suggestedSplit()
                c.startSession(split, Splits.groups[split].orEmpty(), intent.getStringExtra(Notifs.EXTRA_GYM))
                Arrival.clearPrompts(this)
            }
            Notifs.A_W_MINUS -> c.adjustWeight(-1)
            Notifs.A_W_PLUS -> c.adjustWeight(1)
            Notifs.A_R_MINUS -> c.adjustReps(-1)
            Notifs.A_R_PLUS -> c.adjustReps(1)
            Notifs.A_UNIT -> c.toggleUnit()
            Notifs.A_WARMUP -> c.toggleWarmup()
            Notifs.A_LOG -> c.logSet(if (intent.hasExtra(Notifs.EXTRA_RIR)) intent.getIntExtra(Notifs.EXTRA_RIR, 2) else null)
            Notifs.A_UNDO -> c.undo()
            Notifs.A_PREV -> c.prev()
            Notifs.A_NEXT -> c.next()
            Notifs.A_REST_PLUS -> c.addRest(30)
            Notifs.A_FINISH -> c.finish()
            Notifs.A_TYPE -> remoteText(intent)?.let { c.applyTyped(it) } ?: c.refresh()
            Notifs.A_NOTE -> remoteText(intent)?.let { c.addNote(it) } ?: c.refresh()
            else -> render(c.state)
        }
    }

    private fun remoteText(intent: Intent): String? =
        RemoteInput.getResultsFromIntent(intent)?.getCharSequence(Notifs.KEY_TEXT)?.toString()?.takeIf { it.isNotBlank() }

    private fun goForeground(st: UiState) {
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, Notifs.SESSION_ID, Notifs.build(this, st), type)
        foreground = true
    }

    private fun render(st: UiState) {
        if (st.session == null) {
            stop()
            return
        }
        if (foreground) {
            getSystemService(NotificationManager::class.java).notify(Notifs.SESSION_ID, Notifs.build(this, st))
        }
        scheduleRest(st.restEndsAt)
    }

    private fun scheduleRest(end: Long?) {
        if (end == scheduledRestEnd) return
        handler.removeCallbacks(restDone)
        scheduledRestEnd = end
        if (end == null) {
            releaseWakeLock()
            return
        }
        val delay = (end - System.currentTimeMillis()).coerceAtLeast(0)
        // Handler time stops while the CPU sleeps, so hold a short partial wake lock for the countdown.
        releaseWakeLock()
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "gymlog:rest")
            .apply { acquire(delay + 5_000) }
        handler.postDelayed(restDone, delay)
    }

    private fun releaseWakeLock() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    private fun vibrate() {
        val v: Vibrator = if (Build.VERSION.SDK_INT >= 31) {
            getSystemService(VibratorManager::class.java).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
        v.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 350, 150, 350, 150, 600), -1))
    }

    private fun stop() {
        handler.removeCallbacks(restDone)
        releaseWakeLock()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        foreground = false
        stopSelf()
    }

    override fun onDestroy() {
        SessionController.removeListener(listener)
        handler.removeCallbacks(restDone)
        releaseWakeLock()
        super.onDestroy()
    }

    companion object {
        fun start(ctx: Context) {
            ContextCompat.startForegroundService(ctx, Intent(ctx, SessionService::class.java))
        }
    }
}

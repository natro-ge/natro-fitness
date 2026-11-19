package app.gymlog.auto

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import app.gymlog.session.SessionController
import kotlin.math.max
import kotlin.math.min

/**
 * Closes forgotten sessions:
 *  - 15 min after leaving the gym with no new sets, or
 *  - 90 min after the last logged set, wherever you are.
 */
object AutoEnd {
    const val LEFT_GRACE_MS = 15 * 60 * 1000L
    const val IDLE_MS = 90 * 60 * 1000L

    private var scheduledFor: Long? = null

    private fun pi(ctx: Context) = PendingIntent.getBroadcast(
        ctx, 60, Intent(ctx, AutoReceiver::class.java).setAction(AutoReceiver.A_IDLE_CHECK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** When the active session should auto-finish, or null if there is no session. */
    private fun dueAt(): Long? {
        val st = SessionController.state
        val s = st.session ?: return null
        val lastActivity = max(s.startedAt, st.sessionSets.maxOfOrNull { it.loggedAt } ?: 0)
        val left = SessionController.prefs.leftGymAt
        val leftDue = if (left > 0) max(left, lastActivity) + LEFT_GRACE_MS else Long.MAX_VALUE
        return min(lastActivity + IDLE_MS, leftDue)
    }

    fun schedule(ctx: Context) {
        val app = ctx.applicationContext
        val am = app.getSystemService(AlarmManager::class.java)
        val due = dueAt()
        if (due == scheduledFor) return
        scheduledFor = due
        if (due == null) {
            am.cancel(pi(app))
        } else {
            // Inexact is fine (may fire a few minutes late) and needs no special permission.
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, due, pi(app))
        }
    }

    fun check(ctx: Context) {
        val c = SessionController
        c.refresh()
        val due = dueAt() ?: return
        if (System.currentTimeMillis() >= due - 60_000) {
            val sets = c.state.sessionSets.size
            c.finish()
            c.prefs.leftGymAt = 0
            Arrival.clearPrompts(ctx)
            if (sets > 0) Arrival.notifyAutoSaved(ctx, sets)
        } else {
            scheduledFor = null
            schedule(ctx)
        }
    }
}

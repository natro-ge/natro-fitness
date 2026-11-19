package app.gymlog.auto

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import app.gymlog.MainActivity
import app.gymlog.R
import app.gymlog.data.Gym
import app.gymlog.data.Splits
import app.gymlog.session.Notifs
import app.gymlog.session.SessionController
import app.gymlog.session.SessionService

/** "You're at the gym — start Push?" and "You left — finish?" prompts. */
object Arrival {
    const val CH_PROMPTS = "prompts"
    const val ARRIVAL_ID = 2
    const val LEAVE_ID = 3
    const val AUTO_SAVED_ID = 4

    private const val REPROMPT_MS = 3 * 60 * 60 * 1000L     // don't ask again within 3 h
    private const val RECENT_SESSION_MS = 2 * 60 * 60 * 1000L // just trained here: stay quiet

    fun ensureChannel(ctx: Context) {
        val ch = NotificationChannel(CH_PROMPTS, "Gym arrival & leaving", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Asks to start a session when you arrive, and to finish when you leave"
        }
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
    }

    private fun nm(ctx: Context) = ctx.getSystemService(NotificationManager::class.java)

    fun onEnter(ctx: Context, gym: Gym, wifiConfirmed: Boolean) {
        val p = SessionController.prefs
        p.leftGymAt = 0
        nm(ctx).cancel(LEAVE_ID)
        if (wifiConfirmed) prompt(ctx, gym)
    }

    fun prompt(ctx: Context, gym: Gym) {
        val c = SessionController
        val p = c.prefs
        val now = System.currentTimeMillis()
        if (c.state.session != null) return
        if (p.arrivalSnoozed) return
        if (now - p.lastArrivalPromptAt < REPROMPT_MS) return
        val lastEnd = c.db.recentSessions(1).firstOrNull()?.endedAt ?: 0
        if (now - lastEnd < RECENT_SESSION_MS) return
        p.lastArrivalPromptAt = now

        val split = c.suggestedSplit()
        val lastOfSplit = c.db.recentSessions(30).firstOrNull { it.split == split }
        val prev = c.db.lastRotationSplit()
        val body = buildString {
            if (prev != null) append("Last: $prev → ")
            append("up next: $split (${Splits.groups[split].orEmpty().joinToString(", ")})")
            if (lastOfSplit != null) append("\nLast $split: ${app.gymlog.vault.Markdown.date(lastOfSplit.startedAt)}")
        }

        val start = PendingIntent.getForegroundService(
            ctx, 50,
            Intent(ctx, SessionService::class.java)
                .setAction(Notifs.A_START)
                .putExtra(Notifs.EXTRA_SPLIT, split)
                .putExtra(Notifs.EXTRA_GYM, gym.name),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val other = PendingIntent.getActivity(
            ctx, 51, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val snooze = PendingIntent.getBroadcast(
            ctx, 52, Intent(ctx, AutoReceiver::class.java).setAction(AutoReceiver.A_SNOOZE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val n = NotificationCompat.Builder(ctx, CH_PROMPTS)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("🏋 At ${gym.name} — start $split?")
            .setContentText(body.lines().first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setTimeoutAfter(2 * 60 * 60 * 1000L)
            .setContentIntent(start)
            .addAction(R.drawable.ic_stat, "Start $split", start)
            .addAction(R.drawable.ic_stat, "Other…", other)
            .addAction(R.drawable.ic_stat, "Not now", snooze)
            .build()
        nm(ctx).notify(ARRIVAL_ID, n)
    }

    fun onExit(ctx: Context, gym: Gym) {
        val c = SessionController
        c.prefs.arrivalSnoozed = false
        nm(ctx).cancel(ARRIVAL_ID)
        if (c.state.session == null) return
        c.prefs.leftGymAt = System.currentTimeMillis()

        val finish = PendingIntent.getService(
            ctx, 53, Intent(ctx, SessionService::class.java).setAction(Notifs.A_FINISH),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val keep = PendingIntent.getBroadcast(
            ctx, 54, Intent(ctx, AutoReceiver::class.java).setAction(AutoReceiver.A_KEEP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(ctx, CH_PROMPTS)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Left ${gym.name}? Finish your session")
            .setContentText("It saves automatically in ${AutoEnd.LEFT_GRACE_MS / 60000} min if you don't log more sets.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .addAction(R.drawable.ic_stat, "Finish now", finish)
            .addAction(R.drawable.ic_stat, "Keep going", keep)
            .build()
        nm(ctx).notify(LEAVE_ID, n)
        AutoEnd.schedule(ctx)
    }

    fun clearPrompts(ctx: Context) {
        nm(ctx).cancel(ARRIVAL_ID)
        nm(ctx).cancel(LEAVE_ID)
    }

    fun notifyAutoSaved(ctx: Context, sets: Int) {
        val open = PendingIntent.getActivity(
            ctx, 55, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(ctx, CH_PROMPTS)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Session saved ✓")
            .setContentText("Auto-finished after you stopped logging · $sets sets saved to your vault")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        nm(ctx).notify(AUTO_SAVED_ID, n)
    }
}

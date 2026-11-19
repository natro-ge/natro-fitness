package app.gymlog.session

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import app.gymlog.MainActivity
import app.gymlog.R
import app.gymlog.data.fmt

object Notifs {
    const val CH_SESSION = "session"
    const val SESSION_ID = 1
    const val KEY_TEXT = "text"

    // Service actions
    const val A_W_MINUS = "app.gymlog.W_MINUS"
    const val A_W_PLUS = "app.gymlog.W_PLUS"
    const val A_R_MINUS = "app.gymlog.R_MINUS"
    const val A_R_PLUS = "app.gymlog.R_PLUS"
    const val A_UNIT = "app.gymlog.UNIT"
    const val A_WARMUP = "app.gymlog.WARMUP"
    const val A_LOG = "app.gymlog.LOG"
    const val A_UNDO = "app.gymlog.UNDO"
    const val A_PREV = "app.gymlog.PREV"
    const val A_NEXT = "app.gymlog.NEXT"
    const val A_TYPE = "app.gymlog.TYPE"
    const val A_NOTE = "app.gymlog.NOTE"
    const val A_REST_PLUS = "app.gymlog.REST_PLUS"
    const val A_FINISH = "app.gymlog.FINISH"
    const val A_START = "app.gymlog.START"
    const val EXTRA_RIR = "rir"
    const val EXTRA_SPLIT = "split"
    const val EXTRA_GYM = "gym"

    // Activity screens
    const val EXTRA_SCREEN = "screen"
    const val SCREEN_SESSION = "session"
    const val SCREEN_PICK_ADD = "pick_add"
    const val SCREEN_PICK_SWAP = "pick_swap"

    fun ensureChannels(ctx: Context) {
        val ch = NotificationChannel(CH_SESSION, "Workout session", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Live logging controls during a workout"
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setShowBadge(false)
        }
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
    }

    private fun service(ctx: Context, action: String, req: Int, rir: Int? = null): PendingIntent {
        val i = Intent(ctx, SessionService::class.java).setAction(action)
        if (rir != null) i.putExtra(EXTRA_RIR, rir)
        return PendingIntent.getService(ctx, req, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    fun activity(ctx: Context, screen: String, req: Int): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java)
            .putExtra(EXTRA_SCREEN, screen)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(ctx, req, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun inputAction(ctx: Context, action: String, req: Int, title: String, hint: String): NotificationCompat.Action {
        val pi = PendingIntent.getService(
            ctx, req, Intent(ctx, SessionService::class.java).setAction(action),
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val input = RemoteInput.Builder(KEY_TEXT).setLabel(hint).build()
        return NotificationCompat.Action.Builder(R.drawable.ic_stat, title, pi)
            .addRemoteInput(input)
            .setAllowGeneratedReplies(false)
            .build()
    }

    fun build(ctx: Context, st: UiState): Notification {
        val s = st.session
        val b = NotificationCompat.Builder(ctx, CH_SESSION)
            .setSmallIcon(R.drawable.ic_stat)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(activity(ctx, SCREEN_SESSION, 1))

        if (s == null) {
            return b.setContentTitle("GymLog").setContentText("No active session").build()
        }

        val ex = st.exercise
        val d = st.draft
        if (ex == null || d == null) {
            return b.setContentTitle("${s.split} session · ${st.sessionSets.count { !it.warmup }} sets")
                .setContentText("Tap to pick your first exercise")
                .setContentIntent(activity(ctx, SCREEN_PICK_ADD, 2))
                .addAction(R.drawable.ic_stat, "Pick exercise", activity(ctx, SCREEN_PICK_ADD, 3))
                .addAction(R.drawable.ic_stat, "Finish", service(ctx, A_FINISH, 40))
                .build()
        }

        val setNo = st.workingDone + 1
        val setLabel = when {
            d.warmup -> "Warm-up"
            setNo > st.targetSets -> "Set $setNo (extra)"
            else -> "Set $setNo of ${st.targetSets}"
        }
        val lastTxt = st.lastTime.filter { !it.warmup }.takeIf { it.isNotEmpty() }
            ?.let { l -> "Last: " + l.joinToString(", ") { "${fmt(it.weight)}×${it.reps}" } }
            ?: "First time 🎯"
        val pos = "${s.currentIndex + 1}/${s.queue.size}"
        val weightTxt = if (ex.isBodyweight && d.weight == 0.0) "BW" else "${fmt(d.weight)} ${d.unit.label}"
        val nextHint = when {
            st.plannedDone -> "All planned done ✓ — add one or Finish"
            st.nextExercise != null && st.workingDone >= st.targetSets -> "Then: ${st.nextExercise.name}"
            else -> null
        }

        val big = RemoteViews(ctx.packageName, R.layout.notif_big)
        big.setTextViewText(R.id.title, "${ex.name}  ·  $pos")
        big.setTextViewText(R.id.subtitle, listOfNotNull("$setLabel · $lastTxt", nextHint).joinToString("\n"))
        if (st.image != null) big.setImageViewBitmap(R.id.img, st.image) else big.setImageViewResource(R.id.img, R.drawable.ic_stat)
        big.setTextViewText(R.id.weight, weightTxt)
        big.setTextViewText(R.id.reps, "${d.reps} reps")
        big.setTextViewText(R.id.banner, st.banner ?: "")
        big.setViewVisibility(R.id.banner, if (st.banner != null) View.VISIBLE else View.GONE)
        setRest(big, st)
        setLogButtons(ctx, big, d.warmup)
        big.setInt(R.id.warmup, "setBackgroundResource", if (d.warmup) R.drawable.notif_btn_accent else R.drawable.notif_btn)

        big.setOnClickPendingIntent(R.id.w_minus, service(ctx, A_W_MINUS, 10))
        big.setOnClickPendingIntent(R.id.w_plus, service(ctx, A_W_PLUS, 11))
        big.setOnClickPendingIntent(R.id.weight, service(ctx, A_UNIT, 12))
        big.setOnClickPendingIntent(R.id.r_minus, service(ctx, A_R_MINUS, 13))
        big.setOnClickPendingIntent(R.id.r_plus, service(ctx, A_R_PLUS, 14))
        big.setOnClickPendingIntent(R.id.warmup, service(ctx, A_WARMUP, 15))
        big.setOnClickPendingIntent(R.id.prev, service(ctx, A_PREV, 16))
        big.setOnClickPendingIntent(R.id.undo, service(ctx, A_UNDO, 17))
        big.setOnClickPendingIntent(R.id.next, service(ctx, A_NEXT, 18))
        big.setOnClickPendingIntent(R.id.swap, activity(ctx, SCREEN_PICK_SWAP, 19))
        big.setOnClickPendingIntent(R.id.rest_row, service(ctx, A_REST_PLUS, 25)) // tap timer = +30 s

        val small = RemoteViews(ctx.packageName, R.layout.notif_small)
        small.setTextViewText(R.id.title, ex.name)
        small.setTextViewText(R.id.subtitle, "$weightTxt × ${d.reps} · ${setLabel.lowercase()}")
        setLogButtons(ctx, small, d.warmup)

        b.setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(small)
            .setCustomBigContentView(big)
            .addAction(inputAction(ctx, A_TYPE, 30, "Type kg×reps", "e.g. 60x8 · 135lb 5 · x10"))
            .addAction(inputAction(ctx, A_NOTE, 31, "Note", "Note for the last set"))
            .addAction(R.drawable.ic_stat, "Finish", service(ctx, A_FINISH, 40))

        if (st.restEndsAt != null) b.setSubText("Resting") else b.setSubText(s.split)
        return b.build()
    }

    private fun setRest(rv: RemoteViews, st: UiState) {
        val end = st.restEndsAt
        if (end == null) {
            rv.setViewVisibility(R.id.rest_row, View.GONE)
            rv.setChronometer(R.id.rest, SystemClock.elapsedRealtime(), null, false)
        } else {
            val base = SystemClock.elapsedRealtime() + (end - System.currentTimeMillis())
            rv.setViewVisibility(R.id.rest_row, View.VISIBLE)
            rv.setChronometer(R.id.rest, base, null, true)
            rv.setChronometerCountDown(R.id.rest, true)
        }
    }

    private fun setLogButtons(ctx: Context, rv: RemoteViews, warmup: Boolean) {
        rv.setViewVisibility(R.id.rir_row, if (warmup) View.GONE else View.VISIBLE)
        rv.setViewVisibility(R.id.log_warmup, if (warmup) View.VISIBLE else View.GONE)
        rv.setOnClickPendingIntent(R.id.rir3, service(ctx, A_LOG, 23, 3))
        rv.setOnClickPendingIntent(R.id.rir2, service(ctx, A_LOG, 22, 2))
        rv.setOnClickPendingIntent(R.id.rir1, service(ctx, A_LOG, 21, 1))
        rv.setOnClickPendingIntent(R.id.rir0, service(ctx, A_LOG, 20, 0))
        rv.setOnClickPendingIntent(R.id.log_warmup, service(ctx, A_LOG, 24, null))
    }
}

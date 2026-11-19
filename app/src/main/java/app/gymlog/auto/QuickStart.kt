package app.gymlog.auto

import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import app.gymlog.MainActivity
import app.gymlog.data.Splits
import app.gymlog.session.Notifs
import app.gymlog.session.SessionController
import app.gymlog.session.SessionService

/**
 * Invisible activity behind every one-tap start: NFC tag (gymlog://start), Quick Settings tile,
 * and the app-icon shortcut. Starts the suggested split; if a session is running, opens it instead.
 */
class QuickStartActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val c = SessionController
        if (c.state.session != null) {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .putExtra(Notifs.EXTRA_SCREEN, Notifs.SCREEN_SESSION)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } else {
            val split = c.suggestedSplit()
            c.startSession(split, Splits.groups[split].orEmpty())
            SessionService.start(this)
            Arrival.clearPrompts(this)
            Toast.makeText(this, "$split started — log from the notification", Toast.LENGTH_SHORT).show()
        }
        finish()
    }
}

class StartTile : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        val tile = qsTile ?: return
        val active = SessionController.state.session
        if (active != null) {
            tile.state = Tile.STATE_ACTIVE
            tile.label = "Workout on"
            tile.subtitle = active.split
        } else {
            tile.state = Tile.STATE_INACTIVE
            tile.label = "Start workout"
            tile.subtitle = SessionController.suggestedSplit()
        }
        tile.updateTile()
    }

    override fun onClick() {
        super.onClick()
        val i = Intent(this, QuickStartActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 70, i, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(i)
        }
    }
}

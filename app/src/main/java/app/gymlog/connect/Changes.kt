package app.gymlog.connect

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper

/**
 * Tells Natro's phone app that the workout log changed, so the copy on Natro's server follows (its brain then asks
 * this app's connector for "export"). Every database write calls [soon]; a burst of them (a set logged, the vault
 * file noted, an edit) becomes one message, [QUIET_MS] after the last. Only Natro gets it: the broadcast names its
 * package and needs the connector's signature permission to be heard.
 */
object Changes {
    const val ACTION = "app.gymlog.CHANGED"
    private const val NATRO = "dev.natro"
    private const val QUIET_MS = 20_000L

    private val main = Handler(Looper.getMainLooper())
    private var app: Context? = null
    private val tell = Runnable {
        app?.sendBroadcast(Intent(ACTION).setPackage(NATRO), "app.gymlog.permission.CONNECT")
    }

    fun soon(context: Context) {
        app = context.applicationContext
        main.removeCallbacks(tell)
        main.postDelayed(tell, QUIET_MS)
    }
}

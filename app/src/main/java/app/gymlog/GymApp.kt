package app.gymlog

import android.app.Application
import app.gymlog.auto.Arrival
import app.gymlog.auto.AutoEnd
import app.gymlog.auto.GymDetector
import app.gymlog.session.Notifs
import app.gymlog.session.SessionController

class GymApp : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this
        SessionController.init(this)
        Notifs.ensureChannels(this)
        Arrival.ensureChannel(this)
        // Keep the auto-finish alarm in sync with every session change (new set, start, finish).
        SessionController.addListener { AutoEnd.schedule(this) }
        AutoEnd.schedule(this)
        GymDetector.register(this)
    }

    companion object {
        lateinit var instance: GymApp
            private set
    }
}

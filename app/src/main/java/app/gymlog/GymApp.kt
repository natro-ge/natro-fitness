package app.gymlog

import android.app.Application
import app.gymlog.session.Notifs
import app.gymlog.session.SessionController

class GymApp : Application() {
    override fun onCreate() {
        super.onCreate()
        SessionController.init(this)
        Notifs.ensureChannels(this)
    }
}

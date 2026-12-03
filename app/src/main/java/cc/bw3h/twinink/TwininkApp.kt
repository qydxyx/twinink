package cc.bw3h.twinink

import android.app.Application
import android.content.Context
import cc.bw3h.twinink.session.RoomSession

class TwininkApp : Application() {
    lateinit var session: RoomSession
        private set

    override fun onCreate() {
        super.onCreate()
        session = RoomSession(this)
    }

    companion object {
        fun from(context: Context): TwininkApp = context.applicationContext as TwininkApp
    }
}

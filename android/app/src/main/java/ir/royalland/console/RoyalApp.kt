package ir.royalland.console

import android.app.Application

class RoyalApp : Application() {
    companion object {
        lateinit var instance: RoyalApp
            private set
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
    }
}

package org.orbo.link

import android.app.Application

class LinkApp : Application() {
    lateinit var engine: LinkEngine
        private set

    override fun onCreate() {
        super.onCreate()
        engine = LinkEngine(this)
    }
}

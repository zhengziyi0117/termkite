package io.github.zhengziyi0117.termkite

import android.app.Application
import io.github.zhengziyi0117.termkite.data.SessionManager

class TermKiteApp : Application() {
    lateinit var sessionManager: SessionManager
        private set

    override fun onCreate() {
        super.onCreate()
        sessionManager = SessionManager(applicationContext)
    }
}

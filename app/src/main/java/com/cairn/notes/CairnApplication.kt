package com.cairn.notes

import android.app.Application
import com.cairn.notes.core.session.AppLockObserver
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class CairnApplication : Application() {

    @Inject
    lateinit var lockObserver: AppLockObserver

    override fun onCreate() {
        super.onCreate()
        // SQLCipher ships as a native library; load it once before Room opens.
        System.loadLibrary("sqlcipher")
        lockObserver.start()
    }
}

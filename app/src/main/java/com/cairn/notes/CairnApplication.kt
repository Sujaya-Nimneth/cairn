package com.cairn.notes

import android.app.Application
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class CairnApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        // SQLCipher ships as a native library; load it once before Room opens.
        System.loadLibrary("sqlcipher")
    }
}

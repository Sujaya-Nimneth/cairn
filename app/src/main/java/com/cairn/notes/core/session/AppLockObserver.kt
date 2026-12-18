package com.cairn.notes.core.session

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Feeds process foreground/background and screen-off events into
 * [VaultSession]. Started once from the Application.
 */
@Singleton
class AppLockObserver @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val session: VaultSession,
) {

    private var started = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) {
                // onScreenOff() only flips state here; VaultSession moves the
                // SQLCipher close and key zeroization to Dispatchers.IO.
                session.onScreenOff()
            }
        }
    }

    fun start() {
        if (started) return
        started = true

        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    session.onAppForegrounded()
                }

                override fun onStop(owner: LifecycleOwner) {
                    session.onAppBackgrounded()
                }
            },
        )

        ContextCompat.registerReceiver(
            context,
            screenReceiver,
            IntentFilter(Intent.ACTION_SCREEN_OFF),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }
}

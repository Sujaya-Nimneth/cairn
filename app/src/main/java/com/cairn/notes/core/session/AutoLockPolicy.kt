package com.cairn.notes.core.session

import com.cairn.notes.domain.model.AutoLockInterval

/**
 * Pure auto-lock decision. Timestamps are elapsed-realtime millis so wall
 * clock changes cannot extend an unlock window.
 */
object AutoLockPolicy {

    fun shouldLock(
        interval: AutoLockInterval,
        backgroundedAt: Long?,
        now: Long,
    ): Boolean {
        if (backgroundedAt == null) return false
        return when (interval) {
            AutoLockInterval.IMMEDIATELY -> true
            else -> now - backgroundedAt >= interval.millis
        }
    }
}

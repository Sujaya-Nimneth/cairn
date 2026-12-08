package com.cairn.notes.core.session

import com.cairn.notes.domain.model.AutoLockInterval
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoLockPolicyTest {

    @Test
    fun `never locks when the app has not been backgrounded`() {
        assertFalse(
            AutoLockPolicy.shouldLock(
                interval = AutoLockInterval.IMMEDIATELY,
                backgroundedAt = null,
                now = 10_000,
            ),
        )
    }

    @Test
    fun `immediate locks as soon as backgrounded`() {
        assertTrue(
            AutoLockPolicy.shouldLock(
                interval = AutoLockInterval.IMMEDIATELY,
                backgroundedAt = 1_000,
                now = 1_000,
            ),
        )
    }

    @Test
    fun `one minute boundary is exact`() {
        val start = 5_000L
        assertFalse(
            AutoLockPolicy.shouldLock(AutoLockInterval.ONE_MINUTE, start, start + 59_999),
        )
        assertTrue(
            AutoLockPolicy.shouldLock(AutoLockInterval.ONE_MINUTE, start, start + 60_000),
        )
    }

    @Test
    fun `five and fifteen minute boundaries`() {
        val start = 0L
        assertFalse(
            AutoLockPolicy.shouldLock(AutoLockInterval.FIVE_MINUTES, start, 299_999),
        )
        assertTrue(
            AutoLockPolicy.shouldLock(AutoLockInterval.FIVE_MINUTES, start, 300_000),
        )
        assertFalse(
            AutoLockPolicy.shouldLock(AutoLockInterval.FIFTEEN_MINUTES, start, 899_999),
        )
        assertTrue(
            AutoLockPolicy.shouldLock(AutoLockInterval.FIFTEEN_MINUTES, start, 900_000),
        )
    }

    @Test
    fun `clock moving backwards does not lock early`() {
        assertFalse(
            AutoLockPolicy.shouldLock(
                interval = AutoLockInterval.ONE_MINUTE,
                backgroundedAt = 10_000,
                now = 9_000,
            ),
        )
    }
}

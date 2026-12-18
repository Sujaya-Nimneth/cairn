package com.cairn.notes.core.session

/**
 * Durable out-of-band marker persisted outside the database, DataStore, and
 * cache directory so an interrupted wipe resumes automatically on restart.
 */
interface WipeMarkerStore {
    fun isWipePending(): Boolean
    fun markWipeStarted()
    fun clearWipeMarker(): Boolean
}

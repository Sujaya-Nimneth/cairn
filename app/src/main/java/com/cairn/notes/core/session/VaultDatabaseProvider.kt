package com.cairn.notes.core.session

/**
 * Narrow lifecycle surface used by [VaultSession]. Keeping open/close behind an
 * interface keeps `core.session` decoupled from `data.local` and lets session
 * tests run without an Android SQLite stack.
 */
interface VaultDatabaseProvider {
    fun open(dek: ByteArray)
    fun close()
    fun isOpen(): Boolean
    fun hasDatabaseFiles(): Boolean
    fun deleteDatabaseFiles(): Boolean
    fun deleteCache(): Boolean
}

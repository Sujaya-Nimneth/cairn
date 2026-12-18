package com.cairn.notes.data.local

import android.content.Context
import androidx.room.Room
import com.cairn.notes.core.crypto.VaultLockedException
import dagger.hilt.android.qualifiers.ApplicationContext
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Narrow lifecycle surface used by VaultSession. Keeping open/close behind an
 * interface lets session tests run without an Android SQLite stack.
 */
interface VaultDatabaseProvider {
    fun open(dek: ByteArray)
    fun close()
    fun isOpen(): Boolean
    fun hasDatabaseFiles(): Boolean
    fun deleteDatabaseFiles(): Boolean
    fun deleteCache(): Boolean
}

/**
 * Owns the single SQLCipher-backed Room instance. The database is only opened
 * after a successful unlock and is closed (flushing WAL) on lock.
 */
@Singleton
class DatabaseProvider @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : VaultDatabaseProvider {

    @Volatile
    private var database: CairnDatabase? = null

    private var activePassphrase: ByteArray? = null

    @Synchronized
    override fun open(dek: ByteArray) {
        if (database != null) return

        // SupportOpenHelperFactory's boolean enables write-ahead logging (not key
        // clearing). SQLCipher's SQLiteOpenHelper retains the passed byte[] for the
        // lifetime of the connection, so we own this copy and zeroize it on close
        // or failed open.
        val passphrase = dek.copyOf()
        var opened: CairnDatabase? = null
        try {
            val factory = SupportOpenHelperFactory(passphrase, null, true)
            opened = Room.databaseBuilder(
                context,
                CairnDatabase::class.java,
                CairnDatabase.NAME,
            )
                .openHelperFactory(factory)
                .addMigrations(CairnDatabase.MIGRATION_1_2)
                .build()

            // Force the key check now so a bad key fails during unlock, not on the
            // first UI query.
            opened.openHelper.writableDatabase
            database = opened
            activePassphrase = passphrase
        } catch (throwable: Throwable) {
            runCatching { opened?.close() }
            passphrase.fill(0)
            throw throwable
        }
    }

    @Synchronized
    override fun close() {
        try {
            database?.close()
        } finally {
            database = null
            activePassphrase?.fill(0)
            activePassphrase = null
        }
    }

    internal fun activePassphraseForTest(): ByteArray? = activePassphrase

    fun requireDatabase(): CairnDatabase =
        database ?: throw VaultLockedException()

    override fun isOpen(): Boolean = database != null

    override fun hasDatabaseFiles(): Boolean {
        val db = context.getDatabasePath(CairnDatabase.NAME)
        return listOf(
            db,
            File("${db.path}-wal"),
            File("${db.path}-shm"),
            File("${db.path}-journal"),
        ).any { it.exists() }
    }

    override fun deleteDatabaseFiles(): Boolean {
        val database = context.getDatabasePath(CairnDatabase.NAME)
        val targets = listOf(
            database,
            File("${database.path}-wal"),
            File("${database.path}-shm"),
            File("${database.path}-journal"),
        )
        targets.forEach { file ->
            if (file.exists()) file.delete()
        }
        return targets.none { it.exists() }
    }

    override fun deleteCache(): Boolean {
        val cache = context.cacheDir ?: return true
        if (!cache.exists()) return true
        cache.listFiles()?.forEach { child -> child.deleteRecursively() }
        return cache.listFiles().isNullOrEmpty()
    }
}

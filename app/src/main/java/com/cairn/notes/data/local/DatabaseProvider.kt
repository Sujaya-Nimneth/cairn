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
    fun deleteDatabaseFiles()
    fun deleteCache()
}

/**
 * Owns the single SQLCipher-backed Room instance. The database is only opened
 * after a successful unlock and is closed (flushing WAL) on lock.
 */
@Singleton
class DatabaseProvider @Inject constructor(
    @ApplicationContext private val context: Context,
) : VaultDatabaseProvider {

    @Volatile
    private var database: CairnDatabase? = null

    @Synchronized
    override fun open(dek: ByteArray) {
        if (database != null) return

        // SQLCipher takes ownership of this copy and clears it after opening
        // the connection (clearPassphrase = true).
        val passphrase = dek.copyOf()
        val factory = SupportOpenHelperFactory(passphrase, null, true)
        val opened = Room.databaseBuilder(
            context,
            CairnDatabase::class.java,
            CairnDatabase.NAME,
        )
            .openHelperFactory(factory)
            .addMigrations(CairnDatabase.MIGRATION_1_2)
            .build()

        // Force the key check now so a bad key fails during unlock, not on the
        // first UI query.
        try {
            opened.openHelper.writableDatabase
        } catch (throwable: Throwable) {
            opened.close()
            throw throwable
        }
        database = opened
    }

    @Synchronized
    override fun close() {
        database?.close()
        database = null
    }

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

    override fun deleteDatabaseFiles() {
        val database = context.getDatabasePath(CairnDatabase.NAME)
        listOf(
            database,
            File("${database.path}-wal"),
            File("${database.path}-shm"),
            File("${database.path}-journal"),
        ).forEach { file ->
            if (file.exists()) file.delete()
        }
    }

    override fun deleteCache() {
        context.cacheDir?.deleteRecursively()
    }
}

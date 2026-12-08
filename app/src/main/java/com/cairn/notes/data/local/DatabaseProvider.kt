package com.cairn.notes.data.local

import android.content.Context
import androidx.room.Room
import com.cairn.notes.core.crypto.VaultLockedException
import dagger.hilt.android.qualifiers.ApplicationContext
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Owns the single SQLCipher-backed Room instance. The database is only opened
 * after a successful unlock and is closed (flushing WAL) on lock.
 */
@Singleton
class DatabaseProvider @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    @Volatile
    private var database: CairnDatabase? = null

    @Synchronized
    fun open(dek: ByteArray): CairnDatabase {
        database?.let { return it }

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
        return opened
    }

    @Synchronized
    fun close() {
        database?.close()
        database = null
    }

    fun requireDatabase(): CairnDatabase =
        database ?: throw VaultLockedException()

    fun isOpen(): Boolean = database != null
}

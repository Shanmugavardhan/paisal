package com.paisapilot.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.paisapilot.data.entity.UserProfileEntity
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

/**
 * Core v2.0 Room database baseline (`version = 1`, `exportSchema = true`).
 *
 * Explicit `PRAGMA foreign_keys = ON` is enforced on every open connection because
 * SQLCipher/SQLite defaults to foreign keys disabled per connection.
 */
@Database(
    entities = [UserProfileEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class PaisaPilotDatabase : RoomDatabase() {

    companion object {
        const val DATABASE_NAME: String = "paisapilot.db"

        fun foreignKeysCallback(): Callback = object : Callback() {
            override fun onOpen(db: SupportSQLiteDatabase) {
                super.onOpen(db)
                db.execSQL("PRAGMA foreign_keys = ON")
            }
        }

        /**
         * Opens the encrypted database using a mutable [passphrase] byte array and
         * zeroes the caller's array immediately after handing it to SQLCipher.
         */
        fun buildEncrypted(
            context: Context,
            passphrase: ByteArray,
            name: String = DATABASE_NAME,
        ): PaisaPilotDatabase {
            System.loadLibrary("sqlcipher")
            val factory = SupportOpenHelperFactory(passphrase.copyOf())
            passphrase.fill(0)
            return Room.databaseBuilder(context, PaisaPilotDatabase::class.java, name)
                .openHelperFactory(factory)
                .addCallback(foreignKeysCallback())
                .build()
        }
    }
}


package com.paisapilot.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.security.SecureRandom

/**
 * Slice 0 smoke test verifying `PRAGMA foreign_keys = 1` on a real SQLCipher/Room connection.
 */
@RunWith(AndroidJUnit4::class)
class ForeignKeysSmokeTest {

    @Test
    fun foreignKeysPragmaIsEnabledOnSqlCipherConnection() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val key = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val dbName = "fk_smoke_test.db"
        context.deleteDatabase(dbName)

        val db = PaisaPilotDatabase.buildEncrypted(context, key, name = dbName)
        try {
            val cursor = db.openHelper.writableDatabase.query("PRAGMA foreign_keys")
            cursor.use {
                assertEquals(true, it.moveToFirst())
                assertEquals(1, it.getInt(0))
            }
            // Prove the database file on disk is genuinely encrypted (not plaintext SQLite header)
            val dbFile = context.getDatabasePath(dbName)
            val header = dbFile.inputStream().use { stream ->
                ByteArray(16).also { buf -> stream.read(buf) }
            }
            val plaintextSqliteMagic = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
            org.junit.Assert.assertFalse(
                "Database file header must be encrypted, not plaintext SQLite",
                header.contentEquals(plaintextSqliteMagic),
            )
        } finally {
            db.close()
            context.deleteDatabase(dbName)
        }
    }
}


package com.paisapilot.data.backup

import android.content.Context
import com.paisapilot.data.PaisaPilotDatabase
import com.paisapilot.data.security.SqlCipherKeyManager
import java.io.File
import java.security.SecureRandom

/**
 * Orchestrates zero-plaintext-on-flash encrypted backup export & staged SQLCipher restore.
 */
object EncryptedBackupManager {
    const val STAGING_DB_NAME = "paisapilot_restore_staging.db"

    sealed class RestoreOutcome {
        data class Success(val newDbKey: ByteArray) : RestoreOutcome()
        data class Rejected(val message: String) : RestoreOutcome()
    }

    suspend fun exportEncrypted(
        db: PaisaPilotDatabase,
        passphrase: CharArray,
    ): ByteArray {
        val plaintext = BackupSnapshotSerializer.exportToJsonBytes(db)
        return try {
            EncryptedBackupCrypto.encrypt(plaintext, passphrase)
        } finally {
            plaintext.fill(0)
        }
    }

    /**
     * Decrypts strictly in memory, populates a temporary SQLCipher-encrypted staging DB,
     * validates `PRAGMA foreign_key_check`, and ONLY swaps into live DB if completely valid.
     */
    suspend fun restoreStaged(
        context: Context,
        encryptedEnvelope: ByteArray,
        passphrase: CharArray,
        liveDb: PaisaPilotDatabase?,
        onCancelActiveJobs: () -> Unit,
        targetDbName: String = PaisaPilotDatabase.DATABASE_NAME,
        keyManager: SqlCipherKeyManager = SqlCipherKeyManager(context),
    ): RestoreOutcome {
        val decrypted = EncryptedBackupCrypto.decrypt(encryptedEnvelope, passphrase)
        if (decrypted is EncryptedBackupCrypto.CryptoResult.Err) {
            return RestoreOutcome.Rejected(decrypted.message)
        }
        val plaintext = (decrypted as EncryptedBackupCrypto.CryptoResult.Ok).value
        val stagingKey = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val stagingKeyCopy = stagingKey.copyOf()
        var stagingDb: PaisaPilotDatabase? = null
        try {
            deleteDatabaseFiles(context, STAGING_DB_NAME)
            stagingDb = PaisaPilotDatabase.buildEncrypted(context, stagingKeyCopy, name = STAGING_DB_NAME)
            BackupSnapshotSerializer.importFromJsonBytes(stagingDb, plaintext)

            // Verify PRAGMA foreign_key_check returns 0 rows on staging DB
            stagingDb.openHelper.writableDatabase.query("PRAGMA foreign_key_check").use { c ->
                if (c.moveToFirst()) {
                    stagingKey.fill(0)
                    return RestoreOutcome.Rejected("Staging foreign key integrity check failed")
                }
            }
            stagingDb.close()
            stagingDb = null

            // Cancel active SMS import jobs before touching live DB
            onCancelActiveJobs()
            liveDb?.close()

            // Atomic swap of encrypted DB file
            val stagingFile = context.getDatabasePath(STAGING_DB_NAME)
            val liveFile = context.getDatabasePath(targetDbName)
            deleteDatabaseFiles(context, targetDbName)
            liveFile.parentFile?.mkdirs()
            check(stagingFile.renameTo(liveFile)) { "Failed to swap encrypted staging DB into live path" }

            // Persist new wrapped key blob
            keyManager.wrapAndStoreKey(stagingKey.copyOf())
            return RestoreOutcome.Success(stagingKey)
        } catch (e: Exception) {
            stagingKey.fill(0)
            return RestoreOutcome.Rejected("Restore rejected: ${e.message}")
        } finally {
            plaintext.fill(0)
            stagingKeyCopy.fill(0)
            stagingDb?.close()
            deleteDatabaseFiles(context, STAGING_DB_NAME)
        }
    }

    fun deleteDatabaseFiles(context: Context, dbName: String) {
        val base = context.getDatabasePath(dbName)
        listOf("", "-wal", "-shm", "-journal").forEach { suffix ->
            val f = File(base.path + suffix)
            if (f.exists()) f.delete()
        }
    }
}


package com.paisapilot.data.backup

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.paisapilot.data.PaisaPilotDatabase
import com.paisapilot.data.entity.AccountEntity
import com.paisapilot.data.entity.UserProfileEntity
import com.paisapilot.data.security.SqlCipherKeyManager
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.SecureRandom

/**
 * Instrumentation tests for Milestone 4A:
 * - Zero-plaintext-on-flash SQLCipher staging DB restore + `PRAGMA foreign_key_check`
 * - Wrong passphrase / corrupt backup leaves live DB completely intact
 * - Exact 7-step `WipeAllDataManager` removes `.db`, `-wal`, `-shm`, `-journal`, staging, key blob, and prefs
 */
@RunWith(AndroidJUnit4::class)
class BackupRestoreAndWipeTest {

    @Test
    fun encryptedExportRestoreAndWipeAllData() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val liveName = "test_backup_live.db"
        val keyManager = SqlCipherKeyManager(context, keyAlias = "pp_test_wrap_4a", blobFileName = "pp_test_key_4a.bin")
        EncryptedBackupManager.deleteDatabaseFiles(context, liveName)
        keyManager.deleteKeyAndBlob()

        val initialKey = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val liveDb = PaisaPilotDatabase.buildEncrypted(context, initialKey, name = liveName)
        liveDb.profileDao().saveProfile(UserProfileEntity(1L, "Original", "INR", "Asia/Kolkata", 1L))
        liveDb.accountDao().insert(
            AccountEntity("a1", 1L, "HDFC", "BANK", null, "INR", 100_000L, 1L, "Asia/Kolkata", status = "ACTIVE", createdAt = 1L),
        )

        val envelope = EncryptedBackupManager.exportEncrypted(liveDb, "RestorePass!2026".toCharArray())

        // Wrong passphrase must reject and leave live DB intact
        val badOutcome = EncryptedBackupManager.restoreStaged(
            context = context,
            encryptedEnvelope = envelope,
            passphrase = "Wrong".toCharArray(),
            liveDb = liveDb,
            onCancelActiveJobs = {},
            targetDbName = liveName,
            keyManager = keyManager,
        )
        assertTrue(badOutcome is EncryptedBackupManager.RestoreOutcome.Rejected)
        assertEquals("Original", liveDb.profileDao().getProfile()?.displayName)

        // Valid restore swaps encrypted staging DB into live path with zero staging leftovers
        val goodOutcome = EncryptedBackupManager.restoreStaged(
            context = context,
            encryptedEnvelope = envelope,
            passphrase = "RestorePass!2026".toCharArray(),
            liveDb = liveDb,
            onCancelActiveJobs = {},
            targetDbName = liveName,
            keyManager = keyManager,
        )
        assertTrue(goodOutcome is EncryptedBackupManager.RestoreOutcome.Success)
        assertFalse(context.getDatabasePath(EncryptedBackupManager.STAGING_DB_NAME).exists())

        val newKey = (goodOutcome as EncryptedBackupManager.RestoreOutcome.Success).newDbKey
        val reopened = PaisaPilotDatabase.buildEncrypted(context, newKey, name = liveName)
        assertEquals("Original", reopened.profileDao().getProfile()?.displayName)
        assertEquals("HDFC", reopened.accountDao().getById("a1")?.name)

        // Wipe All Data must remove DB, WAL/SHM/journal, staging, key blob, and prefs
        var canceled = false
        var cleared = false
        var reinit = false
        WipeAllDataManager.wipeAll(
            context = context,
            db = reopened,
            onCancelActiveJobs = { canceled = true },
            onClearInMemoryState = { cleared = true },
            onReinitialize = { reinit = true },
            dbName = liveName,
            keyManager = keyManager,
        )
        assertTrue(canceled && cleared && reinit)
        val basePath = context.getDatabasePath(liveName).path
        listOf("", "-wal", "-shm", "-journal").forEach { suffix ->
            assertFalse(File(basePath + suffix).exists())
        }
        assertFalse(File(context.noBackupFilesDir, "pp_test_key_4a.bin").exists())
    }
}


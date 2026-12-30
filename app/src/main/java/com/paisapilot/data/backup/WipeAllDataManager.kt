package com.paisapilot.data.backup

import android.content.Context
import com.paisapilot.data.PaisaPilotDatabase
import com.paisapilot.data.security.SqlCipherKeyManager
import com.paisapilot.ui.security.AppSecurityPreferences

/**
 * Exact 7-step atomic ordered "Wipe All Data" (`12-ANDROID-PLATFORM-AND-SECURITY.md`):
 * 1. Caller enforces 2-step confirmation (+ biometric if App Lock on; tapjacking guarded).
 * 2. Cancel any active `ImportBankSmsUseCase` coroutine `Job` first.
 * 3. Clear all in-memory `StateFlow` snapshots immediately.
 * 4. Close Room/SQLCipher DB handle.
 * 5. Delete `.db`, `-wal`, `-shm`, `-journal`, staging files, and wrapped key blob in `noBackupFilesDir`.
 * 6. Delete Android Keystore alias & clear `AppSecurityPreferences`.
 * 7. Re-initialize clean `AppContainer` and reset UI to Onboarding.
 */
object WipeAllDataManager {
    fun wipeAll(
        context: Context,
        db: PaisaPilotDatabase?,
        onCancelActiveJobs: () -> Unit,
        onClearInMemoryState: () -> Unit,
        onReinitialize: () -> Unit,
        dbName: String = PaisaPilotDatabase.DATABASE_NAME,
        keyManager: SqlCipherKeyManager = SqlCipherKeyManager(context),
    ) {
        // Step 2
        onCancelActiveJobs()
        // Step 3
        onClearInMemoryState()
        // Step 4
        db?.close()
        // Step 5
        EncryptedBackupManager.deleteDatabaseFiles(context, dbName)
        EncryptedBackupManager.deleteDatabaseFiles(context, EncryptedBackupManager.STAGING_DB_NAME)
        // Step 6
        keyManager.deleteKeyAndBlob()
        context.getSharedPreferences("paisapilot_ui_prefs", Context.MODE_PRIVATE).edit().clear().apply()
        // Step 7
        onReinitialize()
    }
}


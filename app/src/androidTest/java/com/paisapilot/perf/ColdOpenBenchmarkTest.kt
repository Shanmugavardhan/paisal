package com.paisapilot.perf

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.paisapilot.data.PaisaPilotDatabase
import com.paisapilot.data.backup.EncryptedBackupManager
import com.paisapilot.data.security.KeyLoadResult
import com.paisapilot.data.security.SqlCipherKeyManager
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Cold-open timing harness (Keystore unwrap + SQLCipher DB open).
 * Budget: < 250 ms target on mid-range device.
 */
@RunWith(AndroidJUnit4::class)
class ColdOpenBenchmarkTest {

    @Test
    fun sqlCipherColdOpenUnder250msTarget() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dbName = "cold_open_bench.db"
        val km = SqlCipherKeyManager(context, keyAlias = "pp_bench_wrap", blobFileName = "pp_bench_key.bin")
        EncryptedBackupManager.deleteDatabaseFiles(context, dbName)
        km.deleteKeyAndBlob()

        // First launch initializes key & DB
        val initKey = (km.loadOrCreateKey() as KeyLoadResult.Success).key
        val initDb = PaisaPilotDatabase.buildEncrypted(context, initKey, name = dbName)
        initDb.openHelper.writableDatabase.query("PRAGMA user_version").use { it.moveToFirst() }
        initDb.close()

        // Measure cold open: Keystore unwrap + SQLCipher open
        val startMs = System.nanoTime() / 1_000_000L
        val key = (km.loadOrCreateKey() as KeyLoadResult.Success).key
        val db = PaisaPilotDatabase.buildEncrypted(context, key, name = dbName)
        db.openHelper.writableDatabase.query("PRAGMA foreign_keys").use { it.moveToFirst() }
        val elapsedMs = (System.nanoTime() / 1_000_000L) - startMs
        db.close()
        android.util.Log.i("ColdOpenBenchmark", "COLD_OPEN_MS=$elapsedMs")

        EncryptedBackupManager.deleteDatabaseFiles(context, dbName)
        km.deleteKeyAndBlob()
        assertTrue("Cold open took ${elapsedMs}ms (target: < 250ms)", elapsedMs < 250L)
    }
}


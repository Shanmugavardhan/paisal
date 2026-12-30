package com.paisapilot.data

import android.database.sqlite.SQLiteConstraintException
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.paisapilot.data.entity.*
import com.paisapilot.domain.DomainError
import com.paisapilot.domain.DomainResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.security.SecureRandom

/**
 * Instrumentation integrity suite for Milestone 2A:
 * - `PRAGMA foreign_keys == 1`
 * - All 9 unique / partial-unique indexes present
 * - Composite FK rejection on `planned_occurrences`
 * - `RollbackSignal` partial-write rollback parity
 * - SQLite constraint -> typed `DomainError` mapping
 */
@RunWith(AndroidJUnit4::class)
class RoomSchemaIntegrityTest {

    private fun openTempDb(name: String): PaisaPilotDatabase {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase(name)
        val key = ByteArray(32).also { SecureRandom().nextBytes(it) }
        return PaisaPilotDatabase.buildEncrypted(context, key, name = name)
    }

    @Test
    fun allNineUniqueIndexesAndForeignKeysEnabled() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = openTempDb("integrity_indexes.db")
        try {
            val sqlDb = db.openHelper.writableDatabase
            sqlDb.query("PRAGMA foreign_keys").use {
                assertTrue(it.moveToFirst())
                assertEquals(1, it.getInt(0))
            }
            val expectedIndexes = listOf(
                "idx_unique_active_emergency_fund",
                "idx_unique_source_message_id",
                "idx_unique_conversion_offset",
                "idx_unique_emi_conversion_reversal",
                "idx_unique_correction_orig_leg",
                "idx_unique_liability_contractual_seq",
                "idx_unique_occurrence_active_due_date",
                "idx_unique_goal_account_alloc",
                "index_planned_occurrences_planType_planId_scheduleVersion_recurrenceIndex",
            )
            val found = mutableSetOf<String>()
            sqlDb.query("SELECT name FROM sqlite_master WHERE type = 'index'").use {
                while (it.moveToNext()) found.add(it.getString(0))
            }
            expectedIndexes.forEach { idx ->
                assertTrue("Missing unique index: $idx (found=$found)", idx in found)
            }
        } finally {
            db.close()
            context.deleteDatabase("integrity_indexes.db")
        }
    }

    @Test
    fun compositeForeignKeyRejectsOrphanOccurrence() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = openTempDb("integrity_fk.db")
        try {
            try {
                db.planDao().insertOccurrences(
                    listOf(
                        PlannedOccurrenceEntity(
                            id = "orphan-1",
                            planType = "EXPENSE",
                            planId = "missing-plan",
                            scheduleVersion = 1,
                            recurrenceIndex = 0,
                            dueDate = "2027-01-01",
                            expectedAmountPaise = 1000L,
                            accountingRole = "EXPENSE_OUTFLOW",
                            createdAt = 1L,
                        ),
                    ),
                )
                fail("Expected SQLiteConstraintException for missing snapshot composite FK")
            } catch (e: SQLiteConstraintException) {
                val mapped = RoomTransactionRunner.mapSqliteConstraint(e)
                assertTrue(mapped is DomainError.DeletionBlockedByReferences)
            }
        } finally {
            db.close()
            context.deleteDatabase("integrity_fk.db")
        }
    }

    @Test
    fun rollbackSignalRollsBackPartialWriteOnDomainErr() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = openTempDb("integrity_rollback.db")
        try {
            val runner = RoomTransactionRunner(db)
            val result = runner.inTransactionResult<Unit> {
                db.profileDao().saveProfile(
                    UserProfileEntity(1L, "Ghost", "INR", "Asia/Kolkata", 1L),
                )
                DomainResult.Err(DomainError.InvalidAmount("force rollback"))
            }
            assertTrue(result.isErr)
            assertNull(db.profileDao().getProfile())
        } finally {
            db.close()
            context.deleteDatabase("integrity_rollback.db")
        }
    }
}


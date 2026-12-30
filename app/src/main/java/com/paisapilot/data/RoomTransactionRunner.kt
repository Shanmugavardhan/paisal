package com.paisapilot.data

import android.database.sqlite.SQLiteConstraintException
import androidx.room.withTransaction
import com.paisapilot.domain.DomainError
import com.paisapilot.domain.DomainResult
import com.paisapilot.domain.TransactionSource
import com.paisapilot.domain.ports.TransactionRunner
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate

/**
 * Production Room/SQLite [TransactionRunner] with identical rollback parity to JVM fakes:
 * - Serializes writes with a process-wide [Mutex].
 * - Throws private [RollbackSignal] inside `db.withTransaction` on `DomainResult.Err`,
 *   catches it outside, and returns `DomainResult.Err`.
 * - Maps raw [SQLiteConstraintException] from partial unique indexes / RESTRICT FKs
 *   into typed [DomainError] subtypes.
 */
class RoomTransactionRunner(
    private val db: PaisaPilotDatabase,
) : TransactionRunner {

    private val writeMutex = Mutex()

    private class RollbackSignal(val error: DomainError) : RuntimeException()

    override suspend fun <T> inTransactionResult(
        block: suspend () -> DomainResult<T>,
    ): DomainResult<T> = writeMutex.withLock {
        try {
            db.withTransaction {
                when (val result = block()) {
                    is DomainResult.Ok -> result
                    is DomainResult.Err -> throw RollbackSignal(result.error)
                }
            }
        } catch (signal: RollbackSignal) {
            DomainResult.Err(signal.error)
        } catch (e: SQLiteConstraintException) {
            DomainResult.Err(mapSqliteConstraint(e))
        }
    }

    companion object {
        /** Maps SQLite UNIQUE / FOREIGN KEY failures to typed [DomainError] subtypes. */
        fun mapSqliteConstraint(e: SQLiteConstraintException): DomainError {
            val msg = e.message.orEmpty()
            return when {
                msg.contains("idx_unique_source_message_id") ||
                    (msg.contains("transactions.source") && msg.contains("transactions.sourceMessageId")) ->
                    DomainError.DuplicateSourceMessageId(TransactionSource.BANK_SMS, "constraint-violation")
                msg.contains("idx_unique_active_emergency_fund") ->
                    DomainError.DuplicateActiveEmergencyFund()
                msg.contains("idx_unique_occurrence_active_due_date") ||
                    msg.contains("planned_occurrences.dueDate") ->
                    DomainError.OccurrenceDateCollision(LocalDate.of(1970, 1, 1))
                msg.contains("idx_unique_conversion_offset") ->
                    DomainError.DuplicateConversionOffset("constraint-violation")
                msg.contains("idx_unique_emi_conversion_reversal") ->
                    DomainError.InvalidEmiReference("Reversal already referenced by another EMI conversion")
                msg.contains("idx_unique_correction_orig_leg") ->
                    DomainError.InvalidCorrectionGroup("Duplicate reversal leg referencing same original leg")
                msg.contains("FOREIGN KEY constraint failed") ->
                    DomainError.DeletionBlockedByReferences("fk-restrict", "Operation blocked by RESTRICT foreign key")
                else ->
                    DomainError.InvalidParameterCombination("Database constraint violated: $msg")
            }
        }
    }
}


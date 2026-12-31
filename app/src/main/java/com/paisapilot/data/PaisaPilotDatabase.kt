package com.paisapilot.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.paisapilot.data.dao.*
import com.paisapilot.data.entity.*
import com.paisapilot.data.v2.*
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

/**
 * Full 14-table Core v2.0 Room database (`version = 1`, `exportSchema = true`).
 *
 * - Enforces `PRAGMA foreign_keys = ON` on every opened connection.
 * - Creates the **8 partial unique indexes** from `R&D/11-LOGICAL-DATA-MODEL.md` §4.1
 *   (the 9th unconditional unique index is declared on `PlannedOccurrenceEntity`).
 */
@Database(
    entities = [
        UserProfileEntity::class,
        AccountEntity::class,
        PlannedIncomeEntity::class,
        LiabilityEntity::class,
        PlannedExpenseEntity::class,
        PlannedTransferEntity::class,
        ScheduleVersionSnapshotEntity::class,
        PlannedOccurrenceEntity::class,
        TransferGroupEntity::class,
        TransferCorrectionGroupEntity::class,
        TransactionEntity::class,
        ReconciliationLinkEntity::class,
        FinancialGoalEntity::class,
        GoalAllocationEntity::class,
        UserCategoryEntity::class,
        MerchantRuleEntity::class,
        LiabilityDisplayMetaEntity::class,
        InvestmentSnapshotEntity::class,
    ],
    version = 2,
    exportSchema = true,
)
abstract class PaisaPilotDatabase : RoomDatabase() {
    abstract fun profileDao(): ProfileDao
    abstract fun accountDao(): AccountDao
    abstract fun planDao(): PlanDao
    abstract fun ledgerDao(): LedgerDao
    abstract fun reconciliationDao(): ReconciliationDao
    abstract fun goalDao(): GoalDao
    abstract fun snapshotDao(): SnapshotDao
    abstract fun v2UxDao(): V2UxDao

    companion object {
        const val DATABASE_NAME: String = "paisapilot.db"

        /** All 8 partial unique indexes (`11-LOGICAL-DATA-MODEL.md` §4.1). */
        val PARTIAL_UNIQUE_INDEX_SQL: List<String> = listOf(
            // 1. <= 1 active EMERGENCY_FUND goal per profile (INV-11)
            "CREATE UNIQUE INDEX IF NOT EXISTS idx_unique_active_emergency_fund ON financial_goals(profileId) WHERE goalType = 'EMERGENCY_FUND' AND status = 'ACTIVE'",
            // 2. Composite (source, sourceMessageId) dedupe across POSTED, DELETED_SOFT, cancelled legs (INV-15)
            "CREATE UNIQUE INDEX IF NOT EXISTS idx_unique_source_message_id ON transactions(source, sourceMessageId) WHERE sourceMessageId IS NOT NULL",
            // 3. <= 1 active Case B offsetting ADJUSTMENT per converted purchase (INV-25)
            "CREATE UNIQUE INDEX IF NOT EXISTS idx_unique_conversion_offset ON transactions(conversionSourceTransactionId) WHERE conversionSourceTransactionId IS NOT NULL AND status = 'POSTED'",
            // 4. No two purchases share one issuer reversal (INV-25)
            "CREATE UNIQUE INDEX IF NOT EXISTS idx_unique_emi_conversion_reversal ON transactions(emiConversionReversalTransactionId) WHERE emiConversionReversalTransactionId IS NOT NULL",
            // 5. No duplicate reversal leg referencing same original leg in a correction group (INV-20)
            "CREATE UNIQUE INDEX IF NOT EXISTS idx_unique_correction_orig_leg ON transactions(correctionGroupId, originalTransactionId) WHERE correctionGroupId IS NOT NULL",
            // 6. Monotonic never-reused liability contractualSequence (INV-17)
            "CREATE UNIQUE INDEX IF NOT EXISTS idx_unique_liability_contractual_seq ON planned_occurrences(planType, planId, contractualSequence) WHERE contractualSequence IS NOT NULL",
            // 7. Cross-version non-cancelled dueDate collision guard (INV-17, DEF-DOM-108)
            "CREATE UNIQUE INDEX IF NOT EXISTS idx_unique_occurrence_active_due_date ON planned_occurrences(planType, planId, dueDate) WHERE status != 'CANCELLED'",
            // 8. Single ACCOUNT_LINKED earmark row per goal/account pair
            "CREATE UNIQUE INDEX IF NOT EXISTS idx_unique_goal_account_alloc ON goal_allocations(goalId, accountId) WHERE allocationMode = 'ACCOUNT_LINKED'",
        )

        fun integrityCallback(): Callback = object : Callback() {
            override fun onCreate(db: SupportSQLiteDatabase) {
                super.onCreate(db)
                PARTIAL_UNIQUE_INDEX_SQL.forEach { db.execSQL(it) }
            }

            override fun onOpen(db: SupportSQLiteDatabase) {
                super.onOpen(db)
                db.execSQL("PRAGMA foreign_keys = ON")
            }
        }

        private val HEX_CHARS = "0123456789abcdef".toByteArray(Charsets.US_ASCII)

        /**
         * Encodes a 32-byte `SecureRandom` key into SQLCipher's official 67-byte ASCII
         * raw-key format: `x'<64 lowercase hex chars>'`.
         *
         * Skips redundant PBKDF2 stretching for a full-entropy 256-bit random key while
         * preserving full AES-256-CBC + HMAC-SHA512 page encryption.
         */
        internal fun encodeRawSqlCipherKey(rawKey32: ByteArray): ByteArray {
            require(rawKey32.size == 32) { "Expected 32-byte SQLCipher key (got ${rawKey32.size})" }
            val out = ByteArray(67)
            out[0] = 'x'.code.toByte()
            out[1] = '\''.code.toByte()
            for (i in 0 until 32) {
                val v = rawKey32[i].toInt() and 0xFF
                out[2 + i * 2] = HEX_CHARS[v ushr 4]
                out[3 + i * 2] = HEX_CHARS[v and 0x0F]
            }
            out[66] = '\''.code.toByte()
            return out
        }

        /**
         * Opens the encrypted database using a mutable 32-byte [passphrase] encoded as a
         * SQLCipher raw key (`x'<64-hex>'`). Zeroizes both the caller's 32-byte array and
         * the intermediate 67-byte ASCII buffer immediately after handing it to SQLCipher.
         */
        fun buildEncrypted(
            context: Context,
            passphrase: ByteArray,
            name: String = DATABASE_NAME,
        ): PaisaPilotDatabase {
            System.loadLibrary("sqlcipher")
            val rawKeyAscii = encodeRawSqlCipherKey(passphrase)
            val factory = try {
                SupportOpenHelperFactory(rawKeyAscii.copyOf())
            } finally {
                passphrase.fill(0)
                rawKeyAscii.fill(0)
            }
            return Room.databaseBuilder(context, PaisaPilotDatabase::class.java, name)
                .openHelperFactory(factory)
                .addMigrations(MIGRATION_1_2)
                .addCallback(integrityCallback())
                .build()
        }
    }
}

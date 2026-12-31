package com.paisapilot.data.v2

import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

/**
 * Clean additive `v2` SQLCipher tables (`Migration 1 -> 2`) for user-defined categories,
 * sub-categories, merchant auto-categorisation rules, liability Primary/Secondary + Calendar
 * strip colors, and optional investment value snapshots (`userchanges.txt` Q5–Q24).
 */

@Entity(tableName = "user_categories")
data class UserCategoryEntity(
    @PrimaryKey val id: String,
    val parentId: String? = null,
    val name: String,
    val topGroup: String, // DEBT | SAVINGS | INVESTMENTS | LIVING_EXPENSES | INCOME | TRANSFER
    val colorHex: Long,
    val isDefault: Boolean = false,
    val createdAt: Long,
)

@Entity(tableName = "merchant_rules")
data class MerchantRuleEntity(
    @PrimaryKey val merchantKey: String,
    val topCategoryId: String,
    val subCategoryId: String? = null,
    val liabilityId: String? = null,
    val updatedAt: Long,
)

@Entity(tableName = "liability_display_meta")
data class LiabilityDisplayMetaEntity(
    @PrimaryKey val liabilityId: String,
    val subCategoryId: String? = null,
    val isPrimary: Boolean = false,
    val colorHex: Long,
    val shortLabel: String,
    val isInstallmentBased: Boolean = true,
    val totalLoanPaise: Long? = null,
    val currentValueNotes: String? = null,
    val updatedAt: Long,
)

@Entity(tableName = "investment_snapshots")
data class InvestmentSnapshotEntity(
    @PrimaryKey val id: String,
    val subCategoryId: String,
    val currentValuePaise: Long,
    val asOfDate: String,
)

@Dao
interface V2UxDao {
    // Categories
    @Query("SELECT * FROM user_categories ORDER BY isDefault DESC, name ASC")
    fun observeCategories(): Flow<List<UserCategoryEntity>>

    @Query("SELECT * FROM user_categories ORDER BY isDefault DESC, name ASC")
    suspend fun getAllCategories(): List<UserCategoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCategory(category: UserCategoryEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCategoriesIgnore(categories: List<UserCategoryEntity>)

    @Query("DELETE FROM user_categories WHERE id = :id OR parentId = :id")
    suspend fun deleteCategoryAndChildren(id: String)

    // Reassign transactions on category delete (Q17B)
    @Query("UPDATE transactions SET category = :newCategory WHERE category = :oldCategory")
    suspend fun reassignTransactionsCategory(oldCategory: String, newCategory: String)

    // Merchant rules (Q15B: silent auto-categorise after user confirms once)
    @Query("SELECT * FROM merchant_rules")
    fun observeMerchantRules(): Flow<List<MerchantRuleEntity>>

    @Query("SELECT * FROM merchant_rules WHERE merchantKey = :key LIMIT 1")
    suspend fun getMerchantRule(key: String): MerchantRuleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMerchantRule(rule: MerchantRuleEntity)

    // Liability Primary/Secondary & Calendar color strip metadata (Q5–Q8, Q18, Q22)
    @Query("SELECT * FROM liability_display_meta")
    fun observeLiabilityMeta(): Flow<List<LiabilityDisplayMetaEntity>>

    @Query("SELECT * FROM liability_display_meta WHERE liabilityId = :liabilityId LIMIT 1")
    suspend fun getLiabilityMeta(liabilityId: String): LiabilityDisplayMetaEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLiabilityMeta(meta: LiabilityDisplayMetaEntity)

    @Query("UPDATE liability_display_meta SET isPrimary = :isPrimary WHERE liabilityId = :liabilityId")
    suspend fun setLiabilityPrimary(liabilityId: String, isPrimary: Boolean)

    // Investment manual snapshots (Q24)
    @Query("SELECT * FROM investment_snapshots ORDER BY asOfDate DESC")
    fun observeInvestmentSnapshots(): Flow<List<InvestmentSnapshotEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertInvestmentSnapshot(snapshot: InvestmentSnapshotEntity)
}

/** Safe additive Room migration `v1 -> v2` preserving all existing v1.0.0 data. */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `user_categories` (
                `id` TEXT NOT NULL,
                `parentId` TEXT,
                `name` TEXT NOT NULL,
                `topGroup` TEXT NOT NULL,
                `colorHex` INTEGER NOT NULL,
                `isDefault` INTEGER NOT NULL,
                `createdAt` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `merchant_rules` (
                `merchantKey` TEXT NOT NULL,
                `topCategoryId` TEXT NOT NULL,
                `subCategoryId` TEXT,
                `liabilityId` TEXT,
                `updatedAt` INTEGER NOT NULL,
                PRIMARY KEY(`merchantKey`)
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `liability_display_meta` (
                `liabilityId` TEXT NOT NULL,
                `subCategoryId` TEXT,
                `isPrimary` INTEGER NOT NULL,
                `colorHex` INTEGER NOT NULL,
                `shortLabel` TEXT NOT NULL,
                `isInstallmentBased` INTEGER NOT NULL,
                `totalLoanPaise` INTEGER,
                `currentValueNotes` TEXT,
                `updatedAt` INTEGER NOT NULL,
                PRIMARY KEY(`liabilityId`)
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `investment_snapshots` (
                `id` TEXT NOT NULL,
                `subCategoryId` TEXT NOT NULL,
                `currentValuePaise` INTEGER NOT NULL,
                `asOfDate` TEXT NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent(),
        )
    }
}

/** Exact default starter category tree approved in `userchanges.txt` Q16. */
object DefaultCategories {
    fun seed(nowMs: Long = System.currentTimeMillis()): List<UserCategoryEntity> = listOf(
        // Top-level
        UserCategoryEntity("cat_debt", null, "Debt", "DEBT", 0xFFEC7A76L, true, nowMs),
        UserCategoryEntity("cat_savings", null, "Savings", "SAVINGS", 0xFF6ED3A5L, true, nowMs),
        UserCategoryEntity("cat_investments", null, "Investments", "INVESTMENTS", 0xFF7CB4F5L, true, nowMs),
        UserCategoryEntity("cat_living", null, "Living Expenses", "LIVING_EXPENSES", 0xFFF0B96BL, true, nowMs),
        UserCategoryEntity("cat_income", null, "Income", "INCOME", 0xFFA7C97BL, true, nowMs),
        UserCategoryEntity("cat_transfer", null, "Transfer", "TRANSFER", 0xFFB39DF3L, true, nowMs),

        // Debt sub-categories
        UserCategoryEntity("sub_housing_loan", "cat_debt", "Housing Loan", "DEBT", 0xFF7CB4F5L, true, nowMs),
        UserCategoryEntity("sub_personal_loan", "cat_debt", "Personal Loan", "DEBT", 0xFFF0B96BL, true, nowMs),
        UserCategoryEntity("sub_credit_card", "cat_debt", "Credit Card Debt", "DEBT", 0xFFEC7A76L, true, nowMs),
        UserCategoryEntity("sub_bnpl", "cat_debt", "Buy Now Pay Later", "DEBT", 0xFFB39DF3L, true, nowMs),
        UserCategoryEntity("sub_vehicle_loan", "cat_debt", "Vehicle Loan", "DEBT", 0xFF6CC5D1L, true, nowMs),
        UserCategoryEntity("sub_edu_loan", "cat_debt", "Education Loan", "DEBT", 0xFFE89BB8L, true, nowMs),

        // Savings sub-categories
        UserCategoryEntity("sub_emergency_fund", "cat_savings", "Emergency Fund", "SAVINGS", 0xFF6ED3A5L, true, nowMs),
        UserCategoryEntity("sub_general_savings", "cat_savings", "General Savings", "SAVINGS", 0xFFA7C97BL, true, nowMs),
        UserCategoryEntity("sub_fd_rd", "cat_savings", "Fixed Deposit / RD", "SAVINGS", 0xFF6CC5D1L, true, nowMs),

        // Investments sub-categories
        UserCategoryEntity("sub_mf_sip", "cat_investments", "Mutual Funds / SIP", "INVESTMENTS", 0xFF7CB4F5L, true, nowMs),
        UserCategoryEntity("sub_stocks", "cat_investments", "Stocks / Equity", "INVESTMENTS", 0xFFB39DF3L, true, nowMs),
        UserCategoryEntity("sub_ppf_epf", "cat_investments", "PPF / EPF / NPS", "INVESTMENTS", 0xFF6ED3A5L, true, nowMs),
        UserCategoryEntity("sub_gold", "cat_investments", "Gold", "INVESTMENTS", 0xFFF0B96BL, true, nowMs),

        // Living Expenses sub-categories
        UserCategoryEntity("sub_rent", "cat_living", "Rent", "LIVING_EXPENSES", 0xFFF0B96BL, true, nowMs),
        UserCategoryEntity("sub_food", "cat_living", "Food & Dining", "LIVING_EXPENSES", 0xFFEC7A76L, true, nowMs),
        UserCategoryEntity("sub_groceries", "cat_living", "Groceries", "LIVING_EXPENSES", 0xFFA7C97BL, true, nowMs),
        UserCategoryEntity("sub_utilities", "cat_living", "Utilities & Bills", "LIVING_EXPENSES", 0xFF6CC5D1L, true, nowMs),
        UserCategoryEntity("sub_transport", "cat_living", "Transport", "LIVING_EXPENSES", 0xFF7CB4F5L, true, nowMs),
        UserCategoryEntity("sub_shopping", "cat_living", "Shopping", "LIVING_EXPENSES", 0xFFE89BB8L, true, nowMs),
        UserCategoryEntity("sub_health", "cat_living", "Health", "LIVING_EXPENSES", 0xFF6ED3A5L, true, nowMs),
        UserCategoryEntity("sub_entertainment", "cat_living", "Entertainment", "LIVING_EXPENSES", 0xFFB39DF3L, true, nowMs),

        // Income sub-categories
        UserCategoryEntity("sub_salary", "cat_income", "Salary", "INCOME", 0xFF6ED3A5L, true, nowMs),
        UserCategoryEntity("sub_freelance", "cat_income", "Freelance / Bonus", "INCOME", 0xFFA7C97BL, true, nowMs),
        UserCategoryEntity("sub_refund_cb", "cat_income", "Refund / Cashback", "INCOME", 0xFF6CC5D1L, true, nowMs),
        UserCategoryEntity("sub_income_other", "cat_income", "Other", "INCOME", 0xFF9AA3AFL, true, nowMs),

        // Transfer sub-categories
        UserCategoryEntity("sub_self_transfer", "cat_transfer", "Self Account Transfer", "TRANSFER", 0xFFB39DF3L, true, nowMs),
        UserCategoryEntity("sub_card_bill", "cat_transfer", "Card Bill Settlement", "TRANSFER", 0xFF7CB4F5L, true, nowMs),
    )
}


package com.paisapilot.data.backup

import androidx.room.withTransaction
import com.paisapilot.data.PaisaPilotDatabase
import com.paisapilot.data.entity.*
import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.StandardCharsets

/**
 * Deterministic JSON serializer/deserializer for all 14 logical tables in Room `v1`.
 * Plaintext JSON lives strictly in memory (`ByteArray`) and is never written to flash.
 */
object BackupSnapshotSerializer {

    suspend fun exportToJsonBytes(db: PaisaPilotDatabase): ByteArray {
        val root = db.withTransaction {
            val obj = JSONObject()
            obj.put("schemaVersion", EncryptedBackupCrypto.CURRENT_SCHEMA_VERSION)
            obj.put("user_profiles", JSONArray().apply {
                db.profileDao().getProfile()?.let { p ->
                    put(JSONObject().apply {
                        put("id", p.id)
                        put("displayName", p.displayName)
                        put("defaultCurrency", p.defaultCurrency)
                        put("financialZoneId", p.financialZoneId)
                        put("createdAt", p.createdAt)
                    })
                }
            })
            obj.put("accounts", JSONArray().apply {
                db.accountDao().getAll().forEach { a ->
                    put(JSONObject().apply {
                        put("id", a.id); put("profileId", a.profileId); put("name", a.name)
                        put("type", a.type); putOpt("providerName", a.providerName)
                        put("currencyCode", a.currencyCode); put("openingBalancePaise", a.openingBalancePaise)
                        put("openingBalanceCutoffAt", a.openingBalanceCutoffAt); put("openingBalanceZoneId", a.openingBalanceZoneId)
                        putOpt("confirmedBalancePaise", a.confirmedBalancePaise); putOpt("confirmedAt", a.confirmedAt)
                        putOpt("creditLimitPaise", a.creditLimitPaise); putOpt("reportedAvailableCreditPaise", a.reportedAvailableCreditPaise)
                        putOpt("reportedAvailableCreditAt", a.reportedAvailableCreditAt); putOpt("accountHint", a.accountHint)
                        put("status", a.status); put("createdAt", a.createdAt); putOpt("archivedAt", a.archivedAt)
                    })
                }
            })
            obj.put("planned_incomes", JSONArray().apply {
                db.planDao().getAllIncomes().forEach { i ->
                    put(JSONObject().apply {
                        put("id", i.id); put("profileId", i.profileId); put("name", i.name); putOpt("notes", i.notes)
                        put("currencyCode", i.currencyCode); put("currentScheduleVersion", i.currentScheduleVersion)
                        putOpt("effectiveEndDate", i.effectiveEndDate); put("status", i.status)
                        put("createdAt", i.createdAt); putOpt("archivedAt", i.archivedAt)
                    })
                }
            })
            obj.put("liabilities", JSONArray().apply {
                db.planDao().getAllLiabilities().forEach { l ->
                    put(JSONObject().apply {
                        put("id", l.id); put("profileId", l.profileId); put("name", l.name); putOpt("notes", l.notes)
                        put("type", l.type); putOpt("linkedAccountId", l.linkedAccountId)
                        putOpt("outstandingPaise", l.outstandingPaise); putOpt("annualInterestRateBps", l.annualInterestRateBps)
                        put("currencyCode", l.currencyCode); put("currentScheduleVersion", l.currentScheduleVersion)
                        putOpt("effectiveEndDate", l.effectiveEndDate); put("status", l.status)
                        put("createdAt", l.createdAt); putOpt("archivedAt", l.archivedAt)
                    })
                }
            })
            obj.put("planned_expenses", JSONArray().apply {
                db.planDao().getAllExpenses().forEach { e ->
                    put(JSONObject().apply {
                        put("id", e.id); put("profileId", e.profileId); put("name", e.name); putOpt("notes", e.notes)
                        put("currencyCode", e.currencyCode); put("currentScheduleVersion", e.currentScheduleVersion)
                        putOpt("effectiveEndDate", e.effectiveEndDate); put("status", e.status)
                        put("createdAt", e.createdAt); putOpt("archivedAt", e.archivedAt)
                    })
                }
            })
            obj.put("planned_transfers", JSONArray().apply {
                db.planDao().getAllTransfers().forEach { t ->
                    put(JSONObject().apply {
                        put("id", t.id); put("profileId", t.profileId); put("name", t.name); putOpt("notes", t.notes)
                        put("currencyCode", t.currencyCode); put("currentScheduleVersion", t.currentScheduleVersion)
                        putOpt("effectiveEndDate", t.effectiveEndDate); put("status", t.status)
                        put("createdAt", t.createdAt); putOpt("archivedAt", t.archivedAt)
                    })
                }
            })
            obj.put("schedule_version_snapshots", JSONArray().apply {
                db.planDao().getAllSnapshots().forEach { s ->
                    put(JSONObject().apply {
                        put("planType", s.planType); put("planId", s.planId); put("scheduleVersion", s.scheduleVersion)
                        put("amountPaise", s.amountPaise); putOpt("category", s.category); put("currencyCode", s.currencyCode)
                        put("frequency", s.frequency); put("anchorDate", s.anchorDate); put("anchorDay", s.anchorDay)
                        putOpt("anchorMonth", s.anchorMonth); put("effectiveFromDate", s.effectiveFromDate)
                        put("generationEnabled", s.generationEnabled); put("startLocalRecurrenceIndex", s.startLocalRecurrenceIndex)
                        putOpt("authorizedNewCount", s.authorizedNewCount); putOpt("sourceAccountId", s.sourceAccountId)
                        putOpt("destinationAccountId", s.destinationAccountId); putOpt("linkedAccountId", s.linkedAccountId)
                        putOpt("paymentAccountId", s.paymentAccountId); put("accountingRole", s.accountingRole); put("createdAt", s.createdAt)
                    })
                }
            })
            obj.put("planned_occurrences", JSONArray().apply {
                db.planDao().getAllOccurrences().forEach { o ->
                    put(JSONObject().apply {
                        put("id", o.id); put("planType", o.planType); put("planId", o.planId); put("scheduleVersion", o.scheduleVersion)
                        putOpt("contractualSequence", o.contractualSequence); put("recurrenceIndex", o.recurrenceIndex)
                        put("dueDate", o.dueDate); put("expectedAmountPaise", o.expectedAmountPaise); put("currencyCode", o.currencyCode)
                        put("accountingRole", o.accountingRole); putOpt("sourceAccountId", o.sourceAccountId)
                        putOpt("destinationAccountId", o.destinationAccountId); put("status", o.status); put("createdAt", o.createdAt)
                    })
                }
            })
            obj.put("transfer_groups", JSONArray().apply {
                db.ledgerDao().getAllTransferGroups().forEach { g ->
                    put(JSONObject().apply {
                        put("id", g.id); put("transferStatus", g.transferStatus); putOpt("amountPaise", g.amountPaise)
                        put("currencyCode", g.currencyCode); putOpt("sourceAccountId", g.sourceAccountId)
                        putOpt("destinationAccountId", g.destinationAccountId); put("createdAt", g.createdAt); putOpt("cancelledAt", g.cancelledAt)
                    })
                }
            })
            obj.put("transfer_correction_groups", JSONArray().apply {
                // Read via raw SQL so we don't miss any correction group
                db.openHelper.readableDatabase.query("SELECT id, reversesTransferGroupId, sharedAmountPaise, currencyCode, createdAt FROM transfer_correction_groups").use { c ->
                    while (c.moveToNext()) {
                        put(JSONObject().apply {
                            put("id", c.getString(0)); put("reversesTransferGroupId", c.getString(1))
                            put("sharedAmountPaise", c.getLong(2)); put("currencyCode", c.getString(3)); put("createdAt", c.getLong(4))
                        })
                    }
                }
            })
            obj.put("transactions", JSONArray().apply {
                db.ledgerDao().getAll().forEach { t ->
                    put(JSONObject().apply {
                        put("id", t.id); putOpt("accountId", t.accountId); put("assignmentStatus", t.assignmentStatus)
                        put("type", t.type); put("direction", t.direction); put("amountPaise", t.amountPaise)
                        put("currencyCode", t.currencyCode); put("category", t.category); putOpt("merchant", t.merchant)
                        putOpt("paymentRail", t.paymentRail); putOpt("accountHint", t.accountHint); put("occurredAt", t.occurredAt)
                        put("occurredZoneId", t.occurredZoneId); put("source", t.source); putOpt("sourceMessageId", t.sourceMessageId)
                        put("confidence", t.confidence); put("reviewed", t.reviewed); put("excludedFromSpending", t.excludedFromSpending)
                        putOpt("emiConversionLiabilityId", t.emiConversionLiabilityId); putOpt("emiConversionMode", t.emiConversionMode)
                        putOpt("emiConversionReversalTransactionId", t.emiConversionReversalTransactionId)
                        putOpt("emiChargeLiabilityId", t.emiChargeLiabilityId); putOpt("conversionSourceTransactionId", t.conversionSourceTransactionId)
                        putOpt("originalTransactionId", t.originalTransactionId); putOpt("transferGroupId", t.transferGroupId)
                        putOpt("correctionGroupId", t.correctionGroupId); put("status", t.status)
                        put("createdAt", t.createdAt); putOpt("deletedAt", t.deletedAt)
                    })
                }
            })
            obj.put("reconciliation_links", JSONArray().apply {
                db.reconciliationDao().getAll().forEach { l ->
                    put(JSONObject().apply {
                        put("id", l.id); putOpt("transactionId", l.transactionId); putOpt("transferGroupId", l.transferGroupId)
                        put("occurrenceId", l.occurrenceId); put("allocatedAmountPaise", l.allocatedAmountPaise)
                        put("currencyCode", l.currencyCode); put("matchType", l.matchType); put("status", l.status)
                        putOpt("confirmedAt", l.confirmedAt); putOpt("notes", l.notes); put("createdAt", l.createdAt); putOpt("voidedAt", l.voidedAt)
                    })
                }
            })
            obj.put("financial_goals", JSONArray().apply {
                db.goalDao().getAllGoals().forEach { g ->
                    put(JSONObject().apply {
                        put("id", g.id); put("profileId", g.profileId); put("name", g.name); put("goalType", g.goalType)
                        put("targetPaise", g.targetPaise); put("currencyCode", g.currencyCode); putOpt("targetDate", g.targetDate)
                        put("priority", g.priority); put("status", g.status); put("createdAt", g.createdAt); putOpt("closedAt", g.closedAt)
                    })
                }
            })
            obj.put("goal_allocations", JSONArray().apply {
                db.goalDao().getAllAllocations().forEach { a ->
                    put(JSONObject().apply {
                        put("id", a.id); put("goalId", a.goalId); put("allocationMode", a.allocationMode)
                        putOpt("accountId", a.accountId); put("allocatedPaise", a.allocatedPaise); put("currencyCode", a.currencyCode)
                        putOpt("externalLabel", a.externalLabel); putOpt("externalAttestedAt", a.externalAttestedAt); put("updatedAt", a.updatedAt)
                    })
                }
            })
            obj
        }
        return root.toString().toByteArray(StandardCharsets.UTF_8)
    }

    suspend fun importFromJsonBytes(db: PaisaPilotDatabase, jsonBytes: ByteArray) {
        val root = JSONObject(String(jsonBytes, StandardCharsets.UTF_8))
        val version = root.getInt("schemaVersion")
        require(version == EncryptedBackupCrypto.CURRENT_SCHEMA_VERSION) {
            "Incompatible backup schemaVersion=$version"
        }
        db.withTransaction {
            root.optJSONArray("user_profiles")?.forEachObj { o ->
                db.profileDao().saveProfile(
                    UserProfileEntity(o.getLong("id"), o.getString("displayName"), o.getString("defaultCurrency"), o.getString("financialZoneId"), o.getLong("createdAt")),
                )
            }
            root.optJSONArray("accounts")?.forEachObj { o ->
                db.accountDao().insert(
                    AccountEntity(
                        id = o.getString("id"), profileId = o.getLong("profileId"), name = o.getString("name"),
                        type = o.getString("type"), providerName = o.optStr("providerName"),
                        currencyCode = o.getString("currencyCode"), openingBalancePaise = o.getLong("openingBalancePaise"),
                        openingBalanceCutoffAt = o.getLong("openingBalanceCutoffAt"), openingBalanceZoneId = o.getString("openingBalanceZoneId"),
                        confirmedBalancePaise = o.optLng("confirmedBalancePaise"), confirmedAt = o.optLng("confirmedAt"),
                        creditLimitPaise = o.optLng("creditLimitPaise"), reportedAvailableCreditPaise = o.optLng("reportedAvailableCreditPaise"),
                        reportedAvailableCreditAt = o.optLng("reportedAvailableCreditAt"), accountHint = o.optStr("accountHint"),
                        status = o.getString("status"), createdAt = o.getLong("createdAt"), archivedAt = o.optLng("archivedAt"),
                    ),
                )
            }
            root.optJSONArray("planned_incomes")?.forEachObj { o ->
                db.planDao().insertIncome(PlannedIncomeEntity(o.getString("id"), o.getLong("profileId"), o.getString("name"), o.optStr("notes"), o.getString("currencyCode"), o.getInt("currentScheduleVersion"), o.optStr("effectiveEndDate"), o.getString("status"), o.getLong("createdAt"), o.optLng("archivedAt")))
            }
            root.optJSONArray("liabilities")?.forEachObj { o ->
                db.planDao().insertLiability(LiabilityEntity(o.getString("id"), o.getLong("profileId"), o.getString("name"), o.optStr("notes"), o.getString("type"), o.optStr("linkedAccountId"), o.optLng("outstandingPaise"), o.optInteger("annualInterestRateBps"), o.getString("currencyCode"), o.getInt("currentScheduleVersion"), o.optStr("effectiveEndDate"), o.getString("status"), o.getLong("createdAt"), o.optLng("archivedAt")))
            }
            root.optJSONArray("planned_expenses")?.forEachObj { o ->
                db.planDao().insertExpense(PlannedExpenseEntity(o.getString("id"), o.getLong("profileId"), o.getString("name"), o.optStr("notes"), o.getString("currencyCode"), o.getInt("currentScheduleVersion"), o.optStr("effectiveEndDate"), o.getString("status"), o.getLong("createdAt"), o.optLng("archivedAt")))
            }
            root.optJSONArray("planned_transfers")?.forEachObj { o ->
                db.planDao().insertTransfer(PlannedTransferEntity(o.getString("id"), o.getLong("profileId"), o.getString("name"), o.optStr("notes"), o.getString("currencyCode"), o.getInt("currentScheduleVersion"), o.optStr("effectiveEndDate"), o.getString("status"), o.getLong("createdAt"), o.optLng("archivedAt")))
            }
            root.optJSONArray("schedule_version_snapshots")?.forEachObj { o ->
                db.planDao().insertSnapshot(
                    ScheduleVersionSnapshotEntity(
                        o.getString("planType"), o.getString("planId"), o.getInt("scheduleVersion"), o.getLong("amountPaise"),
                        o.optStr("category"), o.getString("currencyCode"), o.getString("frequency"), o.getString("anchorDate"),
                        o.getInt("anchorDay"), o.optInteger("anchorMonth"), o.getString("effectiveFromDate"),
                        o.getBoolean("generationEnabled"), o.getInt("startLocalRecurrenceIndex"), o.optInteger("authorizedNewCount"),
                        o.optStr("sourceAccountId"), o.optStr("destinationAccountId"), o.optStr("linkedAccountId"),
                        o.optStr("paymentAccountId"), o.getString("accountingRole"), o.getLong("createdAt"),
                    ),
                )
            }
            val occs = mutableListOf<PlannedOccurrenceEntity>()
            root.optJSONArray("planned_occurrences")?.forEachObj { o ->
                occs.add(
                    PlannedOccurrenceEntity(
                        o.getString("id"), o.getString("planType"), o.getString("planId"), o.getInt("scheduleVersion"),
                        o.optInteger("contractualSequence"), o.getInt("recurrenceIndex"), o.getString("dueDate"),
                        o.getLong("expectedAmountPaise"), o.getString("currencyCode"), o.getString("accountingRole"),
                        o.optStr("sourceAccountId"), o.optStr("destinationAccountId"), o.getString("status"), o.getLong("createdAt"),
                    ),
                )
            }
            if (occs.isNotEmpty()) db.planDao().insertOccurrences(occs)
            root.optJSONArray("transfer_groups")?.forEachObj { o ->
                db.ledgerDao().upsertTransferGroup(TransferGroupEntity(o.getString("id"), o.getString("transferStatus"), o.optLng("amountPaise"), o.getString("currencyCode"), o.optStr("sourceAccountId"), o.optStr("destinationAccountId"), o.getLong("createdAt"), o.optLng("cancelledAt")))
            }
            root.optJSONArray("transfer_correction_groups")?.forEachObj { o ->
                db.ledgerDao().insertCorrectionGroup(TransferCorrectionGroupEntity(o.getString("id"), o.getString("reversesTransferGroupId"), o.getLong("sharedAmountPaise"), o.getString("currencyCode"), o.getLong("createdAt")))
            }
            root.optJSONArray("transactions")?.forEachObj { o ->
                db.ledgerDao().insertTransaction(
                    TransactionEntity(
                        o.getString("id"), o.optStr("accountId"), o.getString("assignmentStatus"), o.getString("type"),
                        o.getString("direction"), o.getLong("amountPaise"), o.getString("currencyCode"), o.getString("category"),
                        o.optStr("merchant"), o.optStr("paymentRail"), o.optStr("accountHint"), o.getLong("occurredAt"),
                        o.getString("occurredZoneId"), o.getString("source"), o.optStr("sourceMessageId"), o.getInt("confidence"),
                        o.getBoolean("reviewed"), o.getBoolean("excludedFromSpending"), o.optStr("emiConversionLiabilityId"),
                        o.optStr("emiConversionMode"), o.optStr("emiConversionReversalTransactionId"), o.optStr("emiChargeLiabilityId"),
                        o.optStr("conversionSourceTransactionId"), o.optStr("originalTransactionId"), o.optStr("transferGroupId"),
                        o.optStr("correctionGroupId"), o.getString("status"), o.getLong("createdAt"), o.optLng("deletedAt"),
                    ),
                )
            }
            root.optJSONArray("reconciliation_links")?.forEachObj { o ->
                db.reconciliationDao().insert(
                    ReconciliationLinkEntity(
                        o.getString("id"), o.optStr("transactionId"), o.optStr("transferGroupId"), o.getString("occurrenceId"),
                        o.getLong("allocatedAmountPaise"), o.getString("currencyCode"), o.getString("matchType"),
                        o.getString("status"), o.optLng("confirmedAt"), o.optStr("notes"), o.getLong("createdAt"), o.optLng("voidedAt"),
                    ),
                )
            }
            root.optJSONArray("financial_goals")?.forEachObj { o ->
                db.goalDao().insertGoal(FinancialGoalEntity(o.getString("id"), o.getLong("profileId"), o.getString("name"), o.getString("goalType"), o.getLong("targetPaise"), o.getString("currencyCode"), o.optStr("targetDate"), o.getInt("priority"), o.getString("status"), o.getLong("createdAt"), o.optLng("closedAt")))
            }
            root.optJSONArray("goal_allocations")?.forEachObj { o ->
                db.goalDao().upsertAllocation(GoalAllocationEntity(o.getString("id"), o.getString("goalId"), o.getString("allocationMode"), o.optStr("accountId"), o.getLong("allocatedPaise"), o.getString("currencyCode"), o.optStr("externalLabel"), o.optLng("externalAttestedAt"), o.getLong("updatedAt")))
            }
        }
    }

    private inline fun JSONArray.forEachObj(block: (JSONObject) -> Unit) {
        for (i in 0 until length()) block(getJSONObject(i))
    }

    private fun JSONObject.optStr(key: String): String? = if (isNull(key)) null else optString(key, null)
    private fun JSONObject.optLng(key: String): Long? = if (isNull(key) || !has(key)) null else getLong(key)
    private fun JSONObject.optInteger(key: String): Int? = if (isNull(key) || !has(key)) null else getInt(key)
}


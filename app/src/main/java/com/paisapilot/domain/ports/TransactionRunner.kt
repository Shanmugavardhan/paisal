package com.paisapilot.domain.ports

import com.paisapilot.domain.DomainResult

/**
 * Result-aware unit-of-work boundary (`10-SYSTEM-ARCHITECTURE.md` §3.1).
 *
 * Atomically executes [block] inside a serialized write transaction:
 * rolls back on ANY thrown exception OR returned [DomainResult.Err].
 */
interface TransactionRunner {
    suspend fun <T> inTransactionResult(
        block: suspend () -> DomainResult<T>,
    ): DomainResult<T>
}


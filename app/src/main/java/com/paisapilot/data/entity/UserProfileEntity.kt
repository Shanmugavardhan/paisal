package com.paisapilot.data.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Minimal Core v2.0 bootstrap entity matching `11-LOGICAL-DATA-MODEL.md` Section 3.1.
 * The remaining 13 logical tables are added in Slice 2.
 */
@Entity(tableName = "user_profiles")
data class UserProfileEntity(
    @PrimaryKey val id: Long = 1L,
    val displayName: String,
    val defaultCurrency: String = "INR",
    val financialZoneId: String,
    val createdAt: Long,
)


package com.midnightdancer.core.data.migrate

import kotlinx.serialization.Serializable

/** Room journal and catalog rows commit together; UI remains gated until vault publication is complete. */
@Serializable
data class AndroidLegacyMigrationRecord(
    val version: Int = 1,
    val sourceSha256: String,
    val pendingVaultJson: String,
    val complete: Boolean = false,
)

/** Messages are product-safe; causes may contain private paths and must never be shown directly. */
class AndroidLegacyMigrationException(message: String, cause: Throwable? = null) : Exception(message, cause)

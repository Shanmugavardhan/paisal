package com.paisapilot.domain.ports

import com.paisapilot.domain.RawSmsInput

/**
 * Flavor-isolated port for optional direct SMS inbox import.
 *
 * - `manual` flavor binds [com.paisapilot.sms.NoOpDirectInboxSmsAdapter] (zero Telephony.Sms refs).
 * - `directInbox` flavor binds [com.paisapilot.sms.DirectInboxSmsImporter].
 */
interface DirectInboxSmsPort {
    val isSupported: Boolean

    /** Reads SMS alerts from the last [days] (`1..365`) in `DATE ASC` order, delivering 100-msg chunks. */
    suspend fun importSince(
        days: Int,
        onChunk: suspend (List<RawSmsInput>) -> Unit,
    ): Int
}

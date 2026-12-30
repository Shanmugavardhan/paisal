package com.paisapilot.sms

import com.paisapilot.domain.RawSmsInput
import com.paisapilot.domain.ports.DirectInboxSmsPort

/**
 * No-op adapter for the `manual` flavor.
 * Contains zero references to `android.provider.Telephony.Sms` or `READ_SMS`.
 */
class NoOpDirectInboxSmsAdapter : DirectInboxSmsPort {
    override val isSupported: Boolean = false

    override suspend fun importSince(
        days: Int,
        onChunk: suspend (List<RawSmsInput>) -> Unit,
    ): Int = 0
}

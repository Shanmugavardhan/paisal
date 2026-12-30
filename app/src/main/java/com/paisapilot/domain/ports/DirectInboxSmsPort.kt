package com.paisapilot.domain.ports

/**
 * Flavor-isolated port for optional direct SMS inbox import.
 *
 * - `manual` flavor binds [com.paisapilot.sms.NoOpDirectInboxSmsAdapter] (zero Telephony.Sms refs).
 * - `directInbox` flavor binds [com.paisapilot.sms.DirectInboxSmsImporter].
 */
interface DirectInboxSmsPort {
    val isSupported: Boolean
}


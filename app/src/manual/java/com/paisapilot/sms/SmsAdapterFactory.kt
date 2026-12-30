package com.paisapilot.sms

import android.content.Context
import com.paisapilot.domain.ports.DirectInboxSmsPort

/** Flavor-specific factory for `manual` — zero `Telephony.Sms` references. */
object SmsAdapterFactory {
    fun create(@Suppress("UNUSED_PARAMETER") context: Context): DirectInboxSmsPort =
        NoOpDirectInboxSmsAdapter()
}


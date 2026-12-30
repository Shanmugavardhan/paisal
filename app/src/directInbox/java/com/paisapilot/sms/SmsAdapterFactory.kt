package com.paisapilot.sms

import android.content.Context
import com.paisapilot.domain.ports.DirectInboxSmsPort

/** Flavor-specific factory for `directInbox`. */
object SmsAdapterFactory {
    fun create(context: Context): DirectInboxSmsPort =
        DirectInboxSmsImporter(context.applicationContext)
}


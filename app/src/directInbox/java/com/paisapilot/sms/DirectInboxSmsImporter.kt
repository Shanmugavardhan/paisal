package com.paisapilot.sms

import android.content.Context
import com.paisapilot.domain.ports.DirectInboxSmsPort

/**
 * Slice 0 placeholder adapter for the `directInbox` flavor.
 * Full `DATE ASC` cursor ingestion is implemented in Slice 2+.
 */
class DirectInboxSmsImporter(@Suppress("UNUSED_PARAMETER") private val context: Context) :
    DirectInboxSmsPort {
    override val isSupported: Boolean = true
}


package com.paisapilot.sms

import android.content.Context
import android.provider.Telephony
import com.paisapilot.domain.RawSmsInput
import com.paisapilot.domain.ports.DirectInboxSmsPort
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.time.Instant

/**
 * Direct SMS inbox adapter strictly confined to the `directInbox` flavor.
 *
 * - Queries `Telephony.Sms.Inbox.CONTENT_URI` ordered **`DATE ASC`**.
 * - Clamps lookback to `days in 1..365`.
 * - Delivers chunks of **100 messages** with `.use { }` cursor closure and coroutine cancellation checks.
 */
class DirectInboxSmsImporter(private val context: Context) : DirectInboxSmsPort {
    override val isSupported: Boolean = true

    override suspend fun importSince(
        days: Int,
        onChunk: suspend (List<RawSmsInput>) -> Unit,
    ): Int {
        require(days in 1..365) { "days must be in 1..365 (got $days)" }
        val sinceMs = System.currentTimeMillis() - (days.toLong() * 86_400_000L)
        val projection = arrayOf(
            Telephony.Sms._ID,
            Telephony.Sms.ADDRESS,
            Telephony.Sms.BODY,
            Telephony.Sms.DATE,
        )
        val selection = "${Telephony.Sms.DATE} >= ?"
        val selectionArgs = arrayOf(sinceMs.toString())
        val sortOrder = "${Telephony.Sms.DATE} ASC"

        var total = 0
        val chunk = ArrayList<RawSmsInput>(CHUNK_SIZE)
        val cursor = context.contentResolver.query(
            Telephony.Sms.Inbox.CONTENT_URI,
            projection,
            selection,
            selectionArgs,
            sortOrder,
        ) ?: return 0

        cursor.use { c ->
            val idIdx = c.getColumnIndexOrThrow(Telephony.Sms._ID)
            val addrIdx = c.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
            val bodyIdx = c.getColumnIndexOrThrow(Telephony.Sms.BODY)
            val dateIdx = c.getColumnIndexOrThrow(Telephony.Sms.DATE)
            while (c.moveToNext()) {
                currentCoroutineContext().ensureActive()
                val providerId = c.getString(idIdx)
                val sender = c.getString(addrIdx).orEmpty()
                val body = c.getString(bodyIdx).orEmpty()
                val dateMs = c.getLong(dateIdx)
                chunk.add(
                    RawSmsInput(
                        sender = sender,
                        body = body,
                        receivedAt = Instant.ofEpochMilli(dateMs),
                        providerMessageId = providerId,
                    ),
                )
                total++
                if (chunk.size >= CHUNK_SIZE) {
                    onChunk(chunk.toList())
                    chunk.clear()
                }
            }
        }
        if (chunk.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            onChunk(chunk.toList())
        }
        return total
    }

    companion object {
        const val CHUNK_SIZE = 100
    }
}

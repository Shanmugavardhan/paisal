package com.paisapilot.ui.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.paisapilot.data.PaisaPilotDatabase
import com.paisapilot.data.security.KeyLoadResult
import com.paisapilot.data.security.SqlCipherKeyManager
import com.paisapilot.ui.format.UiFormatters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Inline multi-step notification categoriser (Q12):
 * Lets the user categorise an uncategorised transaction right inside the notification shade
 * without ever opening the app!
 *
 * Step 1: `[Debt]` `[Savings]` `[Other]`
 * Step 2 (if Debt tapped): updates the SAME notification in-place with up to 3 active liabilities.
 */
object SmsCategorizeNotifier {
    const val CHANNEL_ID = "paisapilot_categorize"
    const val ACTION_PICK_TOP = "com.paisapilot.action.PICK_TOP"
    const val ACTION_PICK_LIABILITY = "com.paisapilot.action.PICK_LIABILITY"
    const val EXTRA_TX_ID = "extra_tx_id"
    const val EXTRA_AMOUNT_PAISE = "extra_amount_paise"
    const val EXTRA_CATEGORY = "extra_category"
    const val EXTRA_LIABILITY_ID = "extra_liability_id"
    const val EXTRA_NOTIF_ID = "extra_notif_id"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val ch = NotificationChannel(
                CHANNEL_ID,
                "Transaction Categorisation",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Categorise transactions directly from notifications"
            }
            nm.createNotificationChannel(ch)
        }
    }

    fun showStep1(
        context: Context,
        txId: String,
        amountPaise: Long,
        merchantLabel: String?,
    ) {
        ensureChannel(context)
        val notifId = txId.hashCode()
        val label = merchantLabel?.takeIf { it.isNotBlank() } ?: "New transaction"
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Categorise ${UiFormatters.formatInr(amountPaise)}")
            .setContentText("What was \"$label\" for? Tap a button below.")
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .addAction(0, "Debt", actionIntent(context, ACTION_PICK_TOP, txId, amountPaise, notifId, "DEBT", null, 1))
            .addAction(0, "Savings", actionIntent(context, ACTION_PICK_TOP, txId, amountPaise, notifId, "SAVINGS", null, 2))
            .addAction(0, "Other", actionIntent(context, ACTION_PICK_TOP, txId, amountPaise, notifId, "OTHER", null, 3))

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(notifId, builder.build())
    }

    fun showStep2Debts(
        context: Context,
        txId: String,
        amountPaise: Long,
        notifId: Int,
        liabilities: List<Pair<String, String>>, // (id, name)
    ) {
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Which debt was ${UiFormatters.formatInr(amountPaise)} for?")
            .setContentText("Pick your loan or EMI below.")
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)

        liabilities.take(3).forEachIndexed { idx, (id, name) ->
            builder.addAction(0, name.take(18), actionIntent(context, ACTION_PICK_LIABILITY, txId, amountPaise, notifId, "DEBT", id, 10 + idx))
        }
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(notifId, builder.build())
    }

    private fun actionIntent(
        context: Context,
        action: String,
        txId: String,
        amountPaise: Long,
        notifId: Int,
        category: String,
        liabilityId: String?,
        reqOffset: Int,
    ): PendingIntent {
        val intent = Intent(context, SmsCategorizeReceiver::class.java).apply {
            this.action = action
            putExtra(EXTRA_TX_ID, txId)
            putExtra(EXTRA_AMOUNT_PAISE, amountPaise)
            putExtra(EXTRA_NOTIF_ID, notifId)
            putExtra(EXTRA_CATEGORY, category)
            if (liabilityId != null) putExtra(EXTRA_LIABILITY_ID, liabilityId)
        }
        return PendingIntent.getBroadcast(
            context,
            (notifId * 31) + reqOffset,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}

class SmsCategorizeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val txId = intent.getStringExtra(SmsCategorizeNotifier.EXTRA_TX_ID) ?: return
        val amountPaise = intent.getLongExtra(SmsCategorizeNotifier.EXTRA_AMOUNT_PAISE, 0L)
        val notifId = intent.getIntExtra(SmsCategorizeNotifier.EXTRA_NOTIF_ID, txId.hashCode())
        val category = intent.getStringExtra(SmsCategorizeNotifier.EXTRA_CATEGORY) ?: "OTHER"
        val liabilityId = intent.getStringExtra(SmsCategorizeNotifier.EXTRA_LIABILITY_ID)
        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val keyRes = SqlCipherKeyManager(context).loadOrCreateKey()
                if (keyRes !is KeyLoadResult.Success) return@launch
                val db = PaisaPilotDatabase.buildEncrypted(context, keyRes.key)
                try {
                    val tx = db.ledgerDao().getById(txId) ?: return@launch
                    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    if (intent.action == SmsCategorizeNotifier.ACTION_PICK_TOP && category == "DEBT") {
                        val activeLiabs = db.planDao().getAllLiabilities()
                            .filter { it.status == "ACTIVE" }
                            .map { it.id to it.name }
                        if (activeLiabs.isNotEmpty()) {
                            SmsCategorizeNotifier.showStep2Debts(context, txId, amountPaise, notifId, activeLiabs)
                            return@launch
                        }
                    }
                    // Finalize category update directly in encrypted DB without opening app
                    val finalCategory = if (liabilityId != null) "DEBT:$liabilityId" else category
                    db.ledgerDao().updateTransaction(tx.copy(category = finalCategory, reviewed = true))
                    if (!tx.merchant.isNullOrBlank()) {
                        db.v2UxDao().upsertMerchantRule(
                            com.paisapilot.data.v2.MerchantRuleEntity(
                                merchantKey = tx.merchant.trim().uppercase(),
                                topCategoryId = category,
                                subCategoryId = null,
                                liabilityId = liabilityId,
                                updatedAt = System.currentTimeMillis(),
                            ),
                        )
                    }
                    nm.cancel(notifId)
                } finally {
                    db.close()
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}


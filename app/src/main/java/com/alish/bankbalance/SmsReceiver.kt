package com.alish.bankbalance

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony

class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        // Join the parts of a multipart SMS (grouped by sender) before parsing.
        parts.filterNotNull()
            .groupBy { it.originatingAddress ?: "" }
            .forEach { (sender, pieces) ->
                val body = pieces.joinToString("") { it.messageBody ?: "" }
                val time = pieces.first().timestampMillis
                BankSms.handle(context, sender, body, time)
            }
    }
}

package app.sakin.launcher.expenses

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import app.sakin.launcher.QuickCategorizeActivity
import app.sakin.launcher.R
import app.sakin.launcher.settings.SakinSettings
import java.text.NumberFormat
import java.util.Locale

/** Shows a "file this transaction" notification whenever a bank/wallet SMS arrives. */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        if (parts.isEmpty()) return
        // Expenses off means no reading of SMS at all, notifications or not.
        SakinSettings.get(context).value.let { if (!it.expensesPage || !it.transactionNotifications) return }
        val sender = parts.first().displayOriginatingAddress ?: return
        val body = parts.joinToString("") { it.displayMessageBody.orEmpty() }
        val sms = Sms(0, sender, body, System.currentTimeMillis())
        val repo = ExpenseRepository(context)
        if (!repo.looksFinancial(sms)) return
        when (val r = SmsParser.parse(sms)) {
            is SmsParser.ParseOutcome.Parsed -> TxnNotifier.notifyParsed(context, r.txn,
                if (r.txn.kind == Kind.SALARY_NOTICE) Categories.SALARY else repo.categorizer.categorize(r.txn))
            is SmsParser.ParseOutcome.Unparsed -> TxnNotifier.notifyUnparsed(context, sms)
            SmsParser.ParseOutcome.Ignored -> Unit
        }
    }
}

/** Handles the quick actions on the notification without opening anything. */
class TxnActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val key = intent.getStringExtra(TxnNotifier.EXTRA_KEY) ?: return
        val store = ExpenseStore(context)
        when (intent.action) {
            TxnNotifier.ACTION_CONFIRM -> store.setChoice(
                key, Choice(Status.valueOf(intent.getStringExtra(TxnNotifier.EXTRA_STATUS)!!), intent.getStringExtra(TxnNotifier.EXTRA_CATEGORY))
            )
            TxnNotifier.ACTION_IGNORE -> store.setChoice(key, Choice(Status.EXCLUDED, null))
        }
        context.getSystemService(NotificationManager::class.java).cancel(key.hashCode())
    }
}

object TxnNotifier {
    const val CHANNEL = "transactions"
    const val ACTION_CONFIRM = "app.sakin.launcher.CONFIRM"
    const val ACTION_IGNORE = "app.sakin.launcher.IGNORE"
    const val EXTRA_KEY = "key"
    const val EXTRA_STATUS = "status"
    const val EXTRA_CATEGORY = "category"

    // Extras for QuickCategorizeActivity
    const val X_SENDER = "sender"; const val X_BODY = "body"; const val X_AMOUNT = "amount"
    const val X_DIRECTION = "direction"; const val X_KIND = "kind"; const val X_WHO = "who"
    const val X_TIME = "time"; const val X_SUGGESTION = "suggestion"; const val X_PARSED = "parsed"

    private val money = NumberFormat.getNumberInstance(Locale.US).apply { maximumFractionDigits = 2 }

    private fun ensureChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "New transactions", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Ask how to file a transaction when a bank SMS arrives"
                }
            )
        }
    }

    /** Settings > Expenses > Transaction notifications. */
    private fun allowed(context: Context) = SakinSettings.get(context).value.transactionNotifications

    fun notifyParsed(context: Context, txn: Txn, suggestion: String?) {
        if (!allowed(context)) return
        ensureChannel(context)
        val defaultStatus = txn.defaultStatus()
        val sign = if (txn.direction == Direction.IN) "+" else "−"
        val title = if (txn.kind == Kind.SALARY_NOTICE) "Your salary arrived — tap to add the amount"
            else "${sign}EGP ${money.format(txn.amount)}" + (txn.counterparty?.let { " · $it" } ?: "") +
                (txn.foreign?.let { " ($it)" } ?: "")
        val text = buildString {
            append(txn.sender)
            append(if (suggestion != null) " · $suggestion?" else " · Uncategorized")
            append("  — tap to file it")
        }
        val open = Intent(context, QuickCategorizeActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
            putExtra(X_PARSED, true)
            putExtra(X_SENDER, txn.sender); putExtra(X_BODY, txn.body); putExtra(X_AMOUNT, txn.amount)
            putExtra(X_DIRECTION, txn.direction.name); putExtra(X_KIND, txn.kind.name)
            putExtra(X_WHO, txn.counterparty); putExtra(X_TIME, txn.timestamp); putExtra(X_SUGGESTION, suggestion)
        }
        val builder = base(context, txn.key, title, text, open)
        if (suggestion != null && txn.kind != Kind.SALARY_NOTICE) {
            builder.addAction(android.app.Notification.Action.Builder(null, "Yes, $suggestion",
                action(context, txn.key, ACTION_CONFIRM) {
                    putExtra(EXTRA_STATUS, defaultStatus.name); putExtra(EXTRA_CATEGORY, suggestion)
                }).build())
        }
        builder.addAction(android.app.Notification.Action.Builder(null, "Don't track",
            action(context, txn.key, ACTION_IGNORE) {}).build())
        post(context, txn.key, builder)
    }

    fun notifyUnparsed(context: Context, sms: Sms) {
        if (!allowed(context)) return
        ensureChannel(context)
        val key = txnKey(sms.sender, sms.body)
        val open = Intent(context, QuickCategorizeActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
            putExtra(X_PARSED, false); putExtra(X_SENDER, sms.sender); putExtra(X_BODY, sms.body)
            putExtra(X_TIME, sms.date)
        }
        val builder = base(context, key, "Possible transaction · ${sms.sender}", sms.body.take(120), open)
            .setStyle(android.app.Notification.BigTextStyle().bigText(sms.body))
        builder.addAction(android.app.Notification.Action.Builder(null, "Not a transaction",
            action(context, key, ACTION_IGNORE) {}).build())
        post(context, key, builder)
    }

    private fun base(context: Context, key: String, title: String, text: String, open: Intent) =
        android.app.Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_fg)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setCategory(android.app.Notification.CATEGORY_RECOMMENDATION)
            .setContentIntent(
                PendingIntent.getActivity(context, key.hashCode(), open,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            )

    private fun action(context: Context, key: String, action: String, extras: Intent.() -> Unit): PendingIntent =
        PendingIntent.getBroadcast(
            context, (key + action).hashCode(),
            Intent(context, TxnActionReceiver::class.java).setAction(action).putExtra(EXTRA_KEY, key).apply(extras),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun post(context: Context, key: String, builder: android.app.Notification.Builder) {
        runCatching {
            context.getSystemService(NotificationManager::class.java).notify(key.hashCode(), builder.build())
        }
    }
}

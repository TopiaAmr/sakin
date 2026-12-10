package app.sakin.launcher

import android.app.NotificationManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import app.sakin.launcher.expenses.Choice
import app.sakin.launcher.expenses.Direction
import app.sakin.launcher.expenses.ExpenseRepository
import app.sakin.launcher.expenses.Kind
import app.sakin.launcher.expenses.ManualEntry
import app.sakin.launcher.expenses.Status
import app.sakin.launcher.expenses.Txn
import app.sakin.launcher.expenses.TxnNotifier
import app.sakin.launcher.expenses.txnKey
import app.sakin.launcher.ui.EditorInput
import app.sakin.launcher.ui.Sakin
import app.sakin.launcher.ui.SakinTheme
import app.sakin.launcher.ui.SystemBarIcons
import androidx.compose.foundation.isSystemInDarkTheme
import app.sakin.launcher.ui.TxnEditor
import kotlinx.coroutines.launch

/** Floating pop-up opened from the "new transaction" notification. */
class QuickCategorizeActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val x = intent
        val parsed = x.getBooleanExtra(TxnNotifier.X_PARSED, false)
        val sender = x.getStringExtra(TxnNotifier.X_SENDER).orEmpty()
        val body = x.getStringExtra(TxnNotifier.X_BODY).orEmpty()
        val time = x.getLongExtra(TxnNotifier.X_TIME, System.currentTimeMillis())
        val key = txnKey(sender, body)
        val repo = ExpenseRepository(this)

        val txn = if (parsed) Txn(
            smsId = 0, timestamp = time, sender = sender,
            amount = x.getDoubleExtra(TxnNotifier.X_AMOUNT, 0.0),
            direction = Direction.valueOf(x.getStringExtra(TxnNotifier.X_DIRECTION) ?: "OUT"),
            kind = Kind.valueOf(x.getStringExtra(TxnNotifier.X_KIND) ?: "OTHER"),
            counterparty = x.getStringExtra(TxnNotifier.X_WHO), body = body,
        ) else null

        val input = EditorInput(
            amount = txn?.amount,
            status = txn?.defaultStatus() ?: Status.EXPENSE,
            category = null,
            merchant = txn?.counterparty,
            source = sender,
            timestamp = time,
            body = body,
            editableAmount = !parsed || txn?.kind == Kind.SALARY_NOTICE,
            suggestion = x.getStringExtra(TxnNotifier.X_SUGGESTION),
            title = when {
                txn?.kind == Kind.SALARY_NOTICE -> "Salary arrived — how much?"
                parsed -> "New transaction"
                else -> "Possible transaction"
            },
        )

        setContent {
            SakinTheme {
                // A pop-up sits over whatever app is behind it, so its bar icons follow the phone's setting.
                SystemBarIcons(darkIcons = !isSystemInDarkTheme())
                Box(
                    Modifier.fillMaxSize().background(Sakin.scrim)
                        .clickable(remember { MutableInteractionSource() }, null) { finish() }
                        .imePadding().navigationBarsPadding().padding(16.dp),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    TxnEditor(
                        input = input,
                        onDismiss = { finish() },
                        onSave = { r ->
                            lifecycleScope.launch {
                                if (txn != null) {
                                    repo.saveChoice(txn, r.status, r.category, r.applyToMerchant, r.amount)
                                } else {
                                    // The rules couldn't read this SMS: keep it as a manual entry and make sure
                                    // a later AI pass over the same SMS doesn't count it twice.
                                    if (r.status != Status.EXCLUDED) repo.addManual(
                                        ManualEntry(0, r.timestamp, r.amount,
                                            if (r.status == Status.INCOME) Direction.IN else Direction.OUT,
                                            r.category, r.note.ifBlank { sender })
                                    )
                                    repo.store.setChoice(key, Choice(Status.EXCLUDED, null))
                                }
                                getSystemService(NotificationManager::class.java).cancel(key.hashCode())
                                finish()
                            }
                        },
                        modifier = Modifier.clickable(remember { MutableInteractionSource() }, null) {},
                    )
                }
            }
        }
    }
}

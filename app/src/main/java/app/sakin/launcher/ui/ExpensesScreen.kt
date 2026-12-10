package app.sakin.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.platform.LocalContext
import app.sakin.launcher.settings.SakinSettings
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.sakin.launcher.ExpenseState
import app.sakin.launcher.expenses.Categories
import app.sakin.launcher.expenses.Kind
import app.sakin.launcher.expenses.Status
import app.sakin.launcher.expenses.Txn
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private val money = NumberFormat.getNumberInstance(Locale.US).apply { maximumFractionDigits = 0 }
private fun egp(v: Double) = "EGP ${money.format(v)}"

@Composable
fun ExpensesScreen(
    state: ExpenseState,
    onGrantSms: () -> Unit,
    onRunAi: () -> Unit,
    onEdit: (Txn, EditorResult) -> Unit,
    onAdd: (EditorResult) -> Unit,
    modifier: Modifier = Modifier,
    /** Set by the host (Quick action "Add expense") to open the add form; [onOpenAddHandled] clears it. */
    openAdd: Boolean = false,
    onOpenAddHandled: () -> Unit = {},
    /** "Download the model in Settings →": opens Settings at Voice & AI. */
    onOpenSettings: () -> Unit = {},
) {
    var monthOffset by remember { mutableIntStateOf(0) }
    var onlyUncategorized by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Txn?>(null) }
    var adding by remember { mutableStateOf(false) }
    LaunchedEffect(openAdd) { if (openAdd) { adding = true; onOpenAddHandled() } }

    val now = Calendar.getInstance()
    fun monthIndex(ts: Long) = Calendar.getInstance().apply { timeInMillis = ts }
        .let { (now.get(Calendar.YEAR) - it.get(Calendar.YEAR)) * 12 + now.get(Calendar.MONTH) - it.get(Calendar.MONTH) }
    // Every month from the oldest message to now: offset → (spent, income).
    val months = remember(state.snapshot) {
        val oldest = state.snapshot.transactions.maxOfOrNull { monthIndex(it.timestamp) }?.coerceAtLeast(0) ?: 0
        val spent = DoubleArray(oldest + 1); val inc = DoubleArray(oldest + 1)
        state.snapshot.transactions.forEach {
            val i = monthIndex(it.timestamp); if (i !in 0..oldest) return@forEach
            if (it.status == Status.EXPENSE) spent[i] += it.amount
            if (it.status == Status.INCOME) inc[i] += it.amount
        }
        (0..oldest).map { spent[it] to inc[it] }
    }
    val cal = Calendar.getInstance().apply { add(Calendar.MONTH, -monthOffset); set(Calendar.DAY_OF_MONTH, 1) }
    val monthName = SimpleDateFormat("MMMM yyyy", Locale.getDefault()).format(cal.time)
    val inMonth = state.snapshot.transactions.filter {
        val c = Calendar.getInstance().apply { timeInMillis = it.timestamp }
        c.get(Calendar.YEAR) == cal.get(Calendar.YEAR) && c.get(Calendar.MONTH) == cal.get(Calendar.MONTH)
    }
    val expenses = inMonth.filter { it.status == Status.EXPENSE }
    val spent = expenses.sumOf { it.amount }
    val income = inMonth.filter { it.status == Status.INCOME }.sumOf { it.amount }
    // Needs you: no category yet, an unexplained bank debit, or a salary notice without an amount.
    val uncategorized = inMonth.filter {
        !it.userSet && ((it.status != Status.EXCLUDED && it.category == null) ||
            (it.kind == Kind.ACCOUNT_DEBIT && !it.internal) || it.amount == 0.0)
    }
    val byCat = expenses.groupBy { it.category ?: Categories.UNCATEGORIZED }
        .mapValues { (_, v) -> v.sumOf { it.amount } }.entries.sortedByDescending { it.value }
    val maxCat = byCat.maxOfOrNull { it.value } ?: 1.0
    val list = if (onlyUncategorized) uncategorized else inMonth

    Box(modifier.fillMaxSize().background(Sakin.page)) {
        LazyColumn(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp)) {
            item {
                Spacer(Modifier.height(28.dp))
                Text("EXPENSES", style = Type.label)
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous month", tint = Sakin.inkSoft,
                        modifier = Modifier.clip(CircleShape).clickable { if (monthOffset < months.size - 1) monthOffset++ })
                    Text(monthName, style = Type.body, modifier = Modifier.padding(horizontal = 6.dp))
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next month",
                        tint = if (monthOffset > 0) Sakin.inkSoft else Sakin.inkFaint,
                        modifier = Modifier.clip(CircleShape).clickable { if (monthOffset > 0) monthOffset-- })
                }
                Spacer(Modifier.height(8.dp))
                Text(egp(spent), style = Type.big)
                Text("spent  ·  ${egp(income)} in", style = Type.small)
                if (state.usdRate > 0 && inMonth.any { it.foreign != null }) {
                    Text("Dollar charges at today's rate: 1 USD = ${"%.2f".format(Locale.US, state.usdRate)} EGP",
                        style = Type.small.copy(fontSize = 11.sp, color = Sakin.inkFaint))
                }
                Spacer(Modifier.height(18.dp))
                MonthStrip(months, monthOffset) { monthOffset = it }
                Spacer(Modifier.height(20.dp))
            }

            if (!state.smsGranted) {
                item {
                    Column(Modifier.fillMaxWidth().glass().clickable(onClick = onGrantSms).padding(18.dp)) {
                        Text("Read your bank SMS", style = Type.body)
                        Spacer(Modifier.height(4.dp))
                        Text("Sakin reads transaction messages on this phone only, and asks you how to file new ones. Nothing is uploaded.",
                            style = Type.small)
                        Spacer(Modifier.height(10.dp))
                        Text("Allow SMS & notifications →", style = Type.body.copy(color = Sakin.accent))
                    }
                    Spacer(Modifier.height(20.dp))
                }
            }

            item { AiCard(state, onRunAi, onOpenSettings); Spacer(Modifier.height(12.dp)) }

            if (uncategorized.isNotEmpty() || onlyUncategorized) {
                item {
                    Row(
                        Modifier.fillMaxWidth().glass(RoundedCornerShape(18.dp))
                            .clickable { onlyUncategorized = !onlyUncategorized }.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            if (onlyUncategorized) "Showing ${uncategorized.size} to sort  ·  show all"
                            else "${uncategorized.size} transactions need you",
                            style = Type.body, modifier = Modifier.weight(1f)
                        )
                        Text(if (onlyUncategorized) "✕" else "Review →", style = Type.body.copy(color = Sakin.accent))
                    }
                    Spacer(Modifier.height(20.dp))
                }
            }

            if (byCat.isNotEmpty() && !onlyUncategorized) {
                item { Text("WHERE IT WENT", style = Type.label); Spacer(Modifier.height(10.dp)) }
                items(byCat, key = { "cat-" + it.key }) { (cat, amount) ->
                    Column(Modifier.padding(vertical = 6.dp)) {
                        Row {
                            Text(cat, style = Type.body.copy(color = if (cat == Categories.UNCATEGORIZED) Sakin.inkSoft else Sakin.ink),
                                modifier = Modifier.weight(1f))
                            Text(egp(amount), style = Type.body.copy(color = Sakin.inkSoft))
                        }
                        Spacer(Modifier.height(6.dp))
                        Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(Sakin.control)) {
                            Box(Modifier.fillMaxWidth((amount / maxCat).toFloat()).height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(if (cat == Categories.UNCATEGORIZED) Sakin.inkFaint else Sakin.bar))
                        }
                    }
                }
                item { Spacer(Modifier.height(24.dp)) }
            }

            item { Text("TRANSACTIONS", style = Type.label); Spacer(Modifier.height(6.dp)) }
            if (state.loading && inMonth.isEmpty()) item { Text("Reading messages…", style = Type.small) }
            if (!state.loading && list.isEmpty()) item { Text("Nothing here.", style = Type.small) }
            items(list, key = { "t-" + it.key + it.smsId }) { t -> TxnRow(t) { editing = t } }
            item { Spacer(Modifier.height(96.dp)) }
        }

        // Add manually
        Box(
            Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(24.dp).size(58.dp)
                .clip(CircleShape).background(Sakin.claude).clickable { adding = true },
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Rounded.Add, "Add transaction", tint = Sakin.onClaude) }
    }

    editing?.let { t ->
        EditorDialog(
            EditorInput(
                amount = t.amount, status = t.status, category = t.category, merchant = t.counterparty,
                source = t.sender, timestamp = t.timestamp, body = t.body, note = t.note,
                editableAmount = t.manualId > 0 || t.kind == Kind.SALARY_NOTICE,
                title = when {
                    t.manualId > 0 -> "Edit entry"
                    t.kind == Kind.SALARY_NOTICE -> "Salary — how much?"
                    t.kind == Kind.ACCOUNT_DEBIT -> "Unexplained bank debit"
                    else -> "File this transaction"
                },
            ),
            onSave = { onEdit(t, it); editing = null },
            onDismiss = { editing = null },
        )
    }
    if (adding) {
        EditorDialog(
            EditorInput(amount = null, status = Status.EXPENSE, category = null, merchant = null, source = null,
                timestamp = System.currentTimeMillis(), editableAmount = true, title = "Add a transaction"),
            onSave = { onAdd(it); adding = false },
            onDismiss = { adding = false },
        )
    }
}

@Composable
private fun EditorDialog(input: EditorInput, onSave: (EditorResult) -> Unit, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        DialogBarIcons(darkIcons = !Sakin.dark)
        Box(Modifier.fillMaxSize().imePadding().navigationBarsPadding().padding(16.dp), contentAlignment = Alignment.BottomCenter) {
            TxnEditor(input, onSave, onDismiss)
        }
    }
}

/** One pair of bars per month (spent, income), newest on the right; tap a month to open it. */
@Composable
private fun MonthStrip(months: List<Pair<Double, Double>>, selected: Int, onSelect: (Int) -> Unit) {
    if (months.size < 2) return
    val max = months.maxOf { maxOf(it.first, it.second) }.takeIf { it > 0 } ?: 1.0
    val scroll = androidx.compose.foundation.rememberScrollState(Int.MAX_VALUE)
    val fmt = SimpleDateFormat("MMM", Locale.getDefault())
    Row(Modifier.fillMaxWidth().horizontalScroll(scroll), verticalAlignment = Alignment.Bottom) {
        for (i in months.indices.reversed()) {
            val (spent, inc) = months[i]
            val label = fmt.format(Calendar.getInstance().apply { add(Calendar.MONTH, -i) }.time)
            val sel = i == selected
            Column(
                Modifier.width(40.dp).clip(RoundedCornerShape(10.dp))
                    .background(if (sel) Sakin.control else androidx.compose.ui.graphics.Color.Transparent)
                    .clickable { onSelect(i) }.padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(Modifier.height(64.dp), verticalAlignment = Alignment.Bottom) {
                    Box(Modifier.width(7.dp).fillMaxHeight((spent / max).toFloat().coerceAtLeast(0.02f))
                        .clip(RoundedCornerShape(3.dp)).background(if (sel) Sakin.ink else Sakin.bar))
                    Spacer(Modifier.width(3.dp))
                    Box(Modifier.width(7.dp).fillMaxHeight((inc / max).toFloat().coerceAtLeast(0.02f))
                        .clip(RoundedCornerShape(3.dp)).background(Sakin.positive.copy(alpha = if (sel) 1f else 0.6f)))
                }
                Spacer(Modifier.height(4.dp))
                Text(label, style = Type.small.copy(fontSize = 10.sp, color = if (sel) Sakin.ink else Sakin.inkFaint))
            }
        }
    }
}

@Composable
private fun AiCard(state: ExpenseState, onRunAi: () -> Unit, onOpenSettings: () -> Unit) {
    val aiOn by SakinSettings.get(LocalContext.current).state.collectAsState()
    Column(Modifier.fillMaxWidth().glass().padding(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.AutoAwesome, null, tint = Sakin.accent, modifier = Modifier.width(18.dp))
            Spacer(Modifier.width(10.dp))
            Text("On-device AI", style = Type.body, modifier = Modifier.weight(1f))
            Text(if (state.modelInstalled) "Gemma · offline" else "not installed", style = Type.small)
        }
        Spacer(Modifier.height(8.dp))
        when {
            state.aiRunning -> {
                Text("Organizing ${state.aiDone} of ${state.aiTotal}…", style = Type.small)
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { if (state.aiTotal == 0) 0f else state.aiDone / state.aiTotal.toFloat() },
                    modifier = Modifier.fillMaxWidth(), color = Sakin.accent, trackColor = Sakin.control,
                )
            }
            !state.modelInstalled -> {
                Text(
                    "Rules sort the obvious ones; the rest wait for you. Add a Gemma model to let it read Arabic messages and suggest categories — it only files what it's confident about.",
                    style = Type.small)
                Spacer(Modifier.height(10.dp))
                Text("Download the model in Settings →", style = Type.body.copy(color = Sakin.accent, fontWeight = FontWeight.Medium),
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onOpenSettings).padding(vertical = 4.dp))
            }
            !aiOn.aiCategorisation -> {
                Text("AI categorisation is off. Rules and your own choices still sort transactions.", style = Type.small)
                Spacer(Modifier.height(10.dp))
                Text("Change in Settings →", style = Type.body.copy(color = Sakin.accent, fontWeight = FontWeight.Medium),
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onOpenSettings).padding(vertical = 4.dp))
            }
            state.pendingAi > 0 -> {
                Text("${state.pendingAi} messages and merchants it hasn't looked at yet.", style = Type.small)
                Spacer(Modifier.height(10.dp))
                Text("Organize with Gemma →", style = Type.body.copy(color = Sakin.accent, fontWeight = FontWeight.Medium),
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onRunAi).padding(vertical = 4.dp))
            }
            else -> Text("Up to date. Anything it wasn't sure about is left for you.", style = Type.small)
        }
    }
}

@Composable
private fun TxnRow(t: Txn, onClick: () -> Unit) {
    val date = SimpleDateFormat("d MMM", Locale.getDefault()).format(Date(t.timestamp))
    val excluded = t.status == Status.EXCLUDED
    val label = when {
        t.kind == Kind.ACCOUNT_DEBIT && !t.userSet && !t.internal -> "Unexplained debit · tap to file"
        t.kind == Kind.SALARY_NOTICE && t.amount == 0.0 -> "Salary · tap to add amount"
        excluded -> if (t.internal && !t.userSet) "Between my accounts" else "Not tracked"
        else -> t.category ?: Categories.UNCATEGORIZED
    }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(t.counterparty ?: t.note.ifBlank { "Unknown" }, style = Type.body.copy(color = if (excluded) Sakin.inkFaint else Sakin.ink),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(label, t.foreign, t.sender, date).joinToString("  ·  "),
                style = Type.small.copy(fontSize = 12.sp,
                    color = if (t.category == null && !excluded) Sakin.accent.copy(alpha = if (Sakin.dark) 0.85f else 1f) else Sakin.inkSoft),
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(
            (if (t.status == Status.INCOME) "+" else if (excluded) "" else "−") + money.format(t.amount),
            style = Type.body.copy(
                color = when {
                    excluded -> Sakin.inkFaint
                    t.status == Status.INCOME -> Sakin.positive
                    else -> Sakin.ink
                },
                textDecoration = if (excluded) TextDecoration.LineThrough else null,
            )
        )
    }
}


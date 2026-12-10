package app.sakin.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.sakin.launcher.expenses.Categories
import app.sakin.launcher.expenses.Status
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Everything the editor needs to show; works for SMS transactions and manual entries alike. */
data class EditorInput(
    val amount: Double?,
    val status: Status,
    val category: String?,
    val merchant: String?,
    val source: String?,
    val timestamp: Long,
    val body: String = "",
    val note: String = "",
    /** Manual entries (and SMS the app couldn't read) let you type the amount and date. */
    val editableAmount: Boolean = false,
    val suggestion: String? = null,
    val title: String = "File this transaction",
)

data class EditorResult(
    val status: Status,
    val category: String?,
    val amount: Double,
    val note: String,
    val timestamp: Long,
    val applyToMerchant: Boolean,
)

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun TxnEditor(
    input: EditorInput,
    onSave: (EditorResult) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var status by remember { mutableStateOf(input.status) }
    var category by remember { mutableStateOf(input.category ?: input.suggestion) }
    var amountText by remember { mutableStateOf(input.amount?.let { if (it % 1.0 == 0.0) it.toLong().toString() else it.toString() } ?: "") }
    var note by remember { mutableStateOf(input.note) }
    var time by remember { mutableLongStateOf(input.timestamp) }
    var applyAll by remember { mutableStateOf(false) }
    var pickDate by remember { mutableStateOf(false) }
    val amount = amountText.replace(",", "").toDoubleOrNull()
    val canSave = status == Status.EXCLUDED || (amount != null && amount > 0)

    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Sakin.card)
            .border(1.dp, Sakin.glassStroke, RoundedCornerShape(28.dp))
            .verticalScroll(rememberScrollState()).padding(22.dp)
    ) {
        Text(input.title.uppercase(), style = Type.label)
        Spacer(Modifier.height(10.dp))

        // Amount
        if (input.editableAmount) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("EGP ", style = Type.big.copy(fontSize = 30.sp, color = Sakin.inkSoft))
                Box(Modifier.weight(1f)) {
                    if (amountText.isEmpty()) Text("0", style = Type.big.copy(color = Sakin.inkFaint))
                    BasicTextField(
                        amountText, { amountText = it.filter { c -> c.isDigit() || c == '.' || c == ',' } },
                        textStyle = Type.big, singleLine = true, cursorBrush = SolidColor(Sakin.accent),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        } else {
            Text("EGP " + (amount?.let { java.text.NumberFormat.getNumberInstance(Locale.US).format(it) } ?: "—"), style = Type.big)
        }
        val sub = listOfNotNull(input.merchant, input.source, SimpleDateFormat("EEE d MMM, HH:mm", Locale.getDefault()).format(Date(time)))
        Text(sub.joinToString("  ·  "), style = Type.small, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (input.body.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(input.body, style = Type.small.copy(fontSize = 12.sp, color = Sakin.inkFaint), maxLines = 4,
                overflow = TextOverflow.Ellipsis)
        }

        // Expense / Income / Don't track
        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Sakin.control).border(1.dp, Sakin.glassStroke, RoundedCornerShape(16.dp)).padding(4.dp)) {
            listOf(Status.EXPENSE to "Expense", Status.INCOME to "Income", Status.EXCLUDED to "Don't track").forEach { (s, label) ->
                val selected = status == s
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                        .background(if (selected) Sakin.ink.copy(alpha = 0.14f) else Color.Transparent)
                        .clickable {
                            status = s
                            if (category != null && category !in Categories.forStatus(s)) category = null
                        }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(label, style = Type.body.copy(fontSize = 14.sp,
                        color = if (selected) Sakin.ink else Sakin.inkSoft,
                        fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal))
                }
            }
        }

        if (status != Status.EXCLUDED) {
            Spacer(Modifier.height(18.dp))
            Text("CATEGORY", style = Type.label)
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                (Categories.forStatus(status).map { it as String? } + listOf(null)).forEach { c ->
                    val selected = category == c
                    val label = (c ?: Categories.UNCATEGORIZED) + if (c != null && c == input.suggestion) "  ✦" else ""
                    Box(
                        Modifier.clip(RoundedCornerShape(50))
                            .background(if (selected) Sakin.chipOn else Sakin.control)
                            .clickable { category = c }
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Text(label, style = Type.body.copy(fontSize = 14.sp, color = if (selected) Sakin.onChipOn else Sakin.ink))
                    }
                }
            }
            if (input.suggestion != null) {
                Spacer(Modifier.height(6.dp))
                Text("✦ suggested", style = Type.small.copy(fontSize = 11.sp, color = Sakin.inkFaint))
            }
            if (input.merchant != null && !input.editableAmount && category != null) {
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { applyAll = !applyAll }) {
                    Checkbox(applyAll, { applyAll = it },
                        colors = CheckboxDefaults.colors(checkedColor = Sakin.accent, uncheckedColor = Sakin.inkFaint))
                    Text("Always file ${input.merchant} as $category", style = Type.small)
                }
            }
        }

        if (input.editableAmount) {
            Spacer(Modifier.height(14.dp))
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Sakin.control).border(1.dp, Sakin.glassStroke, RoundedCornerShape(14.dp)).padding(14.dp)) {
                if (note.isEmpty()) Text("Note (optional)", style = Type.body.copy(color = Sakin.inkFaint))
                BasicTextField(note, { note = it }, textStyle = Type.body, cursorBrush = SolidColor(if (Sakin.dark) Sakin.ink else Sakin.accent),
                    modifier = Modifier.fillMaxWidth())
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val day = 24 * 3600 * 1000L
                Pill("Today") { time = System.currentTimeMillis() }
                Pill("Yesterday") { time = System.currentTimeMillis() - day }
                Pill("Pick date…") { pickDate = true }
            }
        }

        Spacer(Modifier.height(20.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onDismiss) { Text("Cancel", color = Sakin.inkSoft) }
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier.clip(RoundedCornerShape(50))
                    .background(if (canSave) Sakin.claudeButton else Sakin.control)
                    .clickable(enabled = canSave) {
                        onSave(EditorResult(status, if (status == Status.EXCLUDED) null else category,
                            amount ?: 0.0, note.trim(), time, applyAll))
                    }
                    .padding(horizontal = 22.dp, vertical = 12.dp)
            ) { Text("Save", style = Type.body.copy(color = if (canSave) Sakin.onClaude else Sakin.ink, fontWeight = FontWeight.Medium)) }
        }
    }

    if (pickDate) {
        val state = rememberDatePickerState(initialSelectedDateMillis = time)
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = { TextButton({ state.selectedDateMillis?.let { time = it + 12 * 3600 * 1000L }; pickDate = false }) { Text("OK") } },
            dismissButton = { TextButton({ pickDate = false }) { Text("Cancel") } },
        ) { DatePicker(state) }
    }
}

@Composable
private fun Pill(text: String, onClick: () -> Unit) {
    Box(Modifier.clip(RoundedCornerShape(50)).background(Sakin.control).clickable(onClick = onClick)
        .padding(horizontal = 14.dp, vertical = 8.dp)) {
        Text(text, style = Type.body.copy(fontSize = 14.sp))
    }
}

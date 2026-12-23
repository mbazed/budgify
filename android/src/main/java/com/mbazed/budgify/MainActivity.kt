package com.mbazed.budgify

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight.Companion.Bold
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.*
import androidx.room.Room
import kotlinx.coroutines.launch
import java.time.*
import java.time.format.DateTimeFormatter

private val pine = Color(0xff113e36)
private val mint = Color(0xffc7f59a)
private val paper = Color(0xfff5f6ef)
private val muted = Color(0xff586c63)
private val colors = listOf(0xff188574,0xffee9358,0xff9c8ad9,0xffe8bc45,0xff82b8cf,0xffca738e).map { Color(it) }
private val groups = listOf("Food","Travel","Shopping","Bills","Health","Other")

class MainActivity : ComponentActivity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = pine, background = paper,
                surface = Color.White, onSurface = pine, onBackground = pine, secondaryContainer = mint)) {
                Home(database.ledger())
            }
        }
    }
    companion object {
        private var db: Store? = null
    }
    private val database get() = db ?: Room.databaseBuilder(applicationContext, Store::class.java,
        "budgify.db").build().also { db = it }
}

@Composable
private fun Home(ledger: Ledger) {
    val all by remember(ledger) { ledger.observe() }.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    var monthKey by rememberSaveable { mutableStateOf(YearMonth.now().toString()) }
    val month = YearMonth.parse(monthKey)
    val rows = all.filter { it.day.startsWith(monthKey) }
    val spent = rows.total("Expense")
    val income = rows.total("Income")
    var editor by remember { mutableStateOf<Entry?>(null) }
    var deleting by remember { mutableStateOf<Entry?>(null) }
    Scaffold(floatingActionButton = {
        ExtendedFloatingActionButton(onClick = {
            editor = Entry(name = "", paise = 0, kind = "Expense", category = "Food",
                day = minOf(LocalDate.now(), month.atEndOfMonth()).toString())
        }, containerColor = mint, contentColor = pine) { Text("＋  Add transaction", fontWeight = Bold) }
    }) { inset ->
        LazyColumn(Modifier.fillMaxSize().padding(inset), contentPadding = PaddingValues(20.dp,16.dp,20.dp,110.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Budgify", fontSize = 28.sp, fontWeight = Bold, modifier = Modifier.weight(1f))
                    Text("On device", color = muted, fontSize = 13.sp)
                }
            }
            item {
                Column(Modifier.fillMaxWidth().background(pine, RoundedCornerShape(26.dp)).padding(20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(month.format(DateTimeFormatter.ofPattern("MMMM yyyy")), color = mint, modifier = Modifier.weight(1f))
                        TextButton({ monthKey = month.minusMonths(1).toString() }) { Text("‹", color = mint, fontSize = 26.sp) }
                        TextButton({ monthKey = month.plusMonths(1).toString() }, enabled = month < YearMonth.now()) {
                            Text("›", color = mint.copy(alpha = if (month < YearMonth.now()) 1f else .3f), fontSize = 26.sp)
                        }
                    }
                    Text("Total spent", color = Color.White)
                    Text(money(spent), color = Color.White, fontSize = 36.sp, fontWeight = Bold)
                    HorizontalDivider(Modifier.padding(vertical = 18.dp), color = Color.White.copy(alpha = .2f))
                    Row {
                        listOf("Income" to income, "Net flow" to income - spent).forEach { (label, value) ->
                            Column(Modifier.weight(1f)) {
                                Text(label, color = mint, fontSize = 13.sp)
                                Text(money(value), color = Color.White, fontWeight = Bold)
                            }
                        }
                    }
                }
            }
            if (spent > 0) item {
                val breakdown = groups.map { g -> rows.filter { it.category == g }.total("Expense") }
                Column(Modifier.background(Color.White, RoundedCornerShape(22.dp)).padding(18.dp)) {
                    Text("Spending by category", fontWeight = Bold, fontSize = 18.sp)
                    Row(Modifier.padding(vertical = 16.dp).fillMaxWidth().height(12.dp).clip(CircleShape)) {
                        breakdown.forEachIndexed { i, n ->
                            if (n > 0) Spacer(Modifier.weight(n.toFloat()).fillMaxHeight().background(colors[i]))
                        }
                    }
                    breakdown.forEachIndexed { i, n ->
                        if (n > 0) Row(verticalAlignment = Alignment.CenterVertically) {
                            Spacer(Modifier.size(10.dp).background(colors[i], CircleShape))
                            Text(groups[i], Modifier.weight(1f).padding(8.dp))
                            Text(money(n), fontWeight = Bold)
                        }
                    }
                }
            }
            item { Text("Transactions", fontWeight = Bold, fontSize = 20.sp) }
            if (rows.isEmpty()) item {
                Text("No transactions this month. Add an expense, income or transfer to get started.", color = muted)
            }
            items(rows, key = { it.id }) { entry ->
                Row(Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(16.dp))
                    .clickable { editor = entry }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(entry.name, fontWeight = Bold)
                        Text(entry.category + " · " + LocalDate.parse(entry.day).format(DateTimeFormatter.ofPattern("d MMM")),
                            color = muted, fontSize = 13.sp)
                    }
                    Text((when(entry.kind) { "Income" -> "+"; "Transfer" -> "↔ "; else -> "−" }) + money(entry.paise),
                        fontWeight = Bold, color = if (entry.kind == "Income") colors.first() else pine)
                }
            }
        }
    }
    editor?.let { original ->
        Editor(original, { editor = null }, { deleting = original }, { entry ->
            scope.launch {
                ledger.save(entry)
                monthKey = entry.day.take(7)
                editor = null
            }
        })
    }
    deleting?.let { entry ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text("Delete ${entry.name}?") },
            confirmButton = { TextButton({ scope.launch { ledger.remove(entry); deleting = null; editor = null } }) { Text("Delete") } },
            dismissButton = { TextButton({ deleting = null }) { Text("Cancel") } })
    }
}

@Composable
private fun Editor(entry: Entry, close: () -> Unit, delete: () -> Unit, save: (Entry) -> Unit) {
    var name by rememberSaveable { mutableStateOf(entry.name) }
    var amount by rememberSaveable { mutableStateOf(if (entry.paise == 0L) "" else java.math.BigDecimal.valueOf(entry.paise,2).toPlainString()) }
    var kind by rememberSaveable { mutableStateOf(entry.kind) }
    var category by rememberSaveable { mutableStateOf(entry.category) }
    var day by rememberSaveable { mutableStateOf(entry.day) }
    val validDay = runCatching { LocalDate.parse(day) }.getOrNull()?.let {
        it.year in 1900..LocalDate.now().year && it <= LocalDate.now()
    } == true
    val paise = parseAmount(amount)
    AlertDialog(onDismissRequest = close, title = { Text(if (entry.paise == 0L) "Add transaction" else "Edit transaction") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("Expense","Income","Transfer").forEach { k ->
                        FilterChip(kind == k, { kind = k }, { Text(k) })
                    }
                }
                OutlinedTextField(amount, { amount = it }, label = { Text("Amount (₹)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    isError = amount.isNotBlank() && paise == null)
                OutlinedTextField(name, { name = it.take(80) }, label = { Text("Description") }, singleLine = true)
                OutlinedTextField(day, { day = it }, label = { Text("Date (YYYY-MM-DD)") }, singleLine = true, isError = !validDay)
                if (kind == "Expense") {
                    groups.chunked(2).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            pair.forEach { g -> FilterChip(category == g, { category = g }, { Text(g) }) }
                        }
                    }
                }
                if (entry.paise > 0) TextButton(delete) { Text("Delete transaction", color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { Button({
            save(entry.copy(name = name.trim(), paise = requireNotNull(paise), day = day, kind = kind,
                category = if (kind == "Expense") category else kind))
        }, enabled = name.isNotBlank() && paise != null && validDay && (kind != "Expense" || category in groups)) { Text("Save") } },
        dismissButton = { TextButton(close) { Text("Cancel") } })
}

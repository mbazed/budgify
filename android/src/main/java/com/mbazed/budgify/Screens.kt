package com.mbazed.budgify

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import kotlinx.coroutines.launch
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val colors = listOf(
    0xffff6ea8, // Food
    0xff4fc3ff, // Travel
    0xffffc857, // Shopping
    0xff8da6ff, // Bills
    0xffd58cff, // Entertainment
    0xff4be3b0, // Health
    0xffb2b8cf  // Other
).map { Color(it) }
private val groups = expenseCategories
private val monthFormat = DateTimeFormatter.ofPattern("MMMM yyyy")
private val dayFormat = DateTimeFormatter.ofPattern("d MMM")
private val reviewFormat = DateTimeFormatter.ofPattern("d MMM, HH:mm")
private val pagePadding = PaddingValues(start = 20.dp, top = 12.dp, end = 20.dp, bottom = 24.dp)

@Composable
private fun Heading(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
}

@Composable
private fun Detail(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun Panel(content: @Composable ColumnScope.() -> Unit) {
    GlassPanel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
private fun Feedback(message: String, error: Boolean = false) {
    if (message.isBlank()) return
    val palette = LocalBudgifyPalette.current
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (error) scheme.errorContainer.copy(alpha = 0.90f) else palette.glassSubtleFill,
        contentColor = if (error) scheme.onErrorContainer else palette.textSecondary,
        border = BorderStroke(
            0.9.dp,
            if (error) scheme.error.copy(alpha = 0.45f) else palette.divider
        ),
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }
    ) {
        Text(message, Modifier.padding(14.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Loading(message: String) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }) {
        Text(message, style = MaterialTheme.typography.bodyMedium)
        MailProgressTrack(null)
    }
}

@Composable
private fun BudgifyScaffold(
    topBar: @Composable () -> Unit,
    bottomBar: @Composable () -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    snackbarHost: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit
) {
    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        topBar = topBar,
        bottomBar = bottomBar,
        floatingActionButton = floatingActionButton,
        snackbarHost = snackbarHost,
        content = content
    )
}

@Composable
private fun SettingsGlyph() {
    val color = MaterialTheme.colorScheme.onSurface
    Canvas(Modifier.size(24.dp)) {
        val unit = size.minDimension / 24f
        val stroke = unit * 1.55f
        for ((y, x) in listOf(5f to 9f, 12f to 15f, 19f to 10f)) {
            drawLine(color, Offset(unit * 3f, unit * y), Offset(unit * (x - 2.7f), unit * y), stroke, StrokeCap.Round)
            drawLine(color, Offset(unit * (x + 2.7f), unit * y), Offset(unit * 21f, unit * y), stroke, StrokeCap.Round)
            drawCircle(color, radius = unit * 2.25f, center = Offset(unit * x, unit * y), style = Stroke(stroke))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PageBar(title: String, close: (() -> Unit)? = null, backEnabled: Boolean = true,
                    actions: @Composable RowScope.() -> Unit = {}) {
    TopAppBar(
        title = {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
        },
        navigationIcon = {
            if (close != null) IconButton(close, enabled = backEnabled, modifier = Modifier.semantics {
                contentDescription = "Back"
            }) { Text("←", style = MaterialTheme.typography.titleLarge) }
        },
        actions = actions,
        colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
    )
}

@Composable
internal fun Dashboard(
    month: YearMonth, rows: List<Entry>, loading: Boolean, failed: Boolean, listState: LazyListState,
    showSmsBanner: Boolean, smsRevoked: Boolean, onSmsLater: () -> Unit, onSmsAction: () -> Unit,
    changeMonth: (YearMonth) -> Unit, openSettings: () -> Unit,
    retryLoad: () -> Unit, add: () -> Unit, edit: (Entry) -> Unit,
    allEntries: List<Entry> = rows,
    budgetPlan: BudgetPlan = BudgetPlan(),
    openBudgets: () -> Unit = {}
) {
    val reducedMotion = LocalReducedMotion.current
    val spent = remember(rows) { rows.total("Expense") }
    val income = remember(rows) { rows.total("Income") }
    val spentByCategory = remember(rows) {
        rows.filter { it.kind == "Expense" }.groupingBy { it.category }.fold(0L) { acc, e -> acc + e.paise }
    }
    val trend = remember(allEntries, month) { computeMonthlyTrend(allEntries, month, months = 6) }
    val daily = remember(month, rows) {
        val byDay = rows.filter { it.kind == "Expense" }.groupingBy { it.day }.fold(0L) { sum, row -> sum + row.paise }
        List(month.lengthOfMonth()) { byDay[month.atDay(it + 1).toString()] ?: 0L }
    }
    val palette = LocalBudgifyPalette.current
    val scheme = MaterialTheme.colorScheme
    var selectedDay by rememberSaveable(month.toString()) { mutableIntStateOf(0) }
    var selectedCategory by rememberSaveable(month.toString()) { mutableStateOf("") }
    var searchQuery by rememberSaveable(month.toString()) { mutableStateOf("") }
    var kindFilter by rememberSaveable(month.toString()) { mutableStateOf("All") }
    val selectedDate = selectedDay.takeIf { it in 1..month.lengthOfMonth() }?.let(month::atDay)
    val q = remember(searchQuery) { searchQuery.trim() }
    val visibleRows = remember(rows, selectedDate, selectedCategory, kindFilter, q) {
        rows.filter { entry ->
            (selectedDate == null || entry.day == selectedDate.toString()) &&
                (selectedCategory.isEmpty() || (entry.kind == "Expense" && entry.category == selectedCategory)) &&
                (kindFilter == "All" || entry.kind == kindFilter) &&
                (q.isEmpty() || entry.name.contains(q, ignoreCase = true) || entry.category.contains(q, ignoreCase = true))
        }
    }
    val datedRows = remember(visibleRows) { visibleRows.groupBy { it.day } }
    val scrolled by remember(listState) {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0 }
    }
    val typing = WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0
    BudgifyScaffold(
        topBar = {
            val fade by animateFloatAsState(
                targetValue = if (scrolled) 1f else 0f,
                animationSpec = if (reducedMotion) snap() else tween(220),
                label = "Header fade"
            )
            Box(
                Modifier.fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            0f to palette.backdropBase.copy(alpha = 0.99f * fade),
                            0.64f to palette.backdropBase.copy(alpha = 0.98f * fade),
                            0.84f to palette.backdropBase.copy(alpha = 0.56f * fade),
                            1f to Color.Transparent
                        )
                    )
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 22.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    BudgifyLogoMark(size = 28.dp)
                    Text(
                        "Budgify",
                        modifier = Modifier.weight(1f).semantics { heading() },
                        color = palette.textPrimary,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = (-0.5).sp
                        )
                    )
                    GlassPanel(
                        modifier = Modifier.size(48.dp).semantics {
                            contentDescription = "Settings"
                            role = Role.Button
                        },
                        material = GlassMaterial.Elevated,
                        corner = 24.dp,
                        onClick = openSettings
                    ) {
                        Box(Modifier.align(Alignment.Center)) { SettingsGlyph() }
                    }
                }
            }
        },
        floatingActionButton = {
            if (!typing) LiquidActionPill(
                onClick = add,
                modifier = Modifier.semantics { contentDescription = "Add transaction" }
            ) {
                val color = LocalContentColor.current
                Canvas(Modifier.size(20.dp)) {
                    val width = 2.3.dp.toPx()
                    drawLine(color, Offset(0f, center.y), Offset(size.width, center.y), width, StrokeCap.Round)
                    drawLine(color, Offset(center.x, 0f), Offset(center.x, size.height), width, StrokeCap.Round)
                }
                AnimatedVisibility(
                    visible = !scrolled,
                    enter = if (reducedMotion) EnterTransition.None else
                        androidx.compose.animation.expandHorizontally(tween(200)) + fadeIn(tween(180)),
                    exit = if (reducedMotion) ExitTransition.None else
                        androidx.compose.animation.shrinkHorizontally(tween(180)) + fadeOut(tween(120))
                ) {
                    Text("Add transaction", Modifier.clearAndSetSemantics {})
                }
            }
        }
    ) { inset ->
        LazyColumn(
            Modifier.fillMaxSize(),
            state = listState,
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = (inset.calculateTopPadding() - 14.dp).coerceAtLeast(0.dp),
                bottom = inset.calculateBottomPadding() + 92.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (showSmsBanner) item(key = "sms_setup") {
                SmsImportHomeCard(smsRevoked, onSmsAction, onSmsLater)
            }
            item {
                HeroGlassCard(HeroPalette.Magenta, Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 12.dp)) {
                        Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                AnimatedContent(
                                    targetState = month,
                                    transitionSpec = {
                                        if (reducedMotion) EnterTransition.None togetherWith ExitTransition.None
                                        else {
                                            val dir = if (targetState > initialState) 1 else -1
                                            (slideInHorizontally(tween(240)) { dir * it / 4 } + fadeIn(tween(220))) togetherWith
                                                (slideOutHorizontally(tween(200)) { -dir * it / 4 } + fadeOut(tween(160)))
                                        }
                                    },
                                    label = "MonthTitle"
                                ) { activeMonth ->
                                    Text(
                                        activeMonth.format(monthFormat),
                                        color = Color.White.copy(alpha = 0.88f),
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                }
                                val expenseCount = remember(rows) { rows.count { it.kind == "Expense" } }
                                Text(
                                    if (expenseCount == 0) "Total spent"
                                    else if (expenseCount == 1) "Total spent · 1 transaction"
                                    else "Total spent · $expenseCount transactions",
                                    color = Color.White.copy(alpha = 0.92f),
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                            Row(
                                Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(Color.White.copy(alpha = 0.14f))
                                    .border(0.8.dp, Color.White.copy(alpha = 0.30f), RoundedCornerShape(999.dp)),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                MonthButton("‹", "Previous month", tint = Color.White) { changeMonth(month.minusMonths(1)) }
                                MonthButton("›", "Next month", month < YearMonth.now(), tint = Color.White) { changeMonth(month.plusMonths(1)) }
                            }
                        }
                        when {
                            failed -> Text("Monthly totals unavailable", color = Color.White)
                            loading -> Text("Loading ledger…", color = Color.White)
                            else -> AnimatedContent(
                                targetState = Triple(month, spent, income),
                                transitionSpec = {
                                    if (reducedMotion) EnterTransition.None togetherWith ExitTransition.None
                                    else {
                                        val dir = when {
                                            targetState.first > initialState.first -> 1
                                            targetState.first < initialState.first -> -1
                                            else -> 0
                                        }
                                        if (dir == 0) fadeIn(tween(200)) togetherWith fadeOut(tween(160))
                                        else (slideInHorizontally(tween(260)) { dir * it / 5 } + fadeIn(tween(220))) togetherWith
                                            (slideOutHorizontally(tween(200)) { -dir * it / 5 } + fadeOut(tween(150)))
                                    }
                                },
                                label = "MonthlyTotals"
                            ) { (_, expense, _) ->
                                DashboardAmount(
                                    money(expense), 40, Color.White,
                                    Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
                                )
                            }
                        }
                        if (!loading && !failed) {
                            DotMatrixCalendar(month, daily, selectedDay) { selectedDay = if (selectedDay == it) 0 else it }
                        }
                    }
                }
            }
            if (!loading && !failed) item {
                CobaltFlowCard(spent = spent, income = income)
            }
            if (!loading && !failed) item(key = "budgets_card") {
                DashboardBudgetCard(
                    plan = budgetPlan,
                    monthSpent = spent,
                    categorySpent = spentByCategory,
                    trend = trend,
                    onOpen = openBudgets
                )
            }
            if (spent > 0 && !loading && !failed) item {
                CategoryBreakdown(
                    rows = rows,
                    selectedCategory = selectedCategory,
                    onSelectCategory = { cat ->
                        selectedCategory = if (selectedCategory == cat) "" else cat
                        if (selectedCategory.isNotEmpty()) kindFilter = "All"
                    }
                )
            }
            item {
                val activeHeading = when {
                    selectedDate != null && selectedCategory.isNotEmpty() ->
                        "${selectedDate.format(dayFormat)} · $selectedCategory"
                    selectedDate != null -> selectedDate.format(dayFormat)
                    selectedCategory.isNotEmpty() -> "$selectedCategory activity"
                    else -> "Activity"
                }
                Row(
                    Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(activeHeading,
                        Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                    if (selectedDate != null || selectedCategory.isNotEmpty() || kindFilter != "All" || q.isNotEmpty()) {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(palette.selectedChipBg)
                        ) {
                            TextButton(
                                onClick = {
                                    selectedDay = 0
                                    selectedCategory = ""
                                    kindFilter = "All"
                                    searchQuery = ""
                                },
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) { Text("Show all", color = palette.selectedChipFg, style = MaterialTheme.typography.labelLarge) }
                        }
                    } else if (visibleRows.isNotEmpty()) {
                        Text(if (visibleRows.size == 1) "1 entry" else "${visibleRows.size} entries",
                            color = scheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            if (!loading && !failed && rows.isNotEmpty()) item(key = "activity_controls") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassSearchField(
                        query = searchQuery,
                        onQueryChange = { searchQuery = it },
                        placeholder = "Search merchants or categories"
                    )
                    GlassSegmentedBar(
                        options = listOf("All" to "All", "Expense" to "Expense", "Income" to "Income", "Transfer" to "Transfer"),
                        selectedOption = kindFilter,
                        onSelect = {
                            kindFilter = it
                            if (it == "Income" || it == "Transfer") selectedCategory = ""
                        },
                        compact = true
                    )
                }
            }
            when {
                failed -> item {
                    Panel {
                        Feedback("Could not load the ledger.", error = true)
                        TextButton(retryLoad) { Text("Try again") }
                    }
                }
                loading -> Unit
                visibleRows.isEmpty() -> item {
                    Panel {
                        Text(
                            when {
                                q.isNotEmpty() || kindFilter != "All" -> "No matching transactions"
                                selectedDate != null -> "No transactions on this day"
                                else -> "No transactions this month"
                            },
                            style = MaterialTheme.typography.titleMedium
                        )
                        if (q.isNotEmpty() || kindFilter != "All") {
                            Detail("Try clearing the search or filter.")
                        } else if (selectedDate == null) {
                            Detail("Imported payments and manual entries appear here.")
                        }
                    }
                }
                else -> datedRows.forEach { (day, entries) ->
                    item(key = "group:$day") {
                        val daySpent = remember(entries) { entries.filter { it.kind == "Expense" }.sumOf { it.paise } }
                        val dayIncome = remember(entries) { entries.filter { it.kind == "Income" }.sumOf { it.paise } }
                        Column(
                            modifier = if (reducedMotion) Modifier else Modifier.animateItem(),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (selectedDate == null) {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        runCatching { LocalDate.parse(day).format(dayFormat) }.getOrDefault(day),
                                        Modifier.padding(end = 12.dp).semantics { heading() },
                                        color = scheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                    val summary = when {
                                        daySpent > 0L && dayIncome > 0L -> "−${money(daySpent)} · +${money(dayIncome)}"
                                        daySpent > 0L -> "−${money(daySpent)}"
                                        dayIncome > 0L -> "+${money(dayIncome)}"
                                        else -> ""
                                    }
                                    if (summary.isNotEmpty()) {
                                        Text(
                                            summary,
                                            modifier = Modifier.weight(1f),
                                            textAlign = androidx.compose.ui.text.style.TextAlign.End,
                                            color = palette.textSecondary,
                                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum")
                                        )
                                    }
                                }
                            }
                            GlassPanel(Modifier.fillMaxWidth(), tier = GlassTier.Standard) {
                                Column {
                                    entries.forEachIndexed { idx, entry ->
                                        TransactionRow(entry) { edit(entry) }
                                        if (idx < entries.lastIndex) {
                                            HorizontalDivider(
                                                modifier = Modifier.padding(start = 70.dp, end = 16.dp),
                                                thickness = 0.6.dp,
                                                color = palette.divider
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SmsImportHomeCard(revoked: Boolean, onAction: () -> Unit, later: () -> Unit) {
    GlassPanel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 4.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FeatureBadge("sms", MaterialTheme.colorScheme.primary, size = 32.dp)
                Column(Modifier.weight(1f)) {
                    Text(
                        if (revoked) "SMS access needed" else "Enable automatic tracking",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        if (revoked) "Allow SMS access to resume tracking." else "Import transactions from payment alerts.",
                        color = LocalBudgifyPalette.current.textSecondary,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = later) { Text("Later", color = LocalBudgifyPalette.current.textSecondary) }
                TextButton(onClick = onAction) {
                    Text(if (revoked) "Restore access" else "Set up", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun DashboardAmount(value: String, maxSp: Int, color: Color, modifier: Modifier = Modifier) {
    val style = MaterialTheme.typography.titleLarge.copy(
        fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum", letterSpacing = (-0.5).sp
    )
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val width = constraints.maxWidth
        val size = remember(measurer, value, maxSp, width, style) {
            val natural = measurer.measure(value, style.copy(fontSize = maxSp.sp), softWrap = false).size.width
            (maxSp * width / natural.coerceAtLeast(1)).coerceIn(16, maxSp)
        }
        Text(value, color = color, style = style.copy(fontSize = size.sp, lineHeight = (size + 6).sp))
    }
}

@Composable
private fun CobaltFlowCard(spent: Long, income: Long) {
    val net = income - spent
    val pct = remember(spent, income) { spendingPercent(spent, income) }
    val ratio = if (income > 0L) (spent.toFloat() / income).coerceIn(0f, 1f) else 0f
    val sweep = animateFloatAsState(
        targetValue = ratio,
        animationSpec = if (LocalReducedMotion.current) snap() else tween(320),
        label = "Share of income spent"
    )
    HeroGlassCard(HeroPalette.Cobalt, Modifier.fillMaxWidth()) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(16.dp)) {
            val compact = maxWidth < 280.dp || androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.2f ||
                pct.length > 6 || money(income).length > 15 || money(net).length > 15
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column {
                        Text("Total income", color = Color.White, style = MaterialTheme.typography.labelLarge)
                        DashboardAmount(money(income), 30, Color.White)
                    }
                    HorizontalDivider(color = Color.White.copy(alpha = 0.22f))
                    Column {
                        Text("Net cash flow", color = Color.White, style = MaterialTheme.typography.labelLarge)
                        DashboardAmount(
                            (if (net > 0) "+" else "") + money(net),
                            22,
                            when {
                                net > 0 -> Color(0xFFD6FFE9)
                                net < 0 -> Color(0xFFFFD0DF)
                                else -> Color.White
                            }
                        )
                    }
                    if (compact || income == 0L) {
                        Text(
                            if (income == 0L) "No income recorded" else "$pct of income spent",
                            color = Color.White, style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
                if (!compact && income > 0L) {
                    Column(
                        Modifier.width(108.dp).clearAndSetSemantics { contentDescription = "$pct of income spent" },
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(Modifier.size(88.dp), contentAlignment = Alignment.Center) {
                            Canvas(Modifier.fillMaxSize()) {
                                val stroke = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round)
                                val diameter = size.width - stroke.width * 2
                                drawCircle(Color.White.copy(alpha = 0.20f), radius = diameter / 2, style = stroke)
                                drawArc(
                                    color = if (net < 0) Color(0xFFFFD0DF) else Color.White,
                                    startAngle = -90f, sweepAngle = sweep.value * 360f,
                                    useCenter = false, topLeft = Offset(stroke.width, stroke.width),
                                    size = androidx.compose.ui.geometry.Size(diameter, diameter), style = stroke
                                )
                            }
                            Text(
                                pct, color = Color.White,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"
                                )
                            )
                        }
                        Text(
                            "of income spent", color = Color.White,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DotMatrixCalendar(month: YearMonth, daily: List<Long>, selectedDay: Int, select: (Int) -> Unit) {
    val reducedMotion = LocalReducedMotion.current
    val leading = month.atDay(1).dayOfWeek.value - 1
    val cellCount = ((leading + daily.size + 6) / 7) * 7
    val peak = daily.maxOrNull()?.coerceAtLeast(1L) ?: 1L
    val today = LocalDate.now()
    val dateFormat = remember { DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy") }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(bottom = 2.dp).clearAndSetSemantics {}) {
            java.time.DayOfWeek.values().forEach { weekday ->
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(
                        weekday.getDisplayName(java.time.format.TextStyle.NARROW, java.util.Locale.getDefault()),
                        color = Color.White.copy(alpha = 0.88f),
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }
        Column(Modifier.selectableGroup()) {
            repeat(cellCount / 7) { week ->
                Row(Modifier.fillMaxWidth()) {
                    repeat(7) { weekday ->
                        val day = week * 7 + weekday - leading + 1
                        if (day !in 1..daily.size) {
                            Spacer(Modifier.weight(1f).height(48.dp))
                        } else {
                            val date = month.atDay(day)
                            val amount = daily[day - 1]
                            val active = day == selectedDay
                            val isToday = date == today
                            val future = date > today
                            val intensity = kotlin.math.sqrt(amount.toDouble() / peak).toFloat().coerceIn(0f, 1f)
                            val cellScale by animateFloatAsState(
                                targetValue = if (!reducedMotion && active) 1.08f else 1f,
                                animationSpec = if (reducedMotion) snap() else spring(
                                    dampingRatio = Spring.DampingRatioMediumBouncy,
                                    stiffness = Spring.StiffnessMedium
                                ),
                                label = "DotScale"
                            )
                            val fill by animateColorAsState(
                                targetValue = when {
                                    active -> Color.White
                                    isToday -> Color.White.copy(alpha = 0.10f)
                                    else -> Color.Transparent
                                },
                                animationSpec = if (reducedMotion) snap() else tween(180),
                                label = "DotFill"
                            )
                            val cellShape = RoundedCornerShape(12.dp)
                            Box(
                                Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .padding(1.dp)
                                    .graphicsLayer {
                                        scaleX = cellScale
                                        scaleY = cellScale
                                    }
                                    .clip(cellShape)
                                    .background(fill)
                                    .border(
                                        1.dp,
                                        when {
                                            active -> Color.White.copy(alpha = 0.85f)
                                            isToday -> Color.White.copy(alpha = 0.85f)
                                            else -> Color.Transparent
                                        },
                                        cellShape
                                    )
                                    .selectable(
                                        selected = active,
                                        enabled = !future,
                                        role = Role.RadioButton,
                                        onClick = { select(day) }
                                    )
                                    .semantics {
                                        contentDescription = buildString {
                                            if (isToday) append("Today, ")
                                            append(date.format(dateFormat))
                                            if (future) append(", future date")
                                            else append(", ${money(amount)} spent")
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Text(
                                        day.toString(),
                                        Modifier.clearAndSetSemantics {},
                                        color = when {
                                            future -> Color.White.copy(alpha = 0.56f)
                                            active -> Color(0xFF19172B)
                                            else -> Color.White
                                        },
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                    val ink = if (active) Color(0xFF19172B) else Color.White
                                    Canvas(Modifier.size(10.dp)) {
                                        if (amount > 0) drawCircle(ink, radius = (2 + 3 * intensity).dp.toPx())
                                        else if (!future) drawCircle(ink.copy(alpha = 0.62f), radius = 2.5.dp.toPx(),
                                            style = Stroke(1.dp.toPx()))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (selectedDay in 1..daily.size) {
            Row(
                Modifier.fillMaxWidth().padding(start = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "${month.atDay(selectedDay).format(dayFormat)} · ${money(daily[selectedDay - 1])} spent",
                    Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum")
                )
                TextButton(onClick = { select(selectedDay) }) { Text("All days", color = Color.White) }
            }
        } else if (daily.any { it > 0 }) {
            Row(
                Modifier.fillMaxWidth().padding(top = 4.dp).clearAndSetSemantics {
                    contentDescription = "Larger dots indicate more spending. An empty circle means no spending."
                },
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Canvas(Modifier.size(8.dp)) { drawCircle(Color.White, style = Stroke(1.dp.toPx())) }
                Text("None", color = Color.White, style = MaterialTheme.typography.labelSmall)
                Spacer(Modifier.width(4.dp))
                Canvas(Modifier.size(4.dp)) { drawCircle(Color.White) }
                Text("Less", color = Color.White, style = MaterialTheme.typography.labelSmall)
                Spacer(Modifier.width(4.dp))
                Canvas(Modifier.size(10.dp)) { drawCircle(Color.White) }
                Text("More", color = Color.White, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun MonthButton(symbol: String, label: String, enabled: Boolean = true, tint: Color = MaterialTheme.colorScheme.primary, action: () -> Unit) {
    IconButton(
        action,
        enabled = enabled,
        modifier = Modifier.size(48.dp).semantics { contentDescription = label }
    ) {
        Text(
            symbol,
            color = tint.copy(alpha = if (enabled) 1f else 0.55f),
            style = MaterialTheme.typography.headlineMedium
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CategoryBreakdown(
    rows: List<Entry>,
    selectedCategory: String,
    onSelectCategory: (String) -> Unit
) {
    val palette = LocalBudgifyPalette.current
    val catColors = palette.categoryColors
    val totalSpent = remember(rows) { rows.total("Expense").coerceAtLeast(1L) }
    val breakdown = remember(rows, catColors) {
        groups.mapIndexed { index, category ->
            Triple(category, rows.filter { it.kind == "Expense" && it.category == category }.sumOf { it.paise }, catColors.getOrElse(index) { colors[index] })
        }.filter { it.second > 0 }.sortedByDescending { it.second }
    }
    if (breakdown.isEmpty()) return
    val reducedMotion = LocalReducedMotion.current
    val scheme = MaterialTheme.colorScheme
    GlassPanel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Spending breakdown", Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleMedium)
                if (selectedCategory.isNotEmpty()) {
                    TextButton(
                        onClick = { onSelectCategory(selectedCategory) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                    ) {
                        Text("Clear", color = scheme.primary, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().height(10.dp).clip(CircleShape),
                horizontalArrangement = Arrangement.spacedBy(2.5.dp)) {
                breakdown.forEach { (category, amount, color) ->
                    val targetAlpha = if (selectedCategory.isEmpty() || selectedCategory == category) 1f else 0.24f
                    val segAlpha by animateFloatAsState(
                        targetValue = targetAlpha,
                        animationSpec = if (reducedMotion) snap() else tween(220),
                        label = "SegAlpha:$category"
                    )
                    val animatedShare by animateFloatAsState(
                        targetValue = amount.toFloat() / totalSpent.toFloat(),
                        animationSpec = if (reducedMotion) snap() else tween(280),
                        label = "SegWeight:$category"
                    )
                    Spacer(Modifier.weight(animatedShare).fillMaxHeight().background(color.copy(alpha = segAlpha)))
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                breakdown.forEachIndexed { index, (category, amount, color) ->
                    val active = selectedCategory == category
                    val dimmed = selectedCategory.isNotEmpty() && !active
                    val pct = remember(amount, totalSpent) { spendingPercent(amount, totalSpent) }
                    val rowFill by animateColorAsState(
                        targetValue = if (active) palette.selectedChipBg else Color.Transparent,
                        animationSpec = if (reducedMotion) snap() else tween(180),
                        label = "CatRowFill:$category"
                    )
                    val rowAlpha by animateFloatAsState(
                        targetValue = if (dimmed) 0.54f else 1f,
                        animationSpec = if (reducedMotion) snap() else tween(180),
                        label = "CatRowAlpha:$category"
                    )
                    Surface(
                        onClick = { onSelectCategory(category) },
                        shape = RoundedCornerShape(14.dp),
                        color = rowFill,
                        border = if (active) BorderStroke(0.9.dp, Color.White.copy(alpha = 0.28f)) else null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .graphicsLayer { alpha = rowAlpha }
                            .semantics { selected = active }
                    ) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                Modifier
                                    .size(32.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (active) Color.White.copy(alpha = 0.18f)
                                        else color.copy(alpha = if (palette.isLight) 0.14f else 0.18f)
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                CategoryGlyph(category, if (active) palette.selectedChipFg else color, size = 16.dp)
                            }
                            Text(
                                category,
                                modifier = Modifier.weight(1f),
                                color = if (active) palette.selectedChipFg else palette.textPrimary,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                            Text(
                                money(amount),
                                color = if (active) palette.selectedChipFg else palette.textPrimary,
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontFeatureSettings = "tnum"
                                ),
                                maxLines = 1
                            )
                            Text(
                                pct,
                                modifier = Modifier.widthIn(min = 44.dp),
                                color = if (active) palette.selectedChipMuted else scheme.onSurfaceVariant,
                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                textAlign = androidx.compose.ui.text.style.TextAlign.End,
                                maxLines = 1
                            )
                        }
                    }
                    if (index < breakdown.lastIndex && !active && breakdown[index + 1].first != selectedCategory) {
                        HorizontalDivider(
                            Modifier.padding(start = 52.dp, end = 8.dp),
                            thickness = 0.7.dp,
                            color = palette.divider
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TransactionRow(entry: Entry, edit: () -> Unit) {
    val palette = LocalBudgifyPalette.current
    val sign = when (entry.kind) {
        "Income" -> "+"
        "Transfer" -> "↔ "
        else -> "−"
    }
    val date = runCatching { LocalDate.parse(entry.day).format(dayFormat) }.getOrDefault(entry.day)
    val scheme = MaterialTheme.colorScheme
    val category = if (entry.kind == "Expense") entry.category else entry.kind
    val accent = palette.categoryColors.getOrNull(groups.indexOf(category)) ?: scheme.primary
    val bank = remember(entry.name) { detectBankBrand(entry.name) }
    Surface(
        onClick = edit,
        modifier = Modifier.fillMaxWidth(),
        color = Color.Transparent
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
            val amount = sign + money(entry.paise)
            val stacked = maxWidth < 280.dp || amount.length > 12 ||
                androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.15f
            val amountColor = when (entry.kind) {
                "Income" -> palette.income
                "Transfer" -> palette.transfer
                else -> palette.textPrimary
            }
            val amountStyle = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum")
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                TransactionAvatar(entry, accent)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        entry.name, color = palette.textPrimary, style = MaterialTheme.typography.titleMedium,
                        maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Detail("$category · $date")
                        if (bank != null) BankPill(bank)
                    }
                    if (stacked) Text(amount, color = amountColor, style = amountStyle)
                }
                if (!stacked) Text(amount, color = amountColor, style = amountStyle)
            }
        }
    }
}

@Composable
internal fun SettingsScreen(
    smsEnabled: Boolean, signedIn: Boolean, reviewCount: Int,
    close: () -> Unit, changeSms: (Boolean) -> Unit, openReview: () -> Unit, openCloud: () -> Unit,
    smsMessage: String, smsError: Boolean, ledger: Ledger, cloud: Cloud, openGmail: () -> Unit,
    openAppearance: () -> Unit = {},
    appearanceSummary: String = "Aurora · System",
    openBudgets: () -> Unit = {},
    budgetSummary: String = "Set monthly and category limits",
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val vault = remember(cloud) { StatementUnlockProfile(context) }
    val pending by remember(ledger) { ledger.pendingCount() }.collectAsState(initial = -1)
    var profile by remember(cloud) { mutableStateOf<Pair<String,String>?>(null) }
    var configured by remember(cloud) { mutableStateOf(vault.configured) }
    var dialog by remember { mutableStateOf("") }
    var syncError by remember { mutableStateOf("") }
    var syncing by remember { mutableStateOf(false) }
    val scanning = gmailScanActive()
    val online = networkAvailable()
    val primary = MaterialTheme.colorScheme.primary
    val prefs = remember(context) { context.getSharedPreferences(accountScope(context).gmailPrefs, android.content.Context.MODE_PRIVATE) }
    fun gmailStatus() = when {
        !signedIn -> "Sign in to connect"
        GmailSyncState.needsReconnect(context) -> "Reconnect Gmail"
        GmailSyncState.connectedEmail(context) == null -> "Connect for receipts and statements"
        else -> "Connected · ${GmailSyncState.lookbackDays(context)} days"
    }
    var gmailSummary by remember(signedIn) { mutableStateOf(gmailStatus()) }
    DisposableEffect(prefs, signedIn) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            gmailSummary = gmailStatus()
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val syncLabel = when {
        !signedIn -> "Local only · Sign in to sync"
        syncing -> "Syncing…"
        !online -> if (pending > 0) "Offline · $pending pending" else "Offline"
        syncError.isNotBlank() -> syncError
        pending < 0 -> "Checking…"
        pending == 0 -> "Synced"
        else -> "$pending pending"
    }
    LaunchedEffect(signedIn) {
        if (signedIn) profile = runCatching { cloud.profile() }.getOrNull()
    }
    BackHandler(onBack = close)
    val settingsList = rememberLazyListState()
    val settingsScrolled by remember {
        derivedStateOf { settingsList.firstVisibleItemIndex > 0 || settingsList.firstVisibleItemScrollOffset > 0 }
    }
    val palette = LocalBudgifyPalette.current
    val reducedMotion = LocalReducedMotion.current
    BudgifyScaffold(topBar = {
        val fade by animateFloatAsState(
            targetValue = if (settingsScrolled) 1f else 0f,
            animationSpec = if (reducedMotion) snap() else tween(220),
            label = "Settings header fade"
        )
        Box(
            Modifier.fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        0f to palette.backdropBase.copy(alpha = 0.99f * fade),
                        0.66f to palette.backdropBase.copy(alpha = 0.98f * fade),
                        0.86f to palette.backdropBase.copy(alpha = 0.52f * fade),
                        1f to Color.Transparent
                    )
                )
        ) {
            PageBar("Settings", close)
        }
    }) { inset ->
        LazyColumn(
            Modifier.fillMaxSize(),
            state = settingsList,
            contentPadding = PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = inset.calculateTopPadding() + 12.dp,
                bottom = inset.calculateBottomPadding() + 24.dp
            ),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            item {
                GlassPanel(Modifier.fillMaxWidth()) {
                    Box(Modifier.padding(16.dp)) {
                        ProfileHero(
                            if (!signedIn) "Guest" else profile?.second?.takeIf { it.isNotBlank() } ?: "My profile",
                            if (!signedIn) "Sign in or create an account" else profile?.first.orEmpty(),
                            if (signedIn) "Signed in" else "On this device", openCloud
                        )
                    }
                }
            }
            item {
                SettingsGroup("Automatic tracking") {
                    val read = context.checkSelfPermission(android.Manifest.permission.READ_SMS) ==
                        android.content.pm.PackageManager.PERMISSION_GRANTED
                    val receive = context.checkSelfPermission(android.Manifest.permission.RECEIVE_SMS) ==
                        android.content.pm.PackageManager.PERMISSION_GRANTED
                    SettingsRow("SMS import", when {
                        smsEnabled && receive -> "Active"
                        smsEnabled -> "Periodic scans only"
                        !read && SmsImport.everEnabled(context) -> "SMS permission needed"
                        else -> "Off"
                    }, leading = { FeatureGlyph("sms", primary) }, checked = smsEnabled) {
                        changeSms(!smsEnabled)
                    }
                    if (smsMessage.isNotBlank()) Box(Modifier.padding(horizontal = 16.dp)) { Feedback(smsMessage, smsError) }
                    SettingsRow("SMS alerts", if (reviewCount > 0) "$reviewCount held for review" else "Scan and review payments",
                        leading = { SearchGlyph(primary, size = 20.dp) }, divider = true, onClick = openReview)
                    SettingsRow("Gmail import", if (scanning) "Scanning Gmail…" else gmailSummary,
                        leading = { FeatureGlyph("mail", primary) }, divider = true,
                        onClick = if (signedIn) openGmail else openCloud)
                    SettingsRow("Statement access", when {
                        !signedIn -> "Sign in to set up"
                        scanning -> "Available after the scan"
                        configured -> "Configured"
                        else -> "Set up for protected PDFs"
                    }, leading = { KeyPasswordGlyph(primary, size = 20.dp) }, divider = true, enabled = !scanning) {
                        if (signedIn) dialog = "Statement access" else openCloud()
                    }
                }
            }
            item {
                SettingsGroup("Personalization") {
                    val swatches = remember(appearanceSummary) {
                        BudgifyThemeId.entries.firstOrNull { it.displayName == appearanceSummary.substringBefore(" ·") }
                            ?.previewSwatches ?: BudgifyThemeId.AURORA.previewSwatches
                    }
                    SettingsRow("Appearance", appearanceSummary, leading = {
                        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            swatches.take(3).forEach { swatch ->
                                Box(Modifier.size(10.dp).clip(CircleShape).background(swatch)
                                    .border(0.6.dp, LocalBudgifyPalette.current.divider, CircleShape))
                            }
                        }
                    }, onClick = openAppearance)
                    SettingsRow("Currency", "Indian rupee · INR", divider = true, leading = {
                        Text("₹", style = MaterialTheme.typography.titleLarge, color = primary)
                    })
                    SettingsRow(
                        "Budgets & trends",
                        budgetSummary,
                        divider = true,
                        leading = { CalendarGlyph(primary, size = 20.dp) },
                        onClick = openBudgets
                    )
                    val savedRulesCount = remember(dialog) { CategoryMemory.rules(context).size }
                    SettingsRow(
                        "Categories",
                        if (savedRulesCount == 0) "${groups.size} expense categories"
                        else if (savedRulesCount == 1) "${groups.size} categories · 1 saved rule"
                        else "${groups.size} categories · $savedRulesCount saved rules",
                        divider = true,
                        leading = { CategoryGlyph("Other", primary, size = 20.dp) }
                    ) { dialog = "Expense categories" }
                }
            }
            item {
                SettingsGroup("Data & sync") {
                    SettingsRow("Account sync", syncLabel, leading = { FeatureGlyph("cloud", primary) },
                        trailing = { if (syncing) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) })
                    SettingsRow(if (signedIn) "Sync now" else "Sign in", divider = true,
                        leading = { SyncGlyph(primary, size = 20.dp) }, enabled = !syncing) {
                        if (!signedIn) openCloud() else {
                            syncing = true
                            syncError = ""
                            scope.launch {
                                try {
                                    cloud.sync(ledger)
                                } catch (cancel: kotlinx.coroutines.CancellationException) {
                                    throw cancel
                                } catch (e: Exception) {
                                    syncError = when {
                                        e is CloudException && e.statusCode == 401 -> "Sign in again to sync"
                                        e is CloudException -> e.message.orEmpty()
                                        else -> "Sync failed. Try again."
                                    }
                                } finally {
                                    syncing = false
                                }
                            }
                        }
                    }
                }
            }
            item {
                SettingsGroup("Privacy & security") {
                    SettingsRow("Permissions and data", "What stays here and what syncs",
                        leading = { ShieldLockGlyph(primary, size = 20.dp) }) { dialog = "Privacy & security" }
                }
            }
            item {
                SettingsGroup("About") {
                    SettingsRow("Budgify ${BuildConfig.VERSION_NAME}", "Urbanist · Open Font License",
                        leading = { BudgifyLogoMark(size = 32.dp) }) { dialog = "Urbanist" }
                }
            }
        }
    }
    when (dialog) {
        "Statement access" -> StatementAccessSheet(cloud) {
            configured = vault.configured
            dialog = ""
        }
        "Expense categories", "Privacy & security", "Urbanist" -> LiquidGlassDialog(
            onDismissRequest = { dialog = "" }, title = dialog,
            content = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    when (dialog) {
                        "Urbanist" -> Text(remember {
                            context.assets.open("licenses/urbanist-ofl.txt").bufferedReader().use { it.readText() }
                        })
                        "Privacy & security" -> {
                            Text("SMS and Gmail", style = MaterialTheme.typography.titleMedium)
                            Detail("SMS access lets Budgify read your inbox and detect new alerts. Gmail access lets it download emails and statement PDFs. Budgify processes these on this device and keeps import history and review details locally.")
                            Detail("Manage SMS permission in Android settings. Disconnect Gmail in Gmail import and revoke access in your Google Account. Imported transactions stay in your ledger.")
                            Text("Account and offline use", style = MaterialTheme.typography.titleMedium)
                            Detail("Guest entries stay on this device. When signed in, transaction names, dates, amounts, categories and edits sync to your account. Offline changes wait for a connection. Signing out keeps the local ledger.")
                            Detail("For foreign currency estimates, Budgify sends the currency and date to Frankfurter for exchange rates.")
                            Text("Statement access", style = MaterialTheme.typography.titleMedium)
                            Detail("The details you provide (name, birth date and last four digits) sync through your account profile. Budgify can remember passwords that open statements automatically. These passwords are encrypted on this device. Use Clear all in Statement access to remove them.")
                        }
                        else -> {
                            var savedRules by remember { mutableStateOf(CategoryMemory.rules(context)) }
                            var recatBusy by remember { mutableStateOf(false) }
                            var recatMessage by remember { mutableStateOf("") }
                            groups.forEachIndexed { index, group ->
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    CategoryGlyph(group, LocalBudgifyPalette.current.categoryColors[index])
                                    Text(group)
                                }
                            }
                            HorizontalDivider(color = LocalBudgifyPalette.current.divider)
                            Text("Remembered rules", style = MaterialTheme.typography.titleMedium)
                            if (savedRules.isEmpty()) {
                                Detail("Change any expense’s category to remember it for future payments from the same merchant.")
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    savedRules.forEach { rule ->
                                        val catColor = LocalBudgifyPalette.current.categoryColors
                                            .getOrElse(groups.indexOf(rule.category)) { primary }
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            CategoryGlyph(rule.category, catColor, size = 16.dp)
                                            Column(Modifier.weight(1f)) {
                                                Text(
                                                    rule.label,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    maxLines = 1,
                                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                                )
                                                Detail(rule.category)
                                            }
                                            TextButton(
                                                onClick = {
                                                    CategoryMemory.forget(context, rule.key)
                                                    savedRules = CategoryMemory.rules(context)
                                                },
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                            ) {
                                                Text("Remove", color = LocalBudgifyPalette.current.error, style = MaterialTheme.typography.labelMedium)
                                            }
                                        }
                                    }
                                }
                            }
                            GlassSecondaryPill(
                                onClick = {
                                    recatBusy = true
                                    recatMessage = ""
                                    scope.launch {
                                        try {
                                            val updated = ledger.autoCategorizeOtherExpenses(CategoryMemory.snapshot(context))
                                            if (updated > 0) {
                                                LedgerJobs.scheduleSync(context)
                                                if (signedIn) runCatching { cloud.sync(ledger) }
                                            }
                                            recatMessage = when (updated) {
                                                0 -> "All matching “Other” expenses are already categorized."
                                                1 -> "Updated 1 expense."
                                                else -> "Updated $updated expenses."
                                            }
                                        } catch (cancel: kotlinx.coroutines.CancellationException) {
                                            throw cancel
                                        } catch (_: Exception) {
                                            recatMessage = "Could not re-categorize right now."
                                        } finally {
                                            recatBusy = false
                                        }
                                    }
                                },
                                enabled = !recatBusy,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(if (recatBusy) "Applying rules…" else "Re-apply rules to Other")
                            }
                            if (recatMessage.isNotBlank()) Feedback(recatMessage)
                        }
                    }
                }
            },
            actions = { TextButton({ dialog = "" }) { Text("Done") } }
        )
    }
}

@Composable
internal fun GmailScreen(cloud: Cloud, close: () -> Unit) {
    BackHandler(onBack = close)
    var statementAccess by remember { mutableStateOf(false) }
    var address by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(cloud) { address = runCatching { cloud.profile().first }.getOrDefault("") }
    BudgifyScaffold(topBar = { PageBar("Gmail import", close) }) { inset ->
        Column(Modifier.fillMaxSize().padding(inset).verticalScroll(rememberScrollState()).padding(pagePadding)) {
            when {
                address == null -> Detail("Loading account…")
                address.isNullOrBlank() -> Detail("Could not load your account. Check your connection and reopen Gmail.")
                BuildConfig.GOOGLE_CLIENT.isBlank() -> Detail("Gmail access is unavailable in this build.")
                else -> GmailReview(address.orEmpty(), onStatementAccess = { statementAccess = true })
            }
        }
    }
    if (statementAccess) StatementAccessSheet(cloud) { statementAccess = false }
}

@Composable
internal fun SmsScreen(
    enabled: Boolean, reviews: List<SmsReceipt>?, reviewFailed: Boolean, listState: LazyListState,
    examplesBusy: Boolean,
    message: String, error: Boolean, close: () -> Unit, retryLoad: () -> Unit,
    scan: () -> Unit, pause: () -> Unit, retry: () -> Unit, examples: () -> Unit,
    inspect: (SmsReceipt) -> Unit, dismiss: (String) -> Unit,
    dismissGroup: (String, List<String>) -> Unit, notice: SnackbarHostState
) {
    BackHandler(onBack = close)
    val reasonGroups = remember(reviews) {
        reviews.orEmpty().groupBy { it.reason ?: "Diagnosis pending" }
            .entries.sortedByDescending { it.value.size }
    }
    BudgifyScaffold(topBar = { PageBar("SMS import", close) }, snackbarHost = { GlassSnackbarHost(notice) }) { inset ->
        LazyColumn(Modifier.fillMaxSize().padding(inset), state = listState, contentPadding = pagePadding,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Panel {
                    Heading(if (enabled) "Import enabled" else "Import off")
                    Detail("The first scan checks the last 90 days. Recognized payment alerts can be added automatically.")
                    Detail("Messages stay on this phone. Imported transactions sync when you’re signed in.")
                    LiquidActionPill(onClick = scan, modifier = Modifier.fillMaxWidth()) {
                        Text(if (enabled) "Scan now" else "Enable SMS import")
                    }
                    if (enabled) TextButton(pause, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Pause import") }
                    Feedback(message, error)
                }
            }
            item {
                Heading(if (reviews.isNullOrEmpty()) "Review queue" else "Review queue · ${reviews.size}")
            }
            when {
                reviewFailed -> item {
                    Panel {
                        Feedback("Could not load the review queue.", error = true)
                        TextButton(retryLoad) { Text("Try again") }
                    }
                }
                reviews == null -> item { Panel { Loading("Loading review queue…") } }
                reviews.isEmpty() -> item { Panel { Detail("No alerts are waiting for review.") } }
                else -> {
                    item {
                        Panel {
                            Text("Why alerts are held", style = MaterialTheme.typography.titleMedium)
                            Detail("Tap any alert below to read the SMS and add it to your ledger or dismiss it.")
                            reasonGroups.forEach { (reason, group) ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Detail(reason, Modifier.weight(1f))
                                    Text(group.size.toString(), style = MaterialTheme.typography.labelLarge)
                                    TextButton(
                                        onClick = { dismissGroup(reason, group.map { it.sourceId }) },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                    ) { Text("Clear") }
                                }
                            }
                            if (enabled) {
                                GlassSecondaryPill(onClick = retry, modifier = Modifier.fillMaxWidth()) {
                                    Text("Retry review queue")
                                }
                                TextButton(examples, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !examplesBusy) {
                                    Text("View masked examples")
                                }
                                if (examplesBusy) Loading("Loading SMS examples…")
                            }
                        }
                    }
                    items(reviews, key = { it.sourceId }) { review ->
                        val reducedMotion = LocalReducedMotion.current
                        GlassPanel(
                            modifier = (if (reducedMotion) Modifier else Modifier.animateItem()).fillMaxWidth(),
                            tier = GlassTier.Row,
                            onClick = { inspect(review) }
                        ) {
                            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(review.sender, style = MaterialTheme.typography.titleMedium)
                                    Detail(Instant.ofEpochMilli(review.receivedAt).atZone(ZoneId.systemDefault()).format(reviewFormat))
                                    Detail(review.reason ?: "Diagnosis pending")
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                    TextButton({ dismiss(review.sourceId) }) { Text("Dismiss") }
                                    TextButton({ inspect(review) }) { Text("Review") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ProfileScreen(
    account: Cloud,
    signedIn: Boolean, busy: Boolean, useEmail: Boolean, email: String, message: String,
    error: Boolean, progress: String, close: () -> Unit, onEmail: (String) -> Unit,
    changeMethod: () -> Unit, signOut: () -> Unit, primaryAction: () -> Unit,
    locked: Boolean = false,
    welcome: Boolean = false,
    usePassword: Boolean = false,
    password: String = "",
    createAccount: Boolean = false,
    onPassword: (String) -> Unit = {},
    onTogglePasswordMode: () -> Unit = {},
    onToggleCreateAccount: () -> Unit = {},
    onContinueGuest: () -> Unit = {},
) {
    BackHandler(enabled = !locked && !welcome) { if (!busy) close() }
    val focus = LocalFocusManager.current
    var showPassword by rememberSaveable { mutableStateOf(false) }
    val canSubmitEmail = email.contains('@') && (!usePassword || password.length >= if (createAccount) 6 else 1)
    if (welcome && !signedIn) {
        val palette = LocalBudgifyPalette.current
        val reducedMotion = LocalReducedMotion.current
        var entered by rememberSaveable { mutableStateOf(reducedMotion) }
        LaunchedEffect(Unit) {
            if (!entered) entered = true
        }
        val brandAlpha by animateFloatAsState(
            targetValue = if (entered) 1f else 0f,
            animationSpec = if (reducedMotion) snap() else tween(260, easing = FastOutSlowInEasing),
            label = "WelcomeBrandAlpha"
        )
        val cardsProgress by animateFloatAsState(
            targetValue = if (entered) 1f else 0f,
            animationSpec = if (reducedMotion) snap() else tween(380, delayMillis = 50, easing = FastOutSlowInEasing),
            label = "WelcomeCardsProgress"
        )
        val chartProgress by animateFloatAsState(
            targetValue = if (entered) 1f else 0f,
            animationSpec = if (reducedMotion) snap() else tween(560, delayMillis = 140, easing = FastOutSlowInEasing),
            label = "WelcomeChartProgress"
        )
        val copyProgress by animateFloatAsState(
            targetValue = if (entered) 1f else 0f,
            animationSpec = if (reducedMotion) snap() else tween(300, delayMillis = 130, easing = FastOutSlowInEasing),
            label = "WelcomeCopyProgress"
        )
        val authProgress by animateFloatAsState(
            targetValue = if (entered) 1f else 0f,
            animationSpec = if (reducedMotion) snap() else tween(300, delayMillis = 190, easing = FastOutSlowInEasing),
            label = "WelcomeAuthProgress"
        )

        val floatA: Float
        val floatB: Float
        if (reducedMotion) {
            floatA = 0f
            floatB = 0f
        } else {
            val infinite = rememberInfiniteTransition(label = "WelcomeFloat")
            val a by infinite.animateFloat(
                initialValue = -3.5f,
                targetValue = 3.5f,
                animationSpec = infiniteRepeatable(tween(4300, easing = FastOutSlowInEasing), RepeatMode.Reverse),
                label = "CardFloatA"
            )
            val b by infinite.animateFloat(
                initialValue = 3.5f,
                targetValue = -3.5f,
                animationSpec = infiniteRepeatable(tween(5200, easing = FastOutSlowInEasing), RepeatMode.Reverse),
                label = "CardFloatB"
            )
            floatA = a
            floatB = b
        }

        BudgifyScaffold(topBar = {}) { inset ->
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(inset)
                    .consumeWindowInsets(inset)
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 22.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.Top
            ) {
                // Clean, unboxed theme-aware glass brand header
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                        .graphicsLayer {
                            alpha = brandAlpha
                            translationY = (1f - brandAlpha) * -6.dp.toPx()
                        },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    BudgifyLogoMark(size = 34.dp)
                    Text(
                        "Budgify",
                        color = palette.textPrimary,
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = (-0.6).sp
                        )
                    )
                }

                Spacer(Modifier.weight(0.38f, fill = true).heightIn(min = 24.dp, max = 56.dp))

                // Floating physical Liquid Glass showcase cards (Track & Plan)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .graphicsLayer {
                            alpha = cardsProgress
                            translationY = (1f - cardsProgress) * 16.dp.toPx()
                        },
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    HeroGlassSurface(
                        colors = palette.heroPrimary,
                        modifier = Modifier
                            .weight(1f)
                            .height(172.dp)
                            .graphicsLayer {
                                rotationZ = -3.4f
                                translationY = floatA.dp.toPx()
                            },
                        corner = 26.dp
                    ) {
                        Column(
                            Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 16.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                "Track",
                                color = palette.heroPrimary.onHero,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                            )
                            // Illustrative spending trend bars (animate up once on initial appearance)
                            Row(
                                Modifier.fillMaxWidth().height(60.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.Bottom
                            ) {
                                listOf(0.42f, 0.78f, 0.54f, 0.96f, 0.62f, 0.48f, 0.84f).forEachIndexed { idx, frac ->
                                    Box(
                                        Modifier
                                            .weight(1f)
                                            .fillMaxHeight((frac * chartProgress).coerceAtLeast(0.06f))
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(Color.White.copy(alpha = if (idx == 3 || idx == 6) 0.92f else 0.38f))
                                    )
                                }
                            }
                            Text(
                                "Spending trends",
                                color = palette.heroPrimary.onHeroMuted,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                        }
                    }

                    HeroGlassSurface(
                        colors = palette.heroSecondary,
                        modifier = Modifier
                            .weight(1f)
                            .height(172.dp)
                            .graphicsLayer {
                                rotationZ = 2.9f
                                translationY = floatB.dp.toPx()
                            },
                        corner = 26.dp
                    ) {
                        Column(
                            Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 16.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                "Plan",
                                color = palette.heroSecondary.onHero,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                            )
                            Box(
                                Modifier.size(68.dp).align(Alignment.CenterHorizontally),
                                contentAlignment = Alignment.Center
                            ) {
                                Canvas(Modifier.fillMaxSize().clearAndSetSemantics {}) {
                                    val stroke = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round)
                                    drawArc(Color.White.copy(alpha = 0.22f), 0f, 360f, false, style = stroke)
                                    drawArc(Color.White.copy(alpha = 0.94f), -90f, 234f * chartProgress, false, style = stroke)
                                }
                                Text(
                                    "${(65f * chartProgress).toInt()}%",
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontFeatureSettings = "tnum"
                                    )
                                )
                            }
                            Text(
                                "Budget progress",
                                color = palette.heroSecondary.onHeroMuted,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Spacer(Modifier.height(26.dp))

                // Unboxed editorial headline and balanced two-line supporting copy
                Column(
                    Modifier
                        .padding(horizontal = 2.dp)
                        .graphicsLayer {
                            alpha = copyProgress
                            translationY = (1f - copyProgress) * 12.dp.toPx()
                        },
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        "Your money,\ncrystal clear.",
                        color = palette.textPrimary,
                        style = MaterialTheme.typography.displaySmall.copy(
                            fontSize = 36.sp,
                            lineHeight = 42.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-1.0).sp
                        )
                    )
                    Text(
                        "Track spending effortlessly.\nStay in control of your money.",
                        color = palette.textPrimary.copy(alpha = if (palette.isLight) 0.82f else 0.90f),
                        style = MaterialTheme.typography.bodyLarge.copy(
                            lineHeight = 24.sp,
                            letterSpacing = (-0.1).sp
                        )
                    )
                }

                Spacer(Modifier.weight(0.58f, fill = true).heightIn(min = 28.dp, max = 96.dp))

                // Streamlined auth controls (balanced thumb reach, no nested glass box)
                Column(
                    Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            alpha = authProgress
                            translationY = (1f - authProgress) * 14.dp.toPx()
                        },
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    AnimatedVisibility(useEmail || usePassword) {
                        GlassPanel(
                            Modifier.fillMaxWidth(),
                            material = GlassMaterial.Frosted,
                            corner = 22.dp
                        ) {
                            Column(
                                Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (useEmail && !usePassword) {
                                    Text(
                                        "We’ll email you a one-tap passwordless sign-in link.",
                                        color = palette.textSecondary,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                                InsetField(
                                    email, onEmail, Modifier.fillMaxWidth(), enabled = !busy,
                                    label = "Account email", singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email)
                                )
                                if (usePassword) {
                                    InsetField(
                                        value = password,
                                        onValueChange = onPassword,
                                        modifier = Modifier.fillMaxWidth(),
                                        enabled = !busy,
                                        label = "Password",
                                        singleLine = true,
                                        visualTransformation = if (showPassword) {
                                            androidx.compose.ui.text.input.VisualTransformation.None
                                        } else {
                                            androidx.compose.ui.text.input.PasswordVisualTransformation()
                                        },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                        trailingIcon = {
                                            TextButton(onClick = { showPassword = !showPassword }) {
                                                Text(if (showPassword) "Hide" else "Show")
                                            }
                                        },
                                        supportingText = if (createAccount) {
                                            { Text("At least 6 characters.") }
                                        } else null
                                    )
                                }
                            }
                        }
                    }

                    // Primary action: compliant Google button when on Google mode, primary pill for email/password submission
                    if (!useEmail && !usePassword) {
                        GoogleSignInGlassButton(
                            text = "Continue with Google",
                            onClick = {
                                focus.clearFocus()
                                primaryAction()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !busy
                        )
                    } else {
                        LiquidActionPill(
                            onClick = {
                                focus.clearFocus()
                                primaryAction()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !busy && canSubmitEmail
                        ) {
                            Text(
                                when {
                                    usePassword && createAccount -> "Create account"
                                    usePassword -> "Sign in"
                                    else -> "Send Magic Link"
                                },
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    if (usePassword) {
                        TextButton(onToggleCreateAccount, Modifier.fillMaxWidth().heightIn(min = 42.dp), enabled = !busy) {
                            Text(if (createAccount) "Already have an account? Sign in" else "New here? Create account")
                        }
                    }

                    // Secondary auth options row
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        GlassSecondaryPill(
                            onClick = onTogglePasswordMode,
                            modifier = Modifier.weight(1f),
                            enabled = !busy,
                            active = usePassword
                        ) {
                            KeyPasswordGlyph(palette.textPrimary, size = 16.dp)
                            Text(
                                if (usePassword) "Google" else "Email & Password",
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                        GlassSecondaryPill(
                            onClick = changeMethod,
                            modifier = Modifier.weight(1f),
                            enabled = !busy,
                            active = useEmail
                        ) {
                            MagicLinkGlyph(palette.textPrimary, size = 16.dp)
                            Text(
                                if (useEmail) "Google" else "Magic Link",
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }

                    // Tertiary guest option
                    TextButton(
                        onClick = onContinueGuest,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                        enabled = !busy
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            GuestUserGlyph(palette.textSecondary, size = 16.dp)
                            Text(
                                "Continue as Guest",
                                color = palette.textPrimary.copy(alpha = 0.90f),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }

                    AnimatedVisibility(busy) { Loading(progress) }
                    Feedback(message, error)

                    // Subtle privacy reassurance footer (no badge/container)
                    Row(
                        Modifier.fillMaxWidth().padding(top = 2.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ShieldLockGlyph(palette.textPrimary.copy(alpha = if (palette.isLight) 0.72f else 0.78f), size = 15.dp)
                        Spacer(Modifier.width(7.dp))
                        Text(
                            "Private by design · On-device by default",
                            color = palette.textPrimary.copy(alpha = if (palette.isLight) 0.72f else 0.78f),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium)
                        )
                    }
                }

                Spacer(Modifier.weight(0.24f, fill = true).heightIn(min = 6.dp, max = 32.dp))
            }
        }
        return
    }
    BudgifyScaffold(
        topBar = {
            PageBar(
                when {
                    welcome -> "Budgify"
                    locked -> "Ledger locked"
                    else -> "Profile"
                },
                if (locked || welcome) null else close,
                !busy
            )
        }
    ) { inset ->
        LazyColumn(Modifier.fillMaxSize().padding(inset).consumeWindowInsets(inset).imePadding(), contentPadding = pagePadding,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Panel {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        FeatureBadge("cloud", MaterialTheme.colorScheme.secondary)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Heading(when {
                                welcome -> "Welcome to Budgify"
                                locked -> "Unlock your ledger"
                                signedIn -> "Your account"
                                else -> "Sign in to sync"
                            })
                            StatusPill(
                                when {
                                    signedIn -> "Connected"
                                    welcome -> "Private & local-first"
                                    else -> "Signed out"
                                },
                                signedIn
                            )
                        }
                    }
                    Detail(when {
                        welcome -> "Sign in to sync your budget across devices, or continue offline as a guest."
                        locked -> "Sign in to open your private ledger. Each account has separate entries and SMS settings."
                        signedIn -> "Sync queued changes with your cloud ledger."
                        else -> "Sign in to open a separate synced ledger. Guest entries stay on this phone. Return to guest mode after signing out."
                    })
                    if (signedIn) AccountDetails(account, busy)
                    if (locked && account.guestAvailable) {
                        val scope = rememberCoroutineScope()
                        TextButton({ scope.launch { account.signOut(guest = true) } }, enabled = !busy) {
                            Text("Return to guest ledger")
                        }
                    }
                    AnimatedVisibility(!signedIn && (useEmail || usePassword)) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            InsetField(email, onEmail, Modifier.fillMaxWidth(), enabled = !busy,
                                label = "Account email", singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
                            if (usePassword) {
                                InsetField(
                                    value = password,
                                    onValueChange = onPassword,
                                    modifier = Modifier.fillMaxWidth(),
                                    enabled = !busy,
                                    label = "Password",
                                    singleLine = true,
                                    visualTransformation = if (showPassword) {
                                        androidx.compose.ui.text.input.VisualTransformation.None
                                    } else {
                                        androidx.compose.ui.text.input.PasswordVisualTransformation()
                                    },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                    trailingIcon = {
                                        TextButton(onClick = { showPassword = !showPassword }) {
                                            Text(if (showPassword) "Hide" else "Show")
                                        }
                                    },
                                    supportingText = if (createAccount) {
                                        { Text("At least 6 characters.") }
                                    } else null
                                )
                            }
                        }
                    }
                    if (!signedIn && !useEmail && !usePassword) {
                        GoogleSignInGlassButton(
                            text = "Continue with Google",
                            onClick = {
                                focus.clearFocus()
                                primaryAction()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !busy
                        )
                    } else {
                        LiquidActionPill(
                            onClick = {
                                focus.clearFocus()
                                primaryAction()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !busy && (signedIn || canSubmitEmail)
                        ) {
                            if (signedIn) SyncGlyph(LocalBudgifyPalette.current.primaryActionFg, size = 16.dp)
                            Text(when {
                                signedIn -> "Sync now"
                                usePassword && createAccount -> "Create account"
                                usePassword -> "Sign in"
                                else -> "Send Magic Link"
                            })
                        }
                    }
                    if (signedIn) {
                        GlassSecondaryPill(
                            onClick = signOut,
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !busy
                        ) {
                            LogoutGlyph(LocalBudgifyPalette.current.error, size = 16.dp)
                            Text("Sign out", color = LocalBudgifyPalette.current.error)
                        }
                    } else {
                        if (usePassword) {
                            TextButton(onToggleCreateAccount, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !busy) {
                                Text(if (createAccount) "Already have an account? Sign in" else "New here? Create account")
                            }
                        }
                        if (useEmail && !usePassword) {
                            Detail("We’ll email you a one-tap passwordless sign-in link.")
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            GlassSecondaryPill(
                                onClick = onTogglePasswordMode,
                                modifier = Modifier.weight(1f),
                                enabled = !busy,
                                active = usePassword
                            ) {
                                KeyPasswordGlyph(LocalBudgifyPalette.current.textPrimary, size = 16.dp)
                                Text(
                                    if (usePassword) "Google" else "Email & Password",
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                            GlassSecondaryPill(
                                onClick = changeMethod,
                                modifier = Modifier.weight(1f),
                                enabled = !busy,
                                active = useEmail
                            ) {
                                MagicLinkGlyph(LocalBudgifyPalette.current.textPrimary, size = 16.dp)
                                Text(
                                    if (useEmail) "Google" else "Magic Link",
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        }
                        if (welcome) {
                            TextButton(onContinueGuest, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !busy) {
                                Text("Continue as Guest", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    AnimatedVisibility(busy) { Loading(progress) }
                    Feedback(message, error)
                }
            }
        }
    }
}

@Composable
internal fun Editor(
    entry: Entry,
    busy: Boolean,
    error: String,
    close: () -> Unit,
    delete: () -> Unit,
    save: (Entry, Boolean, Boolean) -> Unit,
    isNew: Boolean = entry.paise == 0L,
    allEntries: List<Entry> = emptyList()
) {
    val palette = LocalBudgifyPalette.current
    var name by rememberSaveable { mutableStateOf(entry.name) }
    var amount by rememberSaveable { mutableStateOf(if (entry.paise == 0L) "" else BigDecimal.valueOf(entry.paise, 2).toPlainString()) }
    var kind by rememberSaveable { mutableStateOf(entry.kind) }
    var category by rememberSaveable { mutableStateOf(entry.category) }
    var day by rememberSaveable { mutableStateOf(entry.day) }
    val merchantKey = remember(name) { merchantRuleKey(name) }
    val cleanMerchantLabel = remember(name) {
        val stripped = name.trim().replace(Regex("""\s*\([^)]*\best\.?\)\s*$""", RegexOption.IGNORE_CASE), "").trim()
        cleanMerchantDisplayName(stripped).ifBlank { stripped }.take(40)
    }
    val categoryChanged = !isNew && kind == "Expense" && category != entry.category
    val otherMatchingCount = remember(allEntries, merchantKey, category, kind, entry.id) {
        if (kind != "Expense" || merchantKey == null) 0
        else allEntries.count { other ->
            other.id != entry.id &&
                other.kind == "Expense" &&
                other.category != category &&
                merchantRuleKey(other.name) == merchantKey
        }
    }
    var rememberRule by rememberSaveable(entry.id) { mutableStateOf(false) }
    var applyToMatching by rememberSaveable(entry.id) { mutableStateOf(true) }
    var userTouchedRemember by rememberSaveable(entry.id) { mutableStateOf(false) }
    LaunchedEffect(categoryChanged, merchantKey) {
        if (!userTouchedRemember) {
            rememberRule = categoryChanged && merchantKey != null
        }
    }
    val today = LocalDate.now()
    val yesterday = today.minusDays(1)
    val validDay = runCatching { LocalDate.parse(day) }.getOrNull()?.let {
        it.year in 1900..today.year && it <= today
    } == true
    val paise = parseAmount(amount)
    val invalidAmount = amount.isNotBlank() && paise == null
    val focus = LocalFocusManager.current
    BackHandler { if (!busy) close() }
    BudgifyScaffold(topBar = { PageBar(if (isNew) "Add transaction" else "Edit transaction", close, !busy) }) { inset ->
        LazyColumn(Modifier.fillMaxSize().padding(inset).consumeWindowInsets(inset).imePadding(), contentPadding = pagePadding,
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item {
                GlassSegmentedBar(
                    options = listOf("Expense" to "Expense", "Income" to "Income", "Transfer" to "Transfer"),
                    selectedOption = kind,
                    onSelect = { kind = it },
                    enabled = !busy
                )
            }
            item {
                GlassPanel(Modifier.fillMaxWidth(), material = GlassMaterial.Frosted, corner = 26.dp) {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            "Amount",
                            color = palette.textSecondary,
                            style = MaterialTheme.typography.labelLarge
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                "₹",
                                color = when (kind) {
                                    "Income" -> palette.income
                                    "Transfer" -> palette.transfer
                                    else -> palette.textPrimary
                                },
                                style = MaterialTheme.typography.displaySmall.copy(
                                    fontSize = 36.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            )
                            Spacer(Modifier.width(6.dp))
                            androidx.compose.foundation.text.BasicTextField(
                                value = amount,
                                onValueChange = { amount = it },
                                enabled = !busy,
                                singleLine = true,
                                modifier = Modifier.semantics { contentDescription = "Amount in rupees" }.width(IntrinsicSize.Min).widthIn(min = 84.dp),
                                textStyle = MaterialTheme.typography.displaySmall.copy(
                                    fontSize = when { amount.length > 14 -> 20.sp; amount.length > 9 -> 28.sp; else -> 40.sp },
                                    fontWeight = FontWeight.Bold,
                                    color = palette.textPrimary,
                                    fontFeatureSettings = "tnum"
                                ),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                cursorBrush = androidx.compose.ui.graphics.SolidColor(palette.colorScheme.primary),
                                decorationBox = { inner ->
                                    Box(contentAlignment = Alignment.CenterStart) {
                                        if (amount.isEmpty()) {
                                            Text(
                                                "0.00",
                                                color = palette.textMuted.copy(alpha = 0.45f),
                                                style = MaterialTheme.typography.displaySmall.copy(
                                                    fontSize = when { amount.length > 14 -> 20.sp; amount.length > 9 -> 28.sp; else -> 40.sp },
                                                    fontWeight = FontWeight.Bold,
                                                    fontFeatureSettings = "tnum"
                                                )
                                            )
                                        }
                                        inner()
                                    }
                                }
                            )
                        }
                        if (invalidAmount) {
                            Text(
                                "Enter a positive amount with up to two decimal places.",
                                color = palette.error,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }
            item {
                Panel {
                    InsetField(name, { name = it.take(80) }, Modifier.fillMaxWidth(), enabled = !busy,
                        label = "Description", singleLine = true)
                    InsetField(day, { day = it }, Modifier.fillMaxWidth(), enabled = !busy,
                        label = "Date", singleLine = true, isError = !validDay,
                        supportingText = { Text(if (validDay) "YYYY-MM-DD" else "Use YYYY-MM-DD, from 1900 through today.") })
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Today" to today.toString(), "Yesterday" to yesterday.toString()).forEach { (label, value) ->
                            GlassSecondaryPill(
                                onClick = { day = value },
                                enabled = !busy,
                                active = day == value,
                                modifier = Modifier.weight(1f)
                            ) {
                                CalendarGlyph(palette.textPrimary, size = 15.dp)
                                Text(label, maxLines = 1, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                    AnimatedVisibility(kind == "Expense") {
                        Column(
                            Modifier.padding(top = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("Category", style = MaterialTheme.typography.titleMedium)
                            ChoiceChips(groups, category, !busy) { category = it }
                            if (merchantKey != null) {
                                HorizontalDivider(
                                    Modifier.padding(top = 4.dp),
                                    thickness = 0.7.dp,
                                    color = palette.divider
                                )
                                Row(
                                    Modifier.fillMaxWidth().padding(top = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            "Remember for $cleanMerchantLabel",
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                        )
                                        Detail("Auto-categorize future payments as $category")
                                    }
                                    GlassSwitch(
                                        checked = rememberRule,
                                        onCheckedChange = {
                                            userTouchedRemember = true
                                            rememberRule = it
                                        },
                                        enabled = !busy
                                    )
                                }
                                AnimatedVisibility(rememberRule && otherMatchingCount > 0) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                if (otherMatchingCount == 1) "Update 1 matching expense"
                                                else "Update $otherMatchingCount matching expenses",
                                                style = MaterialTheme.typography.titleSmall
                                            )
                                            Detail("Move past $cleanMerchantLabel expenses to $category")
                                        }
                                        GlassSwitch(
                                            checked = applyToMatching,
                                            onCheckedChange = { applyToMatching = it },
                                            enabled = !busy
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Feedback(error, error = true)
                    if (busy) Loading("Updating ledger…")
                    LiquidActionPill(
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy && name.isNotBlank() && paise != null && validDay && (kind != "Expense" || category in groups),
                        onClick = {
                            focus.clearFocus()
                            val savedEntry = entry.copy(
                                name = name.trim(),
                                paise = requireNotNull(paise),
                                day = day,
                                kind = kind,
                                category = if (kind == "Expense") category else kind
                            )
                            save(
                                savedEntry,
                                kind == "Expense" && merchantKey != null && rememberRule,
                                kind == "Expense" && merchantKey != null && rememberRule && applyToMatching && otherMatchingCount > 0
                            )
                        }
                    ) { Text("Save transaction", fontWeight = FontWeight.SemiBold) }
                    if (!isNew) {
                        GlassSecondaryPill(
                            onClick = delete,
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !busy
                        ) {
                            Text("Delete transaction", color = palette.error)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChoiceChips(options: List<String>, selected: String, enabled: Boolean, select: (String) -> Unit) {
    val palette = LocalBudgifyPalette.current
    val scheme = MaterialTheme.colorScheme
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        options.forEach { option ->
            val isSelected = selected == option
            val chipTint = palette.categoryColors.getOrNull(groups.indexOf(option))
                ?: when (option) {
                    "Income" -> palette.income
                    "Transfer" -> palette.transfer
                    else -> scheme.primary
                }
            FilterChip(
                selected = isSelected,
                onClick = { select(option) },
                leadingIcon = { CategoryGlyph(option, chipTint, size = 16.dp) },
                label = { Text(option) },
                modifier = Modifier.heightIn(min = 48.dp),
                enabled = enabled,
                shape = RoundedCornerShape(14.dp),
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = palette.glassSubtleFill,
                    selectedContainerColor = chipTint.copy(alpha = if (palette.isLight) 0.18f else 0.24f),
                    selectedLabelColor = palette.textPrimary
                ),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = enabled,
                    selected = isSelected,
                    borderColor = palette.divider,
                    selectedBorderColor = chipTint.copy(alpha = 0.68f)
                )
            )
        }
    }
}

@Composable
private fun AccountDetails(account: Cloud, busy: Boolean) {
    val scope = rememberCoroutineScope()
    var provider by remember { mutableStateOf("Account") }
    var address by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var saved by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf("") }
    LaunchedEffect(account) {
        runCatching { account.profile() }.onSuccess {
            provider = runCatching { account.providerLabel() }.getOrDefault("Account")
            address = it.first
            name = it.second
            saved = name
        }.onFailure { result = "Could not load account details." }
    }
    if (address.isNotBlank()) {
        Detail(address)
        if (BuildConfig.APPLICATION_ID.endsWith(".staging")) {
            val context = androidx.compose.ui.platform.LocalContext.current
            val expected = remember { accountScope(context) }
            var confirm by remember { mutableStateOf(false) }
            if (confirm) {
                Detail("Request removal of your profile and synced transactions? Processing is separate. Offline copies remain on your devices.")
                TextButton({ confirm = false }) { Text("Cancel") }
                TextButton({
                    saving = true
                    scope.launch {
                        runCatching { account.requestDeletion(expected) }
                            .onSuccess { result = "Deletion requested. Processing is pending." }
                            .onFailure { result = "Request unconfirmed. Sign in again and retry." }
                        saving = false
                        confirm = false
                    }
                }, enabled = !busy && !saving) { Text("Confirm deletion request") }
            } else TextButton({ confirm = true }, enabled = !busy && !saving) { Text("Request account deletion") }
        }
        Detail("Sign-in provider · $provider")
        InsetField(name, { name = it.take(80); result = "" }, Modifier.fillMaxWidth(),
            enabled = !busy && !saving, singleLine = true, label = "Display name")
        if (name.trim() != saved && name.isNotBlank()) TextButton({
            saving = true
            scope.launch {
                runCatching { account.profile(name.trim()) }.onSuccess {
                    saved = it.second
                    name = saved
                    result = "Name saved"
                }.onFailure { result = "Could not save. Check your connection." }
                saving = false
            }
        }, enabled = !busy && !saving) { Text("Save name") }
    }
    if (result.isNotEmpty()) Detail(result)
}

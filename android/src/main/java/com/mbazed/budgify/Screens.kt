package com.mbazed.budgify

import androidx.activity.compose.BackHandler
import kotlinx.coroutines.launch
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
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
internal fun glassFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = Color.White.copy(alpha = 0.06f),
    unfocusedContainerColor = Color.White.copy(alpha = 0.035f),
    disabledContainerColor = Color.White.copy(alpha = 0.02f),
    focusedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
    unfocusedBorderColor = Color.White.copy(alpha = 0.16f)
)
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
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (error) scheme.errorContainer.copy(alpha = 0.86f) else scheme.surfaceVariant.copy(alpha = 0.68f),
        contentColor = if (error) scheme.onErrorContainer else scheme.onSurfaceVariant,
        border = BorderStroke(
            1.dp,
            if (error) scheme.error.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.16f)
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
        LinearProgressIndicator(Modifier.fillMaxWidth())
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
    LiquidBackdrop(Modifier.fillMaxSize()) {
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
    smsEnabled: Boolean, smsPaused: Boolean, smsScanDone: Boolean,
    smsMessage: String, smsError: Boolean, onSmsAction: () -> Unit,
    changeMonth: (YearMonth) -> Unit, openSettings: () -> Unit,
    retryLoad: () -> Unit, add: () -> Unit, edit: (Entry) -> Unit
) {
    val reducedMotion = LocalReducedMotion.current
    val spent = remember(rows) { rows.total("Expense") }
    val income = remember(rows) { rows.total("Income") }
    val daily = remember(month, rows) {
        val byDay = rows.filter { it.kind == "Expense" }.groupingBy { it.day }.fold(0L) { sum, row -> sum + row.paise }
        List(month.lengthOfMonth()) { byDay[month.atDay(it + 1).toString()] ?: 0L }
    }
    val scheme = MaterialTheme.colorScheme
    var selectedDay by rememberSaveable(month.toString()) { mutableIntStateOf(0) }
    var selectedCategory by rememberSaveable(month.toString()) { mutableStateOf("") }
    val selectedDate = selectedDay.takeIf { it in 1..month.lengthOfMonth() }?.let(month::atDay)
    val visibleRows = remember(rows, selectedDate, selectedCategory) {
        rows.filter { entry ->
            (selectedDate == null || entry.day == selectedDate.toString()) &&
                (selectedCategory.isEmpty() || (entry.kind == "Expense" && entry.category == selectedCategory))
        }
    }
    val datedRows = remember(visibleRows) { visibleRows.groupBy { it.day } }
    BudgifyScaffold(
        topBar = {
            Column {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                0f to Color(0xE806060B),
                                0.72f to Color(0xA606060B),
                                1f to Color.Transparent
                            )
                        )
                        .statusBarsPadding()
                        .padding(start = 20.dp, end = 12.dp, top = 8.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color.White)
                            .padding(horizontal = 16.dp, vertical = 7.dp)
                    ) {
                        Text(
                            "Budgify",
                            modifier = Modifier.semantics { heading() },
                            color = Color(0xFF0A0A12),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold)
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(
                        openSettings,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.08f))
                            .border(0.8.dp, Color.White.copy(alpha = 0.18f), CircleShape)
                            .semantics { contentDescription = "Settings" }
                    ) {
                        SettingsGlyph()
                    }
                }
                if (!smsEnabled) {
                    Box(Modifier.fillMaxWidth().background(Color(0xEE0C0A15))
                        .padding(horizontal = 16.dp, vertical = 8.dp)) {
                        SmsImportHomeCard(
                            enabled = false, paused = smsPaused, scanDone = false,
                            message = smsMessage, error = smsError, onAction = onSmsAction
                        )
                    }
                }
            }
        },
        floatingActionButton = {
            LiquidActionPill(onClick = add) {
                Text("+", Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.titleLarge.copy(color = Color(0xFF0A0A12)))
                Text("Add transaction", style = MaterialTheme.typography.labelLarge.copy(color = Color(0xFF0A0A12)))
            }
        }
    ) { inset ->
        LazyColumn(
            Modifier.fillMaxSize(), state = listState,
            contentPadding = PaddingValues(
                start = 16.dp,
                top = inset.calculateTopPadding() + 6.dp,
                end = 16.dp,
                bottom = inset.calculateBottomPadding() + 96.dp
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (smsEnabled) item(key = "sms_home_status") {
                SmsImportHomeCard(
                    enabled = smsEnabled,
                    paused = smsPaused,
                    scanDone = smsScanDone,
                    message = smsMessage,
                    error = smsError,
                    onAction = onSmsAction
                )
            }
            item {
                HeroGlassCard(HeroPalette.Magenta, Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 20.dp, vertical = 18.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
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
                                val expenseCount = rows.count { it.kind == "Expense" }
                                Text(
                                    if (expenseCount == 0) "Total spent"
                                    else if (expenseCount == 1) "Total spent · 1 spend"
                                    else "Total spent · $expenseCount spends",
                                    color = Color.White.copy(alpha = 0.68f),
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
                            loading -> Loading("Loading ledger…")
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
                                Text(
                                    money(expense),
                                    modifier = Modifier.padding(top = 6.dp, bottom = 10.dp),
                                    color = Color.White,
                                    style = MaterialTheme.typography.displayMedium.copy(
                                        fontSize = 40.sp,
                                        lineHeight = 46.sp,
                                        letterSpacing = (-1.1).sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFeatureSettings = "tnum"
                                    )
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
            if (spent > 0 && !loading && !failed) item {
                CategoryBreakdown(
                    rows = rows,
                    selectedCategory = selectedCategory,
                    onSelectCategory = { cat -> selectedCategory = if (selectedCategory == cat) "" else cat }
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
                    if (selectedDate != null || selectedCategory.isNotEmpty()) {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(Color.White)
                        ) {
                            TextButton(
                                onClick = {
                                    selectedDay = 0
                                    selectedCategory = ""
                                },
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                                modifier = Modifier.heightIn(min = 36.dp)
                            ) { Text("Show all", color = Color(0xFF0A0A12), style = MaterialTheme.typography.labelLarge) }
                        }
                    } else if (visibleRows.isNotEmpty()) {
                        Text(if (visibleRows.size == 1) "1 entry" else "${visibleRows.size} entries",
                            color = scheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
                    }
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
                        Text(if (selectedDate == null) "No transactions this month" else "No transactions on this day",
                            style = MaterialTheme.typography.titleMedium)
                        if (selectedDate == null) Detail("Imported payments and manual entries appear here.")
                    }
                }
                else -> datedRows.forEach { (day, entries) ->
                    item(key = "group:$day") {
                        Column(
                            modifier = if (reducedMotion) Modifier else Modifier.animateItem(),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (selectedDate == null) {
                                Text(
                                    runCatching { LocalDate.parse(day).format(dayFormat) }.getOrDefault(day),
                                    Modifier.padding(start = 6.dp, top = 4.dp).semantics { heading() },
                                    color = scheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                            GlassPanel(Modifier.fillMaxWidth(), tier = GlassTier.Standard) {
                                Column {
                                    entries.forEachIndexed { idx, entry ->
                                        TransactionRow(entry) { edit(entry) }
                                        if (idx < entries.lastIndex) {
                                            HorizontalDivider(
                                                modifier = Modifier.padding(start = 70.dp, end = 16.dp),
                                                thickness = 0.6.dp,
                                                color = Color.White.copy(alpha = 0.08f)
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
private fun SmsImportHomeCard(
    enabled: Boolean,
    paused: Boolean,
    scanDone: Boolean,
    message: String,
    error: Boolean,
    onAction: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    if (enabled) {
        GlassPanel(
            modifier = Modifier.fillMaxWidth(),
            tier = GlassTier.Standard,
            onClick = onAction
        ) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                FeatureBadge("sms", scheme.primary)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "Automatic SMS import",
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        if (scanDone) "Tracks payment alerts on this phone" else "First inbox scan",
                        color = scheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                StatusPill(if (scanDone) "Active" else "Scheduled", scanDone)
            }
        }
    } else {
        GlassPanel(Modifier.fillMaxWidth(), tier = GlassTier.Standard) {
            Column(
                Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    FeatureBadge("sms", scheme.primary)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            if (paused) "Automatic import paused" else "Automatic SMS import",
                            color = Color.White,
                            style = MaterialTheme.typography.titleSmall
                        )
                        Detail(
                            if (paused) "Resume to track new payment alerts on this phone."
                            else "Review SMS access to track payment alerts locally."
                        )
                    }
                }
                Button(
                    onClick = onAction,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) {
                    Text(if (paused) "Resume import" else "Set up automatic import")
                }
                Feedback(message, error)
            }
        }
    }
}

@Composable
private fun CobaltFlowCard(spent: Long, income: Long) {
    val ratio = if (income > 0L) (spent.toFloat() / income.toFloat()).coerceIn(0f, 1.5f) else 0f
    val displayPct = if (income > 0L) ((spent * 100L) / income).toInt() else 0
    val net = income - spent
    HeroGlassCard(HeroPalette.Cobalt, Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "Income",
                        color = Color.White.copy(alpha = 0.72f),
                        style = MaterialTheme.typography.labelLarge
                    )
                    Text(
                        money(income),
                        color = Color.White,
                        style = MaterialTheme.typography.headlineMedium.copy(
                            letterSpacing = (-0.6).sp,
                            fontFeatureSettings = "tnum"
                        )
                    )
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.18f))
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "Net flow",
                        color = Color.White.copy(alpha = 0.72f),
                        style = MaterialTheme.typography.labelLarge
                    )
                    Text(
                        money(net),
                        color = if (net >= 0) Color(0xFFD6FFE9) else Color(0xFFFFD0DF),
                        style = MaterialTheme.typography.titleLarge.copy(
                            letterSpacing = (-0.4).sp,
                            fontFeatureSettings = "tnum"
                        )
                    )
                }
            }
            Box(Modifier.size(96.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize().clearAndSetSemantics {}) {
                    val strokeW = 6.dp.toPx()
                    drawCircle(
                        color = Color.White.copy(alpha = 0.14f),
                        radius = size.minDimension * 0.44f,
                        style = Stroke(width = 1.2.dp.toPx())
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = 0.18f),
                        radius = size.minDimension * 0.34f,
                        style = Stroke(width = strokeW)
                    )
                    drawArc(
                        color = Color.White,
                        startAngle = -90f,
                        sweepAngle = (ratio.coerceAtMost(1f)) * 360f,
                        useCenter = false,
                        topLeft = Offset(size.width * 0.16f, size.height * 0.16f),
                        size = androidx.compose.ui.geometry.Size(size.width * 0.68f, size.height * 0.68f),
                        style = Stroke(width = strokeW, cap = StrokeCap.Round)
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        if (income > 0) "$displayPct%" else "—",
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum"
                        )
                    )
                    Text(
                        "spent",
                        color = Color.White.copy(alpha = 0.68f),
                        style = MaterialTheme.typography.labelSmall
                    )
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
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(Modifier.weight(1f)) {
                listOf("M", "T", "W", "T", "F", "S", "S").forEach {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Text(it, color = Color.White.copy(alpha = 0.52f), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            AnimatedContent(
                targetState = selectedDay.takeIf { it in 1..daily.size }?.let { it to daily[it - 1] },
                transitionSpec = {
                    if (reducedMotion) EnterTransition.None togetherWith ExitTransition.None
                    else fadeIn(tween(180)) togetherWith fadeOut(tween(140))
                },
                label = "SelectedDayBadge"
            ) { info ->
                if (info != null) {
                    Box(
                        Modifier
                            .padding(start = 8.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color.White)
                            .padding(horizontal = 10.dp, vertical = 3.dp)
                    ) {
                        Text(
                            "${info.first}: ${money(info.second)}",
                            color = Color(0xFF2B0720),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum"
                            )
                        )
                    }
                }
            }
        }
        Column(Modifier.selectableGroup()) {
            repeat(cellCount / 7) { week ->
                Row(Modifier.fillMaxWidth()) {
                    repeat(7) { weekday ->
                        val day = week * 7 + weekday - leading + 1
                        if (day !in 1..daily.size) {
                            Spacer(Modifier.weight(1f).height(44.dp))
                        } else {
                            val date = month.atDay(day)
                            val amount = daily[day - 1]
                            val active = day == selectedDay
                            val isToday = date == today
                            val future = date > today
                            val intensity = (amount.toDouble() / peak).toFloat().coerceIn(0f, 1f)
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
                                    active -> Color.White.copy(alpha = 0.24f)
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
                                    .heightIn(min = 44.dp)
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
                                            isToday -> Color.White.copy(alpha = 0.35f)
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
                                        contentDescription = "${date.format(dayFormat)}, ${money(amount)} spent"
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
                                            future -> Color.White.copy(alpha = 0.26f)
                                            active -> Color.White
                                            else -> Color.White.copy(alpha = 0.86f)
                                        },
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                    if (amount > 0L) {
                                        Box(
                                            Modifier
                                                .size((5f + 5f * intensity).dp)
                                                .clip(CircleShape)
                                                .background(Color.White.copy(alpha = 0.52f + 0.48f * intensity))
                                        )
                                    } else {
                                        Box(
                                            Modifier
                                                .size(6.dp)
                                                .border(
                                                    1.dp,
                                                    Color.White.copy(alpha = if (future) 0.14f else 0.34f),
                                                    CircleShape
                                                )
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

@Composable
private fun MonthButton(symbol: String, label: String, enabled: Boolean = true, tint: Color = MaterialTheme.colorScheme.primary, action: () -> Unit) {
    IconButton(
        action,
        enabled = enabled,
        modifier = Modifier.size(44.dp).semantics { contentDescription = label }
    ) {
        Text(
            symbol,
            color = tint.copy(alpha = if (enabled) 0.95f else 0.32f),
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
    val totalSpent = remember(rows) { rows.total("Expense").coerceAtLeast(1L) }
    val breakdown = remember(rows) {
        groups.mapIndexed { index, category ->
            Triple(category, rows.filter { it.kind == "Expense" && it.category == category }.sumOf { it.paise }, colors[index])
        }.filter { it.second > 0 }.sortedByDescending { it.second }
    }
    if (breakdown.isEmpty()) return
    val reducedMotion = LocalReducedMotion.current
    val scheme = MaterialTheme.colorScheme
    GlassPanel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Spending by category", Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleMedium)
                if (selectedCategory.isNotEmpty()) {
                    TextButton(
                        onClick = { onSelectCategory(selectedCategory) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                    ) {
                        Text("Clear · $selectedCategory", color = scheme.primary, style = MaterialTheme.typography.labelLarge)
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
                        targetValue = (amount.toFloat() / totalSpent.toFloat()).coerceAtLeast(0.02f),
                        animationSpec = if (reducedMotion) snap() else tween(280),
                        label = "SegWeight:$category"
                    )
                    Spacer(Modifier.weight(animatedShare).fillMaxHeight().background(color.copy(alpha = segAlpha)))
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                breakdown.forEach { (category, amount, color) ->
                    val active = selectedCategory == category
                    val pct = ((amount * 100.0) / totalSpent).toInt().coerceAtLeast(1)
                    val chipShape = RoundedCornerShape(14.dp)
                    val chipFill by animateColorAsState(
                        targetValue = if (active) Color.White else Color.White.copy(alpha = 0.06f),
                        animationSpec = if (reducedMotion) snap() else tween(180),
                        label = "ChipFill:$category"
                    )
                    val chipBorder by animateColorAsState(
                        targetValue = if (active) Color.White else Color.White.copy(alpha = 0.12f),
                        animationSpec = if (reducedMotion) snap() else tween(180),
                        label = "ChipBorder:$category"
                    )
                    Surface(
                        onClick = { onSelectCategory(category) },
                        shape = RoundedCornerShape(999.dp),
                        color = chipFill,
                        border = BorderStroke(0.8.dp, chipBorder),
                        modifier = Modifier.heightIn(min = 44.dp)
                    ) {
                        Row(
                            Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            CategoryGlyph(category, if (active) Color(0xFF0A0A12) else color, size = 15.dp)
                            Text(
                                category,
                                color = if (active) Color(0xFF0A0A12) else Color.White,
                                style = MaterialTheme.typography.labelLarge
                            )
                            Text(
                                "${money(amount)} · $pct%",
                                color = if (active) Color(0xFF3E4258) else scheme.onSurfaceVariant,
                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum")
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TransactionRow(entry: Entry, edit: () -> Unit) {
    val sign = when (entry.kind) {
        "Income" -> "+"
        "Transfer" -> "↔ "
        else -> "−"
    }
    val date = runCatching { LocalDate.parse(entry.day).format(dayFormat) }.getOrDefault(entry.day)
    val scheme = MaterialTheme.colorScheme
    val category = if (entry.kind == "Expense") entry.category else entry.kind
    val accent = colors.getOrNull(groups.indexOf(category)) ?: scheme.primary
    val bank = remember(entry.name) { detectBankBrand(entry.name) }
    Surface(
        onClick = edit,
        modifier = Modifier.fillMaxWidth(),
        color = Color.Transparent
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            TransactionAvatar(entry, accent)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(entry.name, color = Color.White, style = MaterialTheme.typography.titleMedium)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Detail("$category · $date")
                    if (bank != null) BankPill(bank)
                }
            }
            Text(
                sign + money(entry.paise),
                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                color = when (entry.kind) {
                    "Income" -> Color(0xFF4BE3B0)
                    "Transfer" -> Color(0xFF9AC5FF)
                    else -> Color.White
                }
            )
        }
    }
}

@Composable
internal fun SettingsScreen(
    smsEnabled: Boolean, signedIn: Boolean, reviewCount: Int,
    close: () -> Unit, changeSms: (Boolean) -> Unit, openReview: () -> Unit, openCloud: () -> Unit,
    smsMessage: String, smsError: Boolean
) {
    val scheme = MaterialTheme.colorScheme
    BackHandler(onBack = close)
    BudgifyScaffold(topBar = { PageBar("Settings", close) }) { inset ->
        LazyColumn(Modifier.fillMaxSize().padding(inset), contentPadding = pagePadding,
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item {
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        FeatureBadge("sms", scheme.primary)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Heading("Automatic SMS import")
                            StatusPill(if (smsEnabled) "Active" else "Paused", smsEnabled)
                        }
                        Switch(smsEnabled, changeSms, Modifier.semantics {
                            contentDescription = "Automatic SMS import"
                        })
                    }
                    Detail("Process payment alerts locally on this phone. Turning this off keeps existing entries.")
                    Feedback(smsMessage, smsError)
                    TextButton(openReview, Modifier.heightIn(min = 48.dp)) {
                        Text(
                            if (reviewCount > 0) "Unmatched alerts ($reviewCount)"
                            else "SMS import & unmatched alerts"
                        )
                    }
                }
            }
            item {
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        FeatureBadge("cloud", scheme.secondary)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Heading("Cloud sync")
                            StatusPill(
                                if (signedIn) "Connected" else "Local only",
                                signedIn,
                                activeColor = Color(0xFF7CE8BA)
                            )
                        }
                    }
                    Detail(if (signedIn) "Ledger changes sync automatically when you’re online."
                        else "Sign in for a separate synced ledger. Guest entries stay on this device.")
                    TextButton(openCloud, Modifier.heightIn(min = 48.dp)) {
                        Text(if (signedIn) "Manage account and sync" else "Sign in")
                    }
                }
            }
        }
    }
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
    BudgifyScaffold(topBar = { PageBar("SMS import", close) }, snackbarHost = { SnackbarHost(notice) }) { inset ->
        LazyColumn(Modifier.fillMaxSize().padding(inset), state = listState, contentPadding = pagePadding,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Panel {
                    Heading(if (enabled) "Import enabled" else "Import off")
                    Detail("The first scan checks the last 90 days. Recognized payment alerts can be added automatically.")
                    Detail("SMS stays on this phone. Sync uploads structured transaction details.")
                    Button(scan, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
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
                                OutlinedButton(retry, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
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
                            Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(review.sender, style = MaterialTheme.typography.titleMedium)
                                    Detail(Instant.ofEpochMilli(review.receivedAt).atZone(ZoneId.systemDefault()).format(reviewFormat))
                                    Detail(review.reason ?: "Diagnosis pending")
                                }
                                TextButton({ inspect(review) }, Modifier.heightIn(min = 48.dp)) { Text("Review") }
                                TextButton({ dismiss(review.sourceId) }, Modifier.heightIn(min = 48.dp)) { Text("Dismiss") }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun CloudScreen(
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
    BudgifyScaffold(
        topBar = {
            PageBar(
                when {
                    welcome -> "Budgify"
                    locked -> "Ledger locked"
                    else -> "Sync"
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
                                signedIn -> "Cloud sync"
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
                    if (!signedIn && !useEmail && !usePassword && BuildConfig.GOOGLE_CLIENT.isNotEmpty()) {
                        val context = androidx.compose.ui.platform.LocalContext.current
                        val scope = rememberCoroutineScope()
                        var info by remember { mutableStateOf("") }
                        TextButton({
                            scope.launch {
                                runCatching { account.nativeSignIn(context) }.onFailure {
                                    info = "Device sign-in unavailable. Continue in your browser below."
                                }
                            }
                        }, enabled = !busy) { Text("Use a Google account on this phone") }
                        if (info.isNotEmpty()) Detail(info)
                    }
                    if (locked && account.guestAvailable) {
                        val scope = rememberCoroutineScope()
                        TextButton({ scope.launch { account.signOut(guest = true) } }, enabled = !busy) {
                            Text("Return to guest ledger")
                        }
                    }
                    AnimatedVisibility(!signedIn && (useEmail || usePassword)) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(email, onEmail, Modifier.fillMaxWidth(), enabled = !busy,
                                label = { Text("Account email") }, singleLine = true,
                                shape = RoundedCornerShape(16.dp), colors = glassFieldColors(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
                            if (usePassword) {
                                OutlinedTextField(
                                    value = password,
                                    onValueChange = onPassword,
                                    modifier = Modifier.fillMaxWidth(),
                                    enabled = !busy,
                                    label = { Text("Password") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(16.dp),
                                    colors = glassFieldColors(),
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
                    Button(
                        onClick = {
                            focus.clearFocus()
                            primaryAction()
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        enabled = !busy && (signedIn || (!useEmail && !usePassword) || canSubmitEmail)
                    ) {
                        Text(when {
                            signedIn -> "Sync now"
                            usePassword && createAccount -> "Create account"
                            usePassword -> "Sign in"
                            useEmail -> "Send sign-in link"
                            else -> "Continue with Google"
                        })
                    }
                    if (signedIn) {
                        TextButton(signOut, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !busy) { Text("Sign out") }
                    } else {
                        if (usePassword) {
                            TextButton(onToggleCreateAccount, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !busy) {
                                Text(if (createAccount) "Already have an account? Sign in" else "New here? Create account")
                            }
                        }
                        TextButton(onTogglePasswordMode, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !busy) {
                            Text(if (usePassword) "Use Google instead" else "Sign in with email & password")
                        }
                        TextButton(changeMethod, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !busy) {
                            Text(if (useEmail) "Use Google instead" else "Use an email link")
                        }
                        if (welcome) {
                            TextButton(onContinueGuest, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !busy) {
                                Text("Continue as guest (local only)", color = MaterialTheme.colorScheme.onSurfaceVariant)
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
    entry: Entry, busy: Boolean, error: String, close: () -> Unit, delete: () -> Unit,
    save: (Entry) -> Unit, isNew: Boolean = entry.paise == 0L
) {
    var name by rememberSaveable { mutableStateOf(entry.name) }
    var amount by rememberSaveable { mutableStateOf(if (entry.paise == 0L) "" else BigDecimal.valueOf(entry.paise, 2).toPlainString()) }
    var kind by rememberSaveable { mutableStateOf(entry.kind) }
    var category by rememberSaveable { mutableStateOf(entry.category) }
    var day by rememberSaveable { mutableStateOf(entry.day) }
    val today = LocalDate.now()
    val validDay = runCatching { LocalDate.parse(day) }.getOrNull()?.let {
        it.year in 1900..today.year && it <= today
    } == true
    val paise = parseAmount(amount)
    val invalidAmount = amount.isNotBlank() && paise == null
    val focus = LocalFocusManager.current
    BackHandler { if (!busy) close() }
    BudgifyScaffold(topBar = { PageBar(if (isNew) "Add transaction" else "Edit transaction", close, !busy) }) { inset ->
        LazyColumn(Modifier.fillMaxSize().padding(inset).consumeWindowInsets(inset).imePadding(), contentPadding = pagePadding,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Panel {
                    Text("Type", style = MaterialTheme.typography.titleMedium)
                    ChoiceChips(listOf("Expense", "Income", "Transfer"), kind, !busy) { kind = it }
                    OutlinedTextField(amount, { amount = it }, Modifier.fillMaxWidth(), enabled = !busy,
                        label = { Text("Amount (₹)") }, singleLine = true,
                        shape = RoundedCornerShape(16.dp), colors = glassFieldColors(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        isError = invalidAmount,
                        supportingText = if (invalidAmount) { { Text("Enter a positive amount with up to two decimal places.") } } else null)
                    OutlinedTextField(name, { name = it.take(80) }, Modifier.fillMaxWidth(), enabled = !busy,
                        shape = RoundedCornerShape(16.dp), colors = glassFieldColors(),
                        label = { Text("Description") }, singleLine = true)
                    OutlinedTextField(day, { day = it }, Modifier.fillMaxWidth(), enabled = !busy,
                        shape = RoundedCornerShape(16.dp), colors = glassFieldColors(),
                        label = { Text("Date") }, singleLine = true, isError = !validDay,
                        supportingText = { Text(if (validDay) "YYYY-MM-DD" else "Use YYYY-MM-DD, from 1900 through today.") })
                    AnimatedVisibility(kind == "Expense") {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Category", style = MaterialTheme.typography.titleMedium)
                            ChoiceChips(groups, category, !busy) { category = it }
                        }
                    }
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Feedback(error, error = true)
                    if (busy) Loading("Updating ledger…")
                    Button(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        enabled = !busy && name.isNotBlank() && paise != null && validDay && (kind != "Expense" || category in groups),
                        onClick = {
                            focus.clearFocus()
                            save(entry.copy(name = name.trim(), paise = requireNotNull(paise), day = day,
                                kind = kind, category = if (kind == "Expense") category else kind))
                        }
                    ) { Text("Save transaction") }
                    if (!isNew) {
                        TextButton(delete, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !busy) {
                            Text("Delete transaction", color = MaterialTheme.colorScheme.error)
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
    val scheme = MaterialTheme.colorScheme
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        options.forEach { option ->
            val isSelected = selected == option
            val chipTint = colors.getOrNull(groups.indexOf(option))
                ?: when (option) {
                    "Income" -> Color(0xFF7CE8BA)
                    "Transfer" -> scheme.secondary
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
                    containerColor = Color.White.copy(alpha = 0.05f),
                    selectedContainerColor = chipTint.copy(alpha = 0.22f),
                    selectedLabelColor = scheme.onBackground
                ),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = enabled,
                    selected = isSelected,
                    borderColor = Color.White.copy(alpha = 0.14f),
                    selectedBorderColor = chipTint.copy(alpha = 0.68f)
                )
            )
        }
    }
}

@Composable
private fun AccountDetails(account: Cloud, busy: Boolean) {
    val scope = rememberCoroutineScope()
    var address by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var saved by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf("") }
    LaunchedEffect(account) {
        runCatching { account.profile() }.onSuccess {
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
        if (BuildConfig.GOOGLE_CLIENT.isNotEmpty()) GmailReview(address)
        OutlinedTextField(name, { name = it.take(80); result = "" }, Modifier.fillMaxWidth(),
            enabled = !busy && !saving, singleLine = true, label = { Text("Display name") },
            shape = RoundedCornerShape(16.dp), colors = glassFieldColors())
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

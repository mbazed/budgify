package com.mbazed.budgify

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.math.BigDecimal
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

private val budgetMonthFormat = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)

@Composable
private fun statusColor(status: BudgetStatus): Color {
    val palette = LocalBudgifyPalette.current
    return when (status) {
        BudgetStatus.EXCEEDED -> palette.error
        BudgetStatus.APPROACHING -> palette.warning
        BudgetStatus.ON_TRACK -> palette.income
        BudgetStatus.UNSET -> palette.textSecondary
    }
}

@Composable
private fun statusLabel(progress: BudgetProgress): String = when (progress.status) {
    BudgetStatus.UNSET -> "No limit set"
    BudgetStatus.ON_TRACK -> "${money(progress.remainingPaise)} left"
    BudgetStatus.APPROACHING -> "${money(progress.remainingPaise)} left · Approaching"
    BudgetStatus.EXCEEDED -> "Over by ${money(-progress.remainingPaise)}"
}

/**
 * Compact Liquid Glass Dashboard entry card for Budgets & trends.
 */
@Composable
internal fun DashboardBudgetCard(
    plan: BudgetPlan,
    monthSpent: Long,
    categorySpent: Map<String, Long>,
    trend: SpendingTrend,
    onOpen: () -> Unit
) {
    val palette = LocalBudgifyPalette.current
    val reducedMotion = LocalReducedMotion.current
    val overall = remember(monthSpent, plan.overallPaise) { evaluateBudget(monthSpent, plan.overallPaise) }
    val budgetedCategories = remember(plan.categoryPaise, categorySpent) {
        expenseCategories.mapNotNull { cat ->
            val limit = plan.limitFor(cat)
            if (limit <= 0L) null else cat to evaluateBudget(categorySpent[cat] ?: 0L, limit)
        }.sortedByDescending { it.second.percentInt }
    }

    GlassPanel(
        modifier = Modifier
            .fillMaxWidth()
            .semantics {
                contentDescription = "Budgets and trends"
                role = Role.Button
            },
        material = GlassMaterial.Frosted,
        onClick = onOpen
    ) {
        Column(
            Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "Budgets & trends",
                    modifier = Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.textPrimary
                )
                if (trend.previousPaise > 0L) {
                    val deltaColor = when {
                        trend.deltaPaise > 0L -> palette.error
                        trend.deltaPaise < 0L -> palette.income
                        else -> palette.textSecondary
                    }
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = deltaColor.copy(alpha = if (palette.isLight) 0.14f else 0.18f),
                        border = BorderStroke(0.7.dp, deltaColor.copy(alpha = 0.34f))
                    ) {
                        Text(
                            trend.summaryLabel,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                            color = deltaColor,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold)
                        )
                    }
                }
                Text(
                    "›",
                    color = palette.textSecondary,
                    style = MaterialTheme.typography.titleLarge
                )
            }

            if (!plan.hasAnyBudget) {
                Text(
                    "Set monthly or category limits and explore 6-month spending trends.",
                    color = palette.textSecondary,
                    style = MaterialTheme.typography.bodySmall
                )
            } else {
                if (overall.status != BudgetStatus.UNSET) {
                    val tint = statusColor(overall.status)
                    val animFrac by animateFloatAsState(
                        targetValue = overall.fraction,
                        animationSpec = if (reducedMotion) snap() else tween(450, easing = FastOutSlowInEasing),
                        label = "DashOverallBudget"
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                "${money(overall.spentPaise)} of ${money(overall.limitPaise)}",
                                color = palette.textPrimary,
                                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum")
                            )
                            Text(
                                statusLabel(overall),
                                color = tint,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontFeatureSettings = "tnum"
                                )
                            )
                        }
                        BudgetLinearTrack(animFrac, tint)
                    }
                }
                if (budgetedCategories.isNotEmpty()) {
                    val topCats = budgetedCategories.take(3)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        topCats.forEach { (cat, prog) ->
                            val tint = statusColor(prog.status)
                            val catIndex = expenseCategories.indexOf(cat).coerceAtLeast(0)
                            val catColor = palette.categoryColors.getOrElse(catIndex) { palette.colorScheme.primary }
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CategoryGlyph(cat, catColor, size = 15.dp)
                                Text(
                                    cat,
                                    modifier = Modifier.weight(1f),
                                    color = palette.textPrimary,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "${money(prog.spentPaise)} / ${money(prog.limitPaise)}",
                                    color = palette.textSecondary,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum")
                                )
                                Text(
                                    "${prog.percentInt}%",
                                    modifier = Modifier.widthIn(min = 38.dp),
                                    color = tint,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        fontFeatureSettings = "tnum"
                                    ),
                                    textAlign = TextAlign.End
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BudgetLinearTrack(fraction: Float, fillColor: Color, modifier: Modifier = Modifier) {
    val palette = LocalBudgifyPalette.current
    Box(
        modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(CircleShape)
            .background(if (palette.isLight) Color.Black.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.12f))
    ) {
        Box(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .clip(CircleShape)
                .background(fillColor)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BudgetsAndTrendsScreen(
    month: YearMonth,
    allEntries: List<Entry>,
    plan: BudgetPlan,
    onPlanChanged: (BudgetPlan) -> Unit,
    close: () -> Unit
) {
    val context = LocalContext.current
    val palette = LocalBudgifyPalette.current
    val reducedMotion = LocalReducedMotion.current
    val listState = rememberLazyListState()
    val scrolled by remember {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0 }
    }

    val monthPrefix = month.toString()
    val monthExpenses = remember(allEntries, monthPrefix) {
        allEntries.filter { it.kind == "Expense" && it.day.startsWith(monthPrefix) }
    }
    val monthSpent = remember(monthExpenses) { monthExpenses.sumOf { it.paise } }
    val spentByCategory = remember(monthExpenses) {
        monthExpenses.groupingBy { it.category }.fold(0L) { acc, e -> acc + e.paise }
    }
    val overall = remember(monthSpent, plan.overallPaise) { evaluateBudget(monthSpent, plan.overallPaise) }
    val trend = remember(allEntries, month) { computeMonthlyTrend(allEntries, month, months = 6) }
    val recurring = remember(allEntries, month) { detectRecurringExpenses(allEntries, month) }

    var editingTarget by remember { mutableStateOf<String?>(null) } // "" = overall, category name = category
    var selectedTrendIndex by remember(month) { mutableIntStateOf(trend.points.lastIndex.coerceAtLeast(0)) }

    BackHandler(onBack = close)

    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        topBar = {
            val fade by animateFloatAsState(
                targetValue = if (scrolled) 1f else 0f,
                animationSpec = if (reducedMotion) snap() else tween(220),
                label = "BudgetHeaderFade"
            )
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            0f to palette.backdropBase.copy(alpha = 0.99f * fade),
                            0.66f to palette.backdropBase.copy(alpha = 0.98f * fade),
                            0.86f to palette.backdropBase.copy(alpha = 0.52f * fade),
                            1f to Color.Transparent
                        )
                    )
            ) {
                TopAppBar(
                    title = {
                        Text(
                            "Budgets & trends",
                            Modifier.semantics { heading() },
                            style = MaterialTheme.typography.headlineSmall
                        )
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = close,
                            modifier = Modifier.semantics { contentDescription = "Back" }
                        ) {
                            Text("←", style = MaterialTheme.typography.titleLarge)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
                )
            }
        }
    ) { inset ->
        LazyColumn(
            Modifier.fillMaxSize(),
            state = listState,
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = inset.calculateTopPadding() + 8.dp,
                bottom = inset.calculateBottomPadding() + 28.dp
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. Overall Monthly Budget Hero Card (Plan)
            item(key = "overall_budget") {
                MonthlyBudgetHeroCard(
                    month = month,
                    progress = overall,
                    onEdit = { editingTarget = "" }
                )
            }

            // 2. 6-Month Spending Trends Card (Track)
            item(key = "spending_trends") {
                SpendingTrendsCard(
                    trend = trend,
                    selectedIndex = selectedTrendIndex.coerceIn(0, trend.points.lastIndex.coerceAtLeast(0)),
                    onSelectIndex = { selectedTrendIndex = it }
                )
            }

            // 3. Category Budgets Card
            item(key = "category_budgets") {
                CategoryBudgetsCard(
                    plan = plan,
                    spentByCategory = spentByCategory,
                    onEditCategory = { cat -> editingTarget = cat }
                )
            }

            // 4. Recurring Bills & Subscriptions Card
            item(key = "recurring_expenses") {
                RecurringExpensesCard(recurring = recurring)
            }
        }
    }

    val target = editingTarget
    if (target != null) {
        val currentLimit = if (target.isEmpty()) plan.overallPaise else plan.limitFor(target)
        val title = if (target.isEmpty()) "Monthly budget" else "$target budget"
        BudgetLimitSheet(
            title = title,
            currentPaise = currentLimit,
            onDismiss = { editingTarget = null },
            onSave = { newPaise ->
                if (target.isEmpty()) BudgetMemory.saveOverall(context, newPaise)
                else BudgetMemory.saveCategory(context, target, newPaise)
                onPlanChanged(BudgetMemory.load(context))
                editingTarget = null
            }
        )
    }
}

@Composable
private fun MonthlyBudgetHeroCard(
    month: YearMonth,
    progress: BudgetProgress,
    onEdit: () -> Unit
) {
    val reducedMotion = LocalReducedMotion.current
    val animSweep by animateFloatAsState(
        targetValue = if (progress.status == BudgetStatus.UNSET) 0f else progress.fraction * 360f,
        animationSpec = if (reducedMotion) snap() else tween(550, easing = FastOutSlowInEasing),
        label = "BudgetRingSweep"
    )
    val ringTint = when (progress.status) {
        BudgetStatus.EXCEEDED -> Color(0xFFFF8A9B)
        BudgetStatus.APPROACHING -> Color(0xFFFFD479)
        else -> Color.White
    }

    HeroGlassCard(HeroPalette.Cobalt, Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        month.format(budgetMonthFormat),
                        color = Color.White.copy(alpha = 0.80f),
                        style = MaterialTheme.typography.labelLarge
                    )
                    Text(
                        if (progress.status == BudgetStatus.UNSET) "Monthly budget" else money(progress.limitPaise),
                        color = Color.White,
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum"
                        )
                    )
                    Text(
                        if (progress.status == BudgetStatus.UNSET) {
                            "${money(progress.spentPaise)} spent so far"
                        } else {
                            "${money(progress.spentPaise)} spent · ${statusLabel(progress)}"
                        },
                        color = Color.White.copy(alpha = 0.88f),
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum")
                    )
                }

                Box(Modifier.size(86.dp), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxSize()) {
                        val stroke = 8.dp.toPx()
                        val pad = stroke / 2f
                        val arcSize = Size(size.width - stroke, size.height - stroke)
                        drawArc(
                            color = Color.White.copy(alpha = 0.22f),
                            startAngle = 0f,
                            sweepAngle = 360f,
                            useCenter = false,
                            topLeft = Offset(pad, pad),
                            size = arcSize,
                            style = Stroke(width = stroke, cap = StrokeCap.Round)
                        )
                        if (animSweep > 0.5f) {
                            drawArc(
                                color = ringTint,
                                startAngle = -90f,
                                sweepAngle = animSweep,
                                useCenter = false,
                                topLeft = Offset(pad, pad),
                                size = arcSize,
                                style = Stroke(width = stroke, cap = StrokeCap.Round)
                            )
                        }
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            if (progress.status == BudgetStatus.UNSET) "—" else "${progress.percentInt}%",
                            color = Color.White,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum"
                            )
                        )
                        Text(
                            if (progress.status == BudgetStatus.UNSET) "unset" else "used",
                            color = Color.White.copy(alpha = 0.78f),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }

            Surface(
                onClick = onEdit,
                shape = RoundedCornerShape(14.dp),
                color = Color.White.copy(alpha = 0.18f),
                border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.34f)),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) {
                Box(Modifier.fillMaxWidth().padding(vertical = 11.dp), contentAlignment = Alignment.Center) {
                    Text(
                        if (progress.status == BudgetStatus.UNSET) "Set monthly limit" else "Edit monthly limit",
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                    )
                }
            }
        }
    }
}

@Composable
private fun SpendingTrendsCard(
    trend: SpendingTrend,
    selectedIndex: Int,
    onSelectIndex: (Int) -> Unit
) {
    val palette = LocalBudgifyPalette.current
    val reducedMotion = LocalReducedMotion.current
    val maxSpent = remember(trend.points) { trend.points.maxOfOrNull { it.spentPaise }?.coerceAtLeast(1L) ?: 1L }
    val selected = trend.points.getOrNull(selectedIndex) ?: trend.points.last()

    GlassPanel(Modifier.fillMaxWidth(), material = GlassMaterial.Frosted) {
        Column(
            Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "Spending trends",
                        modifier = Modifier.semantics { heading() },
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.textPrimary
                    )
                    Text(
                        "${selected.month.format(budgetMonthFormat)} · ${money(selected.spentPaise)}",
                        color = palette.textSecondary,
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum")
                    )
                }
                val badgeColor = when {
                    trend.previousPaise <= 0L -> palette.textSecondary
                    trend.deltaPaise > 0L -> palette.error
                    trend.deltaPaise < 0L -> palette.income
                    else -> palette.textSecondary
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = badgeColor.copy(alpha = if (palette.isLight) 0.12f else 0.18f),
                    border = BorderStroke(0.7.dp, badgeColor.copy(alpha = 0.30f))
                ) {
                    Text(
                        trend.summaryLabel,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        color = badgeColor,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold)
                    )
                }
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .height(140.dp)
                    .padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                trend.points.forEachIndexed { idx, point ->
                    val isSelected = idx == selectedIndex
                    val targetRatio = if (point.spentPaise <= 0L) 0.06f
                    else (point.spentPaise.toFloat() / maxSpent.toFloat()).coerceIn(0.10f, 1f)
                    val animRatio by animateFloatAsState(
                        targetValue = targetRatio,
                        animationSpec = if (reducedMotion) snap() else tween(420, easing = FastOutSlowInEasing),
                        label = "TrendBar:$idx"
                    )
                    val barFill = when {
                        isSelected -> Brush.verticalGradient(
                            0f to palette.heroPrimary.topLeft,
                            1f to palette.heroPrimary.mid
                        )
                        palette.isLight -> Brush.verticalGradient(
                            0f to palette.colorScheme.primary.copy(alpha = 0.28f),
                            1f to palette.colorScheme.primary.copy(alpha = 0.16f)
                        )
                        else -> Brush.verticalGradient(
                            0f to Color.White.copy(alpha = 0.26f),
                            1f to Color.White.copy(alpha = 0.12f)
                        )
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(role = Role.Button) { onSelectIndex(idx) }
                            .semantics {
                                contentDescription = "${point.label}: ${money(point.spentPaise)}"
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Bottom
                    ) {
                        Box(
                            Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp),
                            contentAlignment = Alignment.BottomCenter
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .fillMaxHeight(animRatio)
                                    .clip(RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp, bottomStart = 4.dp, bottomEnd = 4.dp))
                                    .background(barFill)
                                    .then(
                                        if (isSelected) Modifier.border(
                                            0.8.dp,
                                            Color.White.copy(alpha = 0.42f),
                                            RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp, bottomStart = 4.dp, bottomEnd = 4.dp)
                                        ) else Modifier
                                    )
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            point.label,
                            color = if (isSelected) palette.textPrimary else palette.textSecondary,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            ),
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryBudgetsCard(
    plan: BudgetPlan,
    spentByCategory: Map<String, Long>,
    onEditCategory: (String) -> Unit
) {
    val palette = LocalBudgifyPalette.current
    val reducedMotion = LocalReducedMotion.current

    GlassPanel(Modifier.fillMaxWidth(), material = GlassMaterial.Frosted) {
        Column(
            Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                "Category budgets",
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
                color = palette.textPrimary
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                expenseCategories.forEachIndexed { index, category ->
                    val spent = spentByCategory[category] ?: 0L
                    val limit = plan.limitFor(category)
                    val progress = evaluateBudget(spent, limit)
                    val catColor = palette.categoryColors.getOrElse(index) { palette.colorScheme.primary }
                    val tint = statusColor(progress.status)
                    val animFrac by animateFloatAsState(
                        targetValue = progress.fraction,
                        animationSpec = if (reducedMotion) snap() else tween(420, easing = FastOutSlowInEasing),
                        label = "CatBudget:$category"
                    )

                    Surface(
                        onClick = { onEditCategory(category) },
                        shape = RoundedCornerShape(14.dp),
                        color = Color.Transparent,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    Modifier
                                        .size(32.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(catColor.copy(alpha = if (palette.isLight) 0.14f else 0.18f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CategoryGlyph(category, catColor, size = 16.dp)
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        category,
                                        color = palette.textPrimary,
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                    Text(
                                        if (progress.status == BudgetStatus.UNSET) {
                                            if (spent > 0L) "${money(spent)} spent · Tap to set limit" else "Tap to set limit"
                                        } else {
                                            "${money(spent)} of ${money(limit)}"
                                        },
                                        color = palette.textSecondary,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum")
                                    )
                                }
                                if (progress.status != BudgetStatus.UNSET) {
                                    Text(
                                        "${progress.percentInt}%",
                                        color = tint,
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontWeight = FontWeight.SemiBold,
                                            fontFeatureSettings = "tnum"
                                        )
                                    )
                                } else {
                                    Text(
                                        "Set",
                                        color = palette.colorScheme.primary,
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }
                            }
                            if (progress.status != BudgetStatus.UNSET) {
                                BudgetLinearTrack(animFrac, tint)
                            }
                        }
                    }
                    if (index < expenseCategories.lastIndex) {
                        HorizontalDivider(
                            Modifier.padding(start = 50.dp, end = 6.dp),
                            thickness = 0.7.dp,
                            color = palette.divider
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RecurringExpensesCard(recurring: List<RecurringExpense>) {
    val palette = LocalBudgifyPalette.current
    val totalRecurring = remember(recurring) { recurring.sumOf { it.typicalPaise } }

    GlassPanel(Modifier.fillMaxWidth(), material = GlassMaterial.Frosted) {
        Column(
            Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    "Recurring bills",
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.textPrimary
                )
                if (recurring.isNotEmpty()) {
                    Text(
                        "~${money(totalRecurring)}/mo",
                        color = palette.textSecondary,
                        style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum")
                    )
                }
            }

            if (recurring.isEmpty()) {
                Text(
                    "Repeating monthly subscriptions and bills appear here automatically once detected across two or more months.",
                    color = palette.textSecondary,
                    style = MaterialTheme.typography.bodySmall
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    recurring.forEachIndexed { index, item ->
                        val catIdx = expenseCategories.indexOf(item.category).coerceAtLeast(0)
                        val catColor = palette.categoryColors.getOrElse(catIdx) { palette.colorScheme.primary }
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                Modifier
                                    .size(32.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(catColor.copy(alpha = if (palette.isLight) 0.14f else 0.18f)),
                                contentAlignment = Alignment.Center
                            ) {
                                CategoryGlyph(item.category, catColor, size = 16.dp)
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    item.displayName,
                                    color = palette.textPrimary,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "${item.category} · Seen in ${item.monthCount} months",
                                    color = palette.textSecondary,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            Text(
                                money(item.typicalPaise),
                                color = palette.textPrimary,
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontFeatureSettings = "tnum"
                                )
                            )
                        }
                        if (index < recurring.lastIndex) {
                            HorizontalDivider(
                                Modifier.padding(start = 44.dp),
                                thickness = 0.7.dp,
                                color = palette.divider
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BudgetLimitSheet(
    title: String,
    currentPaise: Long,
    onDismiss: () -> Unit,
    onSave: (Long) -> Unit
) {
    val palette = LocalBudgifyPalette.current
    val focus = LocalFocusManager.current
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var input by remember(title, currentPaise) {
        mutableStateOf(
            if (currentPaise > 0L) BigDecimal.valueOf(currentPaise, 2).stripTrailingZeros().toPlainString()
            else ""
        )
    }
    val parsed = parseAmount(input)
    val invalid = input.isNotBlank() && parsed == null

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        modifier = Modifier.statusBarsPadding(),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = palette.colorScheme.surface,
        contentColor = palette.textPrimary,
        scrimColor = Color.Black.copy(alpha = 0.44f),
        dragHandle = { BottomSheetDefaults.DragHandle(color = palette.textMuted.copy(alpha = 0.45f)) }
    ) {
        ModalDiffusion()
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(title, style = MaterialTheme.typography.headlineSmall, color = palette.textPrimary)
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.semantics { contentDescription = "Close" }
                ) {
                    CloseGlyph(palette.textSecondary, size = 18.dp)
                }
            }
            Text(
                "Set a monthly spending limit in INR. Budgify alerts you when spending reaches 80% or exceeds your cap.",
                color = palette.textSecondary,
                style = MaterialTheme.typography.bodyMedium
            )
            InsetField(
                value = input,
                onValueChange = { input = it.take(12) },
                label = "Monthly limit (₹)",
                placeholder = { Text("e.g. 25000") },
                isError = invalid,
                supportingText = if (invalid) {
                    { Text("Enter a positive amount in rupees.") }
                } else null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = {
                    focus.clearFocus()
                    if (parsed != null) onSave(parsed)
                })
            )
            LiquidActionPill(
                onClick = {
                    focus.clearFocus()
                    if (parsed != null) onSave(parsed)
                },
                enabled = parsed != null,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Save limit", fontWeight = FontWeight.SemiBold)
            }
            if (currentPaise > 0L) {
                GlassSecondaryPill(
                    onClick = {
                        focus.clearFocus()
                        onSave(0L)
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Remove limit", color = palette.error)
                }
            }
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) {
                Text("Cancel")
            }
        }
    }
}

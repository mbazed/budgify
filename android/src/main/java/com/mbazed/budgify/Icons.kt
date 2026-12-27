package com.mbazed.budgify

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
internal fun BudgifyLogoMark(
    size: Dp = 32.dp,
    modifier: Modifier = Modifier
) {
    val palette = LocalBudgifyPalette.current
    val shape = RoundedCornerShape(size * 0.28f)
    val glyphColor = if (palette.isLight) palette.textPrimary else Color.White
    val containerFill = Brush.linearGradient(
        listOf(
            if (palette.isLight) Color.White.copy(alpha = 0.72f) else Color.White.copy(alpha = 0.16f),
            if (palette.isLight) Color.White.copy(alpha = 0.42f) else Color.White.copy(alpha = 0.06f)
        )
    )
    val rimBorder = Brush.linearGradient(
        listOf(
            palette.glassBorderTop.copy(alpha = if (palette.isLight) 0.90f else 0.52f),
            palette.glassBorderBottom.copy(alpha = if (palette.isLight) 0.16f else 0.14f)
        )
    )
    Box(
        modifier
            .size(size)
            .clip(shape)
            .background(containerFill)
            .border(0.85.dp, rimBorder, shape),
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.size(size).clearAndSetSemantics {}) {
            val sx = this.size.width / 108f
            val sy = this.size.height / 108f
            val bPath = Path().apply {
                fillType = PathFillType.EvenOdd
                moveTo(32f * sx, 22f * sy)
                lineTo(44f * sx, 22f * sy)
                lineTo(44f * sx, 45f * sy)
                arcTo(
                    rect = androidx.compose.ui.geometry.Rect(32f * sx, 43f * sy, 76f * sx, 87f * sy),
                    startAngleDegrees = -90f,
                    sweepAngleDegrees = 270f,
                    forceMoveTo = false
                )
                close()
                addOval(androidx.compose.ui.geometry.Rect(44f * sx, 55f * sy, 64f * sx, 75f * sy))
            }
            val leafPath = Path().apply {
                moveTo(52f * sx, 37f * sy)
                quadraticTo(53f * sx, 17f * sy, 77f * sx, 22f * sy)
                quadraticTo(75f * sx, 41f * sy, 52f * sx, 37f * sy)
                close()
            }
            drawPath(bPath, glyphColor)
            drawPath(leafPath, glyphColor.copy(alpha = 0.86f))
        }
    }
}

@Composable
internal fun ShieldLockGlyph(tint: Color, modifier: Modifier = Modifier, size: Dp = 16.dp) {
    Canvas(modifier.size(size).clearAndSetSemantics {}) {
        val u = this.size.minDimension / 24f
        val s = Stroke(width = u * 1.85f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val shield = Path().apply {
            moveTo(12f * u, 3.2f * u)
            lineTo(19f * u, 6.2f * u)
            lineTo(19f * u, 11.8f * u)
            quadraticTo(19f * u, 17.5f * u, 12f * u, 20.8f * u)
            quadraticTo(5f * u, 17.5f * u, 5f * u, 11.8f * u)
            lineTo(5f * u, 6.2f * u)
            close()
        }
        drawPath(shield, tint, style = s)
        drawLine(tint, Offset(9.2f * u, 12.1f * u), Offset(11.2f * u, 14.1f * u), s.width, StrokeCap.Round)
        drawLine(tint, Offset(11.2f * u, 14.1f * u), Offset(15.2f * u, 9.8f * u), s.width, StrokeCap.Round)
    }
}

@Composable
internal fun KeyPasswordGlyph(tint: Color, modifier: Modifier = Modifier, size: Dp = 17.dp) {
    Canvas(modifier.size(size).clearAndSetSemantics {}) {
        val u = this.size.minDimension / 24f
        val s = Stroke(width = u * 1.85f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color = tint,
            topLeft = Offset(5.5f * u, 10.5f * u),
            size = Size(13f * u, 9.5f * u),
            cornerRadius = CornerRadius(2.4f * u, 2.4f * u),
            style = s
        )
        val shackle = Path().apply {
            moveTo(8.5f * u, 10.5f * u)
            lineTo(8.5f * u, 7.8f * u)
            quadraticTo(8.5f * u, 4.2f * u, 12f * u, 4.2f * u)
            quadraticTo(15.5f * u, 4.2f * u, 15.5f * u, 7.8f * u)
            lineTo(15.5f * u, 10.5f * u)
        }
        drawPath(shackle, tint, style = s)
        drawCircle(tint, radius = 1.2f * u, center = Offset(12f * u, 15.2f * u))
    }
}

@Composable
internal fun MagicLinkGlyph(tint: Color, modifier: Modifier = Modifier, size: Dp = 17.dp) {
    Canvas(modifier.size(size).clearAndSetSemantics {}) {
        val u = this.size.minDimension / 24f
        val s = Stroke(width = u * 1.85f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val left = Path().apply {
            moveTo(10f * u, 14f * u)
            lineTo(7.8f * u, 16.2f * u)
            cubicTo(6.3f * u, 17.7f * u, 3.8f * u, 15.2f * u, 5.3f * u, 13.7f * u)
            lineTo(8.4f * u, 10.6f * u)
            cubicTo(9.9f * u, 9.1f * u, 12.4f * u, 11.6f * u, 10.9f * u, 13.1f * u)
        }
        val right = Path().apply {
            moveTo(14f * u, 10f * u)
            lineTo(16.2f * u, 7.8f * u)
            cubicTo(17.7f * u, 6.3f * u, 20.2f * u, 8.8f * u, 18.7f * u, 10.3f * u)
            lineTo(15.6f * u, 13.4f * u)
            cubicTo(14.1f * u, 14.9f * u, 11.6f * u, 12.4f * u, 13.1f * u, 10.9f * u)
        }
        drawPath(left, tint, style = s)
        drawPath(right, tint, style = s)
    }
}

@Composable
internal fun GuestUserGlyph(tint: Color, modifier: Modifier = Modifier, size: Dp = 17.dp) {
    Canvas(modifier.size(size).clearAndSetSemantics {}) {
        val u = this.size.minDimension / 24f
        val s = Stroke(width = u * 1.85f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawCircle(tint, radius = 3.8f * u, center = Offset(12f * u, 8f * u), style = s)
        val shoulders = Path().apply {
            moveTo(5.2f * u, 19.6f * u)
            quadraticTo(6.2f * u, 14.4f * u, 12f * u, 14.4f * u)
            quadraticTo(17.8f * u, 14.4f * u, 18.8f * u, 19.6f * u)
        }
        drawPath(shoulders, tint, style = s)
    }
}

@Composable
internal fun PaletteGlyph(tint: Color, modifier: Modifier = Modifier, size: Dp = 18.dp) {
    Canvas(modifier.size(size).clearAndSetSemantics {}) {
        val u = this.size.minDimension / 24f
        val s = Stroke(width = u * 1.85f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val outer = Path().apply {
            moveTo(12f * u, 3.8f * u)
            cubicTo(16.6f * u, 3.8f * u, 20.4f * u, 7.2f * u, 20.4f * u, 11.6f * u)
            cubicTo(20.4f * u, 14.2f * u, 18.4f * u, 15.8f * u, 16.1f * u, 15.8f * u)
            lineTo(14.2f * u, 15.8f * u)
            cubicTo(13.2f * u, 15.8f * u, 12.6f * u, 16.6f * u, 12.8f * u, 17.5f * u)
            cubicTo(13.1f * u, 19f * u, 12f * u, 20.2f * u, 10.6f * u, 20.2f * u)
            cubicTo(6.3f * u, 20.2f * u, 3.6f * u, 16.5f * u, 3.6f * u, 12f * u)
            cubicTo(3.6f * u, 7.3f * u, 7.3f * u, 3.8f * u, 12f * u, 3.8f * u)
            close()
        }
        drawPath(outer, tint, style = s)
        drawCircle(tint, radius = 1.25f * u, center = Offset(8.6f * u, 10.8f * u))
        drawCircle(tint, radius = 1.25f * u, center = Offset(11.6f * u, 7.8f * u))
        drawCircle(tint, radius = 1.25f * u, center = Offset(15.2f * u, 9.4f * u))
        drawCircle(tint, radius = 1.25f * u, center = Offset(8.6f * u, 14.8f * u))
    }
}

@Composable
internal fun CheckCircleGlyph(tint: Color, modifier: Modifier = Modifier, size: Dp = 18.dp) {
    Canvas(modifier.size(size).clearAndSetSemantics {}) {
        val u = this.size.minDimension / 24f
        val s = Stroke(width = u * 2.1f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawLine(tint, Offset(5.5f * u, 12.5f * u), Offset(10f * u, 17f * u), s.width, StrokeCap.Round)
        drawLine(tint, Offset(10f * u, 17f * u), Offset(18.5f * u, 7.5f * u), s.width, StrokeCap.Round)
    }
}

@Composable
internal fun SearchGlyph(tint: Color, modifier: Modifier = Modifier, size: Dp = 17.dp) {
    Canvas(modifier.size(size).clearAndSetSemantics {}) {
        val u = this.size.minDimension / 24f
        val s = Stroke(width = u * 1.85f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawCircle(tint, radius = 6.2f * u, center = Offset(10.8f * u, 10.8f * u), style = s)
        drawLine(tint, Offset(15.6f * u, 15.6f * u), Offset(19.8f * u, 19.8f * u), s.width, StrokeCap.Round)
    }
}

@Composable
internal fun CloseGlyph(tint: Color, modifier: Modifier = Modifier, size: Dp = 14.dp) {
    Canvas(modifier.size(size).clearAndSetSemantics {}) {
        val u = this.size.minDimension / 24f
        val s = Stroke(width = u * 2.0f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawLine(tint, Offset(6.5f * u, 6.5f * u), Offset(17.5f * u, 17.5f * u), s.width, StrokeCap.Round)
        drawLine(tint, Offset(17.5f * u, 6.5f * u), Offset(6.5f * u, 17.5f * u), s.width, StrokeCap.Round)
    }
}

@Composable
internal fun SyncGlyph(tint: Color, modifier: Modifier = Modifier, size: Dp = 17.dp) {
    Canvas(modifier.size(size).clearAndSetSemantics {}) {
        val u = this.size.minDimension / 24f
        val s = Stroke(width = u * 1.85f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val top = Path().apply {
            moveTo(19f * u, 10f * u)
            cubicTo(17.8f * u, 6.4f * u, 14.5f * u, 4.2f * u, 10.8f * u, 4.6f * u)
            cubicTo(7.4f * u, 5f * u, 4.8f * u, 7.6f * u, 4.4f * u, 11f * u)
        }
        val bot = Path().apply {
            moveTo(5f * u, 14f * u)
            cubicTo(6.2f * u, 17.6f * u, 9.5f * u, 19.8f * u, 13.2f * u, 19.4f * u)
            cubicTo(16.6f * u, 19f * u, 19.2f * u, 16.4f * u, 19.6f * u, 13f * u)
        }
        drawPath(top, tint, style = s)
        drawPath(bot, tint, style = s)
        drawLine(tint, Offset(16.2f * u, 9.8f * u), Offset(19.2f * u, 10.4f * u), s.width, StrokeCap.Round)
        drawLine(tint, Offset(19.2f * u, 10.4f * u), Offset(19.8f * u, 7.2f * u), s.width, StrokeCap.Round)
        drawLine(tint, Offset(7.8f * u, 14.2f * u), Offset(4.8f * u, 13.6f * u), s.width, StrokeCap.Round)
        drawLine(tint, Offset(4.8f * u, 13.6f * u), Offset(4.2f * u, 16.8f * u), s.width, StrokeCap.Round)
    }
}

@Composable
internal fun CalendarGlyph(tint: Color, modifier: Modifier = Modifier, size: Dp = 17.dp) {
    Canvas(modifier.size(size).clearAndSetSemantics {}) {
        val u = this.size.minDimension / 24f
        val s = Stroke(width = u * 1.85f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color = tint,
            topLeft = Offset(4f * u, 5.8f * u),
            size = Size(16f * u, 14.2f * u),
            cornerRadius = CornerRadius(2.6f * u, 2.6f * u),
            style = s
        )
        drawLine(tint, Offset(4.4f * u, 10.2f * u), Offset(19.6f * u, 10.2f * u), s.width * 0.9f, StrokeCap.Round)
        drawLine(tint, Offset(8.5f * u, 3.6f * u), Offset(8.5f * u, 7.2f * u), s.width, StrokeCap.Round)
        drawLine(tint, Offset(15.5f * u, 3.6f * u), Offset(15.5f * u, 7.2f * u), s.width, StrokeCap.Round)
    }
}

@Composable
internal fun LogoutGlyph(tint: Color, modifier: Modifier = Modifier, size: Dp = 17.dp) {
    Canvas(modifier.size(size).clearAndSetSemantics {}) {
        val u = this.size.minDimension / 24f
        val s = Stroke(width = u * 1.85f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val door = Path().apply {
            moveTo(10.5f * u, 4.5f * u)
            lineTo(6.2f * u, 4.5f * u)
            quadraticTo(4.5f * u, 4.5f * u, 4.5f * u, 6.2f * u)
            lineTo(4.5f * u, 17.8f * u)
            quadraticTo(4.5f * u, 19.5f * u, 6.2f * u, 19.5f * u)
            lineTo(10.5f * u, 19.5f * u)
        }
        drawPath(door, tint, style = s)
        drawLine(tint, Offset(10f * u, 12f * u), Offset(19.2f * u, 12f * u), s.width, StrokeCap.Round)
        drawLine(tint, Offset(16f * u, 8.6f * u), Offset(19.4f * u, 12f * u), s.width, StrokeCap.Round)
        drawLine(tint, Offset(16f * u, 15.4f * u), Offset(19.4f * u, 12f * u), s.width, StrokeCap.Round)
    }
}

@Composable
internal fun CategoryGlyph(
    category: String,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp
) {
    Canvas(modifier.size(size).clearAndSetSemantics {}) {
        val u = this.size.minDimension / 24f
        val stroke = Stroke(width = u * 1.85f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (category) {
            "Food" -> drawCafeCup(u, tint, stroke)
            "Travel" -> drawCabCar(u, tint, stroke)
            "Shopping" -> drawShoppingBag(u, tint, stroke)
            "Bills" -> drawLightningBolt(u, tint, stroke)
            "Entertainment" -> drawCinemaTicket(u, tint, stroke)
            "Health" -> drawHealthShield(u, tint, stroke)
            "Income" -> drawIncomingArrow(u, tint, stroke)
            "Transfer" -> drawTransferArrows(u, tint, stroke)
            else -> drawSparkTag(u, tint, stroke)
        }
    }
}

@Composable
internal fun TransactionAvatar(entry: Entry, categoryAccent: Color, modifier: Modifier = Modifier) {
    val palette = LocalBudgifyPalette.current
    val brand = if (entry.kind == "Expense") detectMerchantBrand(entry.name) else MerchantBrand.GENERIC
    val bank = detectBankBrand(entry.name)
    val tint = when {
        entry.kind == "Income" -> palette.income
        entry.kind == "Transfer" -> palette.transfer
        brand == MerchantBrand.FOOD_DELIVERY -> if (palette.isLight) Color(0xFFD14B28) else Color(0xFFFF8B6A)
        brand == MerchantBrand.CAFE_TEA -> if (palette.isLight) Color(0xFFB5602B) else Color(0xFFF4A97B)
        brand == MerchantBrand.GROCERY -> if (palette.isLight) Color(0xFF168A55) else Color(0xFF8BE2B0)
        brand == MerchantBrand.CAB_RIDE -> if (palette.isLight) Color(0xFF0A7EC2) else Color(0xFF7FD8F7)
        brand == MerchantBrand.RAIL_TRANSIT -> if (palette.isLight) Color(0xFF0E6BB5) else Color(0xFF70C4FF)
        brand == MerchantBrand.FLIGHT_TRAVEL -> if (palette.isLight) Color(0xFF2563EB) else Color(0xFF82B7FF)
        brand == MerchantBrand.FUEL -> if (palette.isLight) Color(0xFFB45309) else Color(0xFFFFBE6B)
        brand == MerchantBrand.ECOMMERCE -> if (palette.isLight) Color(0xFFB07210) else Color(0xFFF5C76B)
        brand == MerchantBrand.RETAIL_STORE -> if (palette.isLight) Color(0xFFB35D28) else Color(0xFFF2B385)
        brand == MerchantBrand.CINEMA_EVENT -> if (palette.isLight) Color(0xFF8F34B8) else Color(0xFFDF9CF7)
        brand == MerchantBrand.DIGITAL_APP -> if (palette.isLight) Color(0xFF3B5BDB) else Color(0xFF93B8FF)
        brand == MerchantBrand.CARD_BILL -> if (palette.isLight) Color(0xFF4353C4) else Color(0xFFB8C4FF)
        brand == MerchantBrand.HEALTH_CLINIC -> if (palette.isLight) Color(0xFF0F766E) else Color(0xFF86E3CE)
        bank != null -> Color(bank.colorHex)
        else -> categoryAccent
    }
    val badgeShape = CircleShape
    Box(
        modifier
            .size(42.dp)
            .clip(badgeShape)
            .background(
                Brush.linearGradient(
                    listOf(
                        tint.copy(alpha = if (palette.isLight) 0.16f else 0.22f),
                        tint.copy(alpha = if (palette.isLight) 0.08f else 0.08f)
                    )
                )
            )
            .border(
                0.8.dp,
                Brush.linearGradient(
                    listOf(
                        palette.glassBorderTop,
                        tint.copy(alpha = 0.26f)
                    )
                ),
                badgeShape
            ),
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.size(21.dp).clearAndSetSemantics {}) {
            val u = this.size.minDimension / 24f
            val stroke = Stroke(width = u * 1.85f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            when {
                entry.kind == "Income" -> drawIncomingArrow(u, tint, stroke)
                entry.kind == "Transfer" -> drawTransferArrows(u, tint, stroke)
                brand == MerchantBrand.FOOD_DELIVERY -> drawClocheDome(u, tint, stroke)
                brand == MerchantBrand.CAFE_TEA -> drawCafeCup(u, tint, stroke)
                brand == MerchantBrand.GROCERY -> drawGroceryBasket(u, tint, stroke)
                brand == MerchantBrand.CAB_RIDE -> drawCabCar(u, tint, stroke)
                brand == MerchantBrand.RAIL_TRANSIT -> drawRailTrain(u, tint, stroke)
                brand == MerchantBrand.FLIGHT_TRAVEL -> drawAirplane(u, tint, stroke)
                brand == MerchantBrand.FUEL -> drawFuelPump(u, tint, stroke)
                brand == MerchantBrand.ECOMMERCE -> drawParcelBox(u, tint, stroke)
                brand == MerchantBrand.RETAIL_STORE -> drawShoppingBag(u, tint, stroke)
                brand == MerchantBrand.CINEMA_EVENT -> drawCinemaTicket(u, tint, stroke)
                brand == MerchantBrand.DIGITAL_APP -> drawPlayPrism(u, tint, stroke)
                brand == MerchantBrand.CARD_BILL -> drawChipCard(u, tint, stroke)
                brand == MerchantBrand.UTILITY_TELECOM -> drawLightningBolt(u, tint, stroke)
                brand == MerchantBrand.HEALTH_CLINIC -> drawHealthShield(u, tint, stroke)
                bank != null -> drawBankColumns(u, tint, stroke)
                else -> when (entry.category) {
                    "Food" -> drawCafeCup(u, tint, stroke)
                    "Travel" -> drawCabCar(u, tint, stroke)
                    "Shopping" -> drawShoppingBag(u, tint, stroke)
                    "Bills" -> drawLightningBolt(u, tint, stroke)
                    "Entertainment" -> drawCinemaTicket(u, tint, stroke)
                    "Health" -> drawHealthShield(u, tint, stroke)
                    else -> drawSparkTag(u, tint, stroke)
                }
            }
        }
    }
}

@Composable
internal fun BankPill(bank: BankBrand, modifier: Modifier = Modifier) {
    val accent = Color(bank.colorHex)
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier
            .clip(shape)
            .background(accent.copy(alpha = 0.14f))
            .border(0.8.dp, accent.copy(alpha = 0.36f), shape)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(Modifier.size(5.dp).background(accent, CircleShape))
        Text(
            bank.label,
            color = accent,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
internal fun StatusPill(label: String, active: Boolean, activeColor: Color = LocalBudgifyPalette.current.income) {
    val palette = LocalBudgifyPalette.current
    val tint = if (active) activeColor else palette.textSecondary
    val shape = RoundedCornerShape(999.dp)
    Row(
        Modifier
            .clip(shape)
            .background(tint.copy(alpha = if (active) 0.14f else 0.08f))
            .border(0.75.dp, tint.copy(alpha = if (active) 0.38f else 0.20f), shape)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(Modifier.size(6.dp).background(tint, CircleShape))
        Text(label, color = tint, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
    }
}

@Composable
internal fun FeatureBadge(kind: String, accent: Color, modifier: Modifier = Modifier, size: Dp = 42.dp) {
    val palette = LocalBudgifyPalette.current
    val shape = RoundedCornerShape(13.dp)
    Box(
        modifier
            .size(size)
            .clip(shape)
            .background(Brush.linearGradient(listOf(accent.copy(alpha = if (palette.isLight) 0.16f else 0.22f), accent.copy(alpha = 0.08f))))
            .border(0.85.dp, Brush.linearGradient(listOf(palette.glassBorderTop, accent.copy(alpha = 0.28f))), shape),
        contentAlignment = Alignment.Center
    ) {
        FeatureGlyph(kind, accent, size * 0.48f)
    }
}

@Composable
internal fun FeatureGlyph(kind: String, accent: Color, size: Dp = 20.dp) {
    Canvas(Modifier.size(size).clearAndSetSemantics {}) {
        val u = this.size.minDimension / 24f
        val s = Stroke(width = u * 1.85f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (kind) {
            "sms" -> {
                val bubble = Path().apply {
                    moveTo(5f * u, 5.5f * u)
                    lineTo(19f * u, 5.5f * u)
                    quadraticTo(20.5f * u, 5.5f * u, 20.5f * u, 7f * u)
                    lineTo(20.5f * u, 15f * u)
                    quadraticTo(20.5f * u, 16.5f * u, 19f * u, 16.5f * u)
                    lineTo(9.5f * u, 16.5f * u)
                    lineTo(5.2f * u, 20f * u)
                    lineTo(5.2f * u, 16.5f * u)
                    quadraticTo(3.5f * u, 16.5f * u, 3.5f * u, 15f * u)
                    lineTo(3.5f * u, 7f * u)
                    quadraticTo(3.5f * u, 5.5f * u, 5f * u, 5.5f * u)
                    close()
                }
                drawPath(bubble, accent, style = s)
                drawLine(accent, Offset(8f * u, 10f * u), Offset(16f * u, 10f * u), s.width, StrokeCap.Round)
                drawLine(accent, Offset(8f * u, 13.2f * u), Offset(13f * u, 13.2f * u), s.width, StrokeCap.Round)
            }
            "cloud" -> {
                val cloud = Path().apply {
                    moveTo(7.2f * u, 18f * u)
                    lineTo(17.5f * u, 18f * u)
                    quadraticTo(20.5f * u, 18f * u, 20.5f * u, 15f * u)
                    quadraticTo(20.5f * u, 12.2f * u, 17.8f * u, 11.8f * u)
                    quadraticTo(17.2f * u, 7.2f * u, 12.6f * u, 7.2f * u)
                    quadraticTo(8.6f * u, 7.2f * u, 7.6f * u, 10.8f * u)
                    quadraticTo(3.8f * u, 11.2f * u, 3.8f * u, 14.6f * u)
                    quadraticTo(3.8f * u, 18f * u, 7.2f * u, 18f * u)
                    close()
                }
                drawPath(cloud, accent, style = s)
            }
            "mail" -> {
                drawRoundRect(
                    color = accent,
                    topLeft = Offset(3.5f * u, 6f * u),
                    size = Size(17f * u, 12f * u),
                    cornerRadius = CornerRadius(2.4f * u, 2.4f * u),
                    style = s
                )
                val flap = Path().apply {
                    moveTo(4.2f * u, 7.2f * u)
                    lineTo(12f * u, 13.2f * u)
                    lineTo(19.8f * u, 7.2f * u)
                }
                drawPath(flap, accent, style = s)
            }
            "pdf" -> {
                val doc = Path().apply {
                    moveTo(6f * u, 3.8f * u)
                    lineTo(14.5f * u, 3.8f * u)
                    lineTo(18.8f * u, 8.2f * u)
                    lineTo(18.8f * u, 20.2f * u)
                    lineTo(6f * u, 20.2f * u)
                    close()
                }
                drawPath(doc, accent, style = s)
                drawLine(accent, Offset(14.2f * u, 4f * u), Offset(14.2f * u, 8.4f * u), s.width * 0.85f, StrokeCap.Round)
                drawLine(accent, Offset(14.2f * u, 8.4f * u), Offset(18.5f * u, 8.4f * u), s.width * 0.85f, StrokeCap.Round)
                drawLine(accent, Offset(9f * u, 13f * u), Offset(15.6f * u, 13f * u), s.width * 0.85f, StrokeCap.Round)
                drawLine(accent, Offset(9f * u, 16.4f * u), Offset(13.8f * u, 16.4f * u), s.width * 0.85f, StrokeCap.Round)
            }
            "delete" -> {
                drawLine(accent, Offset(5f * u, 7f * u), Offset(19f * u, 7f * u), s.width, StrokeCap.Round)
                drawLine(accent, Offset(9.5f * u, 4.5f * u), Offset(14.5f * u, 4.5f * u), s.width, StrokeCap.Round)
                drawRoundRect(
                    color = accent,
                    topLeft = Offset(6.8f * u, 7f * u),
                    size = Size(10.4f * u, 12.5f * u),
                    cornerRadius = CornerRadius(2f * u, 2f * u),
                    style = s
                )
            }
            else -> drawSparkTag(u, accent, s)
        }
    }
}

private fun DrawScope.drawCafeCup(u: Float, c: Color, s: Stroke) {
    val cup = Path().apply {
        moveTo(5f * u, 9f * u)
        lineTo(16f * u, 9f * u)
        lineTo(15f * u, 16.5f * u)
        quadraticTo(14.6f * u, 19f * u, 12f * u, 19f * u)
        lineTo(9f * u, 19f * u)
        quadraticTo(6.4f * u, 19f * u, 6f * u, 16.5f * u)
        close()
    }
    drawPath(cup, c, style = s)
    val handle = Path().apply {
        moveTo(16f * u, 10.5f * u)
        quadraticTo(20f * u, 10.5f * u, 20f * u, 13.2f * u)
        quadraticTo(20f * u, 16f * u, 15.3f * u, 16f * u)
    }
    drawPath(handle, c, style = s)
    drawLine(c, Offset(8.5f * u, 4.5f * u), Offset(8.5f * u, 6.6f * u), s.width, StrokeCap.Round)
    drawLine(c, Offset(12.5f * u, 4f * u), Offset(12.5f * u, 6.6f * u), s.width, StrokeCap.Round)
}

private fun DrawScope.drawClocheDome(u: Float, c: Color, s: Stroke) {
    val dome = Path().apply {
        moveTo(4f * u, 16f * u)
        quadraticTo(4.5f * u, 8.2f * u, 12f * u, 8.2f * u)
        quadraticTo(19.5f * u, 8.2f * u, 20f * u, 16f * u)
        close()
    }
    drawPath(dome, c, style = s)
    drawCircle(c, radius = 1.4f * u, center = Offset(12f * u, 6.3f * u), style = s)
    drawLine(c, Offset(3f * u, 19f * u), Offset(21f * u, 19f * u), s.width, StrokeCap.Round)
}

private fun DrawScope.drawGroceryBasket(u: Float, c: Color, s: Stroke) {
    val basket = Path().apply {
        moveTo(4.5f * u, 10.5f * u)
        lineTo(19.5f * u, 10.5f * u)
        lineTo(17.5f * u, 19f * u)
        lineTo(6.5f * u, 19f * u)
        close()
    }
    drawPath(basket, c, style = s)
    drawLine(c, Offset(8.5f * u, 5.5f * u), Offset(6.5f * u, 10.5f * u), s.width, StrokeCap.Round)
    drawLine(c, Offset(15.5f * u, 5.5f * u), Offset(17.5f * u, 10.5f * u), s.width, StrokeCap.Round)
    drawLine(c, Offset(10f * u, 14f * u), Offset(10f * u, 16.5f * u), s.width, StrokeCap.Round)
    drawLine(c, Offset(14f * u, 14f * u), Offset(14f * u, 16.5f * u), s.width, StrokeCap.Round)
}

private fun DrawScope.drawCabCar(u: Float, c: Color, s: Stroke) {
    val body = Path().apply {
        moveTo(4f * u, 13.5f * u)
        lineTo(6.6f * u, 7.8f * u)
        lineTo(17.4f * u, 7.8f * u)
        lineTo(20f * u, 13.5f * u)
        lineTo(20f * u, 17.5f * u)
        lineTo(4f * u, 17.5f * u)
        close()
    }
    drawPath(body, c, style = s)
    drawCircle(c, radius = 1.5f * u, center = Offset(7.5f * u, 17.8f * u))
    drawCircle(c, radius = 1.5f * u, center = Offset(16.5f * u, 17.8f * u))
    drawLine(c, Offset(5.5f * u, 13.2f * u), Offset(18.5f * u, 13.2f * u), s.width * 0.85f, StrokeCap.Round)
}

private fun DrawScope.drawRailTrain(u: Float, c: Color, s: Stroke) {
    drawRoundRect(
        color = c,
        topLeft = Offset(6f * u, 4.5f * u),
        size = Size(12f * u, 13f * u),
        cornerRadius = CornerRadius(3f * u, 3f * u),
        style = s
    )
    drawLine(c, Offset(6.5f * u, 11f * u), Offset(17.5f * u, 11f * u), s.width * 0.85f, StrokeCap.Round)
    drawCircle(c, radius = 1.1f * u, center = Offset(9.2f * u, 14.4f * u))
    drawCircle(c, radius = 1.1f * u, center = Offset(14.8f * u, 14.4f * u))
    drawLine(c, Offset(8.5f * u, 17.8f * u), Offset(6f * u, 20.5f * u), s.width, StrokeCap.Round)
    drawLine(c, Offset(15.5f * u, 17.8f * u), Offset(18f * u, 20.5f * u), s.width, StrokeCap.Round)
}

private fun DrawScope.drawAirplane(u: Float, c: Color, s: Stroke) {
    val plane = Path().apply {
        moveTo(12f * u, 3.8f * u)
        lineTo(14f * u, 9.5f * u)
        lineTo(20f * u, 12.2f * u)
        lineTo(14f * u, 13.6f * u)
        lineTo(13.5f * u, 18.2f * u)
        lineTo(16f * u, 19.8f * u)
        lineTo(8f * u, 19.8f * u)
        lineTo(10.5f * u, 18.2f * u)
        lineTo(10f * u, 13.6f * u)
        lineTo(4f * u, 12.2f * u)
        lineTo(10f * u, 9.5f * u)
        close()
    }
    drawPath(plane, c, style = s)
}

private fun DrawScope.drawFuelPump(u: Float, c: Color, s: Stroke) {
    drawRoundRect(
        color = c,
        topLeft = Offset(5.5f * u, 5f * u),
        size = Size(9.5f * u, 14.5f * u),
        cornerRadius = CornerRadius(2f * u, 2f * u),
        style = s
    )
    drawLine(c, Offset(7.5f * u, 9.5f * u), Offset(13f * u, 9.5f * u), s.width * 0.85f, StrokeCap.Round)
    val hose = Path().apply {
        moveTo(15f * u, 9.5f * u)
        lineTo(18.5f * u, 11.5f * u)
        lineTo(18.5f * u, 16.5f * u)
        quadraticTo(18.5f * u, 18.5f * u, 16.8f * u, 18.5f * u)
    }
    drawPath(hose, c, style = s)
}

private fun DrawScope.drawShoppingBag(u: Float, c: Color, s: Stroke) {
    val bag = Path().apply {
        moveTo(6.2f * u, 8.8f * u)
        lineTo(17.8f * u, 8.8f * u)
        lineTo(19f * u, 19.5f * u)
        lineTo(5f * u, 19.5f * u)
        close()
    }
    drawPath(bag, c, style = s)
    val arc = Path().apply {
        moveTo(9f * u, 8.8f * u)
        quadraticTo(9f * u, 4.5f * u, 12f * u, 4.5f * u)
        quadraticTo(15f * u, 4.5f * u, 15f * u, 8.8f * u)
    }
    drawPath(arc, c, style = s)
}

private fun DrawScope.drawParcelBox(u: Float, c: Color, s: Stroke) {
    val hex = Path().apply {
        moveTo(12f * u, 4f * u)
        lineTo(19.5f * u, 8.2f * u)
        lineTo(19.5f * u, 16.2f * u)
        lineTo(12f * u, 20f * u)
        lineTo(4.5f * u, 16.2f * u)
        lineTo(4.5f * u, 8.2f * u)
        close()
    }
    drawPath(hex, c, style = s)
    drawLine(c, Offset(4.8f * u, 8.4f * u), Offset(12f * u, 12.2f * u), s.width * 0.85f, StrokeCap.Round)
    drawLine(c, Offset(19.2f * u, 8.4f * u), Offset(12f * u, 12.2f * u), s.width * 0.85f, StrokeCap.Round)
    drawLine(c, Offset(12f * u, 12.2f * u), Offset(12f * u, 19.8f * u), s.width * 0.85f, StrokeCap.Round)
}

private fun DrawScope.drawLightningBolt(u: Float, c: Color, s: Stroke) {
    val bolt = Path().apply {
        moveTo(13.5f * u, 3.8f * u)
        lineTo(6.5f * u, 13.2f * u)
        lineTo(12f * u, 13.2f * u)
        lineTo(10.5f * u, 20.2f * u)
        lineTo(17.5f * u, 10.8f * u)
        lineTo(12f * u, 10.8f * u)
        close()
    }
    drawPath(bolt, c, style = s)
}

private fun DrawScope.drawCinemaTicket(u: Float, c: Color, s: Stroke) {
    drawRoundRect(
        color = c,
        topLeft = Offset(4f * u, 6.8f * u),
        size = Size(16f * u, 10.4f * u),
        cornerRadius = CornerRadius(2.2f * u, 2.2f * u),
        style = s
    )
    drawLine(c, Offset(14.5f * u, 7.5f * u), Offset(14.5f * u, 16.5f * u), s.width * 0.8f, StrokeCap.Round)
    val play = Path().apply {
        moveTo(8.2f * u, 9.8f * u)
        lineTo(11.8f * u, 12f * u)
        lineTo(8.2f * u, 14.2f * u)
        close()
    }
    drawPath(play, c)
}

private fun DrawScope.drawPlayPrism(u: Float, c: Color, s: Stroke) {
    val tri = Path().apply {
        moveTo(6.5f * u, 4.8f * u)
        lineTo(19f * u, 12f * u)
        lineTo(6.5f * u, 19.2f * u)
        close()
    }
    drawPath(tri, c, style = s)
    drawLine(c, Offset(6.8f * u, 5.2f * u), Offset(14f * u, 14.8f * u), s.width * 0.75f, StrokeCap.Round)
}

private fun DrawScope.drawChipCard(u: Float, c: Color, s: Stroke) {
    drawRoundRect(
        color = c,
        topLeft = Offset(3.8f * u, 6.2f * u),
        size = Size(16.4f * u, 11.6f * u),
        cornerRadius = CornerRadius(2.4f * u, 2.4f * u),
        style = s
    )
    drawLine(c, Offset(4.2f * u, 10.2f * u), Offset(19.8f * u, 10.2f * u), s.width, StrokeCap.Round)
    drawLine(c, Offset(7.2f * u, 14.4f * u), Offset(11f * u, 14.4f * u), s.width, StrokeCap.Round)
}

private fun DrawScope.drawHealthShield(u: Float, c: Color, s: Stroke) {
    val shield = Path().apply {
        moveTo(12f * u, 4f * u)
        lineTo(18.8f * u, 6.8f * u)
        lineTo(18.8f * u, 12.2f * u)
        quadraticTo(18.8f * u, 17.4f * u, 12f * u, 20.2f * u)
        quadraticTo(5.2f * u, 17.4f * u, 5.2f * u, 12.2f * u)
        lineTo(5.2f * u, 6.8f * u)
        close()
    }
    drawPath(shield, c, style = s)
    drawLine(c, Offset(12f * u, 9.2f * u), Offset(12f * u, 14.8f * u), s.width, StrokeCap.Round)
    drawLine(c, Offset(9.2f * u, 12f * u), Offset(14.8f * u, 12f * u), s.width, StrokeCap.Round)
}

private fun DrawScope.drawBankColumns(u: Float, c: Color, s: Stroke) {
    val roof = Path().apply {
        moveTo(4.5f * u, 9.5f * u)
        lineTo(12f * u, 4.5f * u)
        lineTo(19.5f * u, 9.5f * u)
        close()
    }
    drawPath(roof, c, style = s)
    for (x in listOf(7.5f, 12f, 16.5f)) {
        drawLine(c, Offset(x * u, 10f * u), Offset(x * u, 16.8f * u), s.width, StrokeCap.Round)
    }
    drawLine(c, Offset(4.5f * u, 18.8f * u), Offset(19.5f * u, 18.8f * u), s.width, StrokeCap.Round)
}

private fun DrawScope.drawIncomingArrow(u: Float, c: Color, s: Stroke) {
    drawLine(c, Offset(17.5f * u, 6.5f * u), Offset(7.2f * u, 16.8f * u), s.width, StrokeCap.Round)
    val head = Path().apply {
        moveTo(7.2f * u, 9.5f * u)
        lineTo(7.2f * u, 16.8f * u)
        lineTo(14.5f * u, 16.8f * u)
    }
    drawPath(head, c, style = s)
}

private fun DrawScope.drawTransferArrows(u: Float, c: Color, s: Stroke) {
    drawLine(c, Offset(5f * u, 8.8f * u), Offset(18.5f * u, 8.8f * u), s.width, StrokeCap.Round)
    val topHead = Path().apply {
        moveTo(15f * u, 5.6f * u)
        lineTo(18.8f * u, 8.8f * u)
        lineTo(15f * u, 12f * u)
    }
    drawPath(topHead, c, style = s)
    drawLine(c, Offset(19f * u, 15.2f * u), Offset(5.5f * u, 15.2f * u), s.width, StrokeCap.Round)
    val botHead = Path().apply {
        moveTo(9f * u, 12f * u)
        lineTo(5.2f * u, 15.2f * u)
        lineTo(9f * u, 18.4f * u)
    }
    drawPath(botHead, c, style = s)
}

private fun DrawScope.drawSparkTag(u: Float, c: Color, s: Stroke) {
    val diamond = Path().apply {
        moveTo(12f * u, 4.5f * u)
        quadraticTo(13.2f * u, 10.8f * u, 19.5f * u, 12f * u)
        quadraticTo(13.2f * u, 13.2f * u, 12f * u, 19.5f * u)
        quadraticTo(10.8f * u, 13.2f * u, 4.5f * u, 12f * u)
        quadraticTo(10.8f * u, 10.8f * u, 12f * u, 4.5f * u)
    }
    drawPath(diamond, c, style = s)
}

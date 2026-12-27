package com.mbazed.budgify

import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.progressSemantics
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp

@Composable
internal fun MailProgressTrack(progress: Float?) {
    val reduced = LocalReducedMotion.current
    val clamped = progress?.takeUnless(Float::isNaN)?.coerceIn(0f, 1f)
    val (start, end) = when {
        clamped != null -> 0f to if (reduced) clamped else
            animateFloatAsState(clamped, tween(220), label = "mailProgress").value
        reduced -> 0.3f to 0.7f
        else -> {
            val phase = rememberInfiniteTransition(label = "mailProgress").animateFloat(
                initialValue = -0.35f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(1200)),
                label = "mailProgressPhase",
            ).value
            phase.coerceIn(0f, 1f) to (phase + 0.35f).coerceIn(0f, 1f)
        }
    }
    val trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
    val indicatorColor = MaterialTheme.colorScheme.primary
    val semantics = if (clamped != null) Modifier.progressSemantics(clamped) else Modifier.progressSemantics()
    Canvas(Modifier.fillMaxWidth().height(4.dp).then(semantics)) {
        if (size.width <= 0f || size.height <= 0f) return@Canvas
        val r = size.height / 2f
        val span = (size.width - size.height).coerceAtLeast(0f)
        drawLine(trackColor, Offset(r, r), Offset(r + span, r), size.height, StrokeCap.Round)
        if (end > start) {
            drawLine(indicatorColor, Offset(r + start * span, r), Offset(r + end * span, r), size.height, StrokeCap.Round)
        }
    }
}

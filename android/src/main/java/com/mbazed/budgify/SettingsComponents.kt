package com.mbazed.budgify

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * Profile hero header for use inside a Liquid Glass panel.
 */
@Composable
internal fun ProfileHero(
    name: String,
    email: String,
    status: String,
    onClick: () -> Unit,
) {
    val palette = LocalBudgifyPalette.current
    val initials = remember(name) { extractInitials(name) }
    val ringBrush = remember(palette.avatarRing) { Brush.sweepGradient(colors = palette.avatarRing) }
    val statusFill = palette.colorScheme.primary.copy(alpha = if (palette.isLight) 0.12f else 0.16f)
    val statusBorder = palette.colorScheme.primary.copy(alpha = if (palette.isLight) 0.36f else 0.42f)

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .clickable(role = Role.Button, onClick = onClick)
                .semantics(mergeDescendants = true) {
                    contentDescription = buildString {
                        append(name.ifBlank { "Profile" })
                        if (email.isNotBlank()) {
                            append(", ")
                            append(email)
                        }
                        if (status.isNotBlank()) {
                            append(", ")
                            append(status)
                        }
                    }
                }
                .padding(horizontal = 2.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .background(brush = ringBrush, shape = CircleShape)
                    .padding(2.dp)
                    .clip(CircleShape)
                    .background(color = palette.colorScheme.surface, shape = CircleShape)
                    .clearAndSetSemantics { },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = initials,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                    maxLines = 1,
                )
            }

            Spacer(modifier = Modifier.width(14.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                if (email.isNotBlank()) {
                    Text(
                        text = email,
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (status.isNotBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .background(color = statusFill, shape = RoundedCornerShape(999.dp))
                            .border(width = 0.8.dp, color = statusBorder, shape = RoundedCornerShape(999.dp))
                            .padding(horizontal = 10.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = status,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = palette.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            ChevronRight(tint = palette.textSecondary)
        }
    }
}

@Composable
internal fun SettingsGroup(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, Modifier.padding(start = 4.dp).semantics { heading() },
            style = MaterialTheme.typography.titleMedium, color = LocalBudgifyPalette.current.textPrimary)
        GlassPanel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(vertical = 4.dp)) { content() }
        }
    }
}

@Composable
internal fun SettingsRow(
    title: String,
    detail: String = "",
    leading: (@Composable () -> Unit)? = null,
    destructive: Boolean = false,
    divider: Boolean = false,
    checked: Boolean? = null,
    enabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val palette = LocalBudgifyPalette.current
    if (divider) {
        HorizontalDivider(Modifier.padding(start = if (leading == null) 16.dp else 64.dp, end = 16.dp),
            color = palette.divider)
    }
    val action = when {
        onClick == null -> Modifier
        checked != null -> Modifier.toggleable(checked, enabled, Role.Switch) { onClick() }
        else -> Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick)
    }
    Row(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp).then(action)
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (leading != null) Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) { leading() }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold,
                color = if (destructive) palette.error else palette.textPrimary)
            if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
        }
        when {
            checked != null -> GlassSwitch(checked, null, enabled = enabled)
            trailing != null -> trailing()
            onClick != null -> ChevronRight(palette.textSecondary)
        }
    }
}

@Composable
internal fun networkAvailable(): Boolean {
    val context = LocalContext.current
    val manager = remember(context) { context.getSystemService(ConnectivityManager::class.java) }
    var available by remember(manager) {
        mutableStateOf(manager?.getNetworkCapabilities(manager.activeNetwork)
            ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true)
    }
    DisposableEffect(manager) {
        val observer = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                available = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            }

            override fun onLost(network: Network) {
                available = false
            }
        }
        manager?.registerDefaultNetworkCallback(observer)
        onDispose { manager?.unregisterNetworkCallback(observer) }
    }
    return available
}

@Composable
private fun ChevronRight(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(
        modifier = modifier
            .size(16.dp)
            .clearAndSetSemantics { },
    ) {
        val strokeWidth = 1.75.dp.toPx()
        val left = size.width * 0.35f
        val right = size.width * 0.68f
        val top = size.height * 0.22f
        val bottom = size.height * 0.78f
        val midY = size.height * 0.5f

        drawLine(tint, Offset(left, top), Offset(right, midY), strokeWidth, StrokeCap.Round)
        drawLine(tint, Offset(right, midY), Offset(left, bottom), strokeWidth, StrokeCap.Round)
    }
}

private fun extractInitials(name: String): String {
    val parts = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    return when {
        parts.isEmpty() -> "?"
        parts.size == 1 -> parts[0].take(1).uppercase()
        else -> (parts.first().take(1) + parts.last().take(1)).uppercase()
    }
}

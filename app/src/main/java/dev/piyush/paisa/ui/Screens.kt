package dev.piyush.paisa.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import dev.piyush.paisa.BalancePermRequest
import dev.piyush.paisa.data.*
import dev.piyush.paisa.parse.Parser
import dev.piyush.paisa.security.AppLock
import java.text.SimpleDateFormat
import java.util.*

internal val fmtDate = SimpleDateFormat("dd MMM yy, HH:mm", Locale.getDefault())
internal val fmtDay = SimpleDateFormat("dd MMM yyyy", Locale.getDefault())
internal val fmtTime = SimpleDateFormat("HH:mm", Locale.getDefault())
internal val fmtHeader = SimpleDateFormat("EEEE, dd MMMM", Locale.getDefault())

fun money(v: Double?): String {
    if (v == null) return "--"
    val neg = v < 0
    val s = String.format(Locale.ENGLISH, "%,.2f", kotlin.math.abs(v))
    return (if (neg) "-₹" else "₹") + s
}

/** Amount without the currency mark, for rows that already say what they are. */
fun amount(v: Double?): String =
    if (v == null) "--" else String.format(Locale.ENGLISH, "%,.2f", kotlin.math.abs(v))

internal val gutter = 16.dp

// ------------------------------------------------------------------ shared bits

/** The first letters of a bank, in a tinted circle. Cheaper than shipping logos. */
@Composable
fun Monogram(name: String, tint: Color, container: Color, size: Dp = 40.dp) {
    val initials = name.trim().split(Regex("\\s+"))
        .filter { it.isNotEmpty() }
        .take(2)
        .joinToString("") { it.first().uppercase() }
        .ifEmpty { "?" }
    Box(
        Modifier.size(size).clip(CircleShape).background(container),
        Alignment.Center
    ) {
        Text(
            initials,
            color = tint,
            fontWeight = FontWeight.Bold,
            fontSize = (size.value * 0.35f).sp
        )
    }
}

@Composable
fun StatTile(title: String, value: String, sub: String? = null, tint: Color? = null) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            Text(
                value,
                style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                color = tint ?: MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (sub != null) {
                Spacer(Modifier.height(2.dp))
                Text(
                    sub,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun StatusPill(s: BalStatus, anchorTs: Long?, onColored: Boolean = false) {
    val m = moneyColors
    val (label, color) = when (s) {
        BalStatus.CONFIRMED -> "Confirmed" to m.positive
        BalStatus.ESTIMATED -> "Estimated" to m.caution
        BalStatus.NEEDS_BALANCE -> "Needs balance" to m.negative
    }
    val fg = if (onColored) MaterialTheme.colorScheme.onPrimaryContainer else color
    val bg = if (onColored) Color.Transparent else color.copy(alpha = 0.13f)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(bg)
                .then(
                    if (onColored) Modifier.border(
                        1.dp, fg.copy(alpha = 0.35f), RoundedCornerShape(50)
                    ) else Modifier
                )
                .padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(fg))
            Spacer(Modifier.width(5.dp))
            Text(
                label,
                fontSize = 11.sp,
                color = fg,
                fontWeight = FontWeight.Medium
            )
        }
        if (s == BalStatus.ESTIMATED && anchorTs != null) {
            Spacer(Modifier.width(6.dp))
            Text(
                "since ${fmtDay.format(Date(anchorTs))}",
                fontSize = 11.sp,
                color = if (onColored) fg.copy(alpha = 0.75f)
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun SectionTitle(t: String, trailing: String? = null) {
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 22.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            t.uppercase(),
            Modifier.weight(1f),
            style = MaterialTheme.typography.labelMedium,
            letterSpacing = 1.2.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (trailing != null) {
            Text(
                trailing,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun EmptyState(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, body: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(72.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                Alignment.Center
            ) {
                Icon(
                    icon, null,
                    Modifier.size(32.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(16.dp))
            Text(title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Text(
                body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }
}

// ------------------------------------------------------------------ 1. Home

/**
 * Home used to repeat the Accounts tab: the same cards, over the same lists,
 * from the same state. It now answers what that tab cannot. Where the money
 * went, who received it, and whether this month is worse than the last one.
 *
 * Nothing here needs spending categories. The two axes are time and payee, and
 * the stored bank messages already carry both.
 *
 * Every section below hides itself until it has enough data to be honest. On a
 * fresh install only the payee and cash flow sections can say anything, so only
 * those appear, and [UnlocksCard] says what arrives later.
 */

@Composable
fun InfoLine(k: String, v: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(
            k, Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            v,
            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
internal fun FieldLabel(t: String) {
    Text(
        t,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 6.dp)
    )
}

// ------------------------------------------------------------------ 5. Setup


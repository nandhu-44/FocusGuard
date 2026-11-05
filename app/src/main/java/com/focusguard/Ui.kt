package com.focusguard

import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap

/** A titled card. Every screen is built from these so spacing and sizes match. */
@Composable
internal fun SectionCard(
    title: String? = null,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) = Card(
    modifier.fillMaxWidth(),
    shape = RoundedCornerShape(14.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
) {
    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (title != null) Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        content()
    }
}

@Composable
internal fun Muted(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
internal fun ScreenTitle(text: String) =
    Text(text, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp, bottom = 2.dp))

@Composable
internal fun EmptyState(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.fillMaxWidth().padding(vertical = 12.dp), textAlign = TextAlign.Center,
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** A chip whose selected state is unmistakable: filled with the accent colour. */
@Composable
internal fun AppChip(selected: Boolean, onClick: () -> Unit, label: String, modifier: Modifier = Modifier) = FilterChip(
    selected, onClick, modifier = modifier,
    label = { Text(label, maxLines = 1, softWrap = false) },
    colors = FilterChipDefaults.filterChipColors(
        selectedContainerColor = MaterialTheme.colorScheme.primary,
        selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
    ),
)

@Composable
internal fun Segments(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEachIndexed { i, o -> AppChip(selected == i, { onSelect(i) }, o) }
    }
}

/** A small metric tile: label, big value, one line of context. */
@Composable
internal fun Stat(label: String, value: String, sub: String, modifier: Modifier = Modifier) = Card(
    modifier,
    shape = RoundedCornerShape(12.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
) {
    Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        Text(value, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, maxLines = 1)
        Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

/** Compact bar chart with an optional dashed goal line. Bars over the goal use the warning colour. */
@Composable
internal fun MiniBars(values: List<Float>, goal: Float?, modifier: Modifier = Modifier, height: Dp = 56.dp) {
    val theme = LocalAppTheme.current
    val bar = MaterialTheme.colorScheme.primary
    val warn = Color(theme.warn)
    val line = MaterialTheme.colorScheme.secondary
    val maxV = maxOf(values.maxOrNull() ?: 0f, goal ?: 0f, 1f) * 1.1f
    Canvas(modifier.fillMaxWidth().height(height)) {
        val n = values.size.coerceAtLeast(1)
        val slot = size.width / n
        val w = slot * 0.55f
        values.forEachIndexed { i, v ->
            if (v <= 0f) return@forEachIndexed
            val h = size.height * (v / maxV)
            drawRoundRect(if (goal != null && v > goal) warn else bar,
                Offset(i * slot + (slot - w) / 2, size.height - h), Size(w, h), CornerRadius(4f, 4f))
        }
        goal?.let {
            val y = size.height - size.height * (it / maxV)
            drawLine(line, Offset(0f, y), Offset(size.width, y), strokeWidth = 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f)))
        }
    }
}

/** An app's launcher icon, loaded once per package. */
@Composable
internal fun AppIcon(pkg: String, size: Dp = 40.dp) {
    val ctx = LocalContext.current
    val bmp = remember(pkg) {
        runCatching { ctx.packageManager.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap() }.getOrNull()
    }
    if (bmp != null) Image(bmp, null, Modifier.size(size))
    else Box(Modifier.size(size))
}

/** Applies the theme to the status bar, navigation bar and window background. */
@Composable
internal fun ApplyWindow(theme: AppTheme) {
    val act = LocalContext.current as? ComponentActivity ?: return
    LaunchedEffect(theme.id) {
        val style = if (theme.dark) SystemBarStyle.dark(theme.background) else SystemBarStyle.light(theme.background, theme.background)
        act.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
        act.window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(theme.background))
    }
}

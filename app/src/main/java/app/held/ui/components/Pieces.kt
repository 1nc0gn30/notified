package app.held.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.held.domain.noise.NoiseParts
import app.held.ui.theme.HeldPalette
import app.held.ui.theme.argb
import app.held.ui.theme.readableTone
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

private val iconCache = ConcurrentHashMap<String, ImageBitmap?>()

@Composable
fun AppAvatar(
    packageName: String,
    appName: String,
    size: Dp = 36.dp,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val bitmap = remember(packageName) {
        if (iconCache.containsKey(packageName)) {
            iconCache[packageName]
        } else {
            val loaded = runCatching {
                val drawable = context.packageManager.getApplicationIcon(packageName)
                drawableToBitmap(drawable, 72)?.asImageBitmap()
            }.getOrNull()
            if (loaded != null) iconCache[packageName] = loaded
            loaded
        }
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = appName,
            modifier = modifier
                .size(size)
                .clip(RoundedCornerShape(10.dp)),
        )
    } else {
        val tone = remember(packageName) { avatarTone(packageName) }
        val inkTone = readableTone(tone)
        val initials = remember(appName) {
            appName.trim()
                .split(Regex("\\s+"))
                .take(2)
                .mapNotNull { it.firstOrNull()?.uppercaseChar() }
                .joinToString("")
                .ifBlank { "?" }
        }
        Box(
            modifier = modifier
                .size(size)
                .clip(RoundedCornerShape(10.dp))
                .background(inkTone.copy(alpha = 0.16f))
                .border(1.dp, inkTone.copy(alpha = 0.42f), RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = initials,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = inkTone,
                maxLines = 1,
            )
        }
    }
}

private fun drawableToBitmap(drawable: Drawable, px: Int): Bitmap? {
    if (drawable is BitmapDrawable && drawable.bitmap != null) return drawable.bitmap
    val w = drawable.intrinsicWidth.takeIf { it > 0 }?.coerceAtMost(px) ?: px
    val h = drawable.intrinsicHeight.takeIf { it > 0 }?.coerceAtMost(px) ?: px
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    drawable.setBounds(0, 0, canvas.width, canvas.height)
    drawable.draw(canvas)
    return bmp
}

private fun avatarTone(packageName: String): Color {
    val palette = listOf(
        HeldPalette.Amber,
        HeldPalette.Sky,
        HeldPalette.Sage,
        HeldPalette.Coral,
        HeldPalette.Lavender,
        HeldPalette.Teal,
    )
    return palette[abs(packageName.hashCode()) % palette.size]
}

@Composable
fun HeldCard(
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainer,
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (onClick != null) {
        Surface(
            onClick = onClick,
            shape = MaterialTheme.shapes.medium,
            color = containerColor,
            border = BorderStroke(1.dp, borderColor),
            modifier = modifier.fillMaxWidth(),
        ) {
            Column(content = content)
        }
    } else {
        Surface(
            shape = MaterialTheme.shapes.medium,
            color = containerColor,
            border = BorderStroke(1.dp, borderColor),
            modifier = modifier.fillMaxWidth(),
        ) {
            Column(content = content)
        }
    }
}

@Composable
fun TagChip(label: String, color: Long, modifier: Modifier = Modifier) {
    val ink = readableTone(argb(color))
    Text(
        text = label,
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(ink.copy(alpha = 0.14f))
            .border(0.75.dp, ink.copy(alpha = 0.36f), RoundedCornerShape(999.dp))
            .padding(horizontal = 8.dp, vertical = 2.5.dp),
        style = MaterialTheme.typography.labelSmall,
        color = ink,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
fun PriorityPill(score: Int, isVip: Boolean = false, modifier: Modifier = Modifier) {
    val (label, rawColor) = when {
        isVip -> "VIP" to HeldPalette.GoldVip
        score >= 75 -> "Urgent" to HeldPalette.Coral
        score >= 50 -> "Important" to HeldPalette.Amber
        else -> "Low" to MaterialTheme.colorScheme.outline
    }
    val color = readableTone(rawColor)
    Text(
        text = label,
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(color.copy(alpha = 0.15f))
            .padding(horizontal = 7.dp, vertical = 2.dp),
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
        color = color,
        maxLines = 1,
    )
}

@Composable
fun ActionPill(
    label: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    emphasized: Boolean = false,
    tone: Color = MaterialTheme.colorScheme.primary,
    onClick: () -> Unit,
) {
    val resolvedTone = readableTone(tone)
    val bg = if (emphasized) resolvedTone.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceContainerHigh
    val border = if (emphasized) resolvedTone.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
    val ink = if (emphasized) resolvedTone else MaterialTheme.colorScheme.onSurface
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.5.dp, vertical = 5.5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(14.dp))
        }
        Text(label, style = MaterialTheme.typography.labelMedium, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun ScoreBar(score: Int, modifier: Modifier = Modifier) {
    val fraction = (score.coerceIn(0, 100)) / 100f
    val fill = when {
        score >= 70 -> HeldPalette.Coral
        score >= 40 -> HeldPalette.Amber
        else -> HeldPalette.Sage
    }
    Box(
        modifier
            .fillMaxWidth()
            .height(7.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
    ) {
        Box(
            Modifier
                .fillMaxWidth(fraction)
                .height(7.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(fill),
        )
    }
}

@Composable
fun StackedNoiseBar(parts: NoiseParts, modifier: Modifier = Modifier) {
    val total = (parts.volume + parts.dismiss + parts.promo + parts.quiet).coerceAtLeast(1)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(7.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
    ) {
        val segments = listOf(
            parts.volume to HeldPalette.Amber,
            parts.dismiss to HeldPalette.Coral,
            parts.promo to HeldPalette.Lavender,
            parts.quiet to HeldPalette.Sky,
        )
        segments.forEach { (value, color) ->
            if (value > 0) {
                Box(
                    Modifier
                        .weight(value.toFloat() / total.toFloat())
                        .height(7.dp)
                        .background(color),
                )
            }
        }
    }
}

@Composable
fun EmptyNote(title: String, body: String, modifier: Modifier = Modifier) {
    HeldCard(modifier = modifier.padding(vertical = 12.dp)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun SectionLabel(text: String, trailing: String? = null, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(top = 10.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground)
        if (trailing != null) {
            Text(trailing, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
fun LiveDot(color: Color, size: Dp = 8.dp) {
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(color),
    )
}

fun chipColor(color: Long, fallback: Color): Color = if (color == 0L) fallback else argb(color)

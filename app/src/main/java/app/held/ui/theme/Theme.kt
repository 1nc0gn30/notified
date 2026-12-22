package app.held.ui.theme

import android.os.Build
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.held.R
import app.held.data.prefs.ThemeMode

fun argb(value: Long): Color = Color(value.toInt())

/**
 * Ensures accent text/icon colors designed for dark olive surfaces remain high-contrast
 * (editorial deep ink) when rendered over Ivory Light Mode surfaces.
 */
@Composable
fun readableTone(color: Color): Color {
    val isLightSurface = MaterialTheme.colorScheme.background.luminance() > 0.5f
    return if (isLightSurface && color.luminance() > 0.24f) {
        lerp(color, Color(0xFF14110B), 0.46f)
    } else {
        color
    }
}

object HeldPalette {
    val Amber = Color(0xFFF0B45A)
    val AmberSoft = Color(0xFFFFD89B)
    val Sage = Color(0xFF8FCB8A)
    val Coral = Color(0xFFFF7A68)
    val Sky = Color(0xFF7EB6FF)
    val Lavender = Color(0xFFD7A0FF)
    val Teal = Color(0xFF7ED0C8)
    val GoldVip = Color(0xFFFFCA58)
}

private val Outfit = FontFamily(
    Font(R.font.outfit_regular, FontWeight.Normal),
    Font(R.font.outfit_medium, FontWeight.Medium),
    Font(R.font.outfit_semibold, FontWeight.SemiBold),
)

private val Fraunces = FontFamily(
    Font(R.font.fraunces_regular, FontWeight.Medium),
    Font(R.font.fraunces_semibold, FontWeight.SemiBold),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFF0B45A),
    onPrimary = Color(0xFF2E1D00),
    primaryContainer = Color(0xFF42300E),
    onPrimaryContainer = Color(0xFFFFE4BA),
    secondary = Color(0xFF9AC996),
    onSecondary = Color(0xFF132612),
    secondaryContainer = Color(0xFF283A26),
    onSecondaryContainer = Color(0xFFDDF3DA),
    tertiary = Color(0xFFFF8F7E),
    onTertiary = Color(0xFF481008),
    tertiaryContainer = Color(0xFF562018),
    onTertiaryContainer = Color(0xFFFFDAD4),
    background = Color(0xFF0E100C),
    onBackground = Color(0xFFEFECE2),
    surface = Color(0xFF0E100C),
    onSurface = Color(0xFFEFECE2),
    surfaceVariant = Color(0xFF272B23),
    onSurfaceVariant = Color(0xFFB5B9A7),
    surfaceContainerLowest = Color(0xFF090B08),
    surfaceContainerLow = Color(0xFF141711),
    surfaceContainer = Color(0xFF191D16),
    surfaceContainerHigh = Color(0xFF22271E),
    surfaceContainerHighest = Color(0xFF2C3227),
    outline = Color(0xFF85897A),
    outlineVariant = Color(0xFF33392E),
    error = Color(0xFFFF8B7E),
    onError = Color(0xFF5C0C06),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF945B00),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE1B2),
    onPrimaryContainer = Color(0xFF2D1900),
    secondary = Color(0xFF345732),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD2EACA),
    onSecondaryContainer = Color(0xFF10220F),
    tertiary = Color(0xFFA23E2E),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFDAD4),
    onTertiaryContainer = Color(0xFF3E0A03),
    background = Color(0xFFF7F4EC),
    onBackground = Color(0xFF191B15),
    surface = Color(0xFFF7F4EC),
    onSurface = Color(0xFF191B15),
    surfaceVariant = Color(0xFFE7E3D7),
    onSurfaceVariant = Color(0xFF494C40),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF2EFE6),
    surfaceContainer = Color(0xFFECE8DD),
    surfaceContainerHigh = Color(0xFFE4E0D3),
    surfaceContainerHighest = Color(0xFFDBD7C9),
    outline = Color(0xFF75786A),
    outlineVariant = Color(0xFFC9C7B7),
    error = Color(0xFFBA1A1A),
    onError = Color.White,
)

val HeldTypography = Typography(
    headlineLarge = TextStyle(fontFamily = Fraunces, fontWeight = FontWeight.SemiBold, fontSize = 32.sp, lineHeight = 36.sp, fontFeatureSettings = "tnum"),
    headlineMedium = TextStyle(fontFamily = Fraunces, fontWeight = FontWeight.SemiBold, fontSize = 26.sp, lineHeight = 30.sp, fontFeatureSettings = "tnum"),
    headlineSmall = TextStyle(fontFamily = Fraunces, fontWeight = FontWeight.Medium, fontSize = 21.sp, lineHeight = 25.sp, fontFeatureSettings = "tnum"),
    titleLarge = TextStyle(fontFamily = Fraunces, fontWeight = FontWeight.Medium, fontSize = 19.sp, lineHeight = 23.sp, fontFeatureSettings = "tnum"),
    titleMedium = TextStyle(fontFamily = Outfit, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp),
    titleSmall = TextStyle(fontFamily = Outfit, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp, lineHeight = 18.sp),
    bodyLarge = TextStyle(fontFamily = Outfit, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 21.sp),
    bodyMedium = TextStyle(fontFamily = Outfit, fontWeight = FontWeight.Normal, fontSize = 13.5.sp, lineHeight = 19.sp),
    bodySmall = TextStyle(fontFamily = Outfit, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontFamily = Outfit, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 17.sp, fontFeatureSettings = "tnum"),
    labelMedium = TextStyle(fontFamily = Outfit, fontWeight = FontWeight.Medium, fontSize = 11.5.sp, lineHeight = 15.sp, fontFeatureSettings = "tnum"),
    labelSmall = TextStyle(fontFamily = Outfit, fontWeight = FontWeight.Medium, fontSize = 10.5.sp, lineHeight = 14.sp, fontFeatureSettings = "tnum"),
)

private val HeldShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun HeldTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> androidx.compose.foundation.isSystemInDarkTheme()
    }
    val context = LocalContext.current
    val dynamic = mode == ThemeMode.SYSTEM && Build.VERSION.SDK_INT >= 31
    val scheme = when {
        dynamic && dark -> dynamicDarkColorScheme(context)
        dynamic -> dynamicLightColorScheme(context)
        dark -> DarkColors
        else -> LightColors
    }
    MaterialTheme(
        colorScheme = scheme,
        typography = HeldTypography,
        shapes = HeldShapes,
        content = content,
    )
}

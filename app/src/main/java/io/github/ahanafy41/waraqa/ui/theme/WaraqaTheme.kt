package io.github.ahanafy41.waraqa.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val WaraqaLightColors = lightColorScheme(
    primary = Color(0xFF145340),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD2EFE3),
    onPrimaryContainer = Color(0xFF06291E),
    secondary = Color(0xFF8C4A0B),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFCE6CC),
    onSecondaryContainer = Color(0xFF2D1500),
    background = Color(0xFFFAF7F0),
    onBackground = Color(0xFF141918),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF141918),
    surfaceVariant = Color(0xFFEDE8DC),
    onSurfaceVariant = Color(0xFF333936),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFCE4E2),
    onErrorContainer = Color(0xFF410E0B),
    outline = Color(0xFF6B706C),
)

private val WaraqaDarkColors = darkColorScheme(
    primary = Color(0xFF7BD4B5),
    onPrimary = Color(0xFF002A1E),
    primaryContainer = Color(0xFF0E4031),
    onPrimaryContainer = Color(0xFFD6F5E8),
    secondary = Color(0xFFF5B971),
    onSecondary = Color(0xFF331900),
    secondaryContainer = Color(0xFF522D04),
    onSecondaryContainer = Color(0xFFFFE5C7),
    background = Color(0xFF0E1110),
    onBackground = Color(0xFFF3F6F4),
    surface = Color(0xFF171C1A),
    onSurface = Color(0xFFF3F6F4),
    surfaceVariant = Color(0xFF242B28),
    onSurfaceVariant = Color(0xFFD5DDD9),
    error = Color(0xFFFF8980),
    onError = Color(0xFF3E0505),
    errorContainer = Color(0xFF5C1410),
    onErrorContainer = Color(0xFFFFDAD6),
    outline = Color(0xFF8C9690),
)

private val WaraqaShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
)

private val WaraqaTypography = Typography(
    headlineSmall = TextStyle(fontSize = 22.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 17.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 18.sp, lineHeight = 30.sp, fontWeight = FontWeight.Normal),
    bodyMedium = TextStyle(fontSize = 15.sp, lineHeight = 24.sp, fontWeight = FontWeight.Normal),
    labelLarge = TextStyle(fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium),
)

@Composable
fun WaraqaTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val activeColors = if (darkTheme) WaraqaDarkColors else WaraqaLightColors
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(
            colorScheme = activeColors,
            typography = WaraqaTypography,
            shapes = WaraqaShapes,
            content = content,
        )
    }
}

package app.nira.browser.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.nira.browser.data.ThemeChoice

/** Green is the app itself; amber is only ever used for saving things. */
private val Light = lightColorScheme(
    primary = Color(0xFF0C6B52), onPrimary = Color.White, primaryContainer = Color(0xFFCDEBDF), onPrimaryContainer = Color(0xFF00382A),
    secondary = Color(0xFF4A635A), onSecondary = Color.White, secondaryContainer = Color(0xFFDCE8E1), onSecondaryContainer = Color(0xFF1B2C26),
    tertiary = Color(0xFF8F4E00), onTertiary = Color.White, tertiaryContainer = Color(0xFFFFB968), onTertiaryContainer = Color(0xFF2E1500),
    background = Color(0xFFFAFAF7), onBackground = Color(0xFF17201C), surface = Color(0xFFFAFAF7), onSurface = Color(0xFF17201C),
    surfaceVariant = Color(0xFFE6EAE5), onSurfaceVariant = Color(0xFF4C5752), outline = Color(0xFF7A8580), outlineVariant = Color(0xFFD5DAD5),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF4F5F1), surfaceContainer = Color(0xFFEEF0EB),
    surfaceContainerHigh = Color(0xFFE8EBE5), surfaceContainerHighest = Color(0xFFE2E6E0), error = Color(0xFFB3261E),
)
private val Dark = darkColorScheme(
    primary = Color(0xFF7BD8B5), onPrimary = Color(0xFF00382A), primaryContainer = Color(0xFF0F4E3C), onPrimaryContainer = Color(0xFFC4F2DF),
    secondary = Color(0xFFB1CCC0), onSecondary = Color(0xFF1D352C), secondaryContainer = Color(0xFF2B3A34), onSecondaryContainer = Color(0xFFD3E5DC),
    tertiary = Color(0xFFFFB968), onTertiary = Color(0xFF4A2800), tertiaryContainer = Color(0xFFFFB968), onTertiaryContainer = Color(0xFF2E1500),
    background = Color(0xFF101513), onBackground = Color(0xFFE4EAE5), surface = Color(0xFF101513), onSurface = Color(0xFFE4EAE5),
    surfaceVariant = Color(0xFF2A332F), onSurfaceVariant = Color(0xFFAEB9B3), outline = Color(0xFF7E8A84), outlineVariant = Color(0xFF333D38),
    surfaceContainerLowest = Color(0xFF0B0F0D), surfaceContainerLow = Color(0xFF171D1A), surfaceContainer = Color(0xFF1C2320),
    surfaceContainerHigh = Color(0xFF252D29), surfaceContainerHighest = Color(0xFF2F3834), error = Color(0xFFF2B8B5),
)

/** Larger than Material's defaults, for older eyes, and it still follows the phone's own text size. Taller lines than Material's defaults: Thai stacks vowels and tone marks above and below. */
private val Type = Typography(
    headlineMedium = TextStyle(fontSize = 28.sp, lineHeight = 41.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 22.sp, lineHeight = 33.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 18.sp, lineHeight = 28.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 18.sp, lineHeight = 29.sp),
    bodyMedium = TextStyle(fontSize = 16.sp, lineHeight = 25.sp),
    labelLarge = TextStyle(fontSize = 17.sp, lineHeight = 25.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 15.sp, lineHeight = 22.sp),
)

@Composable
fun NiraTheme(choice: ThemeChoice, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isDark(choice)) Dark else Light,
        typography = Type,
        shapes = Shapes(small = RoundedCornerShape(10.dp), medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(24.dp)),
        content = content,
    )
}

@Composable
fun isDark(choice: ThemeChoice) = when (choice) {
    ThemeChoice.SYSTEM -> isSystemInDarkTheme(); ThemeChoice.LIGHT -> false; ThemeChoice.DARK -> true
}

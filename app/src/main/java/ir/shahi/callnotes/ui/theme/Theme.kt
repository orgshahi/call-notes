package ir.shahi.callnotes.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import ir.shahi.callnotes.R

/** Vazirmatn with Farsi digits: every digit the app draws is Persian. */
val Vazirmatn = FontFamily(
    Font(R.font.vazirmatn_regular, FontWeight.Normal),
    Font(R.font.vazirmatn_medium, FontWeight.Medium),
    Font(R.font.vazirmatn_bold, FontWeight.Bold),
)

private fun TextStyle.vazir() = copy(fontFamily = Vazirmatn)

private val Base = Typography()
private val AppTypography = Typography(
    displayLarge = Base.displayLarge.vazir(),
    displayMedium = Base.displayMedium.vazir(),
    displaySmall = Base.displaySmall.vazir(),
    headlineLarge = Base.headlineLarge.vazir(),
    headlineMedium = Base.headlineMedium.vazir(),
    headlineSmall = Base.headlineSmall.vazir(),
    titleLarge = Base.titleLarge.vazir(),
    titleMedium = Base.titleMedium.vazir(),
    titleSmall = Base.titleSmall.vazir(),
    bodyLarge = Base.bodyLarge.vazir(),
    bodyMedium = Base.bodyMedium.vazir(),
    bodySmall = Base.bodySmall.vazir(),
    labelLarge = Base.labelLarge.vazir(),
    labelMedium = Base.labelMedium.vazir(),
    labelSmall = Base.labelSmall.vazir(),
)

private val Light = lightColorScheme(
    primary = Color(0xFF1F5F8B),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCDE5FF),
    onPrimaryContainer = Color(0xFF001D32),
    secondary = Color(0xFF52606D),
    secondaryContainer = Color(0xFFD6E4F2),
    tertiary = Color(0xFF8A5A00),
    tertiaryContainer = Color(0xFFFFDDB0),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF94CCFF),
    onPrimary = Color(0xFF003352),
    primaryContainer = Color(0xFF004A75),
    onPrimaryContainer = Color(0xFFCDE5FF),
    secondary = Color(0xFFBAC8D6),
    secondaryContainer = Color(0xFF3B4855),
    tertiary = Color(0xFFFFB95C),
    tertiaryContainer = Color(0xFF694300),
)

/** App theme. Forces right-to-left layout even when the phone's language is not Persian. */
@Composable
fun CallNotesTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) Dark else Light,
        typography = AppTypography,
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            content()
        }
    }
}

/** Colors for call directions. */
object CallColors {
    val incoming = Color(0xFF2E7D32)
    val outgoing = Color(0xFF1565C0)
    val missed = Color(0xFFC62828)
}

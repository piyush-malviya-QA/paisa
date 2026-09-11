package dev.piyush.paisa.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Paisa's look: a deep emerald for money that is yours, a warm neutral ground,
 * and one set of colours that reads correctly on both a light and a dark screen.
 */

val LightColors = lightColorScheme(
    primary = Color(0xFF0F6B4F),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFA8F2CF),
    onPrimaryContainer = Color(0xFF002114),
    secondary = Color(0xFF4C6358),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFCEE9DA),
    onSecondaryContainer = Color(0xFF082017),
    tertiary = Color(0xFF3D6472),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFC0E9FA),
    onTertiaryContainer = Color(0xFF001F28),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF7FAF6),
    onBackground = Color(0xFF191C1A),
    surface = Color(0xFFF7FAF6),
    onSurface = Color(0xFF191C1A),
    surfaceVariant = Color(0xFFDBE5DD),
    onSurfaceVariant = Color(0xFF404943),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF1F5F0),
    surfaceContainer = Color(0xFFEBEFEA),
    surfaceContainerHigh = Color(0xFFE6EAE4),
    surfaceContainerHighest = Color(0xFFE0E4DF),
    outline = Color(0xFF707972),
    outlineVariant = Color(0xFFC0C9C2),
    inverseSurface = Color(0xFF2E312F),
    inverseOnSurface = Color(0xFFEFF1EC),
    inversePrimary = Color(0xFF8BD6B4)
)

val DarkColors = darkColorScheme(
    primary = Color(0xFF8BD6B4),
    onPrimary = Color(0xFF003825),
    primaryContainer = Color(0xFF005237),
    onPrimaryContainer = Color(0xFFA8F2CF),
    secondary = Color(0xFFB2CCBE),
    onSecondary = Color(0xFF1E352B),
    secondaryContainer = Color(0xFF354B41),
    onSecondaryContainer = Color(0xFFCEE9DA),
    tertiary = Color(0xFFA5CDDE),
    onTertiary = Color(0xFF063543),
    tertiaryContainer = Color(0xFF244C5A),
    onTertiaryContainer = Color(0xFFC0E9FA),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF101411),
    onBackground = Color(0xFFE1E3DF),
    surface = Color(0xFF101411),
    onSurface = Color(0xFFE1E3DF),
    surfaceVariant = Color(0xFF404943),
    onSurfaceVariant = Color(0xFFBFC9C2),
    surfaceContainerLowest = Color(0xFF0B0F0C),
    surfaceContainerLow = Color(0xFF181C19),
    surfaceContainer = Color(0xFF1C201D),
    surfaceContainerHigh = Color(0xFF262B28),
    surfaceContainerHighest = Color(0xFF313532),
    outline = Color(0xFF8A938C),
    outlineVariant = Color(0xFF404943),
    inverseSurface = Color(0xFFE1E3DF),
    inverseOnSurface = Color(0xFF2E312F),
    inversePrimary = Color(0xFF0F6B4F)
)

/**
 * Money colours are not part of Material's scheme, and the old hard coded
 * green/red/amber were only legible on white. These carry a light and a dark
 * value each so an amount never disappears into its background.
 */
data class MoneyColors(
    val positive: Color,
    val positiveContainer: Color,
    val negative: Color,
    val negativeContainer: Color,
    val caution: Color,
    val cautionContainer: Color
)

private val LightMoney = MoneyColors(
    positive = Color(0xFF0F6B4F),
    positiveContainer = Color(0xFFD8F3E5),
    negative = Color(0xFFB3261E),
    negativeContainer = Color(0xFFFBE3E1),
    caution = Color(0xFF8A5A00),
    cautionContainer = Color(0xFFFBEBD2)
)

private val DarkMoney = MoneyColors(
    positive = Color(0xFF7BD8AE),
    positiveContainer = Color(0xFF12362A),
    negative = Color(0xFFFFB4AB),
    negativeContainer = Color(0xFF43201D),
    caution = Color(0xFFF2C078),
    cautionContainer = Color(0xFF3E3119)
)

val LocalMoneyColors = staticCompositionLocalOf { LightMoney }

/** Shorthand so screens can write `moneyColors.positive`. */
val moneyColors: MoneyColors
    @Composable @ReadOnlyComposable get() = LocalMoneyColors.current

/**
 * Whether Home/Accounts show real figures right now. Toggled from the top bar
 * and persisted via [dev.piyush.paisa.security.AppLock.setAmountsVisible] —
 * already behind the PIN lock, so this is a glance-proofing convenience, not
 * a second security boundary.
 */
val LocalAmountsVisible = compositionLocalOf { true }

private val PaisaShapes = Shapes(
    extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
    small = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
    medium = androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
    large = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
    extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(32.dp)
)

/** Lining, tabular figures, so a column of amounts lines up on the decimal point. */
private val tabular = "tnum"

private val base = Typography()
private val PaisaTypography = base.copy(
    displaySmall = base.displaySmall.copy(
        fontWeight = FontWeight.Bold, fontFeatureSettings = tabular, letterSpacing = (-1).sp
    ),
    headlineMedium = base.headlineMedium.copy(
        fontWeight = FontWeight.SemiBold, fontFeatureSettings = tabular
    ),
    headlineSmall = base.headlineSmall.copy(
        fontWeight = FontWeight.SemiBold, fontFeatureSettings = tabular
    ),
    titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    labelLarge = base.labelLarge.copy(fontWeight = FontWeight.Medium)
)

/** The style for any number the eye has to compare against another number. */
val numberStyle: TextStyle
    @Composable @ReadOnlyComposable
    get() = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = tabular)

@Composable
fun PaisaTheme(
    dark: Boolean = isSystemInDarkTheme(),
    // Off by default: the wallpaper palette fights the green/red that money
    // semantics depend on. Paisa's own scheme keeps the two in agreement.
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val scheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val ctx = androidx.compose.ui.platform.LocalContext.current
            if (dark) androidx.compose.material3.dynamicDarkColorScheme(ctx)
            else androidx.compose.material3.dynamicLightColorScheme(ctx)
        }
        dark -> DarkColors
        else -> LightColors
    }
    CompositionLocalProvider(LocalMoneyColors provides if (dark) DarkMoney else LightMoney) {
        MaterialTheme(
            colorScheme = scheme,
            typography = PaisaTypography,
            shapes = PaisaShapes,
            content = content
        )
    }
}

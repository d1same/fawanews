package sc.fawanews.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp

/** Near-black broadcast studio canvas with Clutch's electric cyan accent. */
object PlexColors {
    val canvas = Color(0xFF0A0C10)
    val sidebar = Color(0xFF11141B)
    val card = Color(0xFF171B24)
    val cardElevated = Color(0xFF212734)
    val cardArtworkTop = Color(0xFF1E2533)
    val cardArtworkBottom = Color(0xFF12161F)
    val accent = Color(0xFF00F2FC)
    val accentBright = Color(0xFF7CF8FF)
    val accentMuted = Color(0xFF00A9B5)
    val textPrimary = Color(0xFFF4F6FA)
    val textSecondary = Color(0xFF9AA3B2)
    val divider = Color(0xFF2A3140)
    val liveRed = Color(0xFFE53935)
    val comingSoonAmber = Color(0xFFFFB74D)
    val comingSoonSurface = Color(0xFF332612)
    val finalSlate = Color(0xFF2A3242)
    val badgeOverlay = Color(0xCC0D1118)
}

private val MobileDark = darkColorScheme(
    primary = PlexColors.accent,
    onPrimary = Color(0xFF0B1216),
    secondary = PlexColors.accentMuted,
    background = PlexColors.canvas,
    surface = PlexColors.card,
    onBackground = PlexColors.textPrimary,
    onSurface = PlexColors.textPrimary,
    surfaceVariant = PlexColors.cardElevated,
    outline = PlexColors.divider,
    error = PlexColors.liveRed,
    onError = Color.White,
)

private val TvDark = darkColorScheme(
    primary = PlexColors.accent,
    onPrimary = Color(0xFF0B1216),
    secondary = PlexColors.accentBright,
    background = PlexColors.canvas,
    surface = PlexColors.card,
    onBackground = PlexColors.textPrimary,
    onSurface = PlexColors.textPrimary,
    surfaceVariant = PlexColors.sidebar,
    outline = PlexColors.divider,
    error = PlexColors.liveRed,
    onError = Color.White,
)

private val TvTypography = Typography(
    displayLarge = TextStyle(fontSize = 44.sp, lineHeight = 50.sp),
    displayMedium = TextStyle(fontSize = 36.sp, lineHeight = 42.sp),
    displaySmall = TextStyle(fontSize = 30.sp, lineHeight = 36.sp),
    headlineLarge = TextStyle(fontSize = 26.sp, lineHeight = 32.sp),
    headlineMedium = TextStyle(fontSize = 22.sp, lineHeight = 28.sp),
    headlineSmall = TextStyle(fontSize = 20.sp, lineHeight = 26.sp),
    titleLarge = TextStyle(fontSize = 18.sp, lineHeight = 24.sp),
    titleMedium = TextStyle(fontSize = 15.sp, lineHeight = 20.sp),
    titleSmall = TextStyle(fontSize = 13.sp, lineHeight = 18.sp),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 13.sp, lineHeight = 18.sp),
    bodySmall = TextStyle(fontSize = 11.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontSize = 13.sp, lineHeight = 18.sp),
    labelMedium = TextStyle(fontSize = 11.sp, lineHeight = 16.sp),
    labelSmall = TextStyle(fontSize = 10.sp, lineHeight = 14.sp),
)

@Composable
fun ClutchTheme(
    tv: Boolean = false,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (tv) TvDark else MobileDark,
        typography = if (tv) TvTypography else Typography(),
        content = content,
    )
}

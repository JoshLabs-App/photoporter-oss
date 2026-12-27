package app.joshlabs.phonexfer

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Both phones wear the iOS Settings look: a grey grouped page, white rounded
 * groups, hairline separators, one accent colour. Android's wallpaper palette is
 * deliberately not used — the point is that the two builds are hard to tell
 * apart, and a palette that changes with the wallpaper cannot match anything.
 */
@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkScheme else LightScheme,
        typography = SettingsType,
        content = content,
    )
}

/** iOS `systemGreen`: on this platform a switch is never the accent colour. */
@Composable
internal fun switchOnColor(): Color =
    if (isSystemInDarkTheme()) Color(0xFF30D158) else Color(0xFF34C759)

/**
 * The slots that carry the look: `surface` is the page behind the groups,
 * `surfaceContainer` is a group itself, and `outlineVariant` is the hairline
 * between two rows of one group.
 */
private val LightScheme = lightColorScheme(
    primary = Color(0xFF006A6A),
    onPrimary = Color(0xFFFFFFFF),
    secondary = Color(0xFF006A6A),
    onSecondary = Color(0xFFFFFFFF),
    error = Color(0xFFFF3B30),
    onError = Color(0xFFFFFFFF),
    background = Color(0xFFF2F2F7),
    onBackground = Color(0xFF000000),
    surface = Color(0xFFF2F2F7),
    onSurface = Color(0xFF000000),
    surfaceVariant = Color(0xFFE5E5EA),
    onSurfaceVariant = Color(0xFF8E8E93),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFFFFFFF),
    surfaceContainerHighest = Color(0xFFFFFFFF),
    outline = Color(0xFF8E8E93),
    outlineVariant = Color(0xFFC6C6C8),
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFF4CDADA),
    onPrimary = Color(0xFF003737),
    secondary = Color(0xFF4CDADA),
    onSecondary = Color(0xFF003737),
    error = Color(0xFFFF453A),
    onError = Color(0xFF000000),
    background = Color(0xFF000000),
    onBackground = Color(0xFFFFFFFF),
    surface = Color(0xFF000000),
    onSurface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFF2C2C2E),
    onSurfaceVariant = Color(0xFF8E8E93),
    surfaceContainerLowest = Color(0xFF1C1C1E),
    surfaceContainerLow = Color(0xFF1C1C1E),
    surfaceContainer = Color(0xFF1C1C1E),
    surfaceContainerHigh = Color(0xFF1C1C1E),
    surfaceContainerHighest = Color(0xFF1C1C1E),
    outline = Color(0xFF8E8E93),
    outlineVariant = Color(0xFF38383A),
)

/**
 * iOS text sizes, in the Material slots that our screens actually reach for: a
 * 34pt large title, 17pt rows, 15pt secondary lines, 13pt group headers and
 * footers. The typeface stays the system one on each phone.
 */
private val SettingsType = Typography().let { base ->
    base.copy(
        headlineLarge = base.headlineLarge.copy(fontSize = 34.sp, lineHeight = 41.sp, fontWeight = FontWeight.Bold),
        // What a large title wears until it collapses into `titleLarge`.
        headlineMedium = base.headlineMedium.copy(fontSize = 34.sp, lineHeight = 41.sp, fontWeight = FontWeight.Bold),
        titleLarge = base.titleLarge.copy(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
        bodyLarge = base.bodyLarge.copy(fontSize = 17.sp, lineHeight = 22.sp),
        bodyMedium = base.bodyMedium.copy(fontSize = 15.sp, lineHeight = 20.sp),
        bodySmall = base.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
        labelLarge = base.labelLarge.copy(fontSize = 17.sp, lineHeight = 22.sp),
        labelMedium = base.labelMedium.copy(fontSize = 13.sp, lineHeight = 18.sp),
    )
}

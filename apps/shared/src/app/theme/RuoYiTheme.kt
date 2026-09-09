package im.hikaru.ruoyi.client.app.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val RuoYiLightColorScheme: ColorScheme = lightColorScheme(
    primary = Color(0xFF1D4ED8),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE8FF),
    onPrimaryContainer = Color(0xFF001A42),
    secondary = Color(0xFF475569),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE2E8F0),
    onSecondaryContainer = Color(0xFF1E293B),
    background = Color(0xFFF8FAFC),
    onBackground = Color(0xFF0F172A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFEFF3F8),
    onSurfaceVariant = Color(0xFF475569),
    outline = Color(0xFF94A3B8),
    outlineVariant = Color(0xFFD8E0EA),
)

private val RuoYiDarkColorScheme: ColorScheme = darkColorScheme(
    primary = Color(0xFFB4C5FF),
    onPrimary = Color(0xFF002E6D),
    primaryContainer = Color(0xFF1F4C97),
    onPrimaryContainer = Color(0xFFDCE8FF),
    secondary = Color(0xFFC3CBD8),
    onSecondary = Color(0xFF2A3442),
    secondaryContainer = Color(0xFF3D4757),
    onSecondaryContainer = Color(0xFFDFE7F4),
    background = Color(0xFF101827),
    onBackground = Color(0xFFE2E8F0),
    surface = Color(0xFF172033),
    onSurface = Color(0xFFE2E8F0),
    surfaceVariant = Color(0xFF263247),
    onSurfaceVariant = Color(0xFFC3CBD8),
    outline = Color(0xFF8D99AA),
    outlineVariant = Color(0xFF3F4B60),
)

@Composable
fun RuoYiTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) RuoYiDarkColorScheme else RuoYiLightColorScheme,
        content = content,
    )
}

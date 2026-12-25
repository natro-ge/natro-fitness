package app.gymlog.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.gymlog.R
import app.gymlog.data.HeatState

/** The muscle heat map's reds, the same as Natro's Gym panel (its desktop/src/GymHeat.svelte). */
@Immutable
data class HeatColors(
    val body: Color,
    val none: Color,
    val underLow: Color,
    val underHigh: Color,
    val inRange: Color,
    val over: Color,
    val edge: Color,
) {
    fun of(state: HeatState): Color = when (state) {
        HeatState.NONE -> none
        HeatState.UNDER_LOW -> underLow
        HeatState.UNDER_HIGH -> underHigh
        HeatState.IN -> inRange
        HeatState.OVER -> over
    }
}

/**
 * "Chalk and plates": gym materials instead of wallpaper colours. Chalk-white in light mode,
 * rubber-floor charcoal in dark, iron for text, one accent (the blue of a 20 kg plate).
 * The other plate colours appear only where they mean plates.
 */
@Immutable
data class GymColors(
    val chalk: Color,
    val surface: Color,
    val iron: Color,
    val iron2: Color,
    val dust: Color,
    val line: Color,
    val plate: Color,
    val onPlate: Color,
    val plateWash: Color,
    val heat: List<Color>,
    val heatMap: HeatColors,
    val p25: Color,
    val p20: Color,
    val p15: Color,
    val p10: Color,
    val p5: Color,
    val good: Color,
    val warn: Color,
    val dark: Boolean,
)

private val Light = GymColors(
    chalk = Color(0xFFEEF0EC),
    surface = Color(0xFFF8F9F6),
    iron = Color(0xFF1B1E21),
    iron2 = Color(0xFF4B5157),
    dust = Color(0xFF82888E),
    line = Color(0xFFD9DDD7),
    plate = Color(0xFF2A55C9),
    onPlate = Color(0xFFFFFFFF),
    plateWash = Color(0x1F2A55C9),
    heat = listOf(
        Color(0xFFC9CEC8), Color(0xFFB7D3F6), Color(0xFF86B6EF),
        Color(0xFF5598E7), Color(0xFF256ABF), Color(0xFF104281),
    ),
    heatMap = HeatColors(
        body = Color(0xFFA7AAB0), none = Color(0xFFF1E1E1), underLow = Color(0xFFECC3C3), underHigh = Color(0xFFE08B8F),
        inRange = Color(0xFFC8232C), over = Color(0xFF7F0B12), edge = Color(0xFFFFFFFF),
    ),
    p25 = Color(0xFFD33A2F),
    p20 = Color(0xFF2A55C9),
    p15 = Color(0xFFE8AC00),
    p10 = Color(0xFF1F9A4B),
    p5 = Color(0xFFF7F7F5),
    good = Color(0xFF0F7A2E),
    warn = Color(0xFFA86A00),
    dark = false,
)

private val Dark = GymColors(
    chalk = Color(0xFF121315),
    surface = Color(0xFF1B1D20),
    iron = Color(0xFFECEEEB),
    iron2 = Color(0xFFB8BDC2),
    dust = Color(0xFF80868C),
    line = Color(0xFF2C2F33),
    plate = Color(0xFF5B82EA),
    onPlate = Color(0xFF0B0F1A),
    plateWash = Color(0x2E5B82EA),
    heat = listOf(
        Color(0xFF33373C), Color(0xFF184F95), Color(0xFF1C5CAB),
        Color(0xFF2A78D6), Color(0xFF5598E7), Color(0xFF9EC5F4),
    ),
    heatMap = HeatColors(
        body = Color(0xFF55585E), none = Color(0xFF6E6466), underLow = Color(0xFF8A4B50), underHigh = Color(0xFFB8333B),
        inRange = Color(0xFFE5383F), over = Color(0xFFFF7A7A), edge = Color(0xFF3E4146),
    ),
    p25 = Color(0xFFD33A2F),
    p20 = Color(0xFF5B82EA),
    p15 = Color(0xFFE8AC00),
    p10 = Color(0xFF1F9A4B),
    p5 = Color(0xFFD9DAD6),
    good = Color(0xFF3CCF6A),
    warn = Color(0xFFF0B429),
    dark = true,
)

val LocalGymColors = staticCompositionLocalOf { Light }

/** Shorthand: `Gym.colors.plate`. */
object Gym {
    val colors: GymColors @Composable get() = LocalGymColors.current
}

val Barlow = FontFamily(
    Font(R.font.barlow_regular, FontWeight.Normal),
    Font(R.font.barlow_medium, FontWeight.Medium),
    Font(R.font.barlow_semibold, FontWeight.SemiBold),
    Font(R.font.barlow_semibold, FontWeight.Bold),
)

val BarlowCondensed = FontFamily(
    Font(R.font.barlow_condensed_medium, FontWeight.Normal),
    Font(R.font.barlow_condensed_medium, FontWeight.Medium),
    Font(R.font.barlow_condensed_semibold, FontWeight.SemiBold),
    Font(R.font.barlow_condensed_bold, FontWeight.Bold),
)

private fun display(size: Int, weight: FontWeight = FontWeight.Bold, line: Int = (size * 1.1).toInt()) =
    TextStyle(fontFamily = BarlowCondensed, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp)

private fun body(size: Float, weight: FontWeight = FontWeight.Normal, line: Float = size * 1.4f) =
    TextStyle(fontFamily = Barlow, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp)

private val GymTypography = Typography(
    displayLarge = display(64, line = 60),
    displayMedium = display(52, line = 50),
    displaySmall = display(40, line = 40),
    headlineLarge = display(34),
    headlineMedium = display(28),
    headlineSmall = display(24),
    titleLarge = display(22, FontWeight.SemiBold),
    titleMedium = body(16f, FontWeight.SemiBold),
    titleSmall = body(14f, FontWeight.SemiBold),
    bodyLarge = body(16f),
    bodyMedium = body(14f),
    bodySmall = body(12.5f, FontWeight.Normal, 17f),
    labelLarge = body(14f, FontWeight.SemiBold),
    labelMedium = body(12f, FontWeight.Medium),
    labelSmall = body(11f, FontWeight.Medium),
)

/** Big condensed number style, e.g. "45 kg × 8". */
val NumberStyle = TextStyle(fontFamily = BarlowCondensed, fontWeight = FontWeight.Bold)

@Composable
fun GymTheme(content: @Composable () -> Unit) {
    val c = if (isSystemInDarkTheme()) Dark else Light
    val scheme = if (c.dark) {
        darkColorScheme(
            primary = c.plate, onPrimary = c.onPlate,
            primaryContainer = c.plateWash, onPrimaryContainer = c.iron,
            secondary = c.iron2, onSecondary = c.chalk,
            secondaryContainer = Color(0xFF26324F), onSecondaryContainer = c.iron,
            tertiary = c.good,
            background = c.chalk, onBackground = c.iron,
            surface = c.chalk, onSurface = c.iron,
            surfaceVariant = Color(0xFF24272B), onSurfaceVariant = c.iron2,
            surfaceContainerLowest = c.chalk, surfaceContainerLow = c.surface,
            surfaceContainer = c.surface, surfaceContainerHigh = c.surface,
            surfaceContainerHighest = Color(0xFF222428),
            outline = Color(0xFF3A3E43), outlineVariant = c.line,
            error = Color(0xFFF2756A), onError = Color(0xFF1B0B09),
            inverseSurface = c.iron, inverseOnSurface = c.chalk,
        )
    } else {
        lightColorScheme(
            primary = c.plate, onPrimary = c.onPlate,
            primaryContainer = Color(0xFFDCE4F6), onPrimaryContainer = c.iron,
            secondary = c.iron2, onSecondary = c.chalk,
            secondaryContainer = Color(0xFFDCE4F6), onSecondaryContainer = c.iron,
            tertiary = c.good,
            background = c.chalk, onBackground = c.iron,
            surface = c.chalk, onSurface = c.iron,
            surfaceVariant = Color(0xFFE4E7E2), onSurfaceVariant = c.iron2,
            surfaceContainerLowest = Color.White, surfaceContainerLow = c.surface,
            surfaceContainer = c.surface, surfaceContainerHigh = c.surface,
            surfaceContainerHighest = Color(0xFFE7EAE5),
            outline = Color(0xFFBFC4BD), outlineVariant = c.line,
            error = Color(0xFFB3261E), onError = Color.White,
            inverseSurface = c.iron, inverseOnSurface = c.chalk,
        )
    }
    CompositionLocalProvider(LocalGymColors provides c) {
        MaterialTheme(
            colorScheme = scheme,
            typography = GymTypography,
            shapes = Shapes(
                extraSmall = RoundedCornerShape(8.dp),
                small = RoundedCornerShape(10.dp),
                medium = RoundedCornerShape(14.dp),
                large = RoundedCornerShape(16.dp),
                extraLarge = RoundedCornerShape(24.dp),
            ),
            content = content,
        )
    }
}

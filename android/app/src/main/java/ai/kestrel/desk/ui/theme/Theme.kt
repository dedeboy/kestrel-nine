package ai.kestrel.desk.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.kestrel.desk.R

object K {
    val Void = Color(0xFF070A0F)
    val Deep = Color(0xFF0A1017)
    val Surface = Color(0xFF0E151E)
    val Surface2 = Color(0xFF141E2A)
    val Surface3 = Color(0xFF1B2836)
    val Line = Color(0xFF223142)
    val LineSoft = Color(0xFF172331)
    val Bone = Color(0xFFF4EFE3)
    val Muted = Color(0xFF8D9AAA)
    val Faint = Color(0xFF5E6C7C)
    val Amber = Color(0xFFF7B955)
    val AmberDeep = Color(0xFF7A4B0E)
    val Mint = Color(0xFF55E6B8)
    val Coral = Color(0xFFFF6B6B)
    val Blue = Color(0xFF7AA2FF)
    val Violet = Color(0xFFB69CFF)
}

val SpaceGrotesk = FontFamily(
    Font(R.font.space_grotesk, FontWeight.Normal, FontStyle.Normal),
    Font(R.font.space_grotesk, FontWeight.Medium, FontStyle.Normal),
    Font(R.font.space_grotesk, FontWeight.SemiBold, FontStyle.Normal),
    Font(R.font.space_grotesk, FontWeight.Bold, FontStyle.Normal),
    Font(R.font.space_grotesk, FontWeight.ExtraBold, FontStyle.Normal),
)

val JetBrainsMono = FontFamily(
    Font(R.font.jetbrains_mono, FontWeight.Normal, FontStyle.Normal),
    Font(R.font.jetbrains_mono, FontWeight.Medium, FontStyle.Normal),
    Font(R.font.jetbrains_mono, FontWeight.SemiBold, FontStyle.Normal),
    Font(R.font.jetbrains_mono, FontWeight.Bold, FontStyle.Normal),
)

private val KestrelScheme = darkColorScheme(
    primary = K.Amber,
    onPrimary = K.Void,
    primaryContainer = K.AmberDeep,
    onPrimaryContainer = K.Bone,
    secondary = K.Mint,
    onSecondary = K.Void,
    tertiary = K.Blue,
    onTertiary = K.Void,
    background = K.Void,
    onBackground = K.Bone,
    surface = K.Surface,
    onSurface = K.Bone,
    surfaceVariant = K.Surface2,
    onSurfaceVariant = K.Muted,
    outline = K.Line,
    outlineVariant = K.LineSoft,
    error = K.Coral,
    onError = K.Void,
    surfaceContainer = K.Surface,
    surfaceContainerLow = K.Deep,
    surfaceContainerHigh = K.Surface2,
    surfaceContainerHighest = K.Surface3,
    scrim = Color(0xCC000000),
)

private val KestrelType = Typography(
    displayLarge = TextStyle(fontFamily = SpaceGrotesk, fontWeight = FontWeight.Bold, fontSize = 44.sp, lineHeight = 46.sp, letterSpacing = (-1.8).sp, color = K.Bone),
    displayMedium = TextStyle(fontFamily = SpaceGrotesk, fontWeight = FontWeight.Bold, fontSize = 34.sp, lineHeight = 38.sp, letterSpacing = (-1.2).sp, color = K.Bone),
    headlineLarge = TextStyle(fontFamily = SpaceGrotesk, fontWeight = FontWeight.Bold, fontSize = 27.sp, lineHeight = 32.sp, letterSpacing = (-0.7).sp, color = K.Bone),
    headlineMedium = TextStyle(fontFamily = SpaceGrotesk, fontWeight = FontWeight.SemiBold, fontSize = 21.sp, lineHeight = 26.sp, letterSpacing = (-0.4).sp, color = K.Bone),
    titleLarge = TextStyle(fontFamily = SpaceGrotesk, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 23.sp, color = K.Bone),
    titleMedium = TextStyle(fontFamily = SpaceGrotesk, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp, color = K.Bone),
    titleSmall = TextStyle(fontFamily = SpaceGrotesk, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 18.sp, color = K.Bone),
    bodyLarge = TextStyle(fontFamily = SpaceGrotesk, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 22.sp, color = K.Bone),
    bodyMedium = TextStyle(fontFamily = SpaceGrotesk, fontWeight = FontWeight.Normal, fontSize = 13.5.sp, lineHeight = 19.sp, color = K.Bone),
    bodySmall = TextStyle(fontFamily = SpaceGrotesk, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 17.sp, color = K.Muted),
    labelLarge = TextStyle(fontFamily = SpaceGrotesk, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 16.sp, letterSpacing = 0.2.sp, color = K.Bone),
    labelMedium = TextStyle(fontFamily = SpaceGrotesk, fontWeight = FontWeight.Medium, fontSize = 11.5.sp, lineHeight = 15.sp, letterSpacing = 0.3.sp, color = K.Muted),
    labelSmall = TextStyle(fontFamily = JetBrainsMono, fontWeight = FontWeight.Medium, fontSize = 10.sp, lineHeight = 13.sp, letterSpacing = 0.8.sp, color = K.Muted),
)

private val KestrelShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp),
)

@Composable
fun KestrelTheme(content: @Composable () -> Unit) {
    @Suppress("UNUSED_VARIABLE")
    val dark = isSystemInDarkTheme()
    MaterialTheme(
        colorScheme = KestrelScheme,
        typography = KestrelType,
        shapes = KestrelShapes,
        content = content,
    )
}

package app.kisscut.keys.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kisscut.keys.R

// ---------------------------------------------------------------------------------------------
// Raw tokens from docs/UI_SPEC.md ("Kisscut"). The only place hex values may appear.
// Note: "Ink" names two different colors in the spec: the dark background (#0F0E15) and the
// light-mode text (#14131C). They are kept apart here as DarkInk and LightInk.
// ---------------------------------------------------------------------------------------------

internal object DieCutDark {
    val Ink = Color(0xFF0F0E15)
    val Surface = Color(0xFF181722)
    val Raised = Color(0xFF211F2E)
    val Line = Color(0xFF2D2B3D)
    val Text = Color(0xFFF5F4FB)
    val Muted = Color(0xFFA9A7BC)
    val Danger = Color(0xFFFF8A7A)
    val Dashed = Color(0xFF4A4860)
    val FavoriteTint = Color(0xFF3A1B2E)

    /** Soft tile fills behind stickers (lime, violet, coral, sky, pink, yellow, mint, orange). */
    val TileTints = listOf(
        Color(0xFF252A14), Color(0xFF24203F), Color(0xFF3A1F1A), Color(0xFF17293A),
        Color(0xFF3A1B2E), Color(0xFF3A3012), Color(0xFF123229), Color(0xFF3A2412),
    )
}

internal object DieCutLight {
    val Paper = Color(0xFFF7F6FB)
    val Surface = Color(0xFFFFFFFF)
    val Raised = Color(0xFFECEAF4)
    val Line = Color(0xFFDDDAEA)
    val Ink = Color(0xFF14131C)
    val Muted = Color(0xFF5E5C72)
    val Olive = Color(0xFF4D6B00)
    val VioletIcon = Color(0xFF5B4BD6)
    val Danger = Color(0xFFB3261E)
    val Dashed = Color(0xFFC4C1D6)
    val FavoriteTint = Color(0xFFFFD3E8)

    /** Pastel versions of the dark tile fills, same order. */
    val TileTints = listOf(
        Color(0xFFE8F2BC), Color(0xFFDCD7FA), Color(0xFFFFD9CE), Color(0xFFCDEBFA),
        Color(0xFFFFD3E8), Color(0xFFFFEFB0), Color(0xFFC6F2E3), Color(0xFFFFE0BD),
    )
}

internal object DieCutShared {
    val Lime = Color(0xFFC8F23D)
    val Violet = Color(0xFF9B8CFF)
    val StickerInk = Color(0xFF14131C)
    val White = Color(0xFFFFFFFF)
    val Heart = Color(0xFFFF6FB5)
}

/** Face colors of the decorative stickers on the Keyboard setup board (sky, coral, violet, lime, yellow). */
val SetupFaceColors = listOf(
    Color(0xFF5CC8FF), Color(0xFFFF7A59), DieCutShared.Violet, DieCutShared.Lime, Color(0xFFFFD23F),
)

// ---------------------------------------------------------------------------------------------
// Extras: tokens Material 3 has no role for. Read via StickersTheme.colors.
// ---------------------------------------------------------------------------------------------

@Immutable
data class StickerColors(
    val raised: Color,
    val line: Color,
    val muted: Color,
    /** Lime fill for buttons and the active pill. */
    val lime: Color,
    /** Text or icon on a lime fill. */
    val onLime: Color,
    /** Lime used as text or icon: Lime in dark, Olive in light. */
    val accentText: Color,
    /** Selection ring and check badge: Lime in dark, Olive in light. */
    val selection: Color,
    /** Check mark drawn on the selection badge. */
    val onSelection: Color,
    val violet: Color,
    /** Violet icon tiles (Settings): #9B8CFF dark, #5B4BD6 light. */
    val violetIcon: Color,
    val danger: Color,
    /** Sticker eyes and mouth. */
    val stickerInk: Color,
    /** Sticker cut line. */
    val cutLine: Color,
    /** Shadow alpha under stickers: about 40% dark, 25% light. */
    val stickerShadowAlpha: Float,
    /** Tile fills behind stickers; picked by sticker id so a sticker keeps its color. */
    val tileTints: List<Color>,
    /** Dashed "New" outlines. */
    val dashed: Color,
    /** Favorites icon circle and the heart on it. */
    val favoriteTint: Color,
    val heart: Color,
    /** Small dark badges on tiles ("GIF", "MOST USED"). */
    val badgeFill: Color,
    val badgeText: Color,
    /** Keyboard panel background (Keyboard board): #14131C dark, white light. */
    val keyboardPanel: Color,
    /** Lime-tinted card fill (Settings keyboard card). */
    val limeTint: Color,
)

internal val DarkStickerColors = StickerColors(
    raised = DieCutDark.Raised,
    line = DieCutDark.Line,
    muted = DieCutDark.Muted,
    lime = DieCutShared.Lime,
    onLime = DieCutDark.Ink,
    accentText = DieCutShared.Lime,
    selection = DieCutShared.Lime,
    onSelection = DieCutDark.Ink,
    violet = DieCutShared.Violet,
    violetIcon = DieCutShared.Violet,
    danger = DieCutDark.Danger,
    stickerInk = DieCutShared.StickerInk,
    cutLine = DieCutShared.White,
    stickerShadowAlpha = 0.40f,
    tileTints = DieCutDark.TileTints,
    dashed = DieCutDark.Dashed,
    favoriteTint = DieCutDark.FavoriteTint,
    heart = DieCutShared.Heart,
    badgeFill = DieCutDark.Ink,
    badgeText = DieCutDark.Text,
    keyboardPanel = DieCutShared.StickerInk,
    limeTint = DieCutShared.Lime.copy(alpha = 0.14f),
)

internal val LightStickerColors = StickerColors(
    raised = DieCutLight.Raised,
    line = DieCutLight.Line,
    muted = DieCutLight.Muted,
    lime = DieCutShared.Lime,
    onLime = DieCutLight.Ink,
    accentText = DieCutLight.Olive,
    selection = DieCutLight.Olive,
    onSelection = DieCutShared.White,
    violet = DieCutShared.Violet,
    violetIcon = DieCutLight.VioletIcon,
    danger = DieCutLight.Danger,
    stickerInk = DieCutShared.StickerInk,
    cutLine = DieCutShared.White,
    stickerShadowAlpha = 0.25f,
    tileTints = DieCutLight.TileTints,
    dashed = DieCutLight.Dashed,
    favoriteTint = DieCutLight.FavoriteTint,
    heart = DieCutShared.Heart,
    badgeFill = DieCutLight.Ink,
    badgeText = DieCutDark.Text,
    keyboardPanel = DieCutLight.Surface,
    limeTint = DieCutShared.Lime.copy(alpha = 0.30f),
)

// ---------------------------------------------------------------------------------------------
// Material 3 color schemes (one scheme swapped, not two sets of screens).
// ---------------------------------------------------------------------------------------------

internal val DarkScheme: ColorScheme = darkColorScheme(
    primary = DieCutShared.Lime,
    onPrimary = DieCutDark.Ink,
    secondary = DieCutShared.Violet,
    onSecondary = DieCutDark.Ink,
    background = DieCutDark.Ink,
    onBackground = DieCutDark.Text,
    surface = DieCutDark.Surface,
    onSurface = DieCutDark.Text,
    surfaceVariant = DieCutDark.Raised,
    onSurfaceVariant = DieCutDark.Muted,
    surfaceContainer = DieCutDark.Raised,
    // Selected chip and selected segment use the inverted fill.
    inverseSurface = DieCutDark.Text,
    inverseOnSurface = DieCutDark.Ink,
    outline = DieCutDark.Line,
    outlineVariant = DieCutDark.Line,
    error = DieCutDark.Danger,
    onError = DieCutDark.Ink,
)

internal val LightScheme: ColorScheme = lightColorScheme(
    primary = DieCutShared.Lime,
    onPrimary = DieCutLight.Ink,
    secondary = DieCutShared.Violet,
    onSecondary = DieCutLight.Ink,
    background = DieCutLight.Paper,
    onBackground = DieCutLight.Ink,
    surface = DieCutLight.Surface,
    onSurface = DieCutLight.Ink,
    surfaceVariant = DieCutLight.Raised,
    onSurfaceVariant = DieCutLight.Muted,
    surfaceContainer = DieCutLight.Raised,
    inverseSurface = DieCutLight.Ink,
    inverseOnSurface = DieCutDark.Text,
    outline = DieCutLight.Line,
    outlineVariant = DieCutLight.Line,
    error = DieCutLight.Danger,
    onError = DieCutShared.White,
)

fun stickerColorScheme(dark: Boolean): ColorScheme = if (dark) DarkScheme else LightScheme

fun stickerColors(dark: Boolean): StickerColors = if (dark) DarkStickerColors else LightStickerColors

// ---------------------------------------------------------------------------------------------
// Type: bundled variable fonts (offline), Gabarito for titles and buttons,
// Atkinson Hyperlegible Next for body and labels.
// ---------------------------------------------------------------------------------------------

private fun titleFont(weight: Int) = Font(
    resId = R.font.gabarito,
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

private fun bodyFont(weight: Int) = Font(
    resId = R.font.atkinson_hyperlegible_next,
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

val TitleFont = FontFamily(titleFont(700), titleFont(800))
val BodyFont = FontFamily(bodyFont(500), bodyFont(600), bodyFont(700))

/** Named styles from UI_SPEC. Also mapped into Material 3 [Typography] below. */
object StickerType {
    val Title = TextStyle(
        fontFamily = TitleFont,
        fontWeight = FontWeight(800),
        fontSize = 36.sp,
        letterSpacing = (-1).sp,
    )
    val Heading = TextStyle(fontFamily = TitleFont, fontWeight = FontWeight(700), fontSize = 18.sp)
    val Body = TextStyle(fontFamily = BodyFont, fontWeight = FontWeight(600), fontSize = 15.sp)
    val Label = TextStyle(fontFamily = BodyFont, fontWeight = FontWeight(700), fontSize = 12.sp)
    val Button = TextStyle(fontFamily = TitleFont, fontWeight = FontWeight(800), fontSize = 15.sp)
}

internal val StickerTypography = Typography(
    headlineLarge = StickerType.Title,
    titleLarge = StickerType.Heading,
    bodyLarge = StickerType.Body,
    bodyMedium = StickerType.Body,
    labelLarge = StickerType.Button,
    labelMedium = StickerType.Label,
    labelSmall = StickerType.Label,
)

// ---------------------------------------------------------------------------------------------
// Shape
// ---------------------------------------------------------------------------------------------

object StickerShapes {
    val Tile = RoundedCornerShape(20.dp)
    val Card = RoundedCornerShape(26.dp)
    val Sheet = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)
    val Pill = RoundedCornerShape(percent = 50)
}

object StickerSizes {
    val NavBarHeight = 68.dp
    val NavItem = 52.dp
    /** Room left under scrolling content so the floating nav never covers the last row. */
    val NavClearance = 108.dp
    val PrimaryButtonHeight = 44.dp
    val ChipHeight = 36.dp
    val MinTouchTarget = 48.dp
}

// ---------------------------------------------------------------------------------------------
// Theme entry point
// ---------------------------------------------------------------------------------------------

private val LocalStickerColors = staticCompositionLocalOf { DarkStickerColors }

/** Follows the system setting by default. A forced theme (Settings) is added in M5. */
@Composable
fun StickersTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalStickerColors provides stickerColors(dark)) {
        MaterialTheme(
            colorScheme = stickerColorScheme(dark),
            typography = StickerTypography,
            content = content,
        )
    }
}

object StickersTheme {
    val colors: StickerColors
        @Composable @ReadOnlyComposable
        get() = LocalStickerColors.current
}

package app.ocmobile.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.ocmobile.R
import androidx.compose.ui.unit.Density
import app.ocmobile.Graph

@Immutable
class OcColors(
    val isDark: Boolean,
    val bg: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val text: Color,
    val textDim: Color,
    val border: Color,
    val accent: Color,
    val link: Color,
    val toggleOn: Color,
    val progressTrack: Color,
    val progressFill: Color,
    val danger: Color,
    val ok: Color,
    val warn: Color,
    val userBubble: Color,
    val codeBg: Color,
    val scrim: Color,
)

// The palette is taken from screenshots of mobile Claude: warm near-black, graphite cards,
// coral accent and blue indicators.
val DarkColors = OcColors(
    isDark = true,
    bg = Color(0xFF050B18), surface = Color(0xFF0C1528), surfaceHigh = Color(0xFF15213A),
    text = Color(0xFFF3F6FF), textDim = Color(0xFF8E9CBB), border = Color(0xFF1E2D4A),
    accent = Color(0xFFFF3FA4), link = Color(0xFFFF7AC0), toggleOn = Color(0xFFFF2D8F),
    progressTrack = Color(0xFF16233F), progressFill = Color(0xFFFF3FA4),
    danger = Color(0xFFFF6B7A), ok = Color(0xFF5CD6B0), warn = Color(0xFFFFC857),
    userBubble = Color(0xFF111C33), codeBg = Color(0xFF081022), scrim = Color(0x99000000),
)

val LightColors = OcColors(
    isDark = false,
    bg = Color(0xFFFFF7FB), surface = Color(0xFFFBEAF2), surfaceHigh = Color(0xFFF3D9E7),
    text = Color(0xFF10182A), textDim = Color(0xFF565F75), border = Color(0xFFE8CEDD),
    accent = Color(0xFFFF2D8F), link = Color(0xFFD6247A), toggleOn = Color(0xFFFF3FA4),
    progressTrack = Color(0xFFF7D3E5), progressFill = Color(0xFFFF3FA4),
    danger = Color(0xFFC8433B), ok = Color(0xFF2E8B57), warn = Color(0xFFB87A10),
    userBubble = Color(0xFFFBE3EF), codeBg = Color(0xFFFDF0F6), scrim = Color(0x66000000),
)

// OpenCode desktop: tokens taken from the app's stylesheets (dark #151515, text #ededed, accent #9dbefe, Inter).
val DesktopDark = OcColors(
    isDark = true,
    bg = Color(0xFF151515), surface = Color(0xFF1C1C1C), surfaceHigh = Color(0xFF262626),
    text = Color(0xFFEDEDED), textDim = Color(0xFF9B9B9B), border = Color(0xFF2C2C2C),
    accent = Color(0xFF9DBEFE), link = Color(0xFF9DBEFE), toggleOn = Color(0xFF5B8DEF),
    progressTrack = Color(0xFF091F52), progressFill = Color(0xFF9DBEFE),
    danger = Color(0xFFFC533A), ok = Color(0xFF35C02D), warn = Color(0xFFF5B238),
    userBubble = Color(0xFF222222), codeBg = Color(0xFF101010), scrim = Color(0x99000000),
)

val DesktopLight = OcColors(
    isDark = false,
    bg = Color(0xFFFCFCFC), surface = Color(0xFFF4F4F4), surfaceHigh = Color(0xFFEAEAEA),
    text = Color(0xFF171717), textDim = Color(0xFF6F6F6F), border = Color(0xFFDADADA),
    accent = Color(0xFF3D6FE8), link = Color(0xFF3D6FE8), toggleOn = Color(0xFF3D6FE8),
    progressTrack = Color(0xFFECF3FF), progressFill = Color(0xFF3D6FE8),
    danger = Color(0xFFD93A22), ok = Color(0xFF2A9D24), warn = Color(0xFFB87A10),
    userBubble = Color(0xFFF0F0F0), codeBg = Color(0xFFF4F4F4), scrim = Color(0x66000000),
)

// OpenCode in the terminal: near-black, peach accent and a blue bar on the left, like the TUI.
val TerminalDark = OcColors(
    isDark = true,
    bg = Color(0xFF0A0A0A), surface = Color(0xFF141414), surfaceHigh = Color(0xFF1E1E1E),
    text = Color(0xFFEEEEEE), textDim = Color(0xFF808080), border = Color(0xFF3C3C3C),
    accent = Color(0xFFFAB283), link = Color(0xFF5C9CF5), toggleOn = Color(0xFF5C9CF5),
    progressTrack = Color(0xFF14243E), progressFill = Color(0xFF5C9CF5),
    danger = Color(0xFFE06C75), ok = Color(0xFF7FD88F), warn = Color(0xFFF5A742),
    userBubble = Color(0xFF141414), codeBg = Color(0xFF0F0F0F), scrim = Color(0x99000000),
)

val TerminalLight = OcColors(
    isDark = false,
    bg = Color(0xFFFFFFFF), surface = Color(0xFFF3F3F3), surfaceHigh = Color(0xFFE8E8E8),
    text = Color(0xFF1A1A1A), textDim = Color(0xFF8A8A8A), border = Color(0xFFC8C8C8),
    accent = Color(0xFFD68C27), link = Color(0xFF3B7DD8), toggleOn = Color(0xFF3B7DD8),
    progressTrack = Color(0xFFDCE8F8), progressFill = Color(0xFF3B7DD8),
    danger = Color(0xFFD1383D), ok = Color(0xFF3D9A57), warn = Color(0xFFB87A10),
    userBubble = Color(0xFFF3F3F3), codeBg = Color(0xFFF3F3F3), scrim = Color(0x66000000),
)

val InterFamily = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_semibold, FontWeight.Bold),
)

/** Serif for replies and headings in the Claude edition: Source Serif 4 (OFL), the closest to Claude's font. */
val SerifFamily = FontFamily(
    Font(R.font.source_serif_regular, FontWeight.Normal),
    Font(R.font.source_serif_semibold, FontWeight.Medium),
    Font(R.font.source_serif_semibold, FontWeight.SemiBold),
    Font(R.font.source_serif_semibold, FontWeight.Bold),
)
val SerifDisplay = FontFamily(Font(R.font.source_serif_display, FontWeight.Normal), Font(R.font.source_serif_semibold, FontWeight.SemiBold))

val LocalOc = staticCompositionLocalOf { DarkColors }

object Oc {
    val c: OcColors @Composable @ReadOnlyComposable get() = LocalOc.current

    /** Headings are serif, like Claude; in "System" the system font. */
    val edition: String @Composable @ReadOnlyComposable get() = Graph.prefs.edition
    val terminal: Boolean @Composable @ReadOnlyComposable get() = Graph.prefs.edition == "terminal"
    val desktop: Boolean @Composable @ReadOnlyComposable get() = Graph.prefs.edition == "desktop"

    /** The current look (palettes, fonts, message style). */
    val look: Look @Composable @ReadOnlyComposable get() = Looks.of(Graph.prefs.edition)
    /** Eliane in the new design (paper and ink); false in Eliane classic and in the other looks. */
    val almost: Boolean @Composable @ReadOnlyComposable get() = Graph.prefs.edition == "cloud" && Graph.prefs.cloudStyle != "classic"
    /** The Claude frame: every look except Terminal and Desktop. */
    val claudeLike: Boolean @Composable @ReadOnlyComposable get() = Looks.of(Graph.prefs.edition).frame == "claude"

    val heading: FontFamily
        @Composable @ReadOnlyComposable get() = when (Graph.prefs.edition) {
            "terminal" -> FontFamily.Monospace
            "desktop", "chatgpt", "kimi", "cloud" -> InterFamily
            else -> if (Graph.prefs.fontStyle == "default") SerifDisplay else FontFamily.Default
        }
    val body: FontFamily
        @Composable @ReadOnlyComposable get() = when (Graph.prefs.edition) {
            "terminal" -> FontFamily.Monospace
            else -> if (Graph.prefs.fontStyle == "default" || Graph.prefs.edition != "claude") InterFamily else FontFamily.Default
        }
    /** Reply font: the one picked in settings, else serif in Claude. */
    val reply: FontFamily
        @Composable @ReadOnlyComposable get() = when (Graph.prefs.replyFont) {
            "sans" -> InterFamily
            "serif" -> SerifFamily
            "mono" -> JetBrainsMono
            else -> lookReply
        }
    /** Line spacing of replies from settings, as a factor. */
    val lineK: Float get() = when (Graph.prefs.lineSpacing) { "tight" -> 0.88f; "loose" -> 1.18f; else -> 1f }
    private val lookReply: FontFamily
        @Composable @ReadOnlyComposable get() = when (Graph.prefs.edition) {
            "claude" -> if (Graph.prefs.fontStyle == "default") SerifFamily else FontFamily.Default
            else -> body
        }
    /** Small labels. */
    val label: FontFamily
        @Composable @ReadOnlyComposable get() = body
    val mono: FontFamily
        @Composable @ReadOnlyComposable get() = if (Graph.prefs.edition == "terminal" || Graph.prefs.codeFont == "mono") FontFamily.Monospace else Oc.body

    /** Corner radius: soft for Claude, restrained for desktop, square for terminal; new looks use their own multiplier. */
    @Composable @ReadOnlyComposable
    fun round(r: Dp): Shape = when (Graph.prefs.edition) {
        "terminal" -> RoundedCornerShape(0.dp)
        "desktop" -> RoundedCornerShape((r * 0.4f).coerceIn(6.dp, 14.dp))
        else -> Looks.of(Graph.prefs.edition).let { l -> RoundedCornerShape((r * l.radius).let { x -> l.radiusMax?.let { x.coerceAtMost(it.dp) } ?: x }) }
    }

    /** Pills and round buttons: rectangles in terminal, rounded rectangles in desktop. */
    val pill: Shape
        @Composable @ReadOnlyComposable get() = when (Graph.prefs.edition) {
            "terminal" -> RoundedCornerShape(0.dp)
            "desktop" -> RoundedCornerShape(10.dp)
            else -> Looks.of(Graph.prefs.edition).pill?.let { RoundedCornerShape(it.dp) } ?: CircleShape
        }
}


/** The accents offered in settings: (#RRGGBB, name); "" is the look's own. */
val ACCENTS = listOf("" to "Default", "#4A7DFB" to "Blue", "#8B7CF6" to "Violet", "#3FB98B" to "Green", "#E0A33A" to "Amber", "#E46AA0" to "Pink", "#D97757" to "Coral")

private fun parseHex(s: String): Color? = s.removePrefix("#").toLongOrNull(16)?.takeIf { s.length == 7 }?.let { Color(0xFF000000 or it) }

/** AMOLED (dark only) and the chosen accent laid over the look's palette. */
fun OcColors.tuned(amoled: Boolean, accentHex: String): OcColors {
    val black = amoled && isDark
    val a = parseHex(accentHex)?.let { if (isDark) it else androidx.compose.ui.graphics.lerp(it, Color.Black, 0.18f) }
    return OcColors(
        isDark = isDark,
        bg = if (black) Color.Black else bg,
        surface = if (black) Color(0xFF0E0E10) else surface,
        surfaceHigh = if (black) Color(0xFF18181B) else surfaceHigh,
        text = text, textDim = textDim,
        border = if (black) Color(0xFF26262A) else border,
        accent = a ?: accent, link = a ?: link, toggleOn = a ?: toggleOn,
        progressTrack = progressTrack, progressFill = a ?: progressFill,
        danger = danger, ok = ok, warn = warn,
        userBubble = if (black) Color(0xFF16161A) else userBubble,
        codeBg = if (black) Color(0xFF0A0A0C) else codeBg,
        scrim = scrim,
    )
}

@Composable
fun OcTheme(content: @Composable () -> Unit) {
    val mode = Graph.prefs.colorMode
    val dark = when (mode) { "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }
    val look = Looks.of(Graph.prefs.edition)
    val colors = (if (dark) look.dark else look.light).tuned(Graph.prefs.amoled, Graph.prefs.accentColor)
    // Claude's fonts are noticeably smaller than my originals: a base factor of 0.88 taken from phone screenshots.
    val scale = when (Graph.prefs.textSize) { "smaller" -> 0.72f; "small" -> 0.8f; "large" -> 1f; "larger" -> 1.12f; "largest" -> 1.25f; else -> 0.88f }
    val ui = (Graph.prefs.uiScale.toFloatOrNull() ?: 100f) / 100f
    val d = LocalDensity.current
    // laid out at the phone's own density, the one it came with, as the Claude app is: a bigger Display size in
    // Android's settings made everything here a tenth larger than Claude next to it. Text keeps its size on screen
    // (it was matched to Claude's already), so the font scale makes up for the smaller density. On a narrow phone
    // the whole layout, text too, is drawn as on an ordinary one, a little smaller (see [layoutDensity]).
    val stable = minOf(phoneBaseDensity(d.density), d.density)
    val base = layoutDensity(d.density, androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp)
    val scheme = if (dark) darkColorScheme(
        background = colors.bg, surface = colors.surface, onSurface = colors.text, onBackground = colors.text,
        primary = colors.link, surfaceContainer = colors.bg, surfaceContainerHigh = colors.surface,
    ) else lightColorScheme(
        background = colors.bg, surface = colors.surface, onSurface = colors.text, onBackground = colors.text,
        primary = colors.link, surfaceContainer = colors.bg, surfaceContainerHigh = colors.surface,
    )
    CompositionLocalProvider(
        LocalOc provides colors,
        LocalDensity provides Density(base * ui, d.fontScale * scale * d.density / stable),
    ) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

/**
 * The density the phone shipped with, before Display size in Android's settings changed it. Falls back to the
 * current one where it isn't known (or looks wrong, as in tests).
 */
fun phoneBaseDensity(current: Float): Float {
    val stable = android.util.DisplayMetrics.DENSITY_DEVICE_STABLE / 160f
    return if (stable >= 1f && stable in current * 0.7f..current * 1.3f) stable else current
}

/**
 * The density the app lays out at: the phone's own ([phoneBaseDensity], or the current one if Display size was
 * made smaller), and on a phone narrower than an ordinary one (392dp) a little less, down to 85%, so a small
 * screen shows the same layout as an ordinary phone instead of one that looks oversized on it.
 */
fun layoutDensity(current: Float, screenWidthDp: Int): Float {
    val base = minOf(phoneBaseDensity(current), current)
    val wide = screenWidthDp * current / base
    return base * (wide / 392f).coerceIn(0.85f, 1f)
}

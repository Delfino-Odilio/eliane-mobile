package app.ocmobile.ui.theme

import androidx.compose.foundation.background
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import app.ocmobile.R

/**
 * Interface look ("edition"). Claude, Terminal and Desktop are the original three; the rest are built
 * on the Claude frame and differ in palette, fonts, corner radius and how messages look.
 */
class Look(
    val id: String,
    val title: String,
    val sub: String,
    val dark: OcColors,
    val light: OcColors,
    /** Screen frame: claude | terminal | desktop. */
    val frame: String = "claude",
    /** One-line input, model in the top bar (ChatGPT, Kimi). */
    val compact: Boolean = false,
    /** User message: bubble | tail (like a messenger) | plain (label and text) | card | line (1px border). */
    val user: String = "bubble",
    /** Reply: plain | bubble | card. */
    val reply: String = "plain",
    /** Corner radius multiplier and cap (null means no cap). */
    val radius: Float = 1f,
    val radiusMax: Float? = null,
    /** Pill radius; null means a circle. */
    val pill: Float? = null,
    /** Color of the round send/voice button; null means the text color. */
    val sendColor: ((OcColors) -> Color)? = null,
)

private fun v(res: Int, w: Int) = Font(res, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))

/** Red Hat Display Bold: the Eliane and almost wordmarks in the new design, Latin only (OFL). */
val MarkFamily = FontFamily(Font(R.font.red_hat_display_bold, FontWeight.Bold))
/** JetBrains Mono for code (OFL). */
val JetBrainsMono = FontFamily(v(R.font.jetbrains_mono, 400), v(R.font.jetbrains_mono, 500), v(R.font.jetbrains_mono, 600), v(R.font.jetbrains_mono, 700))

private fun pal(
    dark: Boolean, bg: Long, surface: Long, high: Long, text: Long, dim: Long, border: Long, accent: Long, link: Long,
    user: Long, code: Long, track: Long, danger: Long = if (dark) 0xFFE5645C else 0xFFC8433B,
) = OcColors(
    isDark = dark, bg = Color(bg), surface = Color(surface), surfaceHigh = Color(high), text = Color(text), textDim = Color(dim),
    border = Color(border), accent = Color(accent), link = Color(link), toggleOn = Color(link), progressTrack = Color(track), progressFill = Color(link),
    danger = Color(danger), ok = Color(if (dark) 0xFF5CB885 else 0xFF2E8B57), warn = Color(if (dark) 0xFFE0A030 else 0xFFB87A10),
    userBubble = Color(user), codeBg = Color(code), scrim = Color(if (dark) 0x99000000 else 0x66000000),
)

object Looks {
    // Eliane, the new design (almost): warm paper and near-black ink, flat sheets with 1px lines, no
    // accent color of its own. The pixel cloud mascot stays as it is; everything around it is plain.
    val cloud = Look(
        "cloud", "Eliane", "Paper and ink, flat, two glowing pink eyes",
        pal(true, 0xFF050B18, 0xFF0C1528, 0xFF15213A, 0xFFF3F6FF, 0xFF8E9CBB, 0xFF1E2D4A, 0xFFFF3FA4, 0xFFFF7AC0, 0xFF111C33, 0xFF081022, 0xFF16233F),
        pal(false, 0xFFFFF7FB, 0xFFFBEAF2, 0xFFF3D9E7, 0xFF10182A, 0xFF565F75, 0xFFE8CEDD, 0xFFFF2D8F, 0xFFD6247A, 0xFFFBE3EF, 0xFFFDF0F6, 0xFFF7D3E5),
        compact = true,
    )

    // Eliane classic: the Kimi frame, a pixel cloud instead of the ball, a strip of pixel clouds on top.
    // The sky of a photo of dark clouds at night (cold blue-black) under neutral grey text, frames and
    // icons; the clouds' warm stone color is kept for the clouds alone. Same id as the new design: it's
    // the same look, picked with Graph.prefs.cloudStyle.
    val cloudClassic = Look(
        "cloud", "Eliane clássica", "Deep blue night sky, two glowing pink eyes",
        pal(true, 0xFF050B18, 0xFF0C1528, 0xFF15213A, 0xFFF3F6FF, 0xFF8E9CBB, 0xFF1E2D4A, 0xFFFF3FA4, 0xFFFF7AC0, 0xFF111C33, 0xFF081022, 0xFF16233F),
        pal(false, 0xFFFFF7FB, 0xFFFBEAF2, 0xFFF3D9E7, 0xFF10182A, 0xFF565F75, 0xFFE8CEDD, 0xFFFF2D8F, 0xFFD6247A, 0xFFFBE3EF, 0xFFFDF0F6, 0xFFF7D3E5),
        compact = true,
    )

    val all = listOf(cloud)
    fun of(id: String): Look = all.firstOrNull { it.id == id }?.let { if (it === cloud && classic) cloudClassic else it } ?: of("cloud")
    /** Eliane in its classic pixel design. */
    val classic: Boolean get() = app.ocmobile.Graph.prefs.cloudStyle == "classic"
}

/** The strip above the sheet in Alternative Claude: darker than the page in dark mode, a shade under it in light. */
val OcColors.claudeTop: Color get() = if (isDark) Color(0xFF0B0B0B) else Color(0xFFF0EEE6)

/** Looks on the Kimi frame: round buttons, model pill on top, mascot on the home screen. */
val String.kimiLike: Boolean get() = this == "kimi" || this == "cloud"

/**
 * Background of a regular screen (settings, menu, lists): dim clouds for Eliane, the background color for the rest.
 * [variant] is the screen name: each has its own cloud layout.
 */
@androidx.compose.runtime.Composable
fun androidx.compose.ui.Modifier.screenBackdrop(variant: String): androidx.compose.ui.Modifier {
    val c = Oc.c
    if (Oc.look.id == "cloud" && Looks.classic) return with(app.ocmobile.ui.components.CloudBackdrop) { backdrop(c.bg, c.isDark, variant, topOnly = false) }
    return this.background(c.bg)
}

/**
 * Background for the look: pixel clouds in Eliane classic, the plain background color everywhere else.
 */
@androidx.compose.runtime.Composable
fun androidx.compose.ui.Modifier.lookBackdrop(home: Boolean = false): androidx.compose.ui.Modifier {
    val c = Oc.c
    // eliane: on home and in chat the clouds are only at the top, the input area stays clean
    if (Oc.look.id == "cloud" && Looks.classic) return with(app.ocmobile.ui.components.CloudBackdrop) { backdrop(c.bg, c.isDark, if (home) "home" else "chat", topOnly = true) }
    return this.background(c.bg)
}

/** Draws [img] to fill the area, cut to its proportions (like ContentScale.Crop). */
fun androidx.compose.ui.graphics.drawscope.DrawScope.coverImage(img: androidx.compose.ui.graphics.ImageBitmap) {
    val k = maxOf(size.width / img.width, size.height / img.height)
    val sw = (size.width / k).toInt().coerceIn(1, img.width); val sh = (size.height / k).toInt().coerceIn(1, img.height)
    drawImage(
        img, androidx.compose.ui.unit.IntOffset((img.width - sw) / 2, (img.height - sh) / 2), androidx.compose.ui.unit.IntSize(sw, sh),
        dstSize = androidx.compose.ui.unit.IntSize(size.width.toInt(), size.height.toInt()),
    )
}

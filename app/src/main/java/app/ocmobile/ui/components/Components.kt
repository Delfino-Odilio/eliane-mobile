package app.ocmobile.ui.components

import app.ocmobile.ui.theme.Mo

import app.ocmobile.ui.theme.kimiLike
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.composed
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.ui.semantics.selected
import kotlinx.coroutines.launch
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlin.math.roundToInt
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.Graph
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Oc
import app.ocmobile.ui.theme.claudeTop

@Composable
fun Txt(
    text: String,
    modifier: Modifier = Modifier,
    size: TextUnit = 16.sp,
    color: Color = Oc.c.text,
    weight: FontWeight? = null,
    family: FontFamily? = null,
    maxLines: Int = Int.MAX_VALUE,
    align: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    /** User or agent text: shown as it is, never translated. */
    raw: Boolean = false,
) {
    Text(
        if (raw) text else app.ocmobile.data.I18n.t(text), modifier = modifier, color = color, fontSize = size, fontWeight = weight,
        fontFamily = family ?: Oc.body, maxLines = maxLines,
        overflow = if (maxLines == Int.MAX_VALUE) TextOverflow.Clip else TextOverflow.Ellipsis,
        textAlign = align, lineHeight = lineHeight,
        // Inter's own "dynamic metrics": tighter the bigger it gets (-0.013em at 17, -0.022em at 32), which is
        // what makes the Claude and ChatGPT apps read dense and calm instead of airy
        letterSpacing = if (size.isSp && Oc.almost && (family == null || family == Oc.body)) interTracking(size.value).em else TextUnit.Unspecified,
    )
}

/** Inter's tracking for a size in sp, from its designers' formula a + b·e^(c·size). */
fun interTracking(sp: Float): Float = (-0.0223f + 0.185f * kotlin.math.exp(-0.1745f * sp))

/** Serif heading. */
@Composable
fun Heading(text: String, modifier: Modifier = Modifier, size: TextUnit = 26.sp, color: Color = Oc.c.text, align: TextAlign? = null) =
    Txt(text, modifier, size, color, FontWeight.Normal, Oc.heading, align = align, lineHeight = size * 1.22f)

@Composable
fun Ico(v: ImageVector, modifier: Modifier = Modifier, tint: Color = Oc.c.text, size: Dp = 24.dp, contentDescription: String? = null) {
    androidx.compose.foundation.Image(
        imageVector = if (Winter.icons) app.ocmobile.ui.theme.IcWinter.of(v) else v, contentDescription = contentDescription?.let { app.ocmobile.data.I18n.t(it) }, modifier = modifier.size(size),
        colorFilter = ColorFilter.tint(tint),
    )
}

@Composable
fun rememberHaptic(): () -> Unit {
    val h = LocalHapticFeedback.current
    return { if (Graph.prefs.haptics) h.performHapticFeedback(HapticFeedbackType.LongPress) }
}

@Composable
fun IconBtn(
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = Oc.c.text,
    size: Dp = 44.dp,
    iconSize: Dp = 24.dp,
    bg: Color? = null,
    contentDescription: String? = app.ocmobile.ui.theme.iconLabel(icon),
) {
    // Kimi: top bar buttons are outlined circles
    if (LocalInTopBar.current && Oc.look.id == "claude") return ClaudeCircleBtn(icon, onClick, tint = if (tint == Oc.c.textDim) Oc.c.text else tint, contentDescription = contentDescription)
    if (LocalInTopBar.current && Oc.look.id.kimiLike) return KimiCircleBtn(icon, onClick, tint = if (tint == Oc.c.textDim) Oc.c.text else tint, contentDescription = contentDescription)
    Box(
        // a finger gets at least 48 dp even when the button looks smaller
        modifier.minimumInteractiveComponentSize().size(size).clip(Oc.pill).then(if (bg != null) Modifier.background(bg) else Modifier).tap(onClick = onClick)
            .semantics { role = androidx.compose.ui.semantics.Role.Button; if (contentDescription != null) this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) { TopBarIcon(icon, tint, iconSize) }
}

/** Menu, back and close in the bar turn in when a screen opens, instead of just swapping. */
@Composable
internal fun TopBarIcon(icon: ImageVector, tint: Color, size: Dp) {
    val turning = LocalInTopBar.current && icon.name in setOf("menu", "back", "close")
    if (!turning || !app.ocmobile.ui.theme.rememberMotionEnabled()) return Ico(icon, tint = tint, size = size)
    val a = remember(icon) { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(icon) { a.animateTo(1f, tween(Mo.MEDIUM, easing = Mo.Out)) }
    Ico(icon, Modifier.graphicsLayer { rotationZ = (1f - a.value) * (if (icon.name == "menu") 90f else -90f); alpha = 0.3f + 0.7f * a.value }, tint = tint, size = size)
}

@Composable
fun TopBar(
    title: String? = null,
    left: @Composable (() -> Unit)? = null,
    right: @Composable RowScope.() -> Unit = {},
    serif: Boolean = false,
) {
    if (Oc.look.id == "claude") return ClaudeTopBar(title, left, right)
    if (Oc.almost && title != null) return LargeTitleBar(title, left, right)
    Box(Modifier.fillMaxWidth().statusBarsPadding().height(64.dp).padding(horizontal = 8.dp)) {
        if (title != null) when (Oc.look.id) {
            "kimi", "cloud" -> Txt(title, Modifier.align(Alignment.Center).padding(horizontal = 64.dp), size = 20.sp, weight = FontWeight.SemiBold, maxLines = 1)
            else -> if (serif) Heading(title, Modifier.align(Alignment.Center).padding(horizontal = 56.dp), size = 22.sp)
                else Txt(title, Modifier.align(Alignment.Center).padding(horizontal = 56.dp), size = 20.sp, weight = FontWeight.Medium, maxLines = 1)
        }
        // a row, not two layers: the left part (the menu and the model pill) gets the width the right part leaves,
        // so a long model name ends with "…" instead of sliding under the buttons
        androidx.compose.runtime.CompositionLocalProvider(LocalInTopBar provides true) { Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).padding(end = 8.dp), contentAlignment = Alignment.CenterStart) { left?.invoke() }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (Oc.look.id.kimiLike) 8.dp else 0.dp), content = right)
        } }
    }
}

/**
 * Alternative Claude, as in the new app: round buttons on a near-black strip, the screen's name large on
 * the left under them, and the page starting below as a sheet with rounded top corners and a thin edge.
 */
@Composable
private fun ClaudeTopBar(title: String?, left: @Composable (() -> Unit)?, right: @Composable RowScope.() -> Unit) {
    val c = Oc.c
    val top = c.claudeTop
    Column(Modifier.fillMaxWidth().background(top).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.runtime.CompositionLocalProvider(LocalInTopBar provides true) {
                left?.invoke()
                Spacer(Modifier.weight(1f))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), content = right)
            }
        }
        if (title != null) Txt(title, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp), size = 30.sp, weight = FontWeight.SemiBold, maxLines = 1)
        // the sheet's rounded top: drawn here so every screen under this bar gets it; only its top edge shows
        Box(Modifier.fillMaxWidth().height(16.dp).clipToBounds().drawBehind {
            val r = androidx.compose.ui.geometry.CornerRadius(24.dp.toPx())
            val sheet = androidx.compose.ui.geometry.Size(size.width, size.height * 4)
            drawRoundRect(c.bg, size = sheet, cornerRadius = r)
            drawRoundRect(c.border, size = sheet, cornerRadius = r, style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
        })
    }
}

/**
 * Eliane, as in the Claude and ChatGPT apps: the round buttons in a row on top, the screen's name large on the
 * left under them. It rises 6 dp into place as the screen opens.
 */
@Composable
private fun LargeTitleBar(title: String, left: @Composable (() -> Unit)?, right: @Composable RowScope.() -> Unit) {
    val tc = LocalTitleCollapse.current
    // 0 while the big title shows, 1 once it has gone up into the bar
    val f = if (tc == null || tc.max <= 0f) 0f else (tc.px / tc.max).coerceIn(0f, 1f)
    Column(Modifier.fillMaxWidth().statusBarsPadding()) {
        Box(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 8.dp)) {
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.runtime.CompositionLocalProvider(LocalInTopBar provides true) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) { left?.invoke() }
                    Row(verticalAlignment = Alignment.CenterVertically, content = right)
                }
            }
            // the small title takes its place in the bar as the big one leaves, as in Claude and iOS
            if (f > 0.55f) Txt(
                title, Modifier.align(Alignment.Center).padding(horizontal = 64.dp).graphicsLayer {
                    val k = ((f - 0.55f) / 0.45f).coerceIn(0f, 1f); alpha = k; translationY = (1f - k) * 6.dp.toPx()
                }, size = 17.sp, weight = FontWeight.SemiBold, maxLines = 1,
            )
        }
        // the big title scrolls up with the page and is gone by the time the list moves (TitleCollapse)
        Box(
            Modifier.fillMaxWidth().clipToBounds().layout { m, cons ->
                val p = m.measure(cons.copy(minHeight = 0, maxHeight = androidx.compose.ui.unit.Constraints.Infinity))
                if (tc != null && tc.max != p.height.toFloat()) tc.max = p.height.toFloat()
                val off = (tc?.px ?: 0f).coerceIn(0f, p.height.toFloat())
                layout(p.width, (p.height - off).roundToInt()) { p.place(0, -(off * 0.5f).roundToInt()) }
            },
        ) {
            Txt(
                title, Modifier.padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 14.dp).riseIn(0).graphicsLayer {
                    alpha = (1f - f * 1.6f).coerceIn(0f, 1f)
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
                    val sc = 1f - 0.12f * f; scaleX = sc; scaleY = sc
                },
                size = 32.sp, weight = FontWeight.SemiBold, maxLines = 1,
            )
        }
    }
}

/**
 * The large title of a screen collapsing as its page scrolls: each screen gets one (Root's ScreenFrame), the
 * page's scrolling first moves the title up into the bar and only then the list, and back at the top it comes
 * down again. Screens without a large title leave [max] at 0 and nothing is taken.
 */
class TitleCollapse {
    companion object { val kept = HashMap<String, Float>() }
    var px by androidx.compose.runtime.mutableFloatStateOf(0f)
    var max by androidx.compose.runtime.mutableFloatStateOf(0f)
    val conn = object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
        override fun onPreScroll(available: androidx.compose.ui.geometry.Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): androidx.compose.ui.geometry.Offset {
            if (available.y >= 0f || max <= 0f || px >= max) return androidx.compose.ui.geometry.Offset.Zero
            val take = maxOf(available.y, -(max - px)); px -= take
            return androidx.compose.ui.geometry.Offset(0f, take)
        }
        override fun onPostScroll(consumed: androidx.compose.ui.geometry.Offset, available: androidx.compose.ui.geometry.Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): androidx.compose.ui.geometry.Offset {
            if (available.y <= 0f || px <= 0f) return androidx.compose.ui.geometry.Offset.Zero
            val give = minOf(available.y, px); px -= give
            return androidx.compose.ui.geometry.Offset(0f, give)
        }
    }
}

val LocalTitleCollapse = androidx.compose.runtime.staticCompositionLocalOf<TitleCollapse?> { null }
/**
 * The screen was there before: it's the one back returns to, or the one showing under the finger during the
 * back gesture. Its rows stand in place; rising in again, they blinked dark right after the gesture.
 */
val LocalSettled = androidx.compose.runtime.staticCompositionLocalOf { false }

/**
 * Rises [dy] into place and fades in once, when it first shows; [index] staggers a column of them 30 ms apart
 * (the first eight). Off when the phone asks for less motion.
 */
fun Modifier.riseIn(index: Int, dy: Dp = 10.dp): Modifier = composed {
    if (!app.ocmobile.ui.theme.rememberMotionEnabled() || LocalSettled.current) return@composed this
    val a = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) { a.animateTo(1f, tween(220, delayMillis = 30 * index.coerceAtMost(8), easing = Mo.Out)) }
    val px = with(androidx.compose.ui.platform.LocalDensity.current) { dy.toPx() }
    graphicsLayer { alpha = a.value; translationY = (1f - a.value) * px }
}

/** Alternative Claude's header buttons: filled #2f2f2f circles. */
@Composable
internal fun ClaudeCircleBtn(icon: ImageVector, onClick: () -> Unit, tint: Color, contentDescription: String?) {
    Box(
        Modifier.minimumInteractiveComponentSize().size(44.dp).clip(CircleShape).background(Oc.c.surfaceHigh).tap(onClick = onClick)
            .semantics { role = androidx.compose.ui.semantics.Role.Button; if (contentDescription != null) this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) { TopBarIcon(icon, tint, 22.dp) }
}

@Composable
fun Pill(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, filled: Boolean = true, icon: ImageVector? = null, enabled: Boolean = true) {
    val c = Oc.c
    val bg = if (filled) c.text else Color.Transparent
    val fg = if (filled) c.bg else c.text
    Row(
        modifier.clip(Oc.pill)
            .then(if (filled) Modifier.background(bg) else Modifier.border(1.dp, c.border, Oc.pill))
            .tap(enabled = enabled, onClick = onClick)
            .height(48.dp).padding(horizontal = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) { Ico(icon, tint = fg, size = 22.dp); Spacer(Modifier.width(10.dp)) }
        Txt(text, size = 16.sp, color = fg.copy(alpha = if (enabled) 1f else 0.5f), weight = FontWeight.Medium)
    }
}

@Composable
fun SmallButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, filled: Boolean = false, danger: Boolean = false) {
    val c = Oc.c
    val shape = Oc.pill
    val fg = if (filled && danger) androidx.compose.ui.graphics.Color.White else if (filled) c.bg else if (danger) c.danger else c.text
    Box(
        modifier.minimumInteractiveComponentSize().clip(shape)
            .then(if (filled) Modifier.background(if (danger) c.danger else c.text) else Modifier.border(1.dp, if (danger) c.danger.copy(alpha = .5f) else c.border, shape))
            .tap(onClick = onClick).semantics { role = androidx.compose.ui.semantics.Role.Button }.padding(horizontal = 16.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) { Txt(text, size = 14.sp, color = fg, weight = FontWeight.Medium, maxLines = 1) }
}

@Composable
fun OcSwitch(checked: Boolean, onChange: (Boolean) -> Unit) {
    val c = Oc.c
    val track by animateColorAsState(if (checked) c.toggleOn else c.surfaceHigh, tween(Mo.SMALL, easing = Mo.Out), label = "track")
    val x by animateDpAsState(if (checked) 22.dp else 2.dp, tween(Mo.SMALL, easing = Mo.Out), label = "thumb")
    // TalkBack reads it as a switch with its state
    val toggle = Modifier.toggleable(checked, role = androidx.compose.ui.semantics.Role.Switch, onValueChange = onChange)
    if (Oc.almost) {
        // eliane: an ink track with a paper knob when on, an outlined empty track when off
        val fill by animateColorAsState(if (checked) c.text else Color.Transparent, tween(Mo.SMALL, easing = Mo.Out), label = "fill")
        val knob by animateColorAsState(if (checked) c.bg else c.textDim, tween(Mo.SMALL, easing = Mo.Out), label = "knob")
        val kx by animateDpAsState(if (checked) 24.dp else 4.dp, tween(Mo.SMALL, easing = Mo.Out), label = "kx")
        Box(
            Modifier.minimumInteractiveComponentSize().width(54.dp).height(32.dp).clip(CircleShape).background(fill)
                .border(1.dp, if (checked) c.text else c.border, CircleShape).then(toggle),
        ) { Box(Modifier.offset(kx, 5.dp).size(22.dp).clip(CircleShape).background(knob)) }
        return
    }
    Box(
        Modifier.minimumInteractiveComponentSize().width(52.dp).height(32.dp).clip(CircleShape).background(track).then(toggle),
    ) {
        Box(Modifier.offset(x, 2.dp).size(28.dp).clip(CircleShape).background(if (checked) Color.White else c.textDim.copy(alpha = if (c.isDark) 1f else .8f)))
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    val c = Oc.c
    val m = modifier.padding(start = 20.dp, top = 22.dp, bottom = 10.dp)
    if (Oc.almost) Txt(text, modifier.padding(start = 24.dp, top = 26.dp, bottom = 8.dp), size = 14.sp, color = c.textDim, weight = FontWeight.Medium)
    else Txt(text, m, size = 15.sp, color = c.textDim)
}

/** A group of rows in one "tile": a 2 dp gap between rows, rounded edges. */
@Composable
fun SettingsGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val c = Oc.c
    // gaps between rows are painted with the group background: that gives 1px lines without separate dividers
    val m = when {
        // eliane: a paper sheet with a 1px edge, rows split by 1px lines
        // eliane: filled tiles split by thin gaps of the page colour, rounded only at the group's ends (Claude)
        Oc.almost -> modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(c.bg)
        Oc.look.id == "chatgpt" -> modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(Oc.round(18.dp)).background(c.border)
        // the gaps between rows show the page colour, not the pictures drawn behind the page
        else -> modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(Oc.round(24.dp)).background(c.bg)
    }
    val gap = if (Oc.almost) 3.dp else if (Oc.look.id == "chatgpt") 1.dp else 2.dp
    Column(m, verticalArrangement = Arrangement.spacedBy(gap), content = content)
}

@Composable
fun SettingsRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    onClick: (() -> Unit)? = null,
    chevron: Boolean = false,
    titleColor: Color = Oc.c.text,
    circleIcon: Boolean = false,
    trailing: @Composable (() -> Unit)? = null,
    leading: @Composable (() -> Unit)? = null,
) {
    val c = Oc.c
    val look = Oc.look.id
    val almost = Oc.almost
    val bg = modifier.fillMaxWidth().background(c.surface)
    val pad = if (almost) Modifier.heightIn(min = 60.dp).padding(horizontal = 18.dp, vertical = 12.dp) else Modifier.padding(horizontal = 20.dp, vertical = 15.dp)
    Row(
        // the title, subtitle and a switch are read as one item
        bg.then(if (onClick != null) Modifier.tap(scale = if (almost) 0.985f else 1f, onClick = onClick) else Modifier).semantics(mergeDescendants = true) {}.then(pad),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) { leading(); Spacer(Modifier.width(16.dp)) }
        else if (icon != null) when {
            // eliane: a plain line icon, as in Claude and ChatGPT
            almost -> { Ico(icon, tint = titleColor, size = 22.dp); Spacer(Modifier.width(16.dp)) }
            circleIcon || look.kimiLike -> {
                Box(Modifier.size(40.dp).clip(CircleShape).background(c.surfaceHigh), contentAlignment = Alignment.Center) { Ico(icon, tint = titleColor, size = 21.dp) }
                Spacer(Modifier.width(16.dp))
            }
            else -> { Ico(icon, tint = titleColor, size = if (look == "chatgpt") 22.dp else 26.dp); Spacer(Modifier.width(18.dp)) }
        }
        // Eliane, as in Claude: a short value ("Off", "Build", "Pro") stands on the right of a one-line row;
        // a longer one goes under the title on a single line
        val shown = subtitle?.let { app.ocmobile.data.I18n.t(it) }
        val asValue = almost && trailing == null && shown != null && shown.length <= 16
        Column(Modifier.weight(1f)) {
            Txt(title, size = 17.sp, color = titleColor, maxLines = if (almost) 1 else Int.MAX_VALUE)
            if (subtitle != null && !asValue) Txt(subtitle, size = 14.sp, color = c.textDim, modifier = Modifier.padding(top = 2.dp), maxLines = if (almost) 1 else Int.MAX_VALUE)
        }
        if (asValue) { Spacer(Modifier.width(12.dp)); Txt(subtitle!!, size = 16.sp, color = c.textDim, maxLines = 1) }
        if (trailing != null) { Spacer(Modifier.width(12.dp)); trailing() }
        // in Eliane every row that opens something says so with a chevron
        if (chevron && !almost) Ico(Ic.ChevronRight, tint = c.textDim, size = 22.dp)
    }
}

@Composable
fun Card(modifier: Modifier = Modifier, shape: Shape = Oc.round(24.dp), content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.clip(shape).background(Oc.c.surface), content = content)
}

@Composable
fun Logo(size: Dp = 56.dp, color: Color = Oc.c.accent) {
    Canvas(Modifier.size(size)) {
        val s = this.size.minDimension
        val w = s * 0.095f
        val st = Stroke(width = w, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)
        val p = androidx.compose.ui.graphics.Path().apply {
            moveTo(s * .22f, s * .22f); lineTo(s * .58f, s * .5f); lineTo(s * .22f, s * .78f)
        }
        drawPath(p, color, style = st)
        drawLine(color, Offset(s * .62f, s * .8f), Offset(s * .84f, s * .8f), strokeWidth = w, cap = StrokeCap.Round)
    }
}

@Composable
fun Spinner(size: Dp = 22.dp, color: Color = Oc.c.accent, stroke: Dp = 2.5.dp) {
    // the angle is read only while drawing: turning it recomposes nothing; with motion off it stands still
    val a = if (app.ocmobile.ui.theme.rememberMotionEnabled()) rememberInfiniteTransition(label = "spin")
        .animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "a") else null
    Canvas(Modifier.size(size).graphicsLayer { rotationZ = a?.value ?: 0f }) {
        val w = stroke.toPx()
        drawArc(color, 0f, 270f, false, topLeft = Offset(w / 2, w / 2), size = Size(this.size.width - w, this.size.height - w), style = Stroke(w, cap = StrokeCap.Round))
    }
}

/** Work indicator: ">" and a blinking cursor, like in a terminal. */
@Composable
fun PulsingLogo(size: Dp = 22.dp, color: Color = Oc.c.accent) {
    val blinkS = if (app.ocmobile.ui.theme.rememberMotionEnabled()) rememberInfiniteTransition(label = "cursor")
        .animateFloat(0.1f, 1f, infiniteRepeatable(tween(520), RepeatMode.Reverse), label = "blink") else null
    Canvas(Modifier.size(size)) {
        val blink = blinkS?.value ?: 1f
        val s = this.size.minDimension
        val w = s * 0.095f
        val p = androidx.compose.ui.graphics.Path().apply { moveTo(s * .22f, s * .22f); lineTo(s * .58f, s * .5f); lineTo(s * .22f, s * .78f) }
        drawPath(p, color, style = Stroke(w, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
        drawLine(color.copy(alpha = blink), Offset(s * .62f, s * .8f), Offset(s * .84f, s * .8f), strokeWidth = w, cap = StrokeCap.Round)
    }
}

@Composable
fun UsageBar(fraction: Float, modifier: Modifier = Modifier, warn: Boolean = false) {
    val c = Oc.c
    val animated by androidx.compose.animation.core.animateFloatAsState(fraction, tween(380), label = "bar")
    val fill = if (warn) c.warn else c.progressFill
    Box(modifier.fillMaxWidth().height(14.dp).clip(CircleShape).background(c.progressTrack)) {
        Box(Modifier.fillMaxWidth(animated.coerceIn(0f, 1f).coerceAtLeast(0.04f)).height(14.dp).clip(CircleShape).background(fill))
    }
}

@Composable
fun Chip(text: String, modifier: Modifier = Modifier, color: Color = Oc.c.textDim, bg: Color = Oc.c.surfaceHigh) {
    Box(modifier.clip(Oc.pill).background(bg).padding(horizontal = 12.dp, vertical = 5.dp)) {
        Txt(text, size = 13.sp, color = color, weight = FontWeight.Medium)
    }
}

@Composable
fun OcTextField(
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    singleLine: Boolean = true,
    minLines: Int = 1,
    password: Boolean = false,
    mono: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    val c = Oc.c
    Box(modifier.fillMaxWidth().clip(Oc.round(20.dp)).background(c.surface).border(1.dp, c.border, Oc.round(20.dp)).padding(horizontal = 20.dp, vertical = 16.dp)) {
        if (value.isEmpty()) Txt(placeholder, size = 17.sp, color = c.textDim)
        BasicTextField(
            value = value, onValueChange = onChange, singleLine = singleLine, minLines = minLines,
            textStyle = TextStyle(color = c.text, fontSize = 17.sp, fontFamily = if (mono) FontFamily.Monospace else Oc.body),
            cursorBrush = SolidColor(c.text),
            visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
            // text people write (a bug report, a note) starts with a capital, like any message; names and keys don't
            keyboardOptions = KeyboardOptions(
                keyboardType = if (password) KeyboardType.Password else keyboardType,
                capitalization = if (!singleLine && !mono && !password && keyboardType == KeyboardType.Text) androidx.compose.ui.text.input.KeyboardCapitalization.Sentences else androidx.compose.ui.text.input.KeyboardCapitalization.None,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
fun OcSheet(
    onDismiss: () -> Unit,
    title: String? = null,
    onBack: (() -> Unit)? = null,
    skipHalf: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) = MagnetSheet(onDismiss = onDismiss, title = title, onBack = onBack, half = !skipHalf, corner = 36.dp, content = content)

@Composable
fun OcDialog(
    title: String,
    onDismiss: () -> Unit,
    confirmText: String = "OK",
    onConfirm: (() -> Unit)? = null,
    dismissText: String = "Cancel",
    danger: Boolean = false,
    content: @Composable () -> Unit,
) {
    val c = Oc.c
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // the card grows in from the middle with the dim, and on any answer shrinks back before it goes
    val open = remember { androidx.compose.animation.core.Animatable(0f) }
    var closing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { open.animateTo(1f, tween(Mo.MEDIUM, easing = Mo.Out)) }
    fun close(after: () -> Unit) {
        if (closing) return
        closing = true
        scope.launch { open.animateTo(0f, tween(Mo.TAP, easing = Mo.Out)); after() }
    }
    androidx.compose.ui.window.Dialog(
        onDismissRequest = { close(onDismiss) },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        (androidx.compose.ui.platform.LocalView.current.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window?.setDimAmount(0f)
        // the back gesture shrinks the card with the finger, as in the system's own windows; let go to close it
        androidx.activity.compose.PredictiveBackHandler(!closing) { progress ->
            try {
                progress.collect { e -> open.snapTo(1f - 0.45f * e.progress) }
                close(onDismiss)
            } catch (e: kotlinx.coroutines.CancellationException) {
                scope.launch { open.animateTo(1f, tween(Mo.SMALL, easing = Mo.Out)) }
                throw e
            }
        }
        Box(
            Modifier.fillMaxSize().background(c.scrim.copy(alpha = c.scrim.alpha * open.value))
                .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) { close(onDismiss) }
                .systemBarsPadding().imePadding(),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier.padding(horizontal = 24.dp).widthIn(max = 440.dp).fillMaxWidth()
                    .graphicsLayer { alpha = open.value; val k = 0.94f + 0.06f * open.value; scaleX = k; scaleY = k }
                    .clip(Oc.round(28.dp)).background(c.surface)
                    .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) {}
                    .padding(start = 24.dp, end = 12.dp, top = 24.dp, bottom = 12.dp),
            ) {
                Txt(title, Modifier.padding(end = 12.dp), size = 20.sp, weight = FontWeight.Medium)
                Spacer(Modifier.height(14.dp))
                Box(Modifier.padding(end = 12.dp)) {
                    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides c.textDim) { content() }
                }
                Spacer(Modifier.height(16.dp))
                Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.minimumInteractiveComponentSize().clip(Oc.pill).clickable { close(onDismiss) }.padding(horizontal = 14.dp, vertical = 10.dp)) {
                        Txt(if (onConfirm == null) "OK" else dismissText, size = 16.sp, color = c.textDim)
                    }
                    if (onConfirm != null) Box(Modifier.minimumInteractiveComponentSize().clip(Oc.pill).clickable { close(onConfirm) }.padding(horizontal = 14.dp, vertical = 10.dp)) {
                        Txt(confirmText, size = 16.sp, color = if (danger) c.danger else c.link, weight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

/** Picker row in dialogs/sheets: blue highlight and a check on the selected one. */
@Composable
fun ChoiceRow(label: String, selected: Boolean, onClick: () -> Unit, icon: ImageVector? = null, subtitle: String? = null, badge: String? = null) {
    val c = Oc.c
    val col by animateColorAsState(if (selected) c.link else c.text, tween(Mo.SMALL, easing = Mo.Out), label = "choice")
    Row(
        Modifier.fillMaxWidth().tap(scale = 1f, onClick = onClick).semantics { this.selected = selected }.padding(horizontal = 24.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { Ico(icon, tint = col, size = 26.dp); Spacer(Modifier.width(20.dp)) }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt(label, size = 19.sp, color = col)
                if (badge != null) { Spacer(Modifier.width(10.dp)); Chip(badge) }
            }
            if (subtitle != null) Txt(subtitle, size = 14.sp, color = c.textDim, modifier = Modifier.padding(top = 2.dp))
        }
        androidx.compose.animation.AnimatedVisibility(
            selected,
            enter = androidx.compose.animation.fadeIn(tween(Mo.SMALL, easing = Mo.Out)) + androidx.compose.animation.scaleIn(tween(Mo.SMALL, easing = Mo.Out), initialScale = 0.6f),
            exit = androidx.compose.animation.fadeOut(tween(Mo.TAP, easing = Mo.Out)),
        ) { Ico(Ic.Check, tint = c.link, size = 24.dp) }
    }
}

@Composable
fun Segmented(options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    val c = Oc.c
    val idx = options.indexOfFirst { it.first == selected }.coerceAtLeast(0)
    // the plate slides from the old pick to the new one instead of jumping
    val at by androidx.compose.animation.core.animateFloatAsState(idx.toFloat(), tween(Mo.MEDIUM, easing = Mo.Out), label = "seg")
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.clip(Oc.pill).background(c.surfaceHigh).padding(3.dp)) {
        val w = maxWidth / options.size.coerceAtLeast(1)
        Box(Modifier.offset(x = w * at).width(w).height(42.dp).clip(Oc.pill).background(c.bg))
        Row {
            options.forEach { (key, label) ->
                val sel = key == selected
                val col by animateColorAsState(if (sel) c.text else c.textDim, tween(Mo.SMALL, easing = Mo.Out), label = "segText")
                Box(
                    Modifier.weight(1f).height(42.dp).clip(Oc.pill)
                        .semantics { this.selected = sel; role = androidx.compose.ui.semantics.Role.Tab }
                        .clickable { onSelect(key) }.padding(horizontal = 6.dp),
                    contentAlignment = Alignment.Center,
                ) { Txt(label, size = 14.sp, color = col, weight = if (sel) FontWeight.Medium else null, maxLines = 1) }
            }
        }
    }
}

/**
 * Loading placeholder: rounded plates in the surface color with a soft light passing over them.
 * [lines] plates of falling width; with motion off the shimmer stands still.
 */
@Composable
fun Skeleton(modifier: Modifier = Modifier, lines: Int = 3, height: Dp = 16.dp) {
    val c = Oc.c
    val shimmer = if (app.ocmobile.ui.theme.rememberMotionEnabled()) rememberInfiniteTransition(label = "skeleton")
        .animateFloat(-1f, 2f, infiniteRepeatable(tween(1300, easing = LinearEasing)), label = "shine") else null
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        repeat(lines) { i ->
            Box(
                Modifier.fillMaxWidth(if (i == lines - 1 && lines > 1) 0.6f else 1f - i * 0.08f).height(height).clip(Oc.round(height / 2))
                    .background(c.surface)
                    .drawWithContent {
                        drawContent()
                        val p = shimmer?.value ?: return@drawWithContent
                        val w = size.width
                        drawRect(androidx.compose.ui.graphics.Brush.horizontalGradient(
                            listOf(Color.Transparent, c.surfaceHigh.copy(alpha = 0.9f), Color.Transparent),
                            startX = w * p - w * 0.4f, endX = w * p + w * 0.4f,
                        ))
                    },
            )
        }
    }
}

/** A provider's mark without downloading logos: its first letter on a quiet color picked by its id. */
@Composable
fun Monogram(id: String, name: String, size: Dp = 36.dp) {
    val c = Oc.c
    // a known provider shows its own mark, in the text color on a quiet circle
    ProviderIcons.of(id)?.let { mark ->
        Box(Modifier.size(size).clip(CircleShape).background(c.text.copy(alpha = 0.07f)), contentAlignment = Alignment.Center) {
            androidx.compose.foundation.Image(mark, name, Modifier.size(size * 0.56f), colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(c.text))
        }
        return
    }
    val inks = listOf(c.accent, c.link, c.ok, c.warn, c.danger, c.textDim)
    val ink = inks[(id.hashCode() and 0x7fffffff) % inks.size]
    Box(Modifier.size(size).clip(CircleShape).background(ink.copy(alpha = if (c.isDark) 0.22f else 0.16f)), contentAlignment = Alignment.Center) {
        Txt(name.trim().take(1).uppercase().ifBlank { "?" }, size = (size.value * 0.44f).sp, color = ink, weight = FontWeight.SemiBold)
    }
}

@Composable
fun EmptyState(icon: ImageVector, title: String, text: String, modifier: Modifier = Modifier, mood: MiniMood = MiniMood.Idle) {
    Column(modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        // eliane: the little cloud instead of a big icon, glancing about, looking, or under its own rain
        if (Oc.look.id == "cloud" || Oc.almost) MiniCloudIcon(72.dp, mood) else Ico(icon, tint = Oc.c.textDim, size = 72.dp)
        Spacer(Modifier.height(24.dp))
        Txt(title, size = 22.sp, color = Oc.c.textDim, align = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Txt(text, size = 17.sp, color = Oc.c.textDim.copy(alpha = .85f), align = TextAlign.Center)
    }
}

/**
 * A scroll position that outlives the screen: going into a sub-screen and back (the screen leaves the
 * composition) brings you to the same place, not to the top. Kept for the app's lifetime, per [key].
 */
private val keptScroll = HashMap<String, androidx.compose.foundation.ScrollState>()

@Composable
fun rememberKeptScroll(key: String): androidx.compose.foundation.ScrollState = keptScroll.getOrPut(key) { androidx.compose.foundation.ScrollState(0) }

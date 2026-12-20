package app.ocmobile.ui.mega

import app.ocmobile.ui.theme.Mo

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import app.ocmobile.Graph
import app.ocmobile.data.Chat
import app.ocmobile.data.MegaSearch
import app.ocmobile.ui.Nav
import app.ocmobile.ui.Route
import app.ocmobile.ui.components.Ico
import app.ocmobile.ui.components.IconBtn
import app.ocmobile.ui.components.OcSwitch
import app.ocmobile.ui.components.SectionLabel
import app.ocmobile.ui.components.SettingsGroup
import app.ocmobile.ui.components.SettingsRow
import app.ocmobile.ui.components.Spinner
import app.ocmobile.ui.components.TopBar
import app.ocmobile.ui.components.Txt
import app.ocmobile.ui.components.tap
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Oc
import app.ocmobile.ui.theme.screenBackdrop
import kotlin.math.ceil

/** Where the planet and the list go on a screen of this size (under the top bar, above the input). */
class MegaGeom(val cx: Dp, val cy: Dp, val r: Dp, val listTop: Dp, val listWidth: Dp?)

fun megaGeom(w: Dp, h: Dp, top: Dp, bottom: Dp): MegaGeom {
    val inner = (h - top - bottom).coerceAtLeast(200.dp)
    return if (w >= 600.dp) {
        // wide: the planet in the middle, the cards in a column on the right running over its edge
        val r = min(inner * 0.4f, w * 0.24f).coerceAtLeast(40.dp)
        MegaGeom(w / 2, top + inner / 2, r, top + 52.dp, min(380.dp, w * 0.42f))
    } else {
        val r = min(w * 0.33f, inner * 0.22f)
        val cy = top + 70.dp + r
        MegaGeom(w / 2, cy, r, cy + r * 0.4f, null)
    }
}

private val CELL = 3.dp

/** The pixel sky: [planet] drawn every frame into a small bitmap, scaled up without smoothing. */
@Composable
fun PlanetCanvas(planet: Planet, geom: MegaGeom, modifier: Modifier = Modifier, showPlanet: Boolean = true) {
    val dens = LocalDensity.current
    val cellPx = with(dens) { CELL.toPx() }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var bmp by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var frame by remember { mutableLongStateOf(0L) }
    LaunchedEffect(size, geom) {
        if (size.width == 0) return@LaunchedEffect
        val cols = ceil(size.width / cellPx).toInt(); val rows = ceil(size.height / cellPx).toInt()
        planet.resize(cols, rows)
        with(dens) { planet.ax = geom.cx.toPx() / cellPx; planet.ay = geom.cy.toPx() / cellPx; planet.ar = geom.r.toPx() / cellPx }
        if (bmp?.width != cols || bmp?.height != rows) bmp = android.graphics.Bitmap.createBitmap(cols, rows, android.graphics.Bitmap.Config.ARGB_8888)
    }
    val motion = app.ocmobile.ui.theme.rememberMotionEnabled()
    LaunchedEffect(planet, motion) {
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                val dt = if (last == 0L) 0f else ((now - last) / 1e9f).coerceAtMost(0.05f)
                last = now
                val b = bmp ?: return@withFrameNanos
                if (planet.w != b.width || planet.h != b.height) return@withFrameNanos
                planet.step(if (motion) dt else 0.5f)
                planet.render(System.currentTimeMillis(), showPlanet)
                b.setPixels(planet.buf, 0, planet.w, 0, 0, planet.w, planet.h)
                frame = now
            }
        }
    }
    Box(modifier.fillMaxSize().onSizeChanged { size = it }.drawBehind {
        frame
        val b = bmp ?: return@drawBehind
        drawImage(
            b.asImageBitmap(), IntOffset.Zero, IntSize(b.width, b.height),
            dstSize = IntSize((b.width * cellPx).toInt(), (b.height * cellPx).toInt()), filterQuality = FilterQuality.None,
        )
    })
}

/** Starts the intro once for a search shown on screen, and points Earth at the newest page. */
@Composable
private fun rememberMegaPlanet(id: String, sites: List<MegaSearch.Site>, live: Boolean): Planet {
    val planet = remember(id) { Planet() }
    val anim = Graph.prefs.megaAnim
    LaunchedEffect(id, live) {
        if (!live) { if (planet.mode == Planet.Mode.Idle) planet.run(); planet.rest(); return@LaunchedEffect }
        if (planet.mode == Planet.Mode.Idle || planet.mode == Planet.Mode.Rest) {
            if (anim == "off") planet.run()
            else { planet.startIntro(full = anim == "full" && MegaSearch.introsPlayed == 0); MegaSearch.introsPlayed++ }
        }
    }
    val run = MegaSearch.runs[id]
    val current = sites.lastOrNull { it.search == null && !it.failed && run?.skipped?.containsKey(it.host) != true }
    LaunchedEffect(current?.key) {
        planet.zoomTarget = 1f
        current?.place?.let { planet.turnTo(it.lat, it.lon) }
    }
    // something was found on this page: lean in closer to where it is
    LaunchedEffect(current?.key, current?.found != null) {
        if (live && current?.found != null && current.place != null) planet.zoomTarget = 1.9f
    }
    planet.speedTarget = if (run?.phase == MegaSearch.Phase.Paused) 0f else 1f
    planet.marks = sites.filter { it.place != null && run?.skipped?.containsKey(it.host) != true }
        .map { Planet.Mark(it.place!!.lat, it.place.lon, live && it === current) }
    return planet
}

/** What the screen is while it searches: the planet, the numbers, a card per page. */
@Composable
fun MegaScene(id: String, chat: Chat, topPad: Dp, bottomPad: Dp) {
    val run = MegaSearch.runs[id] ?: return
    val sites by remember(chat) { derivedStateOf { MegaSearch.sites(chat, run.started) } }
    val planet = rememberMegaPlanet(id, sites, live = true)
    val showPlanet = Graph.prefs.megaAnim != "off"
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val g = megaGeom(maxWidth, maxHeight, topPad, bottomPad)
        PlanetCanvas(planet, g, showPlanet = showPlanet)
        // tap the sky to skip the flight
        Box(Modifier.fillMaxSize().tap(scale = 1f, enabled = !planet.introDone) { planet.skipIntro() })
        MegaHud(id, chat, run, Modifier.padding(top = topPad, start = 20.dp, end = 20.dp))
        val list = sites.asReversed()
        val listTop = if (showPlanet) g.listTop else topPad + 52.dp
        LazyColumn(
            (if (g.listWidth != null) Modifier.align(Alignment.TopEnd).padding(end = 16.dp).width(g.listWidth) else Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                .fillMaxSize().graphicsLayer { alpha = if (planet.introDone || !showPlanet) 1f else 0f },
            contentPadding = PaddingValues(top = listTop, bottom = bottomPad + 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(list, key = { it.key }) { s -> Box(Modifier.animateItem(fadeInSpec = tween(Mo.SMALL, easing = Mo.Out), placementSpec = tween(Mo.MEDIUM, easing = Mo.Out), fadeOutSpec = tween(Mo.TAP, easing = Mo.Out))) {
                val i = list.indexOf(s)
                SiteCard(id, s, run, compactByDefault = i >= (if (g.listWidth != null) 3 else 2), Modifier.animateItem())
            }}
            if (list.isEmpty()) item("wait") {
                Txt("Looking for the first pages…", Modifier.padding(start = 4.dp, top = 6.dp), size = 15.sp, color = Oc.c.textDim)
            }
        }
    }
}

/** After the search: the planet at rest behind the chat, the report starting over its lower half. */
@Composable
fun MegaBackdrop(id: String, chat: Chat, topPad: Dp, bottomPad: Dp, onBand: (Dp) -> Unit) {
    val run = MegaSearch.run(id) ?: return
    val sites by remember(chat) { derivedStateOf { MegaSearch.sites(chat, run.started) } }
    val planet = rememberMegaPlanet(id, sites, live = false)
    if (Graph.prefs.megaAnim == "off") { onBand(0.dp); return }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val g = megaGeom(maxWidth, maxHeight, topPad, bottomPad)
        LaunchedEffect(g.cy, g.r) { onBand(if (g.listWidth != null) 0.dp else g.cy + g.r * 0.1f - topPad) }
        PlanetCanvas(planet, g)
    }
}

@Composable
private fun MegaHud(id: String, chat: Chat, run: MegaSearch.Run, modifier: Modifier) {
    val c = Oc.c
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(id) { while (true) { kotlinx.coroutines.delay(1000); now = System.currentTimeMillis() } }
    val pages by remember(chat) { derivedStateOf { MegaSearch.sites(chat, run.started).count { it.search == null } } }
    val tokens by remember(chat) { derivedStateOf { MegaSearch.tokens(chat, run.started) } }
    fun clock(ms: Long): String { val s = ms / 1000; return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60) }
    val tl = MegaSearch.timeLimitMs; val kl = MegaSearch.tokenLimit
    fun k(n: Long) = if (n >= 1_000_000) "%.1fM".format(n / 1e6) else "${n / 1000}k"
    Column(modifier) {
        @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            if (run.phase == MegaSearch.Phase.Paused) Txt("Paused", size = 13.sp, color = c.warn, family = Oc.mono)
            Txt(clock(run.elapsed(now)) + (if (tl == Long.MAX_VALUE) "" else " of " + clock(tl)), size = 13.sp, color = c.accent, family = Oc.mono, raw = true)
            Txt("$pages of ${MegaSearch.siteLimit} sites", size = 13.sp, color = c.accent, family = Oc.mono)
            Txt(k(tokens) + (if (kl == Long.MAX_VALUE) " tokens" else " of ${k(kl)} tokens"), size = 13.sp, color = c.accent, family = Oc.mono)
        }
        val model = Graph.prefs.megaModel.takeIf { it.contains('/') }?.let { Graph.catalog.model(it.substringBefore('/'), it.substringAfter('/'))?.name }
            ?: Graph.catalog.model(Graph.prefs.providerId, Graph.prefs.modelId)?.name ?: Graph.prefs.modelId
        Txt(model, Modifier.padding(top = 2.dp), size = 13.sp, color = c.textDim, maxLines = 1, raw = true)
    }
}

private val CARD_BG = Color(0xE6F3F4F6)
private val CARD_TEXT = Color(0xFF121418)
private val CARD_DIM = Color(0xFF5B616A)
private val CARD_LINE = Color(0x1F121418)

/** One page: white and a little see-through over the planet, the text itself solid. */
@Composable
private fun SiteCard(id: String, s: MegaSearch.Site, run: MegaSearch.Run, compactByDefault: Boolean, modifier: Modifier) {
    var open by remember(s.key) { mutableStateOf<Boolean?>(null) }
    val compact = !(open ?: !compactByDefault)
    val skipped = run.skipped.containsKey(s.host)
    val shape = RoundedCornerShape(12.dp)
    // a new card slides in from the right
    val inX = remember(s.key) { Animatable(if (Graph.prefs.megaAnim == "off") 0f else 1f) }
    LaunchedEffect(s.key) { inX.animateTo(0f, tween(Mo.SMALL, easing = Mo.Out)) }
    Column(
        modifier.fillMaxWidth().graphicsLayer { translationX = inX.value * 48.dp.toPx(); alpha = (1f - inX.value) * (if (skipped) 0.55f else 1f) }
            .clip(shape).background(CARD_BG).border(1.dp, CARD_LINE, shape)
            .tap(scale = 1f) { open = compact }
            .animateContentSize(tween(Mo.SMALL, easing = Mo.Out)).padding(horizontal = 14.dp, vertical = if (compact) 9.dp else 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(20.dp).clip(RoundedCornerShape(5.dp)).background(CARD_TEXT), contentAlignment = Alignment.Center) {
                if (s.search != null) Ico(Ic.Search, tint = Color(0xFFF3F4F6), size = 13.dp)
                else Txt(s.host.first().uppercase(), size = 11.sp, color = Color(0xFFF3F4F6), family = Oc.mono, raw = true)
            }
            Spacer(Modifier.width(9.dp))
            Txt(if (s.search != null) "Search" else s.host, Modifier.weight(1f, fill = false), size = 15.sp, color = CARD_TEXT, weight = FontWeight.SemiBold, maxLines = 1, raw = s.search == null)
            s.place?.let { Spacer(Modifier.width(8.dp)); Txt(it.city, size = 13.sp, color = CARD_DIM, maxLines = 1, raw = true) }
            Spacer(Modifier.weight(1f))
            val sec = ((s.at - run.started).coerceAtLeast(0) / 1000)
            Txt("%d:%02d".format(sec / 60, sec % 60), size = 12.sp, color = CARD_DIM, family = Oc.mono, raw = true)
        }
        if (!compact) {
            val status = when {
                skipped -> "Skipped. It won't open ${s.host} again in this search."
                s.search != null -> (if (s.running) "Searching: " else "Searched: ") + s.search
                s.failed -> "Couldn't open this page"
                s.running -> "Opening ${s.url.removePrefix("https://").removePrefix("http://").take(80)}"
                else -> "Read: " + (s.title ?: s.url.removePrefix("https://").removePrefix("http://").take(80))
            }
            Txt(status, Modifier.padding(top = 6.dp), size = 14.sp, color = CARD_DIM, lineHeight = 19.sp, maxLines = 3, raw = !skipped)
            if (!skipped) s.found?.let { Txt(it, Modifier.padding(top = 4.dp), size = 14.sp, color = CARD_TEXT, lineHeight = 19.sp, raw = true) }
            if (!skipped && s.search == null && !s.running && MegaSearch.searching(id)) Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CardButton("Skip site") { MegaSearch.skip(id, s.host) }
                val deeper = run.deeper.containsKey(s.url)
                CardButton(if (deeper) "Next up" else "Go deeper", on = deeper) { if (!deeper) MegaSearch.deeper(id, s.url) }
                val kept = run.kept.containsKey(s.host)
                CardButton(if (kept) "Remembered" else "Remember", on = kept) { if (!kept) MegaSearch.keep(id, s.host) }
            }
        }
    }
}

@Composable
private fun CardButton(text: String, on: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        Modifier.clip(shape).then(if (on) Modifier.background(CARD_TEXT) else Modifier.border(1.dp, CARD_LINE, shape))
            .tap(onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp),
    ) { Txt(text, size = 13.sp, color = if (on) Color(0xFFF3F4F6) else CARD_TEXT, weight = FontWeight.Medium) }
}

/** Top bar, next to the menu: turning while it searches (tap to pause), a play mark while paused. */
@Composable
fun MegaPauseButton(id: String) {
    val c = Oc.c
    val run = MegaSearch.runs[id] ?: return
    val paused = run.phase == MegaSearch.Phase.Paused
    Box(
        Modifier.size(48.dp).clip(CircleShape).background(c.surfaceHigh.copy(alpha = 0.7f)).border(1.dp, c.border, CircleShape)
            .tap { if (paused) MegaSearch.resumeSearch(id) else MegaSearch.pause(id) },
        contentAlignment = Alignment.Center,
    ) {
        if (paused) Ico(Ic.Play, size = 20.dp, contentDescription = app.ocmobile.data.I18n.t("Resume")) else Spinner(22.dp, c.text)
    }
}

/**
 * The risk notice before the first Mega search, over the whole app. ChatHub.send waits for the
 * answer; the app shakes once as it opens (Root).
 */
@Composable
fun MegaConsentHost(nav: Nav) {
    val d = MegaSearch.consent ?: return
    val c = Oc.c
    val prefs = Graph.prefs
    var ok by remember(d) { mutableStateOf(false) }
    val time = prefs.megaTime.toLongOrNull()?.takeIf { it > 0 }?.let { "$it min" } ?: "no time limit"
    val tokens = prefs.megaTokens.toLongOrNull()?.takeIf { it > 0 }?.let { "${it}k tokens" } ?: "no token budget"
    androidx.compose.material3.AlertDialog(
        onDismissRequest = { d.complete(false) },
        containerColor = c.surface,
        shape = Oc.round(28.dp),
        title = { Txt("Before the first Mega search", size = 20.sp, weight = FontWeight.Medium) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf(
                    "The model opens websites on its own, without asking about each one.",
                    app.ocmobile.data.I18n.t("Pages can contain text written to trick the model.") + " " + app.ocmobile.data.I18n.t(if (prefs.megaActions == "read") "It only reads pages unless you allow more in settings." else "You allowed it to do more than read pages."),
                    "A long search uses a lot of tokens. Your limits now: ${app.ocmobile.data.I18n.t(time)}, ${prefs.megaSites} sites, ${app.ocmobile.data.I18n.t(tokens)}.",
                    "You can pause or stop at any moment and keep what it found.",
                ).forEach { Row { Txt("•", size = 15.sp, color = c.textDim); Spacer(Modifier.width(8.dp)); Txt(it, size = 15.sp, color = c.text, lineHeight = 21.sp) } }
                Row(Modifier.padding(top = 6.dp).clip(Oc.round(10.dp)).tap(scale = 1f) { ok = !ok }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Checkbox(ok, { ok = it })
                    Txt("I understand", size = 16.sp)
                }
                Txt("Change limits", Modifier.clip(Oc.round(8.dp)).tap(scale = 1f) { d.complete(false); nav.push(Route.MegaSettings) }.padding(vertical = 4.dp), size = 14.sp, color = c.link)
            }
        },
        confirmButton = {
            Box(Modifier.clip(Oc.pill).tap(enabled = ok) { d.complete(true) }.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Txt("Start search", size = 16.sp, color = if (ok) c.link else c.textDim, weight = FontWeight.Medium)
            }
        },
        dismissButton = {
            Box(Modifier.clip(Oc.pill).tap { d.complete(false) }.padding(horizontal = 14.dp, vertical = 10.dp)) { Txt("Cancel", size = 16.sp, color = c.textDim) }
        },
    )
}

/** Settings → Mega search: the switch that puts it into the model menu, the limits and what it may do. */
@Composable
fun MegaSettingsScreen(nav: Nav) {
    val c = Oc.c
    val p = Graph.prefs
    var modelPick by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().screenBackdrop("MegaSettings")) {
        TopBar("Mega search", left = { IconBtn(Ic.Back, { nav.pop() }) })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 40.dp)) {
            Txt(
                "A long web search: the model opens site after site until it has an answer or reaches your limits. The chat shows the planet and a card for each page, and you can steer it while it works. Beta.",
                Modifier.padding(horizontal = 20.dp).padding(bottom = 14.dp), size = 15.sp, color = c.textDim, lineHeight = 21.sp,
            )
            SettingsGroup {
                SettingsRow("Show in the model menu", subtitle = "Pick it there before you send", icon = Ic.Globe, trailing = { OcSwitch(p.megaEnabled) { p.megaEnabled = it; if (!it) p.megaArmed = false } })
            }
            SectionLabel("Model")
            SettingsGroup {
                val name = p.megaModel.takeIf { it.contains('/') }?.let { Graph.catalog.model(it.substringBefore('/'), it.substringAfter('/'))?.name ?: it.substringAfter('/') }
                SettingsRow("Model that searches", subtitle = name ?: "The one picked in the chat", icon = Ic.Cpu, chevron = true, onClick = { modelPick = true })
            }
            SectionLabel("Limits")
            SettingsGroup {
                Choice("Time", listOf("10" to "10 min", "30" to "30 min", "60" to "1 hour", "120" to "2 hours", "0" to "No limit"), p.megaTime) { p.megaTime = it }
                Choice("Sites per search", listOf("10" to "10", "20" to "20", "40" to "40", "80" to "80", "200" to "200"), p.megaSites) { p.megaSites = it }
                Choice("Token budget", listOf("200" to "200k", "400" to "400k", "1000" to "1M", "0" to "No limit"), p.megaTokens) { p.megaTokens = it }
                Choice("Directions at once", listOf("1" to "1", "2" to "2", "3" to "3", "5" to "5"), p.megaParallel) { p.megaParallel = it }
            }
            if (p.megaTime == "0" || p.megaTokens == "0") Txt(
                "With no limit it runs until you stop it. Keep an eye on it.",
                Modifier.padding(horizontal = 20.dp, vertical = 8.dp), size = 13.sp, color = c.warn, lineHeight = 18.sp,
            )
            SectionLabel("What it may do")
            SettingsGroup {
                Choice("Allowed", listOf("read" to "Read pages", "download" to "Read and save files", "code" to "Also run commands"), p.megaActions) { p.megaActions = it }
                SettingsRow("Ask before short links", subtitle = "bit.ly, t.co and the like wait for your yes", trailing = { OcSwitch(p.megaAskLinks) { p.megaAskLinks = it } })
            }
            Txt("Reading only is the safest: pages can contain text written to trick the model.", Modifier.padding(horizontal = 20.dp, vertical = 8.dp), size = 13.sp, color = c.textDim, lineHeight = 18.sp)
            SectionLabel("Sites")
            Field("Never open", p.megaBlock, "one per line") { p.megaBlock = it }
            Field("Check first", p.megaPrefer, "e.g. wikipedia.org") { p.megaPrefer = it }
            SectionLabel("Report")
            SettingsGroup {
                Choice("Format", listOf("short" to "Short", "detailed" to "Detailed", "table" to "Comparison table"), p.megaReport) { p.megaReport = it }
                SettingsRow("Also save as a file", subtitle = "A .md in the outbox, linked in the chat", trailing = { OcSwitch(p.megaSaveFile) { p.megaSaveFile = it } })
                SettingsRow("Save the key facts to memory", trailing = { OcSwitch(p.megaSaveMemory) { p.megaSaveMemory = it } })
                SettingsRow("Notify when it's done", subtitle = "The search runs on the server, so you can close the app", trailing = { OcSwitch(p.megaNotify) { p.megaNotify = it } })
            }
            SectionLabel("Look")
            SettingsGroup {
                Choice("Animation", listOf("full" to "Full", "reduced" to "Reduced", "off" to "Off"), p.megaAnim) { p.megaAnim = it }
            }
            Txt("Full plays the solar system once per app start, then only the flight to Earth. Off shows the list alone.", Modifier.padding(horizontal = 20.dp, vertical = 8.dp), size = 13.sp, color = c.textDim, lineHeight = 18.sp)
            if (p.megaConsent) SettingsGroup(Modifier.padding(top = 12.dp)) {
                SettingsRow("Show the risk notice again", icon = Ic.Warning, onClick = { p.megaConsent = false; Graph.chats.toasts.tryEmit("The notice will show before the next search") })
            }
        }
    }
    if (modelPick) app.ocmobile.ui.screens.ModelPicker({ modelPick = false }, allowChatModel = true) { pid, mid ->
        p.megaModel = if (pid.isBlank()) "" else "$pid/$mid"; modelPick = false
    }
}

/** A row with a value; tapping it lists the options under it. */
@Composable
private fun Choice(title: String, options: List<Pair<String, String>>, value: String, onPick: (String) -> Unit) {
    val c = Oc.c
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().background(c.surface).animateContentSize(tween(Mo.SMALL, easing = Mo.Out))) {
        SettingsRow(title, trailing = { Txt(options.firstOrNull { it.first == value }?.second ?: value, size = 16.sp, color = c.textDim) }, onClick = { open = !open })
        if (open) {
            @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
            androidx.compose.foundation.layout.FlowRow(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                options.forEach { (k, label) ->
                    val sel = k == value
                    Box(
                        Modifier.clip(Oc.round(10.dp)).then(if (sel) Modifier.background(c.text) else Modifier.border(1.dp, c.border, Oc.round(10.dp)))
                            .tap { onPick(k); open = false }.padding(horizontal = 14.dp, vertical = 8.dp),
                    ) { Txt(label, size = 15.sp, color = if (sel) c.bg else c.text) }
                }
            }
        }
    }
}

@Composable
private fun Field(title: String, value: String, hint: String, onChange: (String) -> Unit) {
    val c = Oc.c
    var t by remember { mutableStateOf(value) }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        Txt(title, Modifier.padding(start = 4.dp, bottom = 6.dp), size = 15.sp)
        app.ocmobile.ui.components.OcTextField(t, { t = it; onChange(it) }, placeholder = hint, singleLine = false)
    }
}

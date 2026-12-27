package app.ocmobile.ui

import androidx.compose.animation.animateContentSize

import app.ocmobile.ui.theme.Mo

import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars

import app.ocmobile.ui.components.trackTouches
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import app.ocmobile.ui.theme.Ic
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import app.ocmobile.Graph
import app.ocmobile.runtime.RuntimeState
import app.ocmobile.ui.components.Spinner
import app.ocmobile.ui.components.Ico
import app.ocmobile.ui.components.Txt
import app.ocmobile.ui.screens.CapabilitiesScreen
import app.ocmobile.ui.screens.OcSettingsScreen
import app.ocmobile.ui.screens.AppearanceScreen
import app.ocmobile.ui.screens.AboutScreen
import app.ocmobile.ui.screens.AgentsScreen
import app.ocmobile.ui.screens.EditionScreen
import app.ocmobile.ui.screens.ChatScreen
import app.ocmobile.ui.screens.ConfigEditorScreen
import app.ocmobile.ui.screens.ArtifactsScreen
import app.ocmobile.ui.screens.ConnectScreen
import app.ocmobile.ui.screens.MemoryScreen
import app.ocmobile.ui.screens.ConsoleLoginScreen
import app.ocmobile.ui.screens.LoginScreen
import app.ocmobile.ui.screens.CodeScreen
import app.ocmobile.ui.screens.ScheduledScreen
import app.ocmobile.ui.screens.ConnectorsScreen
import app.ocmobile.ui.screens.DrawerContent
import app.ocmobile.ui.screens.HomeScreen
import app.ocmobile.ui.screens.ModelsScreen
import app.ocmobile.ui.screens.PermissionsScreen
import app.ocmobile.ui.screens.ProfileScreen
import app.ocmobile.ui.screens.ProjectsScreen
import app.ocmobile.ui.screens.ProvidersScreen
import app.ocmobile.ui.screens.RecentsScreen
import app.ocmobile.ui.screens.ServerScreen
import app.ocmobile.ui.screens.SettingsScreen
import app.ocmobile.ui.screens.SetupScreen
import app.ocmobile.ui.screens.SkillsScreen
import app.ocmobile.ui.screens.UsageScreen
import app.ocmobile.ui.theme.Oc
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The menu glides out in 260 ms and back in 220 ms with a soft stop, as in Claude. Material's own open() and
 * close() take its fast spring: across the whole width that read as a jump, about two frames.
 */
@Suppress("DEPRECATION")
private suspend fun androidx.compose.material3.DrawerState.slideOpen() =
    animateTo(DrawerValue.Open, androidx.compose.animation.core.tween(240, easing = Mo.Out))
@Suppress("DEPRECATION")
private suspend fun androidx.compose.material3.DrawerState.slideClose() =
    animateTo(DrawerValue.Closed, androidx.compose.animation.core.tween(190, easing = Mo.Out))

private const val DRAWER_WIDTH = 0.94f
/** The permanent chat list on a tablet or a phone on its side. */
private val SIDE_WIDTH = 320.dp
private const val DRAWER_SHRINK = 0.08f
/** A screen sliding over another in Eliane. */
private const val PUSH_MS = 170
private const val DRAWER_CORNER = 28f

@Composable
fun OcRoot() {
    val c = Oc.c
    val view = LocalView.current
    SideEffect {
        val w = (view.context as? android.app.Activity)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(w, view).apply {
            isAppearanceLightStatusBars = !c.isDark
            isAppearanceLightNavigationBars = !c.isDark
        }
    }
    val rt by Graph.runtime.state.collectAsState()
    // where the finger last went down: Eliane's windows open right there
    // before the first Mega search the whole app shakes once, then the risk notice opens
    val shakeX = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(app.ocmobile.data.MegaSearch.shake) {
        if (app.ocmobile.data.MegaSearch.shake > 0) listOf(-6f, 5f, -4f, 3f, 0f).forEach { shakeX.animateTo(it, androidx.compose.animation.core.tween(30)) }
    }
    Box(Modifier.fillMaxSize().background(c.bg).then(Modifier.trackTouches()).graphicsLayer { translationX = shakeX.value * density }) {
        // once onboarded, a failed local install must not lock the app on the setup screen:
        // OpenRouter mode needs no local server, and retrying lives in Settings > Servidor local
        if (rt is RuntimeState.NotInstalled || rt is RuntimeState.Installing ||
            (rt is RuntimeState.InstallFailed && !Graph.prefs.onboarded)) SetupScreen(rt)
        else { Shell(rt); app.ocmobile.ui.components.UpdateHost(); app.ocmobile.ui.mega.MegaConsentHost(remember { app.ocmobile.ui.NavMemory.nav }) }
        // the welcome tour sits on top of the app and takes all touches: nothing underneath can be pressed
        if (!Graph.prefs.onboarded) Box(Modifier.fillMaxSize().pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }) {
            app.ocmobile.ui.screens.Onboarding()
        }
        app.ocmobile.ui.components.IntroHost()
        ToastHost()
        UndoHost()
        ReplyBanner()
        if (Graph.prefs.onboarded && rt is RuntimeState.Running) app.ocmobile.ui.screens.StorageOffer(remember { app.ocmobile.ui.NavMemory.nav })
        if (Graph.prefs.onboarded) FinalNoticesHost()
    }
}

/**
 * A chat answered while you were on another screen: a banner drops in from the top with the chat's name and
 * the start of the reply, like a message notification. A tap opens the chat; it goes by itself after a few seconds.
 */
@Composable
private fun ReplyBanner() {
    val c = Oc.c
    var shown by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        Graph.chats.replied.collect { id -> shown = id; delay(4500); if (shown == id) shown = null }
    }
    var last by remember { mutableStateOf<String?>(null) }
    if (shown != null) last = shown
    Box(Modifier.fillMaxSize().statusBarsPadding().padding(top = 8.dp), contentAlignment = Alignment.TopCenter) {
        AnimatedVisibility(
            shown != null,
            enter = androidx.compose.animation.fadeIn(tween(Mo.SMALL, easing = Mo.Out)) + androidx.compose.animation.slideInVertically(tween(Mo.SMALL, easing = Mo.Out)) { -it },
            exit = androidx.compose.animation.fadeOut(tween(Mo.TAP, easing = Mo.Out)) + androidx.compose.animation.slideOutVertically(tween(Mo.SMALL, easing = Mo.Out)) { -it / 2 },
        ) {
            val id = last ?: return@AnimatedVisibility
            val title = Graph.chats.session(id)?.displayTitle?.ifBlank { null } ?: "Chat"
            val reply = remember(id) {
                Graph.chats.chat(id).messages.lastOrNull { !it.info.isUser }?.parts?.filter { it.type == "text" }?.joinToString(" ") { it.text }
                    ?.replace(Regex("[`*#>_]"), "")?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
            }
            Row(
                Modifier.padding(horizontal = 12.dp).fillMaxWidth().clip(Oc.round(20.dp)).background(c.surfaceHigh).border(1.dp, c.border, Oc.round(20.dp))
                    .clickable { shown = null; app.ocmobile.ui.NavMemory.nav.openChat(id) }.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(34.dp).clip(CircleShape).background(c.text.copy(alpha = 0.08f)), contentAlignment = Alignment.Center) {
                    if (Oc.look.id == "cloud") app.ocmobile.ui.components.MiniCloudIcon(20.dp) else Ico(Ic.Chat, size = 18.dp)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Txt(title, size = 15.sp, weight = androidx.compose.ui.text.font.FontWeight.Medium, maxLines = 1, raw = true)
                    Txt(reply.ifBlank { "The task is done" }, size = 14.sp, color = c.textDim, maxLines = 2, lineHeight = 19.sp, raw = reply.isNotBlank())
                }
            }
        }
    }
}

@Composable
private fun Shell(rt: RuntimeState) {
    val c = Oc.c
    val nav = remember { app.ocmobile.ui.NavMemory.nav }
    val openReq by Graph.chats.openRequest.collectAsState()
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    LaunchedEffect(openReq) {
        openReq?.let { r ->
            when (r) {
                "route:settings" -> { drawer.slideClose(); nav.root(Route.Settings) }
                "route:home" -> { drawer.slideClose(); nav.root(Route.Home) }
                "route:code" -> { drawer.slideClose(); nav.root(Route.Code) }
                "route:about" -> { drawer.slideClose(); nav.root(Route.Settings); nav.push(Route.About) }
                "route:server" -> { drawer.slideClose(); nav.root(Route.Settings); nav.push(Route.Server) }
                "route:memory" -> { drawer.slideClose(); nav.root(Route.Memory) }
                "route:drawer" -> drawer.slideOpen()
                "route:onboarding" -> Graph.prefs.onboarded = false
                "route:onboarded" -> Graph.prefs.onboarded = true
                "route:github" -> { drawer.slideClose(); nav.root(Route.Settings); nav.push(Route.GitHub) }
                "route:backup" -> { drawer.slideClose(); nav.root(Route.Settings); nav.push(Route.Backup) }
                "route:skills" -> { drawer.slideClose(); nav.root(Route.Settings); nav.push(Route.Skills) }
                "route:phone" -> { drawer.slideClose(); nav.root(Route.Settings); nav.push(Route.PhoneTools) }
                "route:bus" -> { drawer.slideClose(); nav.root(Route.Home); nav.push(Route.BusLive) }
                "route:phonecontrol" -> { drawer.slideClose(); nav.root(Route.Settings); nav.push(Route.PhoneControl) }
                "route:team" -> { drawer.slideClose(); nav.root(Route.Settings); nav.push(Route.Team) }
                "route:openrouter" -> { drawer.slideClose(); nav.root(Route.Home); nav.push(Route.OpenRouter) }
                "route:login" -> { drawer.slideClose(); nav.root(Route.Home); nav.push(Route.Login) }
                "route:providers" -> { drawer.slideClose(); nav.root(Route.Home); nav.push(Route.Providers) }
                "route:github-screen" -> { drawer.slideClose(); nav.root(Route.Settings); nav.push(Route.GitHub) }
                "route:intro" -> app.ocmobile.ui.components.Intro.replay.intValue++
                else -> if (r.startsWith("route:connect:")) { drawer.slideClose(); nav.push(Route.Connect(r.removePrefix("route:connect:"))) }
                    else if (r.startsWith("route:console:")) { drawer.slideClose(); nav.push(Route.ConsoleLogin(r.removePrefix("route:console:"))) }
                    else if (r.startsWith("route:preview:")) { drawer.slideClose(); nav.push(Route.Preview(r.removePrefix("route:preview:"), (nav.current as? Route.Chat)?.id)) }
                    else if (!r.startsWith("route:")) nav.openChat(r)
            }
            Graph.chats.openRequest.value = null
        }
    }
    // tablets and phones on their side (issue #27): the chat list stays on the left beside the open chat, the menu
    // button hides and shows it; on a phone held upright the side menu slides out over the screen as before
    val cfg = androidx.compose.ui.platform.LocalConfiguration.current
    val wide = cfg.screenWidthDp >= 840 || (cfg.screenWidthDp >= 600 && cfg.screenWidthDp > cfg.screenHeightDp)
    var sideOpen by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(true) }
    val wideNow by androidx.compose.runtime.rememberUpdatedState(wide)
    val open = remember { { if (wideNow) sideOpen = !sideOpen else scope.launch { drawer.slideOpen() }; Unit } }
    // turned upright again with the menu out: it doesn't stay hanging over the screen
    LaunchedEffect(wide) { if (wide && drawer.isOpen) drawer.slideClose() }

    // How far the drawer is out, 0..1: the screen behind follows it to the right and shrinks a little.
    var screenW by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    // eliane: the menu takes the whole screen and pushes the chat out, as in ChatGPT
    val drawerWidth = if (Oc.almost) 1f else DRAWER_WIDTH
    val sheetW = screenW * drawerWidth
    // eliane: the menu follows a sideways swipe from anywhere on the screen, as in ChatGPT. Material's own drag
    // wanted half the screen before it would open the full-width menu; this one opens it after a short pull or a flick
    val pull = remember { androidx.compose.animation.core.Animatable(0f) }
    fun drawerProgress(): Float {
        val off = drawer.currentOffset
        val material = if (sheetW <= 0f || off.isNaN()) (if (drawer.isOpen) 1f else 0f) else (1f + off / sheetW).coerceIn(0f, 1f)
        return maxOf(material, pull.value)
    }
    // the keyboard goes away as soon as the drawer starts to come out, not after it's open
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    LaunchedEffect(drawer, sheetW) {
        snapshotFlow { drawerProgress() > 0.02f }.collect { out -> if (out) { keyboard?.hide(); focus.clearFocus(force = true) } }
    }
    // the mascot on the home screen watches the menu come out (rounded so it doesn't redraw every pixel)
    LaunchedEffect(drawer, sheetW) {
        snapshotFlow { (drawerProgress() * 20).toInt() / 20f }.collect { app.ocmobile.ui.components.MascotSignals.drawer = it }
    }

    // The server starts by itself when the app opens.
    var autostarted by remember { mutableStateOf(false) }
    LaunchedEffect(rt) {
        // One brain at a time: only auto-start the local server when local is the chosen brain,
        // and never over a stop the user asked for (userStopped): they start it again by hand
        if (!autostarted && (rt is RuntimeState.Stopped || rt is RuntimeState.Crashed) && !Graph.runtime.desiredRunning && Graph.prefs.autoStartServer && !Graph.runtime.userStopped && app.ocmobile.data.Hybrid.chosenBrain() == "local") { autostarted = true; Graph.runtime.startServer() }
    }
    LaunchedEffect(rt is RuntimeState.Running) {
        if (rt is RuntimeState.Running) { Graph.catalog.refresh(); Graph.chats.refreshSessions() }
    }
    // First launch after the environment is installed: offer to sign in (can be skipped).
    LaunchedEffect(Unit) {
        if (Graph.prefs.onboarded && !Graph.prefs.loginSeen && Graph.prefs.signedIn.isBlank()) { kotlinx.coroutines.delay(500); nav.push(Route.Login) }
    }

    // the side menu goes back with the finger too: it slides left by as much as the finger went, the chat comes
    // out from behind it; let go and it closes from there, turn back and it settles open again
    val menuBack = remember { androidx.compose.animation.core.Animatable(0f) }
    androidx.activity.compose.PredictiveBackHandler(drawer.isOpen) { progress ->
        try {
            progress.collect { e -> menuBack.snapTo(sheetW * 0.9f * e.progress) }
            menuBack.animateTo(sheetW, tween(Mo.SMALL, easing = Mo.Out))
            drawer.snapTo(DrawerValue.Closed)
            menuBack.snapTo(0f)
        } catch (e: kotlinx.coroutines.CancellationException) {
            scope.launch { menuBack.animateTo(0f, tween(Mo.SMALL, easing = Mo.Out)) }
            throw e
        }
    }
    // back follows the finger, as in ChatGPT and Claude: the system's back gesture (Android 14+) reports how far
    // the finger went, the screen slides right with it and the one underneath shows; let go to go back, or
    // turn the finger round to stay. Three-button navigation gets the same slide after the tap.
    val back = remember { androidx.compose.animation.core.Animatable(0f) }
    // the screen shown underneath, fixed when the gesture starts: after the pop it stays on top of the freshly
    // built screen for two frames, so the swap never shows a half-built (black) screen
    var under by remember { mutableStateOf<Route?>(null) }
    suspend fun finishBack() {
        back.animateTo(screenW, tween(130, easing = Mo.Out))
        nav.popAfterSwipe()
        repeat(3) { androidx.compose.runtime.withFrameNanos { } }
        back.snapTo(0f); under = null
    }
    androidx.activity.compose.PredictiveBackHandler(!drawer.isOpen && (nav.stack.size > 1 || nav.current != Route.Home)) { progress ->
        try {
            under = nav.previous ?: Route.Home
            progress.collect { e -> back.snapTo(screenW * 0.9f * e.progress) }
            finishBack()
        } catch (e: kotlinx.coroutines.CancellationException) {
            scope.launch { back.animateTo(0f, tween(Mo.SMALL, easing = Mo.Out)); under = null }
            throw e
        }
    }

    androidx.compose.foundation.layout.Row(Modifier.fillMaxSize()) {
    // the permanent list: the same side menu, standing beside the screen; picking a chat leaves it where it is
    androidx.compose.animation.AnimatedVisibility(
        wide && sideOpen,
        enter = androidx.compose.animation.expandHorizontally(tween(Mo.MEDIUM, easing = Mo.Out)) + fadeIn(tween(Mo.SMALL, easing = Mo.Out)),
        exit = androidx.compose.animation.shrinkHorizontally(tween(Mo.MEDIUM, easing = Mo.Out)) + fadeOut(tween(Mo.TAP, easing = Mo.Out)),
    ) {
        Row(Modifier.fillMaxHeight()) {
            Box(Modifier.width(SIDE_WIDTH).fillMaxHeight().background(c.bg)) { DrawerContent(nav, shown = true) { } }
            Box(Modifier.width(1.dp).fillMaxHeight().background(c.border))
        }
    }
    // the same place in the tree in both layouts, so turning the tablet keeps the open chat and everything in it
    Box(Modifier.weight(1f).fillMaxHeight()) {
    ModalNavigationDrawer(
        drawerState = drawer,
        // the full-screen menu pushes the chat away, nothing is left under it to dim
        scrimColor = if (Oc.almost) androidx.compose.ui.graphics.Color.Transparent else androidx.compose.material3.DrawerDefaults.scrimColor,
        // the swipe opens the drawer only on the home screen and in a chat (elsewhere it would fight with
        // scrolling, pages and back); while a finger is on the mascot it doesn't either: it's being petted and pulled
        gesturesEnabled = !wide && (drawer.isOpen || (!Oc.almost && drawerSwipe(nav.current) && !app.ocmobile.ui.components.MascotGrab.held)),
        drawerContent = {
            if (!wide) ModalDrawerSheet(drawerContainerColor = c.bg, drawerShape = RectangleShape, windowInsets = WindowInsets(0), modifier = Modifier.fillMaxWidth(drawerWidth).then(
                if (!Oc.almost) Modifier.graphicsLayer { translationX = -menuBack.value }
                else Modifier.graphicsLayer {
                    // Eliane, measured from ChatGPT's recording: the menu doesn't slide over, it comes up in place,
                    // from 24 dp to the left, out of a blur into focus; the back gesture takes it the same way out
                    // closed, it stays where Material put it, off the screen: shifted back in, the invisible menu
                    // lay over the screen and took its taps (the menu button opened a chat from it)
                    val p = drawerProgress()
                    val q = p * (1f - menuBack.value / sheetW.coerceAtLeast(1f))
                    // brought back over Material's own offset, so it also stands in place while pulled by hand
                    val off = drawer.currentOffset.takeIf { !it.isNaN() } ?: if (drawer.isOpen) 0f else -sheetW
                    if (p > 0f) translationX = -off - 24.dp.toPx() * (1f - q)
                    alpha = q
                    if (android.os.Build.VERSION.SDK_INT >= 31 && q < 0.999f) {
                        val r = 18.dp.toPx() * (1f - q)
                        if (r > 0.5f) renderEffect = androidx.compose.ui.graphics.BlurEffect(r, r)
                    }
                },
            )) {
                // its lines come in as soon as it starts to come out: pulled by hand, the target stays "closed" until
                // the finger lets go, and the menu used to slide out empty
                val out by androidx.compose.runtime.remember { androidx.compose.runtime.derivedStateOf { drawer.targetValue == DrawerValue.Open || drawerProgress() > 0.02f } }
                DrawerContent(nav, shown = out) { scope.launch { drawer.slideClose() } }
            }
        },
    ) {
        val shrink = !Oc.almost
        val pullable = Oc.almost && !wide && !drawer.isOpen && drawerSwipe(nav.current)
        Box(
            Modifier.fillMaxSize().onSizeChanged { screenW = it.width.toFloat() }.then(
                if (!pullable) Modifier else Modifier.pointerInput(nav.current) {
                    val vt = androidx.compose.ui.input.pointer.util.VelocityTracker()
                    // 60% of the width brings it all the way; let go past a fifth, or flick, and it opens
                    val span = { (screenW * 0.6f).coerceAtLeast(1f) }
                    detectHorizontalDragGestures(
                        onDragStart = { vt.resetTracking() },
                        onDragEnd = {
                            val v = vt.calculateVelocity().x
                            scope.launch {
                                if (pull.value > 0.2f || v > 350.dp.toPx()) {
                                    pull.animateTo(1f, tween(Mo.SMALL, easing = Mo.Out))
                                    drawer.snapTo(DrawerValue.Open)
                                } else pull.animateTo(0f, tween(Mo.SMALL, easing = Mo.Out))
                                pull.snapTo(0f)
                            }
                        },
                        onDragCancel = { scope.launch { pull.animateTo(0f, tween(Mo.SMALL, easing = Mo.Out)) } },
                    ) { change, dx ->
                        if (app.ocmobile.ui.components.MascotGrab.held) return@detectHorizontalDragGestures
                        // only a pull to the right starts it; back to the left takes it in again
                        if (pull.value == 0f && dx < 0f) return@detectHorizontalDragGestures
                        change.consume()
                        vt.addPosition(change.uptimeMillis, change.position)
                        scope.launch { pull.snapTo((pull.value + dx / span()).coerceIn(0f, 1f)) }
                    }
                },
            ).graphicsLayer {
                val p = drawerProgress()
                if (p > 0f && !shrink) {
                    // Eliane, as ChatGPT: the screen stays where it is and goes out of focus and dark under the menu
                    val q = p * (1f - menuBack.value / sheetW.coerceAtLeast(1f))
                    alpha = 1f - q
                    if (android.os.Build.VERSION.SDK_INT >= 31) {
                        val r = 22.dp.toPx() * q
                        if (r > 0.5f) renderEffect = androidx.compose.ui.graphics.BlurEffect(r, r)
                    }
                } else if (p > 0f) {
                    // pushed right next to the drawer, shrunk from the left edge, with rounded corners
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
                    translationX = sheetW * p - menuBack.value
                    if (shrink) {
                        scaleX = 1f - DRAWER_SHRINK * p; scaleY = scaleX
                        shape = RoundedCornerShape((DRAWER_CORNER * p).dp)
                    }
                    clip = true
                }
            },
        ) {
          // tabs at the bottom (Settings → Layout): the screen above them ends where they start, and they
          // step aside while the keyboard is up
          val imeUp = app.ocmobile.ui.theme.rememberImeUp()
          val tabsShown = app.ocmobile.ui.components.Tabs.showOn(nav.current) && !imeUp && !drawer.isOpen
          // on home and in a chat the tabs float over the screen like the input, the chat running on under both;
          // elsewhere they stand under the screen, so the end of a list never hides behind them
          val floatTabs = tabsShown && (nav.current == Route.Home || nav.current is Route.Chat)
          androidx.compose.foundation.layout.Column(Modifier.fillMaxSize()) {
          Box(Modifier.weight(1f).then(if (tabsShown && !floatTabs) Modifier.consumeWindowInsets(androidx.compose.foundation.layout.WindowInsets.navigationBars) else Modifier)) {
          androidx.compose.runtime.CompositionLocalProvider(app.ocmobile.ui.components.LocalFloatBar provides if (floatTabs) app.ocmobile.ui.components.FLOAT_TABS else 0.dp) {
              // back by swiping from the left edge (targetSdk 28 has no system predictive back). Only on screens
              // with a back arrow: on home and in chats a swipe from the edge opens the drawer.
              val prev = under ?: nav.previous ?: Route.Home.takeIf { nav.current != Route.Home }
              val swipeable = nav.stack.size > 1 && nav.current !is Route.Chat && !drawer.isOpen
              if (back.value > 0f && prev != null) {
                  val k = (back.value / screenW.coerceAtLeast(1f)).coerceIn(0f, 1f)
                  Box(
                      Modifier.fillMaxSize()
                          .graphicsLayer { translationX = -screenW * 0.25f * (1f - k) }
                          .drawWithContent { drawContent(); drawRect(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.22f * (1f - k))) },
                  ) { ScreenFrame(prev, settled = true) { RouteContent(prev, nav, open) } }
              }
              val almost = app.ocmobile.ui.theme.Oc.almost
              val rise = with(androidx.compose.ui.platform.LocalDensity.current) { 12.dp.roundToPx() }
              AnimatedContent(
                  modifier = Modifier.graphicsLayer { translationX = back.value },
                  targetState = nav.current,
                  transitionSpec = {
                      when {
                          nav.direction == 3 -> androidx.compose.animation.EnterTransition.None togetherWith androidx.compose.animation.ExitTransition.None
                          nav.direction == 2 -> fadeIn(tween(Mo.SMALL, easing = Mo.Out)) togetherWith fadeOut(tween(Mo.SMALL, easing = Mo.Out))
                          // fast: the screen slides in within ~200 ms with a sharp start and a soft stop;
                          // the one underneath moves a quarter of the way (parallax) and dims
                          // eliane: the whole new screen slides over from the right edge and goes back the same way, so a
                          // tap and the back gesture (which drags the screen by the finger) look like one motion
                          // 170 ms, as measured in ChatGPT (its pushes take 130 to 170)
                          almost && nav.direction > 0 -> slideInHorizontally(tween(PUSH_MS, easing = Mo.Out)) { it } togetherWith
                              slideOutHorizontally(tween(PUSH_MS, easing = Mo.Out)) { -it / 4 }
                          almost && nav.direction < 0 -> slideInHorizontally(tween(PUSH_MS, easing = Mo.Out)) { -it / 4 } togetherWith
                              slideOutHorizontally(tween(PUSH_MS, easing = Mo.Out)) { it }
                          nav.direction > 0 -> (slideInHorizontally(tween(Mo.MEDIUM, easing = Mo.Out)) { it / 5 } + fadeIn(tween(Mo.SMALL, easing = Mo.Out))) togetherWith
                              (slideOutHorizontally(tween(Mo.MEDIUM, easing = Mo.Out)) { -it / 4 } + fadeOut(tween(Mo.SMALL, 50, Mo.Out)))
                          nav.direction < 0 -> (slideInHorizontally(tween(Mo.MEDIUM, easing = Mo.Out)) { -it / 4 } + fadeIn(tween(Mo.SMALL, easing = Mo.Out))) togetherWith
                              (slideOutHorizontally(tween(Mo.MEDIUM, easing = Mo.Out)) { it / 5 } + fadeOut(tween(Mo.TAP, easing = Mo.Out)))
                          // the new Eliane design: from the side menu the screen just rises 12dp as it shows, nothing scales
                          almost -> (fadeIn(tween(Mo.SMALL, easing = Mo.Out)) + androidx.compose.animation.slideInVertically(tween(Mo.SMALL, easing = Mo.Out)) { rise }) togetherWith
                              fadeOut(tween(Mo.TAP, easing = Mo.Out))
                          // from the side menu (chat → settings and back): the new screen rises a little out of
                          // the old one as it fades in, the old one fades and grows slightly away
                          else -> (fadeIn(tween(Mo.SMALL, easing = Mo.Out)) + androidx.compose.animation.scaleIn(tween(Mo.MEDIUM, easing = Mo.Out), initialScale = 0.95f) +
                              androidx.compose.animation.slideInVertically(tween(Mo.MEDIUM, easing = Mo.Out)) { it / 30 }) togetherWith
                              (fadeOut(tween(Mo.TAP, easing = Mo.Out)) + androidx.compose.animation.scaleOut(tween(Mo.SMALL, easing = Mo.Out), targetScale = 1.03f))
                      }
                  },
                  label = "nav",
              ) { r ->
                  // the screen underneath shifts a quarter and dims a little, like a stack of cards
                  val dim by transition.animateFloat({ tween(if (almost) PUSH_MS else Mo.MEDIUM, easing = Mo.Out) }, label = "dim") { st ->
                      when {
                          st == androidx.compose.animation.EnterExitState.PostExit && nav.direction == 1 -> 0.22f
                          st == androidx.compose.animation.EnterExitState.PreEnter && nav.direction == -1 -> 0.22f
                          else -> 0f
                      }
                  }
                  Box(Modifier.fillMaxSize().drawWithContent { drawContent(); if (dim > 0f) drawRect(androidx.compose.ui.graphics.Color.Black.copy(alpha = if (almost) dim * 0.4f else dim)) }) {
                      // back (a tap or the gesture) returns to a screen that was already there: no rising in
                      val settled = remember { nav.direction < 0 || nav.direction == 3 }
                      ScreenFrame(r, settled) { RouteContent(r, nav, open) }
                  }
              }
              if (swipeable) Box(
                  Modifier.align(Alignment.CenterStart).fillMaxHeight().width(20.dp).pointerInput(nav.current) {
                      val vt = androidx.compose.ui.input.pointer.util.VelocityTracker()
                      detectHorizontalDragGestures(
                          onDragStart = { vt.resetTracking() },
                          onDragEnd = {
                              val v = vt.calculateVelocity().x
                              scope.launch {
                                  if (back.value > screenW * 0.35f || v > 1200f) { under = prev; finishBack() } else back.animateTo(0f, androidx.compose.animation.core.spring(1f, androidx.compose.animation.core.Spring.StiffnessMedium))
                              }
                          },
                          onDragCancel = { scope.launch { back.animateTo(0f, tween(Mo.SMALL, easing = Mo.Out)) } },
                      ) { change, dx ->
                          change.consume()
                          vt.addPosition(change.uptimeMillis, change.position)
                          scope.launch { back.snapTo((back.value + dx).coerceIn(0f, screenW)) }
                      }
                  },
              )
              val cur = nav.current
              if (cur == Route.Home || cur == Route.NewCode || cur == Route.Code || cur is Route.Chat) ServerBanner(rt)
          }
              androidx.compose.animation.AnimatedVisibility(
                  floatTabs, Modifier.align(Alignment.BottomCenter),
                  enter = fadeIn(tween(Mo.SMALL, easing = Mo.Out)) + androidx.compose.animation.slideInVertically(tween(Mo.SMALL, easing = Mo.Out)) { it / 3 },
                  exit = fadeOut(tween(Mo.TAP, easing = Mo.Out)) + androidx.compose.animation.slideOutVertically(tween(Mo.SMALL, easing = Mo.Out)) { it / 3 },
              ) { app.ocmobile.ui.components.TabBar(nav, floating = true) }
          }
          androidx.compose.animation.AnimatedVisibility(
              tabsShown && !floatTabs,
              enter = androidx.compose.animation.expandVertically(tween(Mo.SMALL, easing = Mo.Out)) + fadeIn(tween(Mo.SMALL, easing = Mo.Out)),
              exit = androidx.compose.animation.shrinkVertically(tween(Mo.SMALL, easing = Mo.Out)) + fadeOut(tween(Mo.TAP, easing = Mo.Out)),
          ) { app.ocmobile.ui.components.TabBar(nav) }
          }
        }
    }
    }
    }
    ConnectPrompt(nav)
    app.ocmobile.ui.components.HelperHost()
    app.ocmobile.ui.components.FileViewerHost()
}

/** A screen on its background, no wider than 720 dp on tablets and in landscape (phones are unchanged). */
/** Screens where a swipe from the left pulls out the side menu. */
private fun drawerSwipe(r: Route) = r == Route.Home || r == Route.NewCode || r is Route.Chat

@Composable
private fun ScreenFrame(key: Route, settled: Boolean = false, content: @Composable () -> Unit) {
    // kept per screen like its scroll: coming back to a scrolled list with the big title open again cut the list
    val tc = remember { app.ocmobile.ui.components.TitleCollapse().also { it.px = app.ocmobile.ui.components.TitleCollapse.kept[key.toString()] ?: 0f } }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            // a screen that left the stack opens fresh next time, title and all
            if (key in NavMemory.nav.stack) app.ocmobile.ui.components.TitleCollapse.kept[key.toString()] = tc.px
            else app.ocmobile.ui.components.TitleCollapse.kept.remove(key.toString())
        }
    }
    Box(Modifier.fillMaxSize().background(Oc.c.bg).nestedScroll(tc.conn), contentAlignment = Alignment.TopCenter) {
        androidx.compose.runtime.CompositionLocalProvider(
            app.ocmobile.ui.components.LocalTitleCollapse provides tc,
            app.ocmobile.ui.components.LocalSettled provides settled,
        ) {
            Box(Modifier.widthIn(max = 720.dp).fillMaxSize()) { content() }
        }
    }
}

@Composable
private fun RouteContent(r: Route, nav: Nav, open: () -> Unit) {
    when (r) {
        Route.Home -> HomeScreen(nav, open)
        Route.NewCode -> HomeScreen(nav, open, code = true)
        Route.Memory -> MemoryScreen(nav)
        Route.Edition -> EditionScreen(nav)
        Route.Winter -> app.ocmobile.ui.screens.WinterScreen(nav)
        is Route.Chat -> ChatScreen(r.id, nav, open)
        Route.Login -> LoginScreen(nav)
        is Route.ConsoleLogin -> ConsoleLoginScreen(r.method, nav)
        is Route.Connect -> ConnectScreen(r.providerId, nav)
        Route.Code -> CodeScreen(nav, open)
        Route.Artifacts -> ArtifactsScreen(nav, open)
        Route.Scheduled -> ScheduledScreen(nav, open)
        Route.Recents -> RecentsScreen(nav, open)
        Route.Projects -> ProjectsScreen(nav, open)
        Route.Settings -> SettingsScreen(nav, open)
        Route.Usage -> UsageScreen(nav)
        Route.Profile -> ProfileScreen(nav)
        Route.Providers -> ProvidersScreen(nav)
        Route.OpenRouter -> app.ocmobile.ui.screens.OpenRouterScreen(nav)
        Route.Models -> ModelsScreen(nav)
        Route.PermissionsCfg -> PermissionsScreen(nav)
        Route.Connectors -> ConnectorsScreen(nav)
        Route.Agents -> AgentsScreen(nav)
        Route.Skills -> SkillsScreen(nav)
        is Route.SkillEdit -> app.ocmobile.ui.screens.SkillEditScreen(r.name, nav)
        Route.Server -> ServerScreen(nav)
        Route.ConfigEditor -> ConfigEditorScreen(nav)
        Route.About -> AboutScreen(nav)
        Route.Capabilities -> CapabilitiesScreen(nav)
        Route.Instructions -> app.ocmobile.ui.screens.InstructionsScreen(nav)
        Route.OcSettings -> OcSettingsScreen(nav)
        Route.Storage -> app.ocmobile.ui.screens.StorageScreen(nav)
        Route.SafFiles -> app.ocmobile.ui.screens.SafFilesScreen(nav)
        Route.Evolution -> app.ocmobile.ui.screens.EvolutionScreen(nav)
        Route.Centers -> app.ocmobile.ui.screens.CentersScreen(nav)
        Route.Terminal -> app.ocmobile.ui.screens.TerminalScreen(nav)
        is Route.Files -> app.ocmobile.ui.screens.FilesScreen(r.path, nav)
        Route.Appearance -> AppearanceScreen(nav)
        Route.SideMenu -> app.ocmobile.ui.screens.SideMenuScreen(nav)
        Route.PhoneTools -> app.ocmobile.ui.screens.PhoneToolsScreen(nav)
        Route.BusLive -> app.ocmobile.ui.screens.BusLiveScreen(nav)
        Route.PhoneControl -> app.ocmobile.ui.screens.PhoneControlScreen(nav)
        Route.GitHub -> app.ocmobile.ui.screens.GitHubScreen(nav)
        Route.Backup -> app.ocmobile.ui.screens.BackupScreen(nav)
        Route.Team -> app.ocmobile.ui.screens.TeamScreen(nav)
        Route.Integrations -> app.ocmobile.ui.screens.IntegrationsScreen(nav)
        Route.Reflect -> app.ocmobile.ui.screens.ReflectScreen(nav, open)
        Route.Mascot -> app.ocmobile.ui.screens.MascotRoom(nav)
        Route.MascotSettings -> app.ocmobile.ui.screens.MascotSettings(nav)
        Route.MegaSettings -> app.ocmobile.ui.mega.MegaSettingsScreen(nav)
        Route.Layout -> app.ocmobile.ui.screens.LayoutScreen(nav)
        is Route.Preview -> app.ocmobile.ui.screens.PreviewScreen(r.url, r.sessionId, nav)
    }}

/**
 * Warning shown on the home screen when the app opens: on Android 14+ the system may close Eliane
 * by itself, so an external AI provider is the way to go. "Entendi" dismisses it for good;
 * "Agora não" (or tapping outside) only closes it for this session.
 */
@Composable
private fun FinalNoticesHost() {
    val c = Oc.c
    var closedThisSession by remember { mutableStateOf(false) }
    // First popup: the Android 14+ warning, when it applies. Only after it is answered
    // (or on older Android / already dismissed for good) the final beta popup may show.
    val android14Applies = android.os.Build.VERSION.SDK_INT >= 34 && !Graph.prefs.android14NoticeSeen
    if (!android14Applies || closedThisSession) {
        app.ocmobile.ui.components.BetaFinalHost()
        return
    }
    app.ocmobile.ui.components.OcDialog(
        "Atenção",
        onDismiss = { closedThisSession = true },
        confirmText = "Entendi",
        onConfirm = { Graph.prefs.android14NoticeSeen = true; closedThisSession = true },
        dismissText = "Agora não",
    ) {
        Txt(
            "Nas versões atuais do Android (14 ou superior), o projeto Eliane é encerrado automaticamente pelo sistema. " +
                "Então, faça a conexão por um provedor de serviços de IA externo: no app, em Configurações → OpenRouter, " +
                "abra openrouter.ai/keys, crie sua chave no site e cole no app. Chat e voz passam a falar direto com a OpenRouter, sem servidor local.\n\n" +
                "Em breve, vídeo interativo com o passo a passo.",
            size = 15.sp, color = c.textDim, lineHeight = 21.sp, raw = true,
        )
    }
}

/** A QR code or a Eliane://connect link: ask whether to connect, then connect. */
@Composable
private fun ConnectPrompt(nav: Nav) {
    val c = Oc.c
    val o = app.ocmobile.data.ConnectLink.pending ?: return
    val scope = rememberCoroutineScope()
    var busy by remember(o) { mutableStateOf(false) }
    var error by remember(o) { mutableStateOf<String?>(null) }
    app.ocmobile.ui.components.OcDialog(
        "Connect to ${o.name.ifBlank { "this computer" }}?",
        onDismiss = { if (!busy) app.ocmobile.data.ConnectLink.pending = null },
        confirmText = if (busy) "Connecting…" else "Connect",
        onConfirm = if (!app.ocmobile.data.HttpGuard.isSafe(o.url)) null else ({
            if (busy) return@OcDialog
            busy = true; error = null
            scope.launch {
                try {
                    app.ocmobile.data.ConnectLink.accept(o)
                    app.ocmobile.data.ConnectLink.pending = null
                    nav.root(Route.Code)
                    o.session?.let { nav.openChat(it) }
                    Graph.chats.toasts.tryEmit("Connected to ${o.name.ifBlank { "your computer" }}")
                } catch (e: Exception) {
                    error = e.message?.takeIf { it.isNotBlank() } ?: "Can't reach the computer"
                } finally { busy = false }
            }
        }),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Txt("OpenCode on it will work from this phone: chats, code and files.", size = 15.sp, color = c.textDim, lineHeight = 21.sp)
            Txt(o.url, size = 13.sp, family = Oc.mono, color = c.textDim)
            app.ocmobile.data.HttpGuard.warning(o.url)?.let { Txt(it, size = 14.sp, color = c.danger, lineHeight = 20.sp, raw = true) }
            error?.let { Txt(it, size = 14.sp, color = c.danger) }
        }
    }
}

@Composable
private fun ServerBanner(rt: RuntimeState) {
    val c = Oc.c
    val remoteId by Graph.devices.activeId.collectAsState()
    val connected by Graph.events.connected.collectAsState()
    val online = rememberOnline()
    // the event stream dropped while the server runs: say so only if it doesn't come back at once
    var lost by remember { mutableStateOf(false) }
    LaunchedEffect(connected, rt) { lost = false; if (!connected && rt is RuntimeState.Running) { delay(2500); lost = true } }
    // while it's lost, which side is it (issue #26): the server answers and only the stream of updates dropped,
    // or the server itself is silent (often Android pausing it with the screen off)
    val serverSilent by androidx.compose.runtime.produceState(false, lost) {
        value = false
        while (lost && remoteId.isEmpty()) {
            value = runCatching { kotlinx.coroutines.withTimeout(15_000) { Graph.api.healthVersion() } }.getOrNull() == null
            delay(4000)
        }
    }
    // For a remote device the local server's state doesn't matter; what matters is whether we can reach it.
    // online brain chosen: the local server is off on purpose — no "server stopped" banner
    val localBrain = app.ocmobile.data.Hybrid.chosenBrain() == "local"
    val show = !online || (if (remoteId.isNotEmpty()) !connected else localBrain && (rt is RuntimeState.Starting || rt is RuntimeState.Crashed || rt is RuntimeState.Stopped || lost))
    Box(Modifier.fillMaxSize().statusBarsPadding().padding(top = 60.dp), contentAlignment = Alignment.TopCenter) {
        // drops in from under the top bar and goes back up there
        AnimatedVisibility(
            show,
            enter = androidx.compose.animation.fadeIn(tween(Mo.SMALL, easing = Mo.Out)) + androidx.compose.animation.slideInVertically(tween(Mo.MEDIUM, easing = Mo.Out)) { -it / 2 },
            exit = androidx.compose.animation.fadeOut(tween(Mo.TAP, easing = Mo.Out)) + androidx.compose.animation.slideOutVertically(tween(Mo.SMALL, easing = Mo.Out)) { -it / 2 },
        ) {
            val cloud = Oc.look.id == "cloud" || Oc.almost
            Row(
                Modifier.padding(horizontal = 16.dp).clip(Oc.pill).background(c.surfaceHigh).border(1.dp, c.border, Oc.pill).animateContentSize(tween(Mo.SMALL, easing = Mo.Out))
                    .clickable(enabled = remoteId.isEmpty() && rt !is RuntimeState.Starting) {
                        when {
                            !Graph.paths.localSupported -> Graph.chats.openRequest.value = "route:code"
                            // a silent server: its log and the background settings are on the Server screen
                            lost && serverSilent -> Graph.chats.openRequest.value = "route:server"
                            else -> Graph.runtime.startServer()
                        }
                    }.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!online) { if (cloud) app.ocmobile.ui.components.MiniCloudIcon(22.dp, app.ocmobile.ui.components.MiniMood.Rain) else Ico(app.ocmobile.ui.theme.Ic.Globe, tint = c.textDim, size = 16.dp); Spacer(Modifier.width(10.dp)); Txt("No internet. Replies go on when it's back.", size = 14.sp, color = c.textDim) }
                else if (remoteId.isNotEmpty()) { Spinner(16.dp, stroke = 2.dp); Spacer(Modifier.width(10.dp)); Txt("Reconnecting to ${Graph.devices.active()?.name ?: "the computer"}…", size = 14.sp, color = c.textDim) }
                else if (lost && rt is RuntimeState.Running && serverSilent) { Spinner(16.dp, stroke = 2.dp); Spacer(Modifier.width(10.dp)); Txt("The local server isn't answering. Tap for its log", size = 14.sp, color = c.textDim) }
                else if (lost && rt is RuntimeState.Running) { Spinner(16.dp, stroke = 2.dp); Spacer(Modifier.width(10.dp)); Txt("Server works, updates reconnecting…", size = 14.sp, color = c.textDim) }
                else when (rt) {
                    is RuntimeState.Starting -> { Spinner(16.dp, stroke = 2.dp); Spacer(Modifier.width(10.dp)); Txt("Starting local server…", size = 14.sp) }
                    is RuntimeState.Crashed -> { if (cloud) { app.ocmobile.ui.components.MiniCloudIcon(22.dp, app.ocmobile.ui.components.MiniMood.Rain); Spacer(Modifier.width(10.dp)) }; Txt("Server crashed. Tap to restart", size = 14.sp, color = c.danger) }
                    else -> if (!Graph.paths.localSupported) Txt("This phone can't run OpenCode. Tap to connect a computer", size = 14.sp, color = c.textDim)
                        else { if (cloud) { app.ocmobile.ui.components.MiniCloudIcon(22.dp, app.ocmobile.ui.components.MiniMood.Sleep); Spacer(Modifier.width(10.dp)) }; Txt("Server stopped. Tap to start", size = 14.sp, color = c.textDim) }
                }
            }
        }
    }
}

/** "Chat deleted, Undo" at the bottom for a few seconds after a delete. */
@Composable
private fun UndoHost() {
    val c = Oc.c
    val u by Graph.chats.undo.collectAsState()
    Box(Modifier.fillMaxSize().navigationBarsPadding().padding(bottom = 120.dp), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(u != null, enter = androidx.compose.animation.fadeIn(tween(Mo.SMALL, easing = Mo.Out)) + androidx.compose.animation.slideInVertically(tween(Mo.SMALL, easing = Mo.Out)) { it / 2 },
            exit = androidx.compose.animation.fadeOut(tween(Mo.TAP, easing = Mo.Out))) {
            var last by remember { mutableStateOf(u) }
            if (u != null) last = u
            Row(
                Modifier.padding(horizontal = 24.dp).clip(Oc.round(20.dp)).background(c.surfaceHigh).border(1.dp, c.border, Oc.round(20.dp)).padding(start = 18.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Txt(last?.text.orEmpty(), size = 15.sp, color = c.text)
                Spacer(Modifier.width(14.dp))
                Box(Modifier.clip(Oc.round(14.dp)).clickable { last?.undo?.invoke(); Graph.chats.undo.value = null }.padding(horizontal = 12.dp, vertical = 10.dp)) {
                    Txt("Undo", size = 15.sp, color = c.link, weight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun ToastHost() {
    val c = Oc.c
    var msg by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        Graph.chats.toasts.collect { msg = it; delay(3500); msg = null }
    }
    Box(Modifier.fillMaxSize().navigationBarsPadding().padding(bottom = 120.dp), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(msg != null) {
            Box(Modifier.padding(horizontal = 24.dp).clip(Oc.round(20.dp)).background(c.surfaceHigh).border(1.dp, c.border, Oc.round(20.dp)).padding(horizontal = 18.dp, vertical = 12.dp)) {
                Txt(msg.orEmpty(), size = 15.sp, color = c.text, maxLines = 4)
            }
        }
    }
}

/** Whether the phone has a working internet connection right now, following Android's default network. */
@Composable
private fun rememberOnline(): Boolean {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val cm = remember { ctx.getSystemService(android.net.ConnectivityManager::class.java) }
    fun now() = cm?.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    var online by remember { mutableStateOf(now()) }
    androidx.compose.runtime.DisposableEffect(cm) {
        val cb = object : android.net.ConnectivityManager.NetworkCallback() {
            override fun onAvailable(n: android.net.Network) { online = true }
            override fun onLost(n: android.net.Network) { online = now() }
        }
        runCatching { cm?.registerDefaultNetworkCallback(cb) }
        onDispose { runCatching { cm?.unregisterNetworkCallback(cb) } }
    }
    return online
}

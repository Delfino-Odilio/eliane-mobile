package app.ocmobile.ui.screens

import androidx.compose.foundation.layout.heightIn
import androidx.compose.animation.animateContentSize
import app.ocmobile.ui.theme.Mo

import app.ocmobile.ui.theme.screenBackdrop
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.ocmobile.Graph
import app.ocmobile.runtime.RuntimeState
import app.ocmobile.ui.components.Heading
import app.ocmobile.ui.components.Ico
import app.ocmobile.ui.components.OcSwitch
import app.ocmobile.ui.components.Txt
import app.ocmobile.ui.components.tap
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Oc
import kotlinx.coroutines.launch

/*
 * First launch, as calm as Claude's: welcome, your name, what it may use, an account. While the person reads,
 * the environment (Ubuntu + OpenCode) installs in the background, so by the last step it is usually ready.
 * Theme, icon and the cloud's habits are not asked: the defaults are good and all of it is in Settings.
 * On Start the cloud calls you "into its environment" and pulls you in, through its eye straight to the home screen.
 */

private val STEPS = listOf("Welcome", "Name", "Access", "Account")

@Composable
fun Onboarding() {
    val c = Oc.c
    val prefs = Graph.prefs
    val rt by Graph.runtime.state.collectAsState()
    var step by rememberSaveable { mutableIntStateOf(0) }
    var forward by remember { mutableStateOf(true) }
    var account by rememberSaveable { mutableStateOf<String?>(null) }

    // a phone that can't run OpenCode itself (32-bit) still gets the welcome; it then connects to a computer
    val local = Graph.paths.localSupported
    // the environment installs right away, while the person reads
    LaunchedEffect(Unit) { if (local && rt is RuntimeState.NotInstalled) Graph.scope.launch { Graph.runtime.install() } }

    fun go(to: Int) { forward = to > step; step = to.coerceIn(0, STEPS.lastIndex) }
    var entering by remember { mutableStateOf<String?>(null) }
    // "Start": first the cloud calls you in, then the home screen
    fun finish(acc: String) { if (entering == null) entering = acc }
    fun finishNow(acc: String) {
        // the icon is never switched here: the plain cloud is already the one on the home screen
        prefs.loginSeen = true
        prefs.onboarded = true
        if (!local) { Graph.chats.openRequest.value = "route:code"; return }
        when (acc) {
            "github" -> Graph.chats.openRequest.value = "route:connect:github-copilot"
            "google" -> Graph.chats.openRequest.value = "route:connect:google"
            "opencode" -> Graph.chats.openRequest.value = "route:console:"
            "openrouter" -> Graph.chats.openRequest.value = "route:openrouter"
            "login" -> Graph.chats.openRequest.value = "route:login"
            "providers" -> Graph.chats.openRequest.value = "route:providers"
            "settings" -> Graph.chats.openRequest.value = "route:settings"
            "server" -> Graph.chats.openRequest.value = "route:server"
            "github-screen" -> Graph.chats.openRequest.value = "route:github-screen"
            "local" -> { app.ocmobile.data.Hybrid.switchBrain("local") }
        }
    }
    val ready = !local || rt is RuntimeState.Running || account in listOf("openrouter", "login", "providers", "settings", "local")
    // install failed while a pick was waiting for the local server: release it, so the options
    // that need no local server (OpenRouter, settings…) can be picked instead of waiting forever
    LaunchedEffect(rt) {
        if (rt is RuntimeState.InstallFailed && account !in listOf("openrouter", "login", "providers", "settings", "local")) account = null
    }
    // an account was picked while the environment installed: open sign-in as soon as the server is up
    LaunchedEffect(ready, account) { val a = account; if (ready && a != null) finish(a) }

    BackHandler(step > 0) { go(step - 1) }

    Column(Modifier.fillMaxSize().screenBackdrop("Onboarding1").statusBarsPadding().navigationBarsPadding().imePadding()) {
        // top: back and a thin progress line; nothing on the welcome screen
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                if (step > 0) Box(Modifier.size(48.dp).clip(CircleShape).tap { go(step - 1) }, contentAlignment = Alignment.Center) { Ico(Ic.Back, size = 22.dp) }
            }
            if (step > 0) Row(Modifier.weight(1f).padding(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (1..STEPS.lastIndex).forEach { i ->
                    val k by animateFloatAsState(if (i <= step) 1f else 0f, tween(Mo.SCREEN, easing = Mo.Out), label = "seg")
                    Box(Modifier.weight(1f).height(3.dp).clip(CircleShape).background(c.border)) {
                        Box(Modifier.fillMaxWidth(k).height(3.dp).clip(CircleShape).background(c.text))
                    }
                }
            } else Spacer(Modifier.weight(1f))
            Spacer(Modifier.width(48.dp))
        }

        AnimatedContent(
            step, Modifier.weight(1f).fillMaxWidth(), label = "onboarding",
            transitionSpec = {
                val d = if (forward) 1 else -1
                (fadeIn(tween(Mo.SCREEN, 60, Mo.Out)) + slideInHorizontally(tween(Mo.SCREEN, easing = Mo.Out)) { it / 8 * d }) togetherWith
                    (fadeOut(tween(Mo.SMALL, easing = Mo.Out)) + slideOutHorizontally(tween(Mo.SCREEN, easing = Mo.Out)) { -it / 8 * d })
            },
        ) { s ->
            when (s) {
                0 -> WelcomeStep()
                1 -> NameStep()
                2 -> AccessStep()
                else -> AccountStep(rt, account) { a -> if (ready) finish(a) else account = a }
            }
        }

        // bottom: the main button and install progress
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 12.dp)) {
            if (step < STEPS.lastIndex) {
                Box(
                    Modifier.fillMaxWidth().height(56.dp).clip(Oc.pill).background(c.text).tap { go(step + 1) },
                    contentAlignment = Alignment.Center,
                ) { Txt(if (step == 0) "Get started" else "Continue", size = 17.sp, color = c.bg, weight = FontWeight.Medium) }
                // the short way: a free model, and the chat as soon as OpenCode is ready
                if (step == 0) Box(
                    Modifier.fillMaxWidth().padding(top = 8.dp).height(48.dp).clip(Oc.pill).tap { account = "free"; if (ready) finish("free") else go(STEPS.lastIndex) },
                    contentAlignment = Alignment.Center,
                ) { Txt("Start chatting right away", size = 16.sp, color = c.textDim) }
            }
            Spacer(Modifier.height(12.dp))
            if (local) SetupLine(rt)
        }
    }
    entering?.let { acc -> EnterCloud { finishNow(acc) } }
}

/** Install progress line, visible on every step. */
@Composable
private fun SetupLine(rt: RuntimeState) {
    val c = Oc.c
    val (text, dot, p) = when (rt) {
        is RuntimeState.Installing -> Triple("Setting up OpenCode, ${app.ocmobile.data.I18n.t(rt.step)}" + (rt.progress?.let { ", ${(it * 100).toInt()}%" } ?: ""), c.accent, rt.progress)
        is RuntimeState.InstallFailed -> Triple("Setup stopped. You can retry on the last step", c.danger, null)
        is RuntimeState.Running -> Triple("OpenCode is ready", c.ok, 1f)
        is RuntimeState.NotInstalled -> Triple("Preparing…", c.textDim, null)
        else -> Triple("Starting OpenCode…", c.accent, null)
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(dot))
        Spacer(Modifier.width(8.dp))
        Txt(text, size = 13.sp, color = c.textDim, maxLines = 1)
    }
    if (p != null && p < 1f) {
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth().height(2.dp).clip(CircleShape).background(c.border)) {
            Box(Modifier.fillMaxWidth(p.coerceIn(0.02f, 1f)).height(2.dp).background(c.accent))
        }
    }
}

@Composable
private fun StepTitle(title: String, sub: String) {
    val c = Oc.c
    Heading(title, Modifier.padding(horizontal = 24.dp), size = 30.sp)
    Spacer(Modifier.height(8.dp))
    Txt(sub, Modifier.padding(horizontal = 24.dp), size = 16.sp, color = c.textDim, lineHeight = 23.sp)
    Spacer(Modifier.height(22.dp))
}

@Composable
private fun Scroll(content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 12.dp, bottom = 16.dp), content = content)

@Composable
private fun Appear(shown: Boolean, i: Int, content: @Composable () -> Unit) =
    AnimatedVisibility(shown, enter = fadeIn(tween(160, delayMillis = 50 * i)) + slideInVertically(tween(200, delayMillis = 50 * i)) { it / 4 }) { content() }

// ---------- 1. welcome ----------

@Composable
internal fun WelcomeStep() {
    val c = Oc.c
    var shown by remember { mutableStateOf(false) }
    val motion = app.ocmobile.ui.theme.rememberMotionEnabled()
    // the cloud floats down into place, a little bigger than the rest, then says hello (cue)
    val drop = remember { androidx.compose.animation.core.Animatable(if (motion) 0f else 1f) }
    LaunchedEffect(Unit) {
        shown = true
        drop.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.62f, stiffness = 260f))
    }
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        val fitH = maxHeight
        // centered while it fits; on a small phone or with large text it scrolls
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Column(Modifier.fillMaxWidth().heightIn(min = fitH).padding(horizontal = 28.dp, vertical = 8.dp), verticalArrangement = Arrangement.Center) {
                app.ocmobile.ui.components.PixelCloud(
                    Modifier.size(width = 150.dp, height = 102.dp).graphicsLayer {
                        val e = drop.value
                        alpha = e.coerceIn(0f, 1f); translationY = (1f - e) * -48.dp.toPx()
                        scaleX = 0.86f + 0.14f * e; scaleY = scaleX; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f)
                    },
                    cue = 0,
                )
                Spacer(Modifier.height(26.dp))
                WordsIn("Hi, I'm Eliane", shown)
                Spacer(Modifier.height(10.dp))
                Appear(shown, 3) { Txt("An agent that writes and runs code, right on this phone.", size = 18.sp, color = c.textDim, lineHeight = 25.sp) }
                Spacer(Modifier.height(24.dp))
                Appear(shown, 4) { IntroDemo(motion) }
                Spacer(Modifier.height(26.dp))
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Appear(shown, 6) { WelcomeLine(Ic.Terminal, "Code, files and a terminal", "No computer needed: OpenCode runs inside the app.") }
                    Appear(shown, 7) { WelcomeLine(Ic.Laptop, "Your computer too", "Connect it once, then work on it from here.") }
                    Appear(shown, 8) { WelcomeLine(Ic.Scroll, "Remembers what matters", "Only if you want, and you can read every note.") }
                }
            }
        }
    }
}

/** The greeting comes in word by word, each rising a little: quick, like someone saying it. */
@Composable
private fun WordsIn(text: String, shown: Boolean) {
    val words = app.ocmobile.data.I18n.t(text).split(' ')
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        words.forEachIndexed { i, w ->
            AnimatedVisibility(shown, enter = fadeIn(tween(Mo.SMALL, delayMillis = 120 + 70 * i, easing = Mo.Out)) + slideInVertically(tween(Mo.MEDIUM, delayMillis = 120 + 70 * i, easing = Mo.Out)) { it / 3 }) {
                Heading(w, size = 34.sp)
            }
        }
    }
}

/**
 * A small chat that plays itself once: you ask for a packing list, the cloud thinks a moment and types it out.
 * Shows what the app is for before the first message. With motion off it simply stands finished.
 */
@Composable
private fun IntroDemo(motion: Boolean) {
    val c = Oc.c
    val answer = listOf("Here's your list:", "1. Passport and tickets", "2. Phone charger", "3. A warm jacket").joinToString("\n") { app.ocmobile.data.I18n.t(it) }
    var phase by remember { mutableIntStateOf(if (motion) 0 else 3) }
    var typed by remember { mutableIntStateOf(if (motion) 0 else answer.length) }
    LaunchedEffect(motion) {
        if (!motion) return@LaunchedEffect
        kotlinx.coroutines.delay(700); phase = 1
        kotlinx.coroutines.delay(650); phase = 2
        kotlinx.coroutines.delay(900); phase = 3
        while (typed < answer.length) { kotlinx.coroutines.delay(22); typed = (typed + 2).coerceAtMost(answer.length) }
    }
    Column(
        Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(24.dp)).background(c.surface)
            .border(1.dp, c.border, androidx.compose.foundation.shape.RoundedCornerShape(24.dp)).then(Modifier.animateContentSize(tween(Mo.MEDIUM, easing = Mo.Out)))
            .padding(16.dp),
    ) {
        AnimatedVisibility(phase >= 1, Modifier.align(Alignment.End), enter = fadeIn(tween(Mo.SMALL, easing = Mo.Out)) + slideInVertically(tween(Mo.MEDIUM, easing = Mo.Out)) { it / 2 }) {
            Txt(
                "Make a packing list for a trip",
                Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(18.dp)).background(c.userBubble).padding(horizontal = 14.dp, vertical = 9.dp),
                size = 15.sp, lineHeight = 20.sp,
            )
        }
        if (phase >= 2) {
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.Top) {
                app.ocmobile.ui.components.MiniCloudIcon(22.dp, if (phase == 2) app.ocmobile.ui.components.MiniMood.Search else app.ocmobile.ui.components.MiniMood.Idle)
                Spacer(Modifier.width(10.dp))
                if (phase == 2) Txt("Thinking…", size = 15.sp, color = c.textDim)
                // the whole answer is measured from the start, so the card grows once and doesn't jump line by line
                else Box {
                    Txt(answer, size = 15.sp, lineHeight = 21.sp, color = androidx.compose.ui.graphics.Color.Transparent, raw = true)
                    Txt(answer.take(typed), size = 15.sp, lineHeight = 21.sp, raw = true)
                }
            }
        }
    }
}

@Composable
private fun WelcomeLine(icon: ImageVector, title: String, sub: String) {
    val c = Oc.c
    Row(verticalAlignment = Alignment.Top) {
        Ico(icon, tint = c.text, size = 22.dp)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Txt(title, size = 16.sp, weight = FontWeight.Medium)
            Txt(sub, size = 14.sp, color = c.textDim, lineHeight = 20.sp)
        }
    }
}

// ---------- 2. your name ----------

@Composable
private fun NameStep() {
    val c = Oc.c
    val prefs = Graph.prefs
    var name by remember { mutableStateOf(prefs.userName) }
    var memory by remember { mutableStateOf(prefs.memoryEnabled) }
    Scroll {
        StepTitle("What should I call you?", "Just a name for greetings. Change it any time in Profile.")
        Box(Modifier.padding(horizontal = 20.dp).fillMaxWidth().clip(Oc.round(16.dp)).background(c.surface).border(1.dp, c.border, Oc.round(16.dp)).padding(horizontal = 16.dp, vertical = 16.dp)) {
            if (name.isEmpty()) Txt("Your name", size = 17.sp, color = c.textDim)
            BasicTextField(
                name, { name = it.take(40); prefs.userName = name }, Modifier.fillMaxWidth(), singleLine = true,
                textStyle = TextStyle(color = c.text, fontSize = 17.sp, fontFamily = Oc.body), cursorBrush = SolidColor(c.text),
            )
        }
        Spacer(Modifier.height(16.dp))
        Row(
            Modifier.padding(horizontal = 20.dp).fillMaxWidth().clip(Oc.round(16.dp)).border(1.dp, c.border, Oc.round(16.dp))
                .tap(scale = 0.98f) { memory = !memory; prefs.memoryEnabled = memory; if (memory) prefs.memoryAuto = true }.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Txt("Remember me", size = 16.sp, weight = FontWeight.Medium)
                Txt("Short notes about you and your projects, kept on this phone. You can see and delete them all.", size = 14.sp, color = c.textDim, lineHeight = 20.sp)
            }
            Spacer(Modifier.width(12.dp))
            OcSwitch(memory) { memory = it; prefs.memoryEnabled = it; if (it) prefs.memoryAuto = true }
        }
    }
}

// ---------- 3. permissions ----------

@Composable
private fun AccessStep() {
    val c = Oc.c
    val ctx = LocalContext.current
    val prefs = Graph.prefs
    var rev by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) rev++ }
        owner.lifecycle.addObserver(o); onDispose { owner.lifecycle.removeObserver(o) }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { rev++ }
    fun has(p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    @Suppress("UNUSED_EXPRESSION") rev
    val notif = NotificationManagerCompat.from(ctx).areNotificationsEnabled()
    val battery = ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)
    Scroll {
        StepTitle("What it may use", "All optional. Each one makes something work, and you can change them later in Android settings.")
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Access(Ic.Bell, "Notifications", "Answers, progress on the lock screen and Allow / Deny buttons", notif) {
                ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            Access(Ic.Zap, "Keep working in the background", "So long tasks don't stop when the screen is off", battery) {
                @Suppress("BatteryLife")
                ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            Access(Ic.Mic, "Microphone", "Dictation", has(Manifest.permission.RECORD_AUDIO)) { ask.launch(arrayOf(Manifest.permission.RECORD_AUDIO)) }
            Row(
                Modifier.fillMaxWidth().clip(Oc.round(18.dp)).background(c.surface).border(1.dp, c.border, Oc.round(18.dp)).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Ico(Ic.Phone, tint = c.accent, size = 22.dp); Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Txt("Let OpenCode use this phone", size = 16.sp, weight = FontWeight.Medium)
                    Txt("Clipboard, camera, Downloads and links", size = 14.sp, color = c.textDim, lineHeight = 20.sp)
                }
                OcSwitch(prefs.phoneTools) { prefs.phoneTools = it }
            }
        }
    }
}

@Composable
private fun Access(icon: ImageVector, title: String, sub: String, granted: Boolean, onAsk: () -> Unit) {
    val c = Oc.c
    Row(
        Modifier.fillMaxWidth().clip(Oc.round(18.dp)).background(c.surface).border(1.dp, c.border, Oc.round(18.dp)).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Ico(icon, tint = c.accent, size = 22.dp); Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Txt(title, size = 16.sp, weight = FontWeight.Medium)
            Txt(sub, size = 14.sp, color = c.textDim, lineHeight = 20.sp)
        }
        Spacer(Modifier.width(10.dp))
        if (granted) Row(verticalAlignment = Alignment.CenterVertically) { Ico(Ic.Check, tint = c.ok, size = 17.dp); Spacer(Modifier.width(4.dp)); Txt("On", size = 14.sp, color = c.ok) }
        else Box(Modifier.clip(Oc.pill).background(c.text).tap(onClick = onAsk).padding(horizontal = 16.dp, vertical = 8.dp)) { Txt("Allow", size = 14.sp, color = c.bg, weight = FontWeight.Medium) }
    }
}

// ---------- 4. account ----------

@Composable
private fun AccountStep(rt: RuntimeState, chosen: String?, onPick: (String) -> Unit) {
    val c = Oc.c
    // this phone can't run OpenCode itself: the last step leads to a computer that does
    if (!Graph.paths.localSupported) return Scroll {
        StepTitle("Connect your computer", "This phone can't run OpenCode itself. Pair it with a computer that does, and chat from here.")
        Column(Modifier.padding(horizontal = 20.dp)) {
            AccountOption("remote", chosen, true, Ic.Laptop, "Connect a computer", "Remote devices: a QR code or an address", primary = true, onPick = onPick)
        }
    }
    val ready = rt is RuntimeState.Running
    Scroll {
        StepTitle("Conectar uma conta", "Tudo aqui, na hora de configurar: cada botão abre a função. As chaves ficam só neste celular.")
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            AccountOption("openrouter", chosen, true, Ic.Key, "OpenRouter — cérebro online", "Adicionar a API key; ela responde no chat atual, servidor local parado", primary = true, onPick = onPick)
            AccountOption("local", chosen, true, Ic.Server, "Servidor local — cérebro no aparelho", "Executa no dispositivo e offline; um cérebro por vez, troca no botão ou /provedor", onPick = onPick)
            AccountOption("free", chosen, ready, Ic.Sparkle, "Start free", "No account, free models right away", onPick = onPick)
            AccountOption("github", chosen, ready, Ic.GitHub, "Continue with GitHub", "Copilot's free models", onPick = onPick)
            AccountOption("google", chosen, ready, Ic.Globe, "Continue with Google", "Gemini's free tier", onPick = onPick)
            AccountOption("opencode", chosen, ready, Ic.Key, "OpenCode account", "Zen and Go plans", onPick = onPick)
            AccountOption("providers", chosen, true, Ic.Globe, "Outros provedores de IA", "Todas as opções de provedor e chave", onPick = onPick)
            AccountOption("settings", chosen, true, Ic.Settings, "Voz, ElevenLabs e sua Muse", "Configurações completas: voz, ponte com a Muse e GitHub", onPick = onPick)
            AccountOption("login", chosen, true, Ic.Chat, "Todas as opções de conexão", "OpenRouter, local e cada função num lugar só", onPick = onPick)
        }
        if (rt is RuntimeState.InstallFailed) {
            Txt(rt.message, Modifier.padding(horizontal = 24.dp, vertical = 16.dp), size = 14.sp, color = c.danger, lineHeight = 20.sp)
            Box(Modifier.padding(horizontal = 20.dp).fillMaxWidth().height(50.dp).clip(Oc.pill).border(1.dp, c.border, Oc.pill).tap { Graph.scope.launch { Graph.runtime.install() } }, contentAlignment = Alignment.Center) {
                Txt("Retry setup", size = 16.sp)
            }
        } else if (chosen != null && !ready) {
            Txt("Almost there. It opens as soon as setup finishes.", Modifier.padding(24.dp), size = 14.sp, color = c.textDim, align = TextAlign.Center)
        }
    }
}

@Composable
private fun AccountOption(id: String, chosen: String?, ready: Boolean, icon: ImageVector, title: String, sub: String, primary: Boolean = false, onPick: (String) -> Unit) {
    val c = Oc.c
    val waiting = chosen == id && !ready
    val fg = if (primary) c.bg else c.text
    Row(
        Modifier.fillMaxWidth().height(68.dp).clip(Oc.pill)
            .then(if (primary) Modifier.background(c.text) else Modifier.background(c.surface).border(if (chosen == id) 2.dp else 1.dp, if (chosen == id) c.link else c.border, Oc.pill))
            .tap { onPick(id) }.padding(horizontal = 22.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Ico(icon, tint = fg, size = 24.dp)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Txt(title, size = 17.sp, color = fg, weight = FontWeight.Medium)
            Txt(if (waiting) "Waiting for setup…" else sub, size = 13.sp, color = if (primary) c.bg.copy(alpha = 0.7f) else c.textDim)
        }
        if (waiting) app.ocmobile.ui.components.Spinner(18.dp, color = fg, stroke = 2.dp)
    }
}

// ---------- entering: "welcome to my environment" ----------

/**
 * After "Start": the cloud hops and calls you in, then rushes closer; the screen
 * "dives" into its eye and melts away, and the home screen opens right away.
 */
@Composable
private fun EnterCloud(onDone: () -> Unit) {
    val c = Oc.c
    val zoom = remember { androidx.compose.animation.core.Animatable(1f) }
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        shown = true
        kotlinx.coroutines.delay(1300)
        zoom.animateTo(14f, tween(380, easing = androidx.compose.animation.core.FastOutLinearInEasing))
        onDone()
    }
    BackHandler { }
    Box(Modifier.fillMaxSize().background(c.bg).tap { }, contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Appear(shown, 0) {
                Box(Modifier.graphicsLayer { alpha = (2f - zoom.value).coerceIn(0f, 1f) }.clip(Oc.round(18.dp)).background(c.surface).border(1.dp, c.border, Oc.round(18.dp)).padding(horizontal = 18.dp, vertical = 12.dp)) {
                    Txt("Come on in,\nwelcome to my dev environment!", size = 19.sp, weight = FontWeight.SemiBold, align = TextAlign.Center, lineHeight = 26.sp)
                }
            }
            Spacer(Modifier.height(28.dp))
            Box(Modifier.graphicsLayer {
                scaleX = zoom.value; scaleY = zoom.value
                // the white body fades before it fills the screen: only the eye and the background remain
                alpha = (1f - (zoom.value - 1f) / 5f).coerceIn(0f, 1f)
                // dive into the left eye
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.39f, 0.52f)
            }) {
                app.ocmobile.ui.components.PixelCloud(Modifier.size(width = 220.dp, height = 150.dp), interactive = false, cue = "enter")
            }
        }
    }
}

package app.ocmobile.ui.components

import app.ocmobile.ui.theme.Mo

import app.ocmobile.ui.theme.kimiLike
import android.content.Intent
import android.net.Uri
import android.speech.RecognizerIntent
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.getValue
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import app.ocmobile.Graph
import app.ocmobile.data.Attachment
import app.ocmobile.data.Attachments
import app.ocmobile.ui.Nav
import app.ocmobile.ui.Route
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Oc
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import java.io.File

class ComposerState {
    /** The small + menu (Settings → Layout); its More opens the full one ([showAdd]). */
    var showPlus by mutableStateOf(false)
    /** Text together with the cursor: the "/" menu opens where the cursor is, not only at the start. */
    var input by mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(""))
    var text: String
        get() = input.text
        set(v) { input = androidx.compose.ui.text.input.TextFieldValue(v, androidx.compose.ui.text.TextRange(v.length)) }

    /** The "/…" word being typed before the cursor: (start, query without "/"), otherwise null. */
    val slashToken: Pair<Int, String>?
        get() {
            val t = input.text; val cur = input.selection.end.coerceIn(0, t.length)
            val start = t.lastIndexOf('/', cur - 1).takeIf { it >= 0 } ?: return null
            if (start > 0 && !t[start - 1].isWhitespace()) return null
            val q = t.substring(start + 1, cur)
            return if (q.any { it.isWhitespace() }) null else start to q
        }

    /** Puts "/name " in place of the word being typed, cursor after it. */
    fun pickSlash(name: String) {
        val (start, q) = slashToken ?: (input.text.length to "")
        val t = input.text
        val end = start + 1 + q.length
        val ins = "/$name "
        val nt = t.substring(0, start) + ins + t.substring(end.coerceAtMost(t.length)).trimStart(' ')
        input = androidx.compose.ui.text.input.TextFieldValue(nt, androidx.compose.ui.text.TextRange(start + ins.length))
    }
    val attachments = mutableStateListOf<Attachment>()
    var showAdd by mutableStateOf(false)
    var showModel by mutableStateOf(false)
    val canSend get() = text.isNotBlank() || attachments.isNotEmpty()
    fun clear() { text = ""; attachments.clear() }
}

@Composable
fun rememberComposerState() = remember { ComposerState() }

/** The input like in Claude: plus, model picker, send; "Add" and "Select model" sheets under it. */
@Composable
fun ComposerHost(
    state: ComposerState,
    nav: Nav,
    busy: Boolean,
    onSend: () -> Unit,
    onStop: () -> Unit,
    sessionId: String? = null,
    placeholder: String = "Chat with OpenCode…",
    dashed: Boolean = false,
    modifier: Modifier = Modifier,
    onVoice: (() -> Unit)? = null,
    /** Over the chat, which shows a little through it. */
    floating: Boolean = false,
) {
    val ctx = LocalContext.current
    val c = Oc.c
    val haptic = rememberHaptic()
    val prefs = Graph.prefs
    val catalog = Graph.catalog
    val providers by catalog.providers.collectAsState()

    val photos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { uris ->
        uris.forEach { state.attachments.add(Attachments.describe(ctx, it)) }
    }
    // GET_CONTENT, not OPEN_DOCUMENT: the system picker then also lists file managers and archivers (ZArchiver, MT Manager)
    val files = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        uris.forEach { u ->
            runCatching { ctx.contentResolver.takePersistableUriPermission(u, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            state.attachments.add(Attachments.describe(ctx, u))
        }
    }
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { t ->
            state.text = if (state.text.isBlank()) t else state.text.trimEnd() + " " + t
        }
    }
    var cameraUri by remember { mutableStateOf<Uri?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val u = cameraUri
        if (ok && u != null) state.attachments.add(Attachments.describe(ctx, u))
    }

    val terminal = Oc.terminal
    fun openPlus() { if (prefs.plusStyle == "popover" && !terminal) state.showPlus = true else state.showAdd = true }
    fun openCamera() {
        val f = File(ctx.cacheDir, "camera").apply { mkdirs() }.let { File(it, "cam-${System.currentTimeMillis()}.jpg") }
        val u = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
        cameraUri = u
        camera.launch(u)
    }
    val model = providers.firstOrNull { it.id == prefs.providerId }?.models?.get(prefs.modelId)
    val modelName = model?.name?.takeIf { it.isNotBlank() } ?: prefs.modelId.ifBlank { "Select model" }
    val (dict, startDict) = rememberDictation()
    // the mascot on home listens while dictation runs
    androidx.compose.runtime.LaunchedEffect(dict.active) { MascotSignals.listening = dict.active }
    androidx.compose.runtime.LaunchedEffect(dict.active) { while (dict.active) { MascotSignals.level = dict.levels.lastOrNull() ?: 0f; kotlinx.coroutines.delay(80) } }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { MascotSignals.listening = false } }
    fun takeDictation() { val t = dict.finish(); if (t.isNotBlank()) state.text = if (state.text.isBlank()) t else state.text.trimEnd() + " " + t }
    // ChatGPT and Kimi: a one-line input, the model in the top bar
    val compact = Oc.look.compact
    val look = Oc.look.id
    val sendCol = Oc.look.sendColor?.invoke(c)
    // in Messenger/Hairline/Cards/Notebook the send button is colored too; in ChatGPT/Kimi it's white, like the originals
    val readyCol = if (Oc.look.compact) null else sendCol
    var focused by remember { mutableStateOf(false) }
    // eliane: a hairline that darkens a little while you type, no glow
    // eliane: the keyboard going away (back, swipe) ends typing, so a short draft folds back into one line
    if (look == "cloud") {
        val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
        val imeUp = app.ocmobile.ui.theme.rememberImeUp()
        var imeSeen by remember { mutableStateOf(false) }
        androidx.compose.runtime.LaunchedEffect(imeUp) {
            if (imeUp) imeSeen = true
            else if (imeSeen) { imeSeen = false; if (focused) focusManager.clearFocus() }
        }
    }
    // the field folds back into one line only when it's empty: any draft or attachment keeps it open when the keyboard goes away
    val longDraft = state.text.isNotEmpty() || state.attachments.isNotEmpty()
    // new design: the frame turns ink while typing, like the fields on the almost site
    val almost = Oc.almost
    val kb = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val fieldFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    val cloudEdge by animateColorAsState(if (focused && almost) c.text else c.textDim.copy(alpha = 0.6f), tween(Mo.SMALL, easing = Mo.Out), label = "edge")

    // eliane: one line while idle, Claude's card while typing. One progress drives the layout inside and the
    // corners outside (a half circle of the 62dp line easing to the card's 24dp)
    val cloudFill = androidx.compose.ui.graphics.lerp(c.surface, c.surfaceHigh, 0.5f)
    // it opens with the keyboard, as Claude's does: a tap first only focuses, the card grows as the keyboard
    // starts to rise (and folds as it starts to go). With no on-screen keyboard it opens a moment after the tap
    val imeOpening = app.ocmobile.ui.theme.rememberImeOpening()
    // (it waited for the keyboard to be all the way down before folding, and stood open for a moment: only a
    // focus that never brought a keyboard up counts as "no keyboard")
    var noKeyboard by remember { mutableStateOf(false) }
    val imeNow = androidx.compose.runtime.rememberUpdatedState(imeOpening)
    androidx.compose.runtime.LaunchedEffect(focused) {
        noKeyboard = false
        if (focused) { kotlinx.coroutines.delay(400); noKeyboard = !imeNow.value }
    }
    androidx.compose.runtime.LaunchedEffect(imeOpening) { if (imeOpening) noKeyboard = false }
    val open = longDraft || (focused && (imeOpening || noKeyboard))
    val morph = androidx.compose.animation.core.animateFloatAsState(if (open) 1f else 0f, tween(MORPH_MS, delayMillis = if (open && !longDraft) MORPH_DELAY else 0, easing = MORPH_EASE), label = "inputMorph")
    val cloudShape = remember { MorphRound { 31f - 7f * morph.value } }

    Column(modifier) {
    SlashMenu(state, nav)
    // skills and commands in the text in the accent color (dim blue in eliane)
    val known by Graph.catalog.commands.collectAsState()
    val names = remember(known) { known.map { it.name }.toSet() }
    val skillColors = remember(names, c.accent) { SkillHighlight(names, c.accent) }
    // Eliane's input is Claude's to the pixel: laid out at the phone's own density and font size, not scaled by
    // the app's Display size and Text size (those made it a tenth larger than Claude's next to it)
    val screen = LocalContext.current.resources.displayMetrics
    val config = androidx.compose.ui.platform.LocalConfiguration.current
    val phoneDensity = app.ocmobile.ui.theme.layoutDensity(screen.density, config.screenWidthDp).let { androidx.compose.ui.unit.Density(it, config.fontScale) }
    // its edges line up with the top bar's buttons (8dp in, at the app's own scale), as Claude's input does with its bar
    val barEdge = with(phoneDensity) { with(androidx.compose.ui.platform.LocalDensity.current) { 8.dp.toPx() }.toDp() }
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides if (look == "cloud") phoneDensity else androidx.compose.ui.platform.LocalDensity.current) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = if (look == "cloud") barEdge else 12.dp, vertical = 8.dp)
            .then(if (look == "cloud") Modifier else Modifier.animateContentSize(tween(Mo.SMALL, easing = Mo.Out)))
            .clip(if (look == "cloud") cloudShape else if (compact) RoundedCornerShape(if (look.kimiLike) 34.dp else 28.dp) else Oc.round(30.dp))
            .background(when { look == "cloud" -> cloudFill; compact -> if (look == "claude" || almost) c.surface else c.surfaceHigh; else -> c.surface }.let { if (floating) it.copy(alpha = it.alpha * 0.95f) else it })
            .then(
                when {
                    dashed -> Modifier.dashedBorder(c.textDim, 30.dp)
                    look == "cloud" -> Modifier.border(1.dp, cloudEdge, cloudShape)
                    compact -> Modifier.border(1.dp, c.border, RoundedCornerShape(if (look.kimiLike) 34.dp else 28.dp))
                    Oc.terminal -> Modifier.drawBehind { drawRect(c.link, size = androidx.compose.ui.geometry.Size(3.dp.toPx(), size.height)) }
                    Oc.desktop -> Modifier.border(1.dp, c.border, Oc.round(30.dp))
                    else -> Modifier.border(1.5.dp, c.border, Oc.round(30.dp))
                },
            )
            // winter: frost runs round the edge while the agent works
            .frostEdge(busy && !dashed && !Oc.terminal, if (look == "cloud") (if (open) 24.dp else 31.dp) else if (compact) (if (look.kimiLike) 34.dp else 28.dp) else 30.dp),
    ) {
        // the Eliane input does not animate its size (typing would lag), so the strip does: on send it folds
        // away instead of snapping, and the chat behind does not jump by its height
        Box(Modifier.fillMaxWidth().then(if (look == "cloud") Modifier.animateContentSize(tween(Mo.SMALL, easing = Mo.Out)) else Modifier)) {
            if (state.attachments.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    AttachmentStrip(state.attachments)
                }
            }
        }
        if (look == "cloud" && !dict.active) {
            val ready = busy || state.canSend
            // the call lives in + → Call; here the button only sends or stops
            val stopping = busy && !state.canSend
            CloudInput(
                // while typing, and while a draft longer than a line waits with the keyboard down
                t = morph,
                micShown = true,
                field = {
                    // grows line by line instead of jumping; past six lines it scrolls inside
                    // the whole line takes the tap, not just the 24dp of text in it
                    // the same height in both shapes (a jump of it under the morph read as a stutter), and the same timing
                    Box(Modifier.heightIn(min = 40.dp).pointerInput(Unit) {
                        detectTapGestures { fieldFocus.requestFocus(); kb?.show() }
                    }, contentAlignment = Alignment.CenterStart) {
                        if (state.text.isEmpty()) {
                            if (stopping && !focused) WorkingFor(sessionId) else Txt(placeholder, size = CLOUD_TEXT, color = c.textDim, maxLines = 1)
                        }
                        BasicTextField(
                            value = state.input, onValueChange = { state.input = it }, visualTransformation = skillColors,
                            textStyle = TextStyle(color = c.text, fontSize = CLOUD_TEXT, fontFamily = Oc.body),
                            cursorBrush = SolidColor(c.text), maxLines = 6,
                            modifier = Modifier.fillMaxWidth().focusRequester(fieldFocus).onFocusChanged { focused = it.isFocused; if (it.isFocused) kb?.show() }
                                // a tap on a field that kept its focus with the keyboard down brings the keyboard back
                                .pointerInput(Unit) {
                                    awaitEachGesture {
                                        awaitFirstDown(pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                                        if (waitForUpOrCancellation(androidx.compose.ui.input.pointer.PointerEventPass.Initial) != null) kb?.show()
                                    }
                                },
                        )
                    }
                },
                plus = { IconBtn(Ic.Plus, { haptic(); openPlus() }, size = 40.dp, iconSize = 22.dp, bg = androidx.compose.ui.graphics.lerp(cloudFill, c.text, 0.08f)) },
                mic = { HoldMic({ haptic(); startDict() }, { takeDictation() }, 40.dp, androidx.compose.ui.graphics.lerp(cloudFill, c.text, 0.08f), c.text) },
                send = { CloudSend(ready, stopping, readyCol, voice = onVoice?.let { v -> { haptic(); v() } }, onClick = { if (stopping) { haptic(); onStop() } else { app.ocmobile.data.Haptics.send(); onSend() } }) },
            )
        } else if (compact && !dict.active) Row(Modifier.fillMaxWidth().padding(if (look.kimiLike) 9.dp else 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Ic.Plus, { haptic(); openPlus() }, size = 44.dp, bg = if (look.kimiLike) c.text.copy(alpha = 0.08f) else if (look == "claude") c.surfaceHigh else androidx.compose.ui.graphics.Color.Transparent)
            Box(Modifier.weight(1f).padding(horizontal = 8.dp).heightIn(min = 24.dp, max = 160.dp), contentAlignment = Alignment.CenterStart) {
                if (state.text.isEmpty()) Txt(placeholder, size = 17.sp, color = c.textDim, maxLines = 1)
                BasicTextField(
                    value = state.input, onValueChange = { state.input = it }, visualTransformation = skillColors,
                    textStyle = TextStyle(color = c.text, fontSize = 17.sp, fontFamily = Oc.body),
                    cursorBrush = SolidColor(c.text), maxLines = 6, modifier = Modifier.fillMaxWidth(),
                )
            }
            HoldMic({ haptic(); startDict() }, { takeDictation() }, 44.dp, null, c.text)
            Spacer(Modifier.width(4.dp))
            val ready = busy || state.canSend
            val voice = !ready && onVoice != null
            // Alternative Claude: a white voice button while the field is empty, like the app
            val bg = when { ready -> readyCol ?: c.text; voice -> sendCol ?: if (look == "claude") c.text else c.border; else -> c.border }
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(bg)
                    .tap(enabled = ready || voice) { if (voice) { haptic(); onVoice?.invoke() } else if (busy && !state.canSend) { haptic(); onStop() } else { app.ocmobile.data.Haptics.send(); onSend() } },
                contentAlignment = Alignment.Center,
            ) {
                Ico(if (voice) Ic.Waveform else if (busy && !state.canSend) Ic.Stop else Ic.ArrowUp, tint = if (ready) (if (readyCol != null) androidx.compose.ui.graphics.Color.White else c.bg) else if (voice && sendCol != null) androidx.compose.ui.graphics.Color.White else if (voice && look == "claude") c.bg else c.text, size = 20.dp)
            }
        } else {
        Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 14.dp, bottom = 2.dp).heightIn(min = 26.dp, max = 200.dp)) {
            if (dict.active) {
                // what's been said goes right into the input, like in Claude
                Txt(listOf(state.text, dict.text).filter { it.isNotBlank() }.joinToString(" ").ifBlank { "Listening…" }, size = 17.sp, color = if (dict.text.isBlank()) c.textDim else c.text, maxLines = 8)
            } else {
            if (state.text.isEmpty()) Txt(placeholder, size = 17.sp, color = c.textDim)
            BasicTextField(
                value = state.input, onValueChange = { state.input = it }, visualTransformation = skillColors,
                textStyle = TextStyle(color = c.text, fontSize = 17.sp, fontFamily = Oc.body),
                cursorBrush = SolidColor(c.text), maxLines = 8,
                modifier = Modifier.fillMaxWidth(),
            )
            }
        }
        if (dict.active) DictationBar(dict, onCancel = { haptic(); dict.stop() }, onDone = { haptic(); takeDictation() }, onSend = { app.ocmobile.data.Haptics.send(); takeDictation(); if (state.canSend) onSend() })
        else Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (Oc.claudeLike) {
                IconBtn(Ic.Plus, { haptic(); openPlus() }, size = 40.dp, bg = c.surfaceHigh)
                Spacer(Modifier.width(8.dp))
                // the chip takes only the room left: a long model name is cut short, it never squeezes mic and send
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier.weight(1f, fill = false).widthIn(max = 230.dp).height(40.dp).clip(Oc.pill).background(c.surfaceHigh)
                            .tap(scale = 0.97f) { haptic(); state.showModel = true }.padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Txt(modelName, size = 15.sp, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                        if (prefs.variant.isNotBlank()) { Spacer(Modifier.width(6.dp)); Txt(app.ocmobile.data.Levels.title(prefs.variant), size = 15.sp, color = c.textDim, maxLines = 1) }
                    }
                }
                Spacer(Modifier.width(8.dp))
            } else {
                val providerName = providers.firstOrNull { it.id == prefs.providerId }?.name.orEmpty()
                IconBtn(Ic.Plus, { haptic(); openPlus() }, size = 36.dp)
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    // agent: switched with a tap, like Tab in the terminal
                    Row(
                        Modifier.clip(Oc.round(10.dp)).tap(scale = 0.96f) { haptic(); prefs.agent = if (prefs.agent == "plan") "build" else "plan" }.padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Txt(prefs.agent.replaceFirstChar { it.uppercase() }, size = 14.sp, color = if (Oc.terminal) c.link else c.text, maxLines = 1)
                        if (Oc.desktop) { Spacer(Modifier.width(2.dp)); Ico(Ic.ChevronDown, tint = c.textDim, size = 14.dp) }
                    }
                    Row(
                        Modifier.weight(1f, fill = false).clip(Oc.round(10.dp)).tap(scale = 0.96f) { haptic(); state.showModel = true }.padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Txt(modelName, size = 14.sp, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                        if (Oc.terminal && providerName.isNotBlank()) { Spacer(Modifier.width(8.dp)); Txt(providerName, size = 13.sp, color = c.textDim, maxLines = 1, modifier = Modifier.widthIn(max = 90.dp)) }
                        if (Oc.desktop) { Spacer(Modifier.width(2.dp)); Ico(Ic.ChevronDown, tint = c.textDim, size = 14.dp) }
                    }
                    if (Oc.desktop && prefs.variant.isNotBlank()) {
                        Row(
                            Modifier.clip(Oc.round(10.dp)).tap(scale = 0.96f) { haptic(); state.showModel = true }.padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Txt(app.ocmobile.data.Levels.title(prefs.variant), size = 14.sp, maxLines = 1)
                            Spacer(Modifier.width(2.dp)); Ico(Ic.ChevronDown, tint = c.textDim, size = 14.dp)
                        }
                    }
                }
            }
            // the mic is always at hand: add by voice to what's typed and send even while the agent works
            HoldMic({ haptic(); startDict() }, { takeDictation() }, 40.dp, c.surfaceHigh, c.textDim)
            Spacer(Modifier.width(8.dp))
            val ready = busy || state.canSend
            // empty and idle: the voice mode button, like in Claude
            val voice = !ready && onVoice != null
            val sendBg by animateColorAsState(if (voice && sendCol != null) sendCol else if (ready && readyCol != null) readyCol else if (ready || voice) c.text else c.surfaceHigh, tween(Mo.TAP, easing = Mo.Out), label = "sendBg")
            // stop breathes slowly while the agent works (not when motion is off)
            val stopping = !voice && busy && !state.canSend
            val pulse = if (stopping && app.ocmobile.ui.theme.rememberMotionEnabled())
                androidx.compose.animation.core.rememberInfiniteTransition(label = "stop").animateFloat(1f, 0.7f, androidx.compose.animation.core.infiniteRepeatable(tween(600), androidx.compose.animation.core.RepeatMode.Reverse), label = "stopA")
            else null
            Box(
                Modifier.size(40.dp).graphicsLayer { alpha = pulse?.value ?: 1f }.clip(Oc.pill).background(sendBg)
                    .tap(enabled = ready || voice) { if (voice) { haptic(); onVoice?.invoke() } else if (busy && !state.canSend) { haptic(); onStop() } else { app.ocmobile.data.Haptics.send(); onSend() } },
                contentAlignment = Alignment.Center,
            ) {
                androidx.compose.animation.AnimatedContent(
                    if (voice) 2 else if (busy && !state.canSend) 1 else 0, label = "sendIcon",
                    transitionSpec = { (androidx.compose.animation.fadeIn(tween(Mo.TAP, easing = Mo.Out)) + androidx.compose.animation.scaleIn(tween(Mo.SMALL, easing = Mo.Out), 0.6f)) togetherWith androidx.compose.animation.fadeOut(tween(Mo.TAP, easing = Mo.Out)) },
                ) { k -> Ico(when (k) { 2 -> Ic.Waveform; 1 -> Ic.Stop; else -> Ic.ArrowUp }, tint = if ((voice && sendCol != null) || (ready && readyCol != null)) androidx.compose.ui.graphics.Color.White else if (ready || voice) c.bg else c.textDim, size = 20.dp) }
            }
        }
        }
    }
    }

    }

    if (state.showPlus) FloatMenu({ state.showPlus = false }, listOf(
        FloatItem("Camera", Ic.Camera) { openCamera() },
        FloatItem("Photos", Ic.Image) { photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        FloatItem("Files", Ic.FileUp) { files.launch("*/*") },
        FloatItem("Connectors", Ic.Puzzle, dividerAbove = true) { nav.push(Route.Connectors) },
        FloatItem("Skills", Ic.Scroll) { nav.push(Route.Skills) },
        FloatItem("More", Ic.More) { state.showAdd = true },
    ))
    if (state.showAdd && look.kimiLike) {
        KimiAddPanel(
            onDismiss = { state.showAdd = false },
            sessionId = sessionId,
            nav = nav,
            onCamera = {
                val f = File(ctx.cacheDir, "camera").apply { mkdirs() }.let { File(it, "cam-${System.currentTimeMillis()}.jpg") }
                val u = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
                cameraUri = u
                camera.launch(u)
            },
            onPhotos = { photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            onFiles = { files.launch("*/*") },
            onVoice = onVoice,
            fromMenu = prefs.plusStyle == "popover" && !terminal,
        )
    } else if (state.showAdd) {
        AddSheet(
            onDismiss = { state.showAdd = false },
            sessionId = sessionId,
            nav = nav,
            onCamera = {
                state.showAdd = false
                val f = File(ctx.cacheDir, "camera").apply { mkdirs() }.let { File(it, "cam-${System.currentTimeMillis()}.jpg") }
                val u = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
                cameraUri = u
                camera.launch(u)
            },
            onPhotos = { state.showAdd = false; photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            onFiles = { state.showAdd = false; files.launch("*/*") },
            onVoice = onVoice,
            attached = state.attachments.map { it.uri }.toSet(),
            onToggle = { u -> state.attachments.firstOrNull { it.uri == u }?.let { state.attachments.remove(it) } ?: state.attachments.add(Attachments.describe(ctx, u)) },
        )
    }
    var allModels by remember { mutableStateOf(false) }
    if (state.showModel && look.kimiLike && !allModels) KimiModelPanel(onDismiss = { state.showModel = false }, onMore = { allModels = true }, onTeam = { state.showModel = false; nav.push(Route.Team) })
    else if (state.showModel) ModelSheet(onDismiss = { state.showModel = false; allModels = false }, start = if (allModels) "all" else "main", onTeam = { state.showModel = false; allModels = false; nav.push(Route.Team) })
}

/**
 * The attachments above the input. Hold one and drag it sideways to change the order; with two or more
 * each gets a number, and the agent is told the same numbers, so "photo 2" means the second one here.
 */
@Composable
private fun AttachmentStrip(list: androidx.compose.runtime.snapshots.SnapshotStateList<Attachment>) {
    val haptic = rememberHaptic()
    var held by remember { mutableStateOf<Attachment?>(null) }
    var dx by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val widths = remember { androidx.compose.runtime.mutableStateMapOf<Attachment, Int>() }
    var editing by remember { mutableStateOf<Attachment?>(null) }
    // a tap on a picture opens it full screen, the other attached pictures a swipe away
    var viewing by remember { mutableStateOf<Attachment?>(null) }
    viewing?.let { v ->
        val pics = list.filter { it.isImage }
        ImageViewer(pics.map { it.uri.toString() }, pics.indexOf(v).coerceAtLeast(0)) { viewing = null }
    }
    editing?.let { e ->
        PhotoEditor(e, onDone = { n -> list.indexOf(e).takeIf { it >= 0 }?.let { list[it] = n }; editing = null }, onCancel = { editing = null })
    }
    val gap = with(androidx.compose.ui.platform.LocalDensity.current) { 10.dp.toPx() }
    list.toList().forEachIndexed { i, a ->
        androidx.compose.runtime.key(a) {
            val lifted by androidx.compose.animation.core.animateFloatAsState(if (held == a) 1f else 0f, androidx.compose.animation.core.tween(Mo.SMALL, easing = Mo.Out), label = "lift")
            Box(
                Modifier.zIndex(if (held == a) 1f else 0f)
                    .onSizeChanged { widths[a] = it.width }
                    .graphicsLayer { translationX = if (held == a) dx else 0f; scaleX = 1f + 0.06f * lifted; scaleY = scaleX }
                    .pointerInput(a) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { held = a; dx = 0f; haptic() },
                            onDrag = { ch, d ->
                                ch.consume()
                                dx += d.x
                                val at = list.indexOf(a)
                                // past half of the neighbour: swap with it and keep the chip under the finger
                                if (dx > 0 && at < list.lastIndex) {
                                    val w = (widths[list[at + 1]] ?: 0) + gap
                                    if (dx > w / 2) { list.removeAt(at); list.add(at + 1, a); dx -= w; haptic() }
                                } else if (dx < 0 && at > 0) {
                                    val w = (widths[list[at - 1]] ?: 0) + gap
                                    if (-dx > w / 2) { list.removeAt(at); list.add(at - 1, a); dx += w; haptic() }
                                }
                            },
                            onDragEnd = { held = null; dx = 0f },
                            onDragCancel = { held = null; dx = 0f },
                        )
                    },
            ) { AttachmentChip(a, if (list.size > 1) i + 1 else null, onOpen = { viewing = a }, onEdit = { editing = a }) { list.remove(a) } }
        }
    }
}

@Composable
private fun AttachmentChip(a: Attachment, number: Int?, onOpen: () -> Unit, onEdit: () -> Unit, onRemove: () -> Unit) {
    val c = Oc.c
    Box {
        if (a.isImage) {
            AsyncImage(a.uri, null, contentScale = ContentScale.Crop, modifier = Modifier.size(72.dp).clip(Oc.round(16.dp)).background(c.surfaceHigh).tap(scale = 0.97f, onClick = onOpen))
        } else {
            Row(Modifier.height(72.dp).clip(Oc.round(16.dp)).background(c.surface).border(1.dp, c.border, Oc.round(16.dp)).padding(start = 10.dp, end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                ExtBadge(a.name, 36.dp); Spacer(Modifier.width(10.dp))
                Txt(a.name, size = 14.sp, maxLines = 2, modifier = Modifier.width(96.dp))
            }
        }
        Box(
            Modifier.align(Alignment.TopEnd).padding(4.dp).size(22.dp).clip(CircleShape).background(c.bg.copy(alpha = .85f)).clickable(onClick = onRemove),
            contentAlignment = Alignment.Center,
        ) { Ico(Ic.Close, tint = c.text, size = 14.dp) }
        // a pencil beside the cross: draw on the photo to show what you mean, or crop it, before it goes
        if (a.isImage) Box(
            Modifier.align(Alignment.BottomEnd).padding(4.dp).size(22.dp).clip(CircleShape).background(c.bg.copy(alpha = .85f)).clickable(onClick = onEdit),
            contentAlignment = Alignment.Center,
        ) { Ico(Ic.Edit, tint = c.text, size = 13.dp) }
        // the same number the agent is told
        if (number != null) Box(
            Modifier.align(Alignment.TopStart).padding(4.dp).size(22.dp).clip(CircleShape).background(c.text),
            contentAlignment = Alignment.Center,
        ) { Txt("$number", size = 12.sp, color = c.bg, weight = FontWeight.SemiBold) }
    }
}

@Composable
private fun AddSheet(
    onDismiss: () -> Unit,
    sessionId: String?,
    nav: Nav,
    onCamera: () -> Unit,
    onPhotos: () -> Unit,
    onFiles: () -> Unit,
    onVoice: (() -> Unit)? = null,
    attached: Set<android.net.Uri> = emptySet(),
    onToggle: ((android.net.Uri) -> Unit)? = null,
) {
    val c = Oc.c
    val prefs = Graph.prefs
    val scope = rememberCoroutineScope()
    var page by remember { mutableStateOf("main") }
    val agents by Graph.catalog.agents.collectAsState()
    val permLabel = mapOf("ask" to "Ask", "edits" to "Auto-edit", "auto" to "Auto")

    // Terminal keeps its TUI dialog; every other look gets the sheet with tiles and groups, like Claude's
    val sheet = !Oc.terminal
    val title = when (page) { "perm" -> "Permission"; "agent" -> "Agent"; else -> if (Oc.terminal) "Commands" else "Add to session" }
    val back = if (page != "main") ({ page = "main" }) else null
    val body: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit = {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = if (sheet) 24.dp else 10.dp)) {
            when (page) {
                "perm" -> {
                    listOf(
                        Triple("ask", "Ask", "Confirm every file edit and command"),
                        Triple("edits", "Auto-edit", "Edit files freely, ask before commands and web"),
                        Triple("auto", "Auto", "Run everything without asking"),
                    ).forEach { (k, l, d) ->
                        PickRow(l, {
                            prefs.permissionMode = k
                            if (sessionId != null) scope.launch {
                                runCatching {
                                    Graph.api.setSessionPermission(sessionId, Graph.chats.session(sessionId)?.directory,
                                        Graph.chats.permissionRules(k, sessionId) ?: kotlinx.serialization.json.JsonArray(emptyList()))
                                }
                            }
                            page = "main"
                        }, selected = prefs.permissionMode == k, subtitle = d)
                    }
                }
                "agent" -> agents.forEach { a ->
                    PickRow(a.name.replaceFirstChar { it.uppercase() }, { prefs.agent = a.name; page = "main" }, selected = prefs.agent == a.name, subtitle = a.description)
                }
                else -> if (sheet) {
                    // leaving for another screen: the sheet slides away first, then the screen opens
                    val close = LocalSheetClose.current
                    fun go(to: () -> Unit) = close(to)
                    var memHere by remember { mutableStateOf(prefs.memoryOn(sessionId)) }
                    if (onToggle != null) { Spacer(Modifier.height(6.dp)); RecentPhotos(attached, onToggle); Spacer(Modifier.height(4.dp)) }
                    Row(Modifier.padding(horizontal = 16.dp).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Tile("Camera", Ic.Camera, Modifier.weight(1f), onCamera)
                        Tile("Photos", Ic.Image, Modifier.weight(1f), onPhotos)
                        Tile("Files", Ic.FileUp, Modifier.weight(1f), onFiles)
                    }
                    Spacer(Modifier.height(14.dp))
                    SettingsGroup {
                        SettingsRow("Permission", subtitle = permLabel[prefs.permissionMode], icon = Ic.FastForward, circleIcon = true, chevron = true, onClick = { page = "perm" })
                        SettingsRow("Agent", subtitle = prefs.agent.replaceFirstChar { it.uppercase() }, icon = Ic.Bot, circleIcon = true, chevron = true, onClick = { page = "agent" })
                        SettingsRow("Devices", icon = Ic.Laptop, circleIcon = true, chevron = true, onClick = { go { nav.push(Route.Code) } })
                        if (onVoice != null) SettingsRow("Call", icon = Ic.Phone, circleIcon = true, chevron = true, onClick = { go(onVoice) })
                    }
                    Spacer(Modifier.height(14.dp))
                    SettingsGroup {
                        SettingsRow("Plan mode", icon = Ic.ListCheck, circleIcon = true, trailing = {
                            OcSwitch(prefs.agent == "plan") { prefs.agent = if (it) "plan" else "build" }
                        })
                        SettingsRow("Sub-agents", subtitle = teamLabel(), icon = Ic.Users, circleIcon = true, chevron = true, onClick = { go { nav.push(Route.Team) } })
                        SettingsRow("Add a sub-agent", subtitle = "A name, a role and a model", icon = Ic.Plus, circleIcon = true, onClick = { go { app.ocmobile.data.Team.addRequested = true; nav.push(Route.Team) } })
                        SettingsRow("Connectors", icon = Ic.Puzzle, circleIcon = true, chevron = true, onClick = { go { nav.push(Route.Connectors) } })
                        SettingsRow("Skills", icon = Ic.Scroll, circleIcon = true, chevron = true, onClick = { go { nav.push(Route.Skills) } })
                        SettingsRow("Scheduled", icon = Ic.Clock2, circleIcon = true, chevron = true, onClick = { go { nav.root(Route.Scheduled) } })
                        SettingsRow("Memory", icon = Ic.Sparkle, circleIcon = true, trailing = {
                            OcSwitch(prefs.memoryEnabled) { prefs.memoryEnabled = it; memHere = prefs.memoryOn(sessionId); app.ocmobile.data.Memory.sync() }
                        })
                        if (sessionId != null && prefs.memoryEnabled) SettingsRow("Memory in this chat", icon = Ic.Chat, circleIcon = true, trailing = {
                            OcSwitch(memHere) { memHere = it; Graph.chats.setChatMemory(sessionId, it) }
                        })
                    }
                } else {
                    // Terminal: a command list with hints on the right; Desktop: a compact menu with icons
                    val t = Oc.terminal
                    PickRow(if (t) "Attach photo" else "Camera", onCamera, icon = Ic.Camera, trailing = if (t) "camera" else null)
                    PickRow(if (t) "Attach image" else "Photos", onPhotos, icon = Ic.Image, trailing = if (t) "photos" else null)
                    PickRow(if (t) "Attach file" else "Files", onFiles, icon = Ic.FileUp, trailing = if (t) "@" else null)
                    if (!t) Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().height(1.dp).background(c.border))
                    PickRow(if (t) "Switch permission" else "Permission", { page = "perm" }, icon = Ic.Shield, trailing = permLabel[prefs.permissionMode], chevron = !t)
                    PickRow(if (t) "Switch agent" else "Agent", { page = "agent" }, icon = Ic.Bot, trailing = if (t) "tab, " + prefs.agent else prefs.agent.replaceFirstChar { it.uppercase() }, chevron = !t)
                    PickRow(if (t) "Toggle plan mode" else "Plan mode", { prefs.agent = if (prefs.agent == "plan") "build" else "plan" }, icon = Ic.ListCheck, selected = !t && prefs.agent == "plan", trailing = if (t) (if (prefs.agent == "plan") "on" else "off") else null)
                    if (!t) Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().height(1.dp).background(c.border))
                    PickRow(if (t) "Connectors (MCP)" else "Connectors", { onDismiss(); nav.push(Route.Connectors) }, icon = Ic.Puzzle, chevron = !t)
                    PickRow("Skills", { onDismiss(); nav.push(Route.Skills) }, icon = Ic.Scroll, chevron = !t)
                }
            }
        }
    }
    if (sheet) MagnetSheet(onDismiss = onDismiss, title = title, onBack = back, content = body)
    else PickerFrame(onDismiss = onDismiss, title = title, onBack = back, content = body)
}

@Composable
private fun Tile(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier, onClick: () -> Unit) {
    val c = Oc.c
    Column(
        modifier.clip(Oc.round(24.dp)).background(c.surface).clickable(onClick = onClick).padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(52.dp).clip(CircleShape).background(c.surfaceHigh), contentAlignment = Alignment.Center) { Ico(icon, size = 26.dp) }
        Spacer(Modifier.height(10.dp))
        Txt(label, size = 17.sp)
    }
}

@Composable
fun ModelSheet(start: String = "main", onTeam: (() -> Unit)? = null, onDismiss: () -> Unit) {
    val c = Oc.c
    val prefs = Graph.prefs
    val providers by Graph.catalog.providers.collectAsState()
    androidx.compose.runtime.LaunchedEffect(Unit) { Graph.catalog.askWhileEmpty() }
    // opened with nothing in it: ask the server once more instead of saying there are no providers
    androidx.compose.runtime.LaunchedEffect(Unit) { if (Graph.catalog.providers.value.none { it.models.isNotEmpty() }) runCatching { Graph.catalog.refresh() } }
    var page by remember { mutableStateOf(start) }
    var query by remember { mutableStateOf("") }
    val current = Graph.catalog.model(prefs.providerId, prefs.modelId)

    PickerFrame(
        onDismiss = onDismiss,
        title = when (page) { "effort" -> "Effort"; "all" -> "More models"; "team" -> "Sub-agents"; else -> "Select model" },
        onBack = if (page != "main") ({ page = "main" }) else null,
        skipHalf = false,
    ) {
        // sub-agents right here, a page like More models; the full screen is one row away
        if (page == "team") {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) { app.ocmobile.ui.screens.TeamPanel(onAll = onTeam, onCreated = onDismiss) }
            return@PickerFrame
        }
        if (page == "effort") {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
                EffortMenu(onPicked = { page = "main" }, pad = 20.dp) { Ico(Ic.Check, tint = c.link, size = 24.dp) }
                Txt("Higher effort means more thorough responses, but takes longer and uses your limits faster.", size = 15.sp, color = c.textDim, modifier = Modifier.padding(24.dp))
            }
            return@PickerFrame
        }
        val claudeEd = Oc.claudeLike
        if (claudeEd && page == "main") {
            ClaudeModelMain(current, onDismiss = onDismiss, onEffort = { page = "effort" }, onMore = { page = "all" }, onTeam = { page = "team" })
            return@PickerFrame
        }
        PickSearch(query, { query = it }, "Search models")
        LazyColumn(Modifier.heightIn(max = 520.dp).padding(bottom = if (claudeEd) 24.dp else 8.dp)) {
            if (!claudeEd && current != null && (current.variantNames.isNotEmpty() || current.reasoning)) item {
                PickRow("Effort", { page = "effort" }, trailing = app.ocmobile.data.Levels.title(prefs.variant), chevron = true)
            }
            providers.filter { !prefs.providerHidden(it.id) || it.id == prefs.providerId }.forEach { p ->
                val ms = p.models.values.filter { query.isBlank() || it.name.contains(query, true) || it.id.contains(query, true) }
                    .filter { !prefs.modelHidden(p.id, it.id) || (prefs.providerId == p.id && prefs.modelId == it.id) }
                    .sortedWith(compareByDescending<app.ocmobile.api.ModelInfo> { it.release_date ?: "" }.thenBy { it.name })
                if (ms.isNotEmpty()) {
                    item(key = "h-${p.id}") { ProviderHeader(p.id, p.name.ifBlank { p.id }) }
                    items(ms, key = { p.id + "/" + it.id }) { m ->
                        val sel = prefs.providerId == p.id && prefs.modelId == m.id
                        val meta = buildList {
                            m.limit?.context?.takeIf { it > 0 }?.let { add("${it / 1000}k ctx") }
                            if (m.supportsImages) add("images")
                            if (m.reasoning) add("reasoning")
                        }.joinToString(", ")
                        PickRow(m.name.ifBlank { m.id }, {
                            pickModel(p.id, m)
                            if (m.variantNames.isEmpty()) onDismiss()
                        }, selected = sel, subtitle = meta.ifBlank { null }, onLongClick = {
                            prefs.setModelHidden(p.id, m.id, true)
                            app.ocmobile.Graph.chats.toasts.tryEmit(app.ocmobile.data.I18n.t("Hidden. Show hidden models at the bottom of the menu brings it back"))
                        })
                    }
                }
            }
            item { HiddenProvidersRow() }
            if (providers.isEmpty()) item { Txt("No connected providers yet. Connect one in Settings → Providers.", color = c.textDim, modifier = Modifier.padding(24.dp)) }
            if (claudeEd && current != null && (current.variantNames.isNotEmpty() || current.reasoning)) item {
                Box(Modifier.padding(16.dp)) {
                    SettingsGroup {
                        SettingsRow("Effort", subtitle = app.ocmobile.data.Levels.title(prefs.variant), chevron = true, onClick = { page = "effort" })
                    }
                }
            }
        }
    }
}

/**
 * Eliane input, laid out like the Claude app (measured off its screen at 1080px, 2.625 per dp).
 * One line, 62dp: +, the text, mic, send, 11dp in from every edge. Typing, a card: the text on top, under it
 * + on the left, mic and send on the right, 8.75dp from the edges.
 *
 * The opening only moves things. Every piece is measured once, at the same size in both shapes (the text field
 * always at the card's full width; folded it is empty, so nothing shows past the mic), and each frame of [t]
 * places them and sets the card's height. Nothing is laid out again while it moves, so it keeps pace with the
 * keyboard frame by frame.
 */
@Composable
private fun CloudInput(
    t: androidx.compose.runtime.State<Float>,
    micShown: Boolean,
    field: @Composable () -> Unit,
    plus: @Composable () -> Unit,
    mic: @Composable () -> Unit,
    send: @Composable () -> Unit,
) {
    val m = androidx.compose.animation.core.animateFloatAsState(if (micShown) 1f else 0f, tween(Mo.SMALL, easing = Mo.Out), label = "micIn")
    androidx.compose.ui.layout.Layout(
        contents = listOf(field, plus, mic, send),
        modifier = Modifier.fillMaxWidth(),
    ) { (fieldM, plusM, micM, sendM), cons ->
        val w = cons.maxWidth
        val btn = 40.dp.roundToPx()
        val f = fieldM.first().measure(androidx.compose.ui.unit.Constraints.fixedWidth((w - 29.dp.toPx()).toInt().coerceAtLeast(0)))
        val bc = androidx.compose.ui.unit.Constraints.fixed(btn, btn)
        val pl = plusM.first().measure(bc); val mi = micM.first().measure(bc); val se = sendM.first().measure(bc)
        // the two shapes, then the frame between them
        val lineH = maxOf(62.dp.toPx(), f.height + 22.dp.toPx())
        val rowY = 9.75.dp.toPx() + f.height + 11.6.dp.toPx()
        val cardH = rowY + btn + 8.75.dp.toPx()
        val p = t.value
        fun mix(a: Float, b: Float) = a + (b - a) * p
        val h = mix(lineH, cardH)
        val pad = mix(11.dp.toPx(), 8.75.dp.toPx())
        val btnY = mix((lineH - btn) / 2f, rowY)
        val sendX = w - pad - btn
        val micX = sendX - 13.5.dp.toPx() - btn
        layout(w, h.toInt()) {
            f.place(mix(pad + btn + 14.dp.toPx(), 14.5.dp.toPx()).toInt(), mix((lineH - f.height) / 2f, 9.75.dp.toPx()).toInt())
            pl.place(pad.toInt(), btnY.toInt())
            val mv = m.value
            // the mic hides under send (placed after it, so send takes the taps)
            mi.placeWithLayer((sendX + (micX - sendX) * mv).toInt(), btnY.toInt()) { alpha = mv; scaleX = 0.7f + 0.3f * mv; scaleY = scaleX }
            se.place(sendX.toInt(), btnY.toInt())
        }
    }
}

/** Rounded corners whose radius (in dp) is read each time the outline is made: it follows the input's morph. */
private class MorphRound(private val radius: () -> Float) : androidx.compose.ui.graphics.Shape {
    override fun createOutline(size: androidx.compose.ui.geometry.Size, layoutDirection: androidx.compose.ui.unit.LayoutDirection, density: androidx.compose.ui.unit.Density) =
        RoundedCornerShape(radius().dp).createOutline(size, layoutDirection, density)
}

/**
 * The input opening into the card and folding back: one timing for the shape and the field. Measured frame by
 * frame off a 120 Hz recording of the Claude app: it starts about 30ms after the keyboard, covers 84% of the way
 * in the first 50ms and settles over the next 90, about 145ms in all.
 */
private const val MORPH_MS = 145
private const val MORPH_DELAY = 30
private val MORPH_EASE = androidx.compose.animation.core.CubicBezierEasing(0.05f, 0.6f, 0.2f, 1f)

/** Claude's 18sp, at the phone's own font size (see the density note in [ComposerHost]). */
private val CLOUD_TEXT = 18.sp

/**
 * Eliane's send button. Idle: an ink circle with the arrow. While the agent works it is a quiet circle with a
 * rounded square to stop; the work itself shows as the frost running round the input.
 */
@Composable
private fun CloudSend(ready: Boolean, stopping: Boolean, readyCol: androidx.compose.ui.graphics.Color?, voice: (() -> Unit)? = null, onClick: () -> Unit) {
    val c = Oc.c
    // an empty field: the white voice mode button, as in the Claude app
    val talk = !ready && voice != null
    val fill by animateColorAsState(
        when { stopping -> c.text.copy(alpha = 0.08f); ready -> readyCol ?: c.text; talk -> c.text; else -> c.border }, tween(Mo.SMALL, easing = Mo.Out), label = "sendBg",
    )
    val arrowInk = if (ready && readyCol != null) androidx.compose.ui.graphics.Color.White else if (ready) c.bg else c.text
    Box(
        Modifier.size(40.dp).clip(CircleShape).background(fill)
            .tap(enabled = ready || talk) { if (talk) voice?.invoke() else onClick() },
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.animation.AnimatedContent(
            if (talk) 2 else if (stopping) 1 else 0, label = "sendIcon",
            transitionSpec = {
                val enter = if (targetState == 0) androidx.compose.animation.slideInVertically(tween(Mo.SMALL, easing = Mo.Out)) { it / 2 } + androidx.compose.animation.fadeIn(tween(Mo.TAP, easing = Mo.Out))
                else androidx.compose.animation.scaleIn(tween(Mo.SMALL, easing = Mo.Out), 0.4f) + androidx.compose.animation.fadeIn(tween(Mo.TAP, easing = Mo.Out))
                enter togetherWith (androidx.compose.animation.fadeOut(tween(Mo.TAP, easing = Mo.Out)) + androidx.compose.animation.scaleOut(tween(Mo.TAP, easing = Mo.Out), 0.8f))
            },
        ) { k ->
            when (k) {
                1 -> Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(c.text))
                2 -> Ico(Ic.Waveform, tint = c.bg, size = 20.dp)
                else -> Ico(Ic.ArrowUp, tint = arrowInk, size = 20.dp)
            }
        }
    }
}

/** In the empty input while the agent works: how long it has been at it, so the wait has a shape. */
@Composable
private fun WorkingFor(sessionId: String?) {
    val c = Oc.c
    // from the message it answers, so a chat opened mid-task shows the real time
    val since = remember(sessionId) {
        sessionId?.let { Graph.chats.chat(it).messages.lastOrNull { m -> m.info.isUser }?.info?.time?.created }?.takeIf { it > 0 } ?: System.currentTimeMillis()
    }
    var now by remember { mutableStateOf(since) }
    androidx.compose.runtime.LaunchedEffect(sessionId) { while (true) { now = System.currentTimeMillis(); kotlinx.coroutines.delay(1000) } }
    val sec = ((now - since) / 1000).toInt()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Txt("Working", size = 19.sp, color = c.textDim, maxLines = 1)
        Spacer(Modifier.width(10.dp))
        Txt("%d:%02d".format(sec / 60, sec % 60), size = 15.sp, color = c.textDim.copy(alpha = 0.7f), family = Oc.mono, maxLines = 1, raw = true)
    }
}

private fun Modifier.dashedBorder(color: androidx.compose.ui.graphics.Color, radius: Dp, width: Dp = 1.5.dp): Modifier = drawBehind {
    drawRoundRect(color, cornerRadius = CornerRadius(radius.toPx()), style = Stroke(width.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(18f, 14f))))
}


internal fun pickModel(providerId: String, m: app.ocmobile.api.ModelInfo) {
    val prefs = Graph.prefs
    prefs.megaArmed = false
    prefs.providerId = providerId; prefs.modelId = m.id
    if (prefs.variant !in m.variantNames) prefs.variant = ""
    app.ocmobile.data.ChatModels.picked()
    val key = "$providerId/${m.id}"
    val recent = prefs.recentModels.split(',').filter { it.isNotBlank() }
    // a model already in the short list keeps its place: picking the second one must not make it the first
    if (key in recent.take(3)) return
    prefs.recentModels = (listOf(key) + recent.filter { it != key }).take(6).joinToString(",")
}

/** The main model picker page, like Claude mobile: a short list as a card, a hint, Effort and "More models". */
@Composable
private fun ClaudeModelMain(current: app.ocmobile.api.ModelInfo?, onDismiss: () -> Unit, onEffort: () -> Unit, onMore: () -> Unit, onTeam: (() -> Unit)? = null) {
    val c = Oc.c
    val prefs = Graph.prefs
    val providers by Graph.catalog.providers.collectAsState()
    // recent and selected first, then the newest models of the same provider: four in total
    val featured = remember(providers, prefs.recentModels, prefs.providerId, prefs.modelId) {
        val out = LinkedHashMap<String, Pair<String, app.ocmobile.api.ModelInfo>>()
        fun add(pid: String, m: app.ocmobile.api.ModelInfo?) { if (m != null) out.putIfAbsent("$pid/${m.id}", pid to m) }
        // the order of the recent list, not "selected first": the picked model stays where it was
        prefs.recentModels.split(',').filter { it.contains('/') }.forEach { k -> add(k.substringBefore('/'), Graph.catalog.model(k.substringBefore('/'), k.substringAfter('/'))) }
        add(prefs.providerId, Graph.catalog.model(prefs.providerId, prefs.modelId))
        providers.firstOrNull { it.id == prefs.providerId }?.models?.values
            ?.sortedByDescending { it.release_date ?: "" }?.forEach { add(prefs.providerId, it) }
        out.values.take(4).toList()
    }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        if (featured.isEmpty()) {
            Txt("No connected providers yet. Connect one in Settings → Providers.", color = c.textDim, modifier = Modifier.padding(24.dp))
        } else SettingsGroup {
            featured.forEach { (pid, m) ->
                val sel = !prefs.megaArmed && prefs.providerId == pid && prefs.modelId == m.id
                val meta = buildList {
                    m.limit?.context?.takeIf { it > 0 }?.let { add("${it / 1000}k context") }
                    if (m.supportsImages) add("images")
                    if (m.reasoning) add("reasoning")
                }.joinToString(", ")
                Row(
                    Modifier.fillMaxWidth().background(c.surface).tap(scale = 1f) {
                        pickModel(pid, m)
                        if (m.variantNames.isEmpty()) onDismiss()
                    }.padding(horizontal = 18.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Txt(m.name.ifBlank { m.id }, Modifier.weight(1f, fill = false), size = 19.sp, maxLines = 1)
                        }
                        if (meta.isNotBlank()) Txt(meta, size = 14.sp, color = c.textDim, modifier = Modifier.padding(top = 2.dp))
                    }
                    if (sel) Ico(Ic.Check, tint = c.link, size = 24.dp)
                }
            }
        }
        Txt("Free models share one daily limit per network. Connect more providers in Settings → Providers.", size = 15.sp, color = c.textDim, lineHeight = 21.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp))
        if (current != null && (current.variantNames.isNotEmpty() || current.reasoning)) {
            Box(Modifier.padding(bottom = 14.dp)) {
                SettingsGroup {
                    Row(Modifier.fillMaxWidth().background(c.surface).tap(scale = 1f, onClick = onEffort).padding(horizontal = 18.dp, vertical = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                        Txt("Effort", size = 19.sp)
                        if (prefs.variant == "medium" || prefs.variant.isBlank()) { Spacer(Modifier.width(10.dp)); Chip("Recommended") }
                        Spacer(Modifier.weight(1f))
                        Txt(app.ocmobile.data.Levels.title(prefs.variant), size = 18.sp, color = c.textDim)
                        Spacer(Modifier.width(6.dp)); Ico(Ic.ChevronRight, tint = c.textDim, size = 22.dp)
                    }
                }
            }
        }
        // saved setups: one tap switches model, agent and permission mode together
        app.ocmobile.data.Profiles.all().takeIf { it.isNotEmpty() }?.let { list ->
            Box(Modifier.padding(bottom = 14.dp)) {
                SettingsGroup {
                    list.forEach { pr ->
                        SettingsRow(pr.name, subtitle = "Profile: " + listOf(pr.agent, pr.perm).filter { it.isNotBlank() }.joinToString(", "), // i18n-ignore
                            trailing = { if (!prefs.megaArmed && app.ocmobile.data.Profiles.isCurrent(pr)) Ico(Ic.Check, tint = c.link, size = 24.dp) },
                            onClick = { prefs.megaArmed = false; app.ocmobile.data.Profiles.apply(pr); onDismiss() })
                    }
                }
            }
        }
        if (prefs.megaEnabled) Box(Modifier.padding(bottom = 14.dp)) {
            SettingsGroup {
                SettingsRow("Mega search", subtitle = "Beta, searches the web for a long time", trailing = { if (prefs.megaArmed) Ico(Ic.Check, tint = c.link, size = 24.dp) }, onClick = { prefs.megaArmed = true; onDismiss() })
            }
        }
        SettingsGroup {
            SettingsRow("More models", chevron = true, onClick = onMore)
            // helpers: who they are, their models and names, and which ones are on
            if (onTeam != null) SettingsRow("Sub-agents", subtitle = teamLabel(), chevron = true, onClick = onTeam)
        }
    }
}

/** ChatGPT and Kimi: the model as a "pill" in the top bar next to the menu (their input is one line). */
@Composable
fun TopModelPill(state: ComposerState, title: String? = null) {
    if (!Oc.look.compact) return
    if (Oc.look.id.kimiLike && title == null) return KimiModelPill { state.showModel = true }
    val c = Oc.c
    val providers by Graph.catalog.providers.collectAsState()
    val prefs = Graph.prefs
    val name = providers.firstOrNull { it.id == prefs.providerId }?.models?.get(prefs.modelId)?.name?.takeIf { it.isNotBlank() } ?: prefs.modelId.ifBlank { "Model" }
    // in a chat, as in ChatGPT: the chat's name on top and the model under it, one tap still picks the model
    if (title != null) return Row(
        Modifier.padding(start = 6.dp).height(48.dp).widthIn(max = 230.dp).clip(CircleShape).background(c.surfaceHigh.copy(alpha = 0.7f))
            .border(1.dp, c.border, CircleShape).tap(scale = 0.97f) { state.showModel = true }.padding(start = 18.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f, fill = false)) {
            Txt(title, size = 15.sp, weight = androidx.compose.ui.text.font.FontWeight.SemiBold, maxLines = 1, raw = true, lineHeight = 18.sp)
            Txt(if (prefs.megaEnabled && prefs.megaArmed) "Mega search" else name, size = 12.sp, color = c.textDim, maxLines = 1, lineHeight = 15.sp)
        }
        Spacer(Modifier.width(6.dp)); Ico(Ic.ChevronDown, tint = c.textDim, size = 14.dp)
    }
    Row(
        Modifier.padding(start = 6.dp).height(40.dp).widthIn(max = 220.dp).clip(CircleShape).background(c.surfaceHigh).tap(scale = 0.97f) { state.showModel = true }.padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Txt(if (prefs.megaEnabled && prefs.megaArmed) "Mega search" else name, size = 15.sp, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
        if (prefs.variant.isNotBlank() && !(prefs.megaEnabled && prefs.megaArmed)) { Spacer(Modifier.width(5.dp)); Txt(app.ocmobile.data.Levels.title(prefs.variant), size = 15.sp, color = c.textDim, maxLines = 1) }
        Spacer(Modifier.width(4.dp)); Ico(Ic.ChevronDown, tint = c.textDim, size = 14.dp)
    }
}

/** Colors "/name" of known skills and commands; the text length doesn't change. */
class SkillHighlight(private val names: Set<String>, private val color: androidx.compose.ui.graphics.Color) : androidx.compose.ui.text.input.VisualTransformation {
    override fun filter(text: androidx.compose.ui.text.AnnotatedString): androidx.compose.ui.text.input.TransformedText {
        if (names.isEmpty() || '/' !in text) return androidx.compose.ui.text.input.TransformedText(text, androidx.compose.ui.text.input.OffsetMapping.Identity)
        val b = androidx.compose.ui.text.AnnotatedString.Builder(text)
        SLASH_TOKEN.findAll(text.text).forEach { m ->
            if (m.groupValues[2] in names) {
                val s = m.range.first + m.groupValues[1].length
                b.addStyle(androidx.compose.ui.text.SpanStyle(color = color, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium), s, m.range.last + 1)
            }
        }
        return androidx.compose.ui.text.input.TransformedText(b.toAnnotatedString(), androidx.compose.ui.text.input.OffsetMapping.Identity)
    }
}

/** "/name" at the start of the text or after a space. */
val SLASH_TOKEN = Regex("""(^|\s)/([\w.:-]+)""")

/** The sub-agents row's value: off, automatic, or how many of your helpers are on. */
internal fun teamLabel(): String = when (Graph.prefs.teamMode) {
    "manual" -> app.ocmobile.data.Team.members.count { it.on }.let { if (it == 1) "1 helper" else "$it helpers" }
    "auto" -> "Automatic"
    else -> "Off"
}

/**
 * The mic: a tap starts dictation as before; with "Hold the mic" on (Settings → Layout) holding it records
 * and letting go puts the words into the field.
 */
@Composable
private fun HoldMic(start: () -> Unit, finish: () -> Unit, size: Dp, bg: androidx.compose.ui.graphics.Color?, tint: androidx.compose.ui.graphics.Color) {
    val haptic = rememberHaptic()
    val hold = Graph.prefs.micHold
    Box(
        Modifier.minimumInteractiveComponentSize().size(size).clip(CircleShape).then(if (bg != null) Modifier.background(bg) else Modifier)
            .pointerInput(hold) {
                detectTapGestures(
                    onTap = { start() },
                    onLongPress = if (hold) { _ -> haptic(); HoldRelease.arm(finish); start() } else null,
                )
            },
        contentAlignment = Alignment.Center,
    ) { Ico(Ic.Mic, tint = tint, size = 24.dp, contentDescription = if (hold) "Dictate, or hold to talk" else "Dictate") }
}

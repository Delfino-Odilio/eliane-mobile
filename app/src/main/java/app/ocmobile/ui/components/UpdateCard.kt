package app.ocmobile.ui.components

import app.ocmobile.ui.theme.Mo

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.Graph
import app.ocmobile.R
import app.ocmobile.ui.theme.MarkFamily
import app.ocmobile.ui.theme.Oc
import app.ocmobile.ui.theme.rememberMotionEnabled
import kotlinx.coroutines.launch

/** The thin cream frame of the promo's pieces. */
private val Cream = Color(0xFFEDE6D3)

/**
 * After an update, like the promo film: a small card in the middle with the painted sky and two butterflies,
 * Eliane, the version and "by almost". "Got it" goes on; when the version brings the new design to someone who
 * had the old one, the card offers to try it, and the sky opens over the whole screen while the design changes
 * under it. Then what's new, and "Nice".
 */
@Composable
fun UpdateCard(version: String, lines: List<String>, offerDesign: Boolean, onDone: () -> Unit) {
    val c = Oc.c
    val scope = rememberCoroutineScope()
    var step by remember { mutableIntStateOf(0) }       // 0 hello, 1 try the design, 2 what's new
    var cardShown by remember { mutableStateOf(true) }
    val reveal = remember { Animatable(0f) }            // the sky growing over the screen
    val veil = remember { Animatable(0f) }              // and fading away to show the new design
    var origin by remember { mutableStateOf(Offset.Zero) }
    val motion = rememberMotionEnabled()
    val enter = remember { Animatable(if (motion) 0f else 1f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, tween(Mo.SCREEN, easing = Mo.Out)) }

    fun tryNew() = scope.launch {
        cardShown = false
        if (motion) { veil.snapTo(1f); reveal.animateTo(1f, tween(420, easing = FastOutSlowInEasing)) }
        Graph.prefs.edition = "cloud"; Graph.prefs.cloudStyle = "new"
        step = 2
        if (motion) { kotlinx.coroutines.delay(90); cardShown = true; veil.animateTo(0f, tween(Mo.SCREEN, easing = Mo.Out)) } else cardShown = true
        reveal.snapTo(0f)
    }

    BoxWithConstraints(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f * enter.value * (if (cardShown) 1f else 1f - veil.value)))
            .clickable(remember { MutableInteractionSource() }, null) {},
        contentAlignment = Alignment.Center,
    ) {
        val maxR = kotlin.math.hypot(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
        if (cardShown) Column(
            Modifier.padding(horizontal = 28.dp).widthIn(max = 340.dp).fillMaxWidth()
                .graphicsLayer { alpha = enter.value; translationY = (1f - enter.value) * 18.dp.toPx(); scaleX = 0.96f + 0.04f * enter.value; scaleY = scaleX }
                .clip(RoundedCornerShape(26.dp)).background(c.surface).border(1.5.dp, Cream, RoundedCornerShape(26.dp)),
        ) {
            SkyPicture(version, Modifier.padding(8.dp).onGloballyPositioned { origin = it.boundsInRoot().center })
            AnimatedContent(step, label = "updateStep", transitionSpec = {
                (fadeIn(tween(Mo.SMALL, easing = Mo.Out)) + slideInVertically(tween(Mo.SMALL, easing = Mo.Out)) { it / 8 }) togetherWith fadeOut(tween(Mo.TAP, easing = Mo.Out))
            }) { s ->
                Column(Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 10.dp, bottom = 20.dp)) {
                    when (s) {
                        0 -> {
                            Txt(if (offerDesign) "Eliane has a new look" else "Eliane is updated", size = 21.sp, weight = FontWeight.SemiBold, lineHeight = 27.sp)
                            Spacer(Modifier.height(6.dp))
                            Txt(if (offerDesign) "Calm paper colors, bigger menus, smoother chat. Made in the almost style." else "Here is what changed in this version.", size = 15.sp, color = c.textDim, lineHeight = 21.sp)
                            Spacer(Modifier.height(18.dp))
                            Pill("Got it", { step = if (offerDesign) 1 else 2 }, Modifier.fillMaxWidth())
                        }
                        1 -> {
                            Txt("Try the new design?", size = 21.sp, weight = FontWeight.SemiBold, lineHeight = 27.sp)
                            Spacer(Modifier.height(6.dp))
                            Txt("You can go back any time in Settings, Interface.", size = 15.sp, color = c.textDim, lineHeight = 21.sp)
                            Spacer(Modifier.height(18.dp))
                            Pill("Try it", { tryNew() }, Modifier.fillMaxWidth())
                            Spacer(Modifier.height(8.dp))
                            Pill("Keep the old one", { step = 2 }, Modifier.fillMaxWidth(), filled = false)
                        }
                        else -> {
                            Txt("What's new", size = 21.sp, weight = FontWeight.SemiBold)
                            Spacer(Modifier.height(10.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                lines.forEach { l ->
                                    Row {
                                        Box(Modifier.padding(top = 8.dp).size(5.dp).clip(CircleShape).background(c.textDim))
                                        Spacer(Modifier.width(12.dp))
                                        Txt(l, size = 15.sp, lineHeight = 21.sp)
                                    }
                                }
                            }
                            Spacer(Modifier.height(18.dp))
                            Pill("Nice", onDone, Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }
        // the sky opens from the card over the whole screen, the design changes under it, then it fades
        if (veil.value > 0f) Image(
            painterResource(R.drawable.update_sky), null, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = veil.value }.clip(CircleReveal(origin, reveal.value * maxR + 1f)),
        )
    }
}

private class CircleReveal(val center: Offset, val r: Float) : Shape {
    override fun createOutline(size: androidx.compose.ui.geometry.Size, layoutDirection: androidx.compose.ui.unit.LayoutDirection, density: androidx.compose.ui.unit.Density) =
        androidx.compose.ui.graphics.Outline.Generic(Path().apply { addOval(androidx.compose.ui.geometry.Rect(center, r)) })
}

/** The painted sky with its butterflies flapping, Eliane in the almost mark, the version and "by almost". */
@Composable
private fun SkyPicture(version: String, modifier: Modifier = Modifier) {
    val motion = rememberMotionEnabled()
    val t = rememberInfiniteTransition(label = "bf")
    val flap by if (motion) t.animateFloat(0f, 1f, infiniteRepeatable(tween(420, easing = LinearEasing), RepeatMode.Reverse), label = "flap") else remember { mutableStateOf(0f) }
    val drift by if (motion) t.animateFloat(0f, 1f, infiniteRepeatable(tween(2600, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "drift") else remember { mutableStateOf(0.5f) }
    Box(modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(20.dp))) {
        Image(painterResource(R.drawable.update_sky), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Butterfly(R.drawable.update_bf_blue, 64.dp, Modifier.align(Alignment.TopStart).offset(30.dp, 34.dp), flap, drift, 0.3f)
        Butterfly(R.drawable.update_bf_orange, 110.dp, Modifier.align(Alignment.CenterEnd).offset((-22).dp, 26.dp), flap, drift, 0f)
        Column(Modifier.align(Alignment.BottomStart).padding(start = 18.dp, bottom = 16.dp)) {
            Txt("Eliane", size = 34.sp, color = Color.White, family = MarkFamily, weight = FontWeight.Bold, raw = true)
            Txt("v$version", size = 13.sp, color = Color.White.copy(alpha = 0.92f), raw = true)
            Txt("by almost", size = 13.sp, color = Color.White.copy(alpha = 0.78f), raw = true)
        }
    }
}

@Composable
private fun Butterfly(res: Int, width: Dp, modifier: Modifier, flap: Float, drift: Float, phase: Float) {
    val f = ((flap + phase) % 1f)
    Image(
        painterResource(res), null,
        modifier.width(width).graphicsLayer {
            scaleX = 1f - 0.42f * f; translationY = (drift - 0.5f) * 10.dp.toPx(); rotationZ = (drift - 0.5f) * 8f
        },
        contentScale = ContentScale.FillWidth,
    )
}

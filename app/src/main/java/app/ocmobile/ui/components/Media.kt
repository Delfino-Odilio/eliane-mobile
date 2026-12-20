package app.ocmobile.ui.components

import app.ocmobile.ui.theme.Oc
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Base64
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import app.ocmobile.Graph
import app.ocmobile.ui.theme.Ic
import coil3.compose.AsyncImage
import java.io.File

/** What to give Coil: guest Linux files live inside the rootfs on the host. */
fun imageModel(url: String): Any =
    if (url.startsWith("file://")) Graph.paths.host(Uri.parse(url).path ?: "") else url

fun imageBytes(url: String): ByteArray? = runCatching {
    when {
        url.startsWith("data:") -> Base64.decode(url.substringAfter("base64,"), Base64.DEFAULT)
        url.startsWith("file://") -> Graph.paths.host(Uri.parse(url).path ?: "").readBytes()
        url.startsWith("content://") -> Graph.app.contentResolver.openInputStream(Uri.parse(url))?.use { it.readBytes() }
        else -> null
    }
}.getOrNull()

@Composable
fun ImageThumb(url: String, size: androidx.compose.ui.unit.Dp, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = Oc.round(16.dp)
    AsyncImage(
        model = imageModel(url), contentDescription = null, contentScale = ContentScale.Crop,
        modifier = modifier.size(size).clip(shape).background(Oc.c.surfaceHigh).border(1.dp, Oc.c.border.copy(alpha = 0.6f), shape).tap(scale = 0.97f, onClick = onClick),
    )
}

/**
 * A picture in the chat at its own shape, not cut to a square: as wide as [max] allows, never taller than
 * [maxHeight], a hairline round it so a white picture doesn't melt into the page. Square while it loads.
 */
@Composable
fun ChatImage(url: String, onClick: () -> Unit, modifier: Modifier = Modifier, max: Dp = 240.dp, maxHeight: Dp = 280.dp) {
    val c = Oc.c
    var ratio by remember(url) { mutableStateOf<Float?>(null) }
    val r = ratio
    val (w, h) = when {
        r == null -> max * 0.6f to max * 0.6f
        r >= max / maxHeight -> max to (max / r).coerceAtLeast(72.dp)
        else -> (maxHeight * r).coerceAtLeast(72.dp) to maxHeight
    }
    val shape = Oc.round(18.dp)
    AsyncImage(
        model = imageModel(url), contentDescription = null, contentScale = ContentScale.Crop,
        onSuccess = { st -> st.painter.intrinsicSize.let { if (it.width > 0 && it.height > 0) ratio = it.width / it.height } },
        modifier = modifier.size(w, h).clip(shape).background(c.surfaceHigh).border(1.dp, c.border.copy(alpha = 0.6f), shape).tap(scale = 0.97f, onClick = onClick),
    )
}

/**
 * Pull a full-screen picture down (or up) to close it, like in a gallery: it follows the finger, what is behind
 * shows through, and let go far or fast enough it flies off; otherwise it springs back. Only while [enabled]
 * (not zoomed in: then a drag moves the picture). [dy] is where it is now, for the picture and the backdrop.
 */
fun Modifier.pullToClose(dy: Animatable<Float, AnimationVector1D>, enabled: () -> Boolean, onClose: () -> Unit): Modifier = pointerInput(Unit) {
    coroutineScope {
        val v = VelocityTracker()
        detectVerticalDragGestures(
            onDragStart = { v.resetTracking() },
            onVerticalDrag = { ch, d ->
                if (enabled()) {
                    ch.consume()
                    v.addPosition(ch.uptimeMillis, ch.position)
                    launch { dy.snapTo(dy.value + d) }
                }
            },
            onDragEnd = {
                val vy = v.calculateVelocity().y
                launch {
                    val far = abs(dy.value) > size.height * 0.16f
                    val fast = abs(vy) > 1400f && sign(vy) == sign(dy.value)
                    if (dy.value != 0f && (far || fast)) {
                        dy.animateTo(sign(dy.value) * size.height, tween(140, easing = app.ocmobile.ui.theme.Mo.Out), initialVelocity = vy)
                        onClose()
                    } else dy.animateTo(0f, spring(stiffness = Spring.StiffnessMedium))
                }
            },
            onDragCancel = { launch { dy.animateTo(0f, spring(stiffness = Spring.StiffnessMedium)) } },
        )
    }
}

/** How far a pull has gone, 0..1, for fading the backdrop. */
fun pullProgress(dy: Float, height: Float) = if (height <= 0f) 0f else (abs(dy) / (height * 0.5f)).coerceIn(0f, 1f)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ImageViewer(urls: List<String>, start: Int, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val pager = rememberPagerState(initialPage = start.coerceIn(0, (urls.size - 1).coerceAtLeast(0))) { urls.size }
    var chrome by remember { mutableStateOf(true) }
    val dy = remember { Animatable(0f) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black.copy(alpha = 1f - 0.9f * pullProgress(dy.value, size.height))) }) {
            HorizontalPager(pager, Modifier.fillMaxSize()) { page ->
                var scale by remember { mutableFloatStateOf(1f) }
                var offset by remember { mutableStateOf(Offset.Zero) }
                val tState = rememberTransformableState { zoom, pan, _ ->
                    scale = (scale * zoom).coerceIn(1f, 6f)
                    offset = if (scale == 1f) Offset.Zero else offset + pan
                }
                Box(
                    Modifier.fillMaxSize()
                        .pullToClose(dy, enabled = { scale == 1f }, onClose = onDismiss)
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onTap = { chrome = !chrome },
                                onDoubleTap = { if (scale > 1f) { scale = 1f; offset = Offset.Zero } else scale = 2.5f },
                            )
                        }
                        .transformable(tState, canPan = { scale > 1f })
                        .graphicsLayer {
                            val k = scale * (1f - 0.08f * pullProgress(dy.value, size.height))
                            scaleX = k; scaleY = k; translationX = offset.x; translationY = offset.y + dy.value
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    AsyncImage(imageModel(urls[page]), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                }
            }
            if (chrome) Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - pullProgress(dy.value, size.height) * 2f }) {
                Row(Modifier.fillMaxSize().statusBarsPadding().padding(8.dp), verticalAlignment = Alignment.Top) {
                    IconBtn(Ic.Close, onDismiss, tint = Color.White, bg = Color(0x66000000))
                    Box(Modifier.weight(1f))
                    IconBtn(Ic.External, { shareImage(ctx, urls[pager.currentPage]) }, tint = Color.White, bg = Color(0x66000000))
                    Box(Modifier.padding(start = 8.dp))
                    if (Build.VERSION.SDK_INT >= 29) IconBtn(Ic.Download, { saveImage(ctx, urls[pager.currentPage]) }, tint = Color.White, bg = Color(0x66000000))
                }
                if (urls.size > 1) {
                    Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 36.dp)) {
                        Txt("${pager.currentPage + 1} / ${urls.size}", color = Color.White, size = 14.sp)
                    }
                }
            }
        }
    }
}

private fun mimeOf(url: String) = when {
    url.startsWith("data:") -> url.substringAfter("data:").substringBefore(';')
    url.startsWith("content://") -> Graph.app.contentResolver.getType(Uri.parse(url)) ?: "image/png"
    else -> "image/png"
}

private fun saveImage(ctx: Context, url: String) {
    val bytes = imageBytes(url) ?: return
    val mime = mimeOf(url)
    val ext = mime.substringAfter('/').replace("jpeg", "jpg")
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, "opencode-${System.currentTimeMillis()}.$ext")
        put(MediaStore.Images.Media.MIME_TYPE, mime)
        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/OpenCode")
    }
    val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
    if (uri != null) {
        ctx.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
        Toast.makeText(ctx, app.ocmobile.data.I18n.t("Saved to Pictures/OpenCode"), Toast.LENGTH_SHORT).show()
    }
}

private fun shareImage(ctx: Context, url: String) {
    val bytes = imageBytes(url) ?: return
    val ext = mimeOf(url).substringAfter('/').replace("jpeg", "jpg")
    val f = File(ctx.cacheDir, "camera").apply { mkdirs() }.let { File(it, "share-${System.currentTimeMillis()}.$ext") }
    f.writeBytes(bytes)
    val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
    ctx.startActivity(
        Intent.createChooser(
            Intent(Intent.ACTION_SEND).setType(mimeOf(url)).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
            null,
        )
    )
}

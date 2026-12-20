package app.ocmobile.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import app.ocmobile.data.Attachment
import app.ocmobile.ui.theme.Ic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Before a photo is sent: draw on it with a pencil to show what you mean, or crop it. Opens from the pencil
 * on the photo above the input; Done puts the edited copy in its place, the original stays untouched.
 */
@Composable
fun PhotoEditor(a: Attachment, onDone: (Attachment) -> Unit, onCancel: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var bmp by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(a) { bmp = withContext(Dispatchers.IO) { runCatching { load(ctx, a) }.getOrNull() } }
    // strokes and the crop live in the photo's own pixels, so they don't depend on how big it shows
    val strokes = remember { mutableStateListOf<Line>() }
    var crop by remember { mutableStateOf<Rect?>(null) }
    var mode by remember { mutableStateOf("draw") }
    var color by remember { mutableStateOf(INKS[0]) }
    var saving by remember { mutableStateOf(false) }

    Dialog(onCancel, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().background(Color.Black).statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                TextBtn("Cancel") { onCancel() }
                Spacer(Modifier.weight(1f))
                IconBtn(Ic.Undo, {
                    if (mode == "draw" && strokes.isNotEmpty()) strokes.removeAt(strokes.lastIndex) else if (mode == "crop") crop = null
                }, tint = Color.White)
                Spacer(Modifier.weight(1f))
                TextBtn(if (saving) "Saving…" else "Done", bold = true) {
                    val b = bmp ?: return@TextBtn
                    if (saving) return@TextBtn
                    saving = true
                    scope.launch {
                        val out = withContext(Dispatchers.IO) { runCatching { save(ctx, a, b, strokes.toList(), crop) }.getOrNull() }
                        saving = false
                        if (out != null) onDone(out) else onCancel()
                    }
                }
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                val b = bmp
                if (b == null) Spinner(28.dp, Color.White)
                else {
                    val img = remember(b) { b.asImageBitmap() }
                    val boxW = constraints.maxWidth.toFloat()
                    val boxH = constraints.maxHeight.toFloat()
                    val s = minOf(boxW / b.width, boxH / b.height)
                    val ox = (boxW - b.width * s) / 2
                    val oy = (boxH - b.height * s) / 2
                    Surface(img, s, ox, oy, strokes, crop, mode, color, onCrop = { crop = it }, onLine = { strokes.add(it) })
                }
            }
            // tools: pencil with its colours, or the crop
            Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Tool(Ic.Edit, mode == "draw") { mode = "draw" }
                Spacer(Modifier.size(10.dp))
                Tool(Ic.Crop, mode == "crop") { mode = "crop"; if (crop == null) bmp?.let { crop = Rect(0f, 0f, it.width.toFloat(), it.height.toFloat()) } }
                Spacer(Modifier.weight(1f))
                if (mode == "draw") Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    INKS.forEach { k ->
                        Box(
                            Modifier.size(28.dp).clip(CircleShape).background(k)
                                .border(if (k == color) 3.dp else 1.dp, if (k == color) Color.White else Color.White.copy(alpha = .4f), CircleShape)
                                .clickable { color = k },
                        )
                    }
                } else Txt("Drag the corners", size = 14.sp, color = Color.White.copy(alpha = .7f))
            }
        }
    }
}

private val INKS = listOf(Color(0xFFFF3B30), Color(0xFFFFFFFF), Color(0xFF141413), Color(0xFF4A7DFB), Color(0xFFFFCC00))

class Line(val color: Color, val width: Float, val points: List<Offset>)

@Composable
private fun Surface(
    img: ImageBitmap, s: Float, ox: Float, oy: Float, strokes: List<Line>, crop: Rect?, mode: String, color: Color,
    onCrop: (Rect) -> Unit, onLine: (Line) -> Unit,
) {
    var live by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var grab by remember { mutableStateOf(-1) }
    // 4 dp on screen whatever the photo's size
    val pen = with(androidx.compose.ui.platform.LocalDensity.current) { 4.dp.toPx() } / s
    fun toImg(p: Offset) = Offset((p.x - ox) / s, (p.y - oy) / s)
    // the gesture reads the newest frame: keyed on it, every move restarted the gesture, so a handle went 1 cm and let go
    val frame by androidx.compose.runtime.rememberUpdatedState(crop)
    Canvas(
        Modifier.fillMaxSize().pointerInput(mode, s) {
            detectDragGestures(
                onDragStart = { p ->
                    if (mode == "draw") live = listOf(toImg(p))
                    else frame?.let { r ->
                        // a corner under the finger, else a side (its line), else the middle moves the whole frame
                        val q = toImg(p)
                        val corners = listOf(r.topLeft, r.topRight, r.bottomLeft, r.bottomRight)
                        val reach = 48.dp.toPx() / s
                        val near = corners.indexOfFirst { (it - q).getDistance() < reach }
                        val side = reach * 0.7f
                        val inY = q.y in r.top - side..r.bottom + side
                        val inX = q.x in r.left - side..r.right + side
                        grab = when {
                            near >= 0 -> near
                            inY && kotlin.math.abs(q.x - r.left) < side -> 5
                            inX && kotlin.math.abs(q.y - r.top) < side -> 6
                            inY && kotlin.math.abs(q.x - r.right) < side -> 7
                            inX && kotlin.math.abs(q.y - r.bottom) < side -> 8
                            r.contains(q) -> 4
                            else -> -1
                        }
                    }
                },
                onDrag = { ch, d ->
                    ch.consume()
                    if (mode == "draw") live = live + toImg(ch.position)
                    else frame?.let { r ->
                        val dx = d.x / s
                        val dy = d.y / s
                        val w = img.width.toFloat()
                        val h = img.height.toFloat()
                        val min = 60f / s
                        val n = when (grab) {
                            0 -> Rect((r.left + dx).coerceIn(0f, r.right - min), (r.top + dy).coerceIn(0f, r.bottom - min), r.right, r.bottom)
                            1 -> Rect(r.left, (r.top + dy).coerceIn(0f, r.bottom - min), (r.right + dx).coerceIn(r.left + min, w), r.bottom)
                            2 -> Rect((r.left + dx).coerceIn(0f, r.right - min), r.top, r.right, (r.bottom + dy).coerceIn(r.top + min, h))
                            3 -> Rect(r.left, r.top, (r.right + dx).coerceIn(r.left + min, w), (r.bottom + dy).coerceIn(r.top + min, h))
                            4 -> {
                                val mx = dx.coerceIn(-r.left, w - r.right)
                                val my = dy.coerceIn(-r.top, h - r.bottom)
                                r.translate(mx, my)
                            }
                            5 -> Rect((r.left + dx).coerceIn(0f, r.right - min), r.top, r.right, r.bottom)
                            6 -> Rect(r.left, (r.top + dy).coerceIn(0f, r.bottom - min), r.right, r.bottom)
                            7 -> Rect(r.left, r.top, (r.right + dx).coerceIn(r.left + min, w), r.bottom)
                            8 -> Rect(r.left, r.top, r.right, (r.bottom + dy).coerceIn(r.top + min, h))
                            else -> r
                        }
                        onCrop(n)
                    }
                },
                onDragEnd = { if (mode == "draw" && live.size > 1) onLine(Line(color, pen, live)); live = emptyList(); grab = -1 },
                onDragCancel = { live = emptyList(); grab = -1 },
            )
        },
    ) {
        drawImage(img, dstOffset = IntOffset(ox.toInt(), oy.toInt()), dstSize = IntSize((img.width * s).toInt(), (img.height * s).toInt()))
        fun line(l: List<Offset>, c: Color, w: Float) {
            if (l.size < 2) return
            val p = Path().apply { moveTo(ox + l[0].x * s, oy + l[0].y * s); l.drop(1).forEach { lineTo(ox + it.x * s, oy + it.y * s) } }
            drawPath(p, c, style = Stroke(w * s, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        strokes.forEach { line(it.points, it.color, it.width) }
        line(live, color, pen)
        if (crop != null && mode == "crop") {
            val r = Rect(ox + crop.left * s, oy + crop.top * s, ox + crop.right * s, oy + crop.bottom * s)
            val dim = Color.Black.copy(alpha = .55f)
            val full = Rect(ox, oy, ox + img.width * s, oy + img.height * s)
            drawRect(dim, full.topLeft, Size(full.width, r.top - full.top))
            drawRect(dim, Offset(full.left, r.bottom), Size(full.width, full.bottom - r.bottom))
            drawRect(dim, Offset(full.left, r.top), Size(r.left - full.left, r.height))
            drawRect(dim, Offset(r.right, r.top), Size(full.right - r.right, r.height))
            drawRect(Color.White, r.topLeft, r.size, style = Stroke(1.5.dp.toPx()))
            val k = 22.dp.toPx()
            val t = 4.dp.toPx()
            listOf(r.topLeft to Offset(1f, 1f), r.topRight to Offset(-1f, 1f), r.bottomLeft to Offset(1f, -1f), r.bottomRight to Offset(-1f, -1f)).forEach { (c, d) ->
                drawLine(Color.White, c, c + Offset(k * d.x, 0f), t, StrokeCap.Round)
                drawLine(Color.White, c, c + Offset(0f, k * d.y), t, StrokeCap.Round)
            }
        }
    }
}

@Composable
private fun TextBtn(label: String, bold: Boolean = false, onClick: () -> Unit) {
    Box(Modifier.clip(CircleShape).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp)) {
        Txt(label, size = 17.sp, color = Color.White, weight = if (bold) FontWeight.SemiBold else null)
    }
}

@Composable
private fun Tool(icon: androidx.compose.ui.graphics.vector.ImageVector, on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(46.dp).clip(CircleShape).background(if (on) Color.White else Color.White.copy(alpha = .12f)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Ico(icon, tint = if (on) Color.Black else Color.White, size = 22.dp) }
}

/** The photo upright (camera rotation applied) and no bigger than what gets sent anyway. */
private fun load(ctx: Context, a: Attachment): Bitmap {
    val max = 2048
    val b = if (Build.VERSION.SDK_INT >= 28) {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, a.uri)) { d, info, _ ->
            val e = maxOf(info.size.width, info.size.height)
            if (e > max) d.setTargetSize(info.size.width * max / e, info.size.height * max / e)
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    } else ctx.contentResolver.openInputStream(a.uri)!!.use { BitmapFactory.decodeStream(it) }
    return b.copy(Bitmap.Config.ARGB_8888, false)
}

private fun save(ctx: Context, a: Attachment, b: Bitmap, strokes: List<Line>, crop: Rect?): Attachment {
    val r = crop ?: Rect(0f, 0f, b.width.toFloat(), b.height.toFloat())
    val out = Bitmap.createBitmap(r.width.toInt().coerceAtLeast(1), r.height.toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    val cv = android.graphics.Canvas(out)
    cv.translate(-r.left, -r.top)
    cv.drawBitmap(b, 0f, 0f, null)
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE; strokeCap = android.graphics.Paint.Cap.ROUND; strokeJoin = android.graphics.Paint.Join.ROUND
    }
    strokes.forEach { l ->
        paint.color = android.graphics.Color.argb((l.color.alpha * 255).toInt(), (l.color.red * 255).toInt(), (l.color.green * 255).toInt(), (l.color.blue * 255).toInt())
        paint.strokeWidth = l.width
        val p = android.graphics.Path()
        l.points.forEachIndexed { i, o -> if (i == 0) p.moveTo(o.x, o.y) else p.lineTo(o.x, o.y) }
        cv.drawPath(p, paint)
    }
    val f = File(ctx.cacheDir, "camera").apply { mkdirs() }.let { File(it, "edit-${System.currentTimeMillis()}.jpg") }
    f.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 92, it) }
    val name = a.name.substringBeforeLast('.').ifBlank { "photo" } + "-edited.jpg"
    return Attachment(FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f), "image/jpeg", name)
}

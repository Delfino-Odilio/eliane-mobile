package app.ocmobile.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import java.io.File
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Memory as a graph, like Obsidian's: you in the middle, and each shelf with its own district around you,
 * a thin circle with the shelf in the middle and its facts inside. Districts are packed so they never overlap;
 * facts that share a rare word (or a [[link]]) are joined across districts, shown when one of them is lit.
 * A small force simulation keeps facts inside their district and apart from each other, and moves things
 * when you drag a node (a dragged shelf takes its district along). A fact saved since the last look rings once.
 * The same file is used by Eliane on the phone and on the computer.
 */

class MemNode(val id: String, val label: String, val kind: Int, val file: File?) {
    var x = 0f; var y = 0f; var vx = 0f; var vy = 0f
    /** A fact: its shelf's index. A shelf: where its district sits and how big it is. */
    var shelf = -1
    var ax = 0f; var ay = 0f; var room = 0f
    var held = false
    /** When it first showed up as new (ms), 0 for an old one. */
    var born = 0L
    val r get() = when (kind) { 0 -> 15f; 1 -> 9f; else -> 4.5f }
}

class MemGraph(val nodes: List<MemNode>, val links: List<Pair<Int, Int>>) {
    private val near = Array(nodes.size) { mutableListOf<Int>() }.also { a -> links.forEach { (i, j) -> a[i] += j; a[j] += i } }
    fun neighbours(i: Int): List<Int> = near[i]

    /** One step of the layout; returns how much it moved, so the loop can rest once it's still. */
    /** 1 = moving freely, 0 = frozen. A drag or a new fact warms it up again. */
    var heat = 1f

    fun step(): Float {
        val n = nodes.size
        // facts push apart only inside their own district; districts keep each other off
        for (i in 0 until n) {
            val a = nodes[i]
            if (a.kind == 0) continue
            for (j in i + 1 until n) {
                val b = nodes[j]
                if (b.kind == 0) continue
                if (a.kind == 2 && b.kind == 2 && a.shelf != b.shelf) continue
                if (a.kind != b.kind && (if (a.kind == 1) b.shelf != i else a.shelf != j)) continue
                var dx = a.x - b.x; var dy = a.y - b.y
                var d2 = dx * dx + dy * dy
                if (d2 < 0.01f) { dx = (i - j).toFloat(); dy = 1f; d2 = dx * dx + 1f }
                val d = sqrt(d2)
                if (a.kind == 1 && b.kind == 1) {
                    // two districts overlap: push the shelves (their facts follow) apart
                    val over = a.room + b.room + 18f - d
                    if (over > 0f) { val f = over * 0.08f; a.vx += dx / d * f; a.vy += dy / d * f; b.vx -= dx / d * f; b.vy -= dy / d * f }
                    continue
                }
                if (d2 > 3600f) continue
                val f = 260f / d2
                a.vx += dx / d * f; a.vy += dy / d * f; b.vx -= dx / d * f; b.vy -= dy / d * f
            }
        }
        var moved = 0f
        for (a in nodes) {
            if (a.kind == 0) { a.x *= 0.9f; a.y *= 0.9f; a.vx = 0f; a.vy = 0f; continue }
            if (a.kind == 1) {
                // a shelf stays at its district's place; dragged, the place goes with it
                if (a.held) { a.ax = a.x; a.ay = a.y } else { a.vx += (a.ax - a.x) * 0.05f; a.vy += (a.ay - a.y) * 0.05f }
            } else {
                // a fact is held inside its district: a light pull to the shelf, a firm one past the edge
                val s = nodes[a.shelf]
                val dx = s.x - a.x; val dy = s.y - a.y
                val d = sqrt(dx * dx + dy * dy).coerceAtLeast(0.1f)
                val edge = s.room - 6f
                val f = 0.004f * d + (if (d > edge) (d - edge) * 0.12f else 0f)
                a.vx += dx / d * f; a.vy += dy / d * f
                // keep clear of the shelf's own dot and name
                if (d < 24f) { a.vx -= dx / d * (24f - d) * 0.1f; a.vy -= dy / d * (24f - d) * 0.1f }
            }
            if (a.held) { a.vx = 0f; a.vy = 0f; continue }
            a.vx *= 0.8f; a.vy *= 0.8f
            // the layout cools down: moves shrink every step until everything stands still, so it
            // settles instead of trembling forever (the trembling looked like flicker)
            a.x += a.vx * heat; a.y += a.vy * heat
            moved += (abs(a.vx) + abs(a.vy)) * heat
        }
        // a shelf moved by a drag (or pushed by a neighbour) carries its facts along
        for (a in nodes) if (a.kind == 2) { val s = nodes[a.shelf]; if (s.held) { a.x += s.vx; a.y += s.vy } }
        return moved
    }

    companion object {
        private val stop = setOf(
            "about", "after", "again", "always", "because", "before", "being", "could", "every", "never", "other", "should",
            "their", "there", "these", "thing", "things", "think", "which", "while", "would", "where", "with", "without",
            "который", "которые", "потому", "только", "сейчас", "всегда", "никогда", "можно", "нужно", "через", "после", "перед",
            "очень", "когда", "чтобы", "тоже", "также", "этого", "этой", "этот", "будет", "было", "были",
        )
        private fun words(s: String) = Regex("[\\p{L}\\p{N}]{5,}").findAll(s.lowercase()).map { it.value }.filter { it !in stop }.toSet()

        /** Reads the memory folder; nodes keep their places from [old], ids not in [seen] come in as new. */
        fun read(dir: File, old: MemGraph?, seen: MutableSet<String>, firstLook: Boolean): MemGraph {
            val nodes = ArrayList<MemNode>()
            val links = ArrayList<Pair<Int, Int>>()
            nodes += MemNode("you", "You", 0, File(dir, "MEMORY.md"))
            val shelves = dir.listFiles { f -> f.isFile && f.extension == "md" && f.name != "MEMORY.md" }?.sortedBy { it.name }.orEmpty()
            val factWords = ArrayList<Pair<Int, Set<String>>>()
            val shelfIndex = HashMap<String, Int>()
            shelves.forEach { f ->
                val si = nodes.size
                shelfIndex[f.nameWithoutExtension.lowercase()] = si
                nodes += MemNode("shelf:${f.name}", f.nameWithoutExtension.replace('-', ' ').replace('_', ' ').replaceFirstChar { it.uppercase() }, 1, f)
                links += 0 to si
                runCatching { f.readLines() }.getOrDefault(emptyList()).map { it.trim() }.filter { it.startsWith("- ") || it.startsWith("* ") }.forEach { line ->
                    val text = line.drop(2).trim()
                    if (text.isEmpty()) return@forEach
                    val fi = nodes.size
                    nodes += MemNode("fact:${f.name}:${text.hashCode()}", text, 2, f).also { it.shelf = si }
                    links += si to fi
                    factWords += fi to words(text)
                }
            }
            // [[links]] to a shelf by name
            factWords.forEach { (fi, _) ->
                Regex("\\[\\[([^\\]]+)]]").findAll(nodes[fi].label).forEach { m -> shelfIndex[m.groupValues[1].lowercase().replace(' ', '-')]?.let { links += fi to it } }
            }
            // facts sharing a rare word: the web between shelves (at most 3 per fact, so it stays readable)
            val count = HashMap<String, Int>()
            factWords.forEach { (_, w) -> w.forEach { count[it] = (count[it] ?: 0) + 1 } }
            val per = HashMap<Int, Int>()
            for (a in factWords.indices) for (b in a + 1 until factWords.size) {
                val (ia, wa) = factWords[a]; val (ib, wb) = factWords[b]
                if (nodes[ia].file == nodes[ib].file) continue
                if ((per[ia] ?: 0) >= 3 || (per[ib] ?: 0) >= 3) continue
                if (wa.any { it in wb && (count[it] ?: 0) in 2..4 }) { links += ia to ib; per[ia] = (per[ia] ?: 0) + 1; per[ib] = (per[ib] ?: 0) + 1 }
            }
            // districts: each shelf gets a circle sized by how many facts it holds, the biggest closest to you,
            // packed outward along a spiral so no two overlap
            val shelfIdx = nodes.indices.filter { nodes[it].kind == 1 }
            val facts = nodes.indices.filter { nodes[it].kind == 2 }.groupBy { nodes[it].shelf }
            shelfIdx.forEach { si -> nodes[si].room = 34f + 13f * sqrt((facts[si]?.size ?: 0).toFloat()) }
            val placed = ArrayList<MemNode>()
            shelfIdx.sortedByDescending { nodes[it].room }.forEach { si ->
                val s = nodes[si]
                var t = 0f
                while (true) {
                    val r = 70f + s.room + 9f * t
                    val x = cos(t * 0.55f) * r; val y = sin(t * 0.55f) * r
                    if (placed.none { hypot(it.ax - x, it.ay - y) < it.room + s.room + 22f }) { s.ax = x; s.ay = y; break }
                    t += 0.25f
                }
                placed += s
            }
            // places: kept from before; new ones in their district, a shelf in its middle, facts spread round it
            val was = old?.nodes?.associateBy { it.id }.orEmpty()
            val now = System.currentTimeMillis()
            nodes.forEachIndexed { i, n ->
                val o = was[n.id]
                if (o != null) { n.x = o.x; n.y = o.y; n.born = o.born; if (n.kind == 1) { n.ax = o.ax; n.ay = o.ay } }
                else if (n.kind == 1) { n.x = n.ax; n.y = n.ay }
                else if (n.kind == 2) {
                    val s = nodes[n.shelf]
                    val list = facts[n.shelf].orEmpty()
                    val k = list.indexOf(i)
                    val a = k * 2.39996f
                    val r = 26f + (s.room - 32f) * sqrt((k + 0.5f) / list.size)
                    n.x = s.ax + cos(a) * r; n.y = s.ay + sin(a) * r
                    if (!firstLook && n.id !in seen) n.born = now
                }
                seen += n.id
            }
            return MemGraph(nodes, links)
        }
    }
}

class GraphColors(val line: Color, val text: Color, val dim: Color, val accent: Color, val node: Color, val bg: Color)

/**
 * The graph view. Drag the empty space to look around, pinch (or the mouse wheel) to zoom, drag a
 * node and its neighbours follow, tap a node to light it up with its links. [rev] re-reads the folder.
 */
@Composable
fun MemoryGraphView(
    dir: File,
    seenFile: File,
    rev: Int,
    colors: GraphColors,
    modifier: Modifier = Modifier,
    onSelect: (MemNode?) -> Unit = {},
    onNew: () -> Unit = {},
) {
    val measurer = rememberTextMeasurer()
    // the layout loop is running: a drag then just moves the node instead of restarting the loop
    val running = remember { booleanArrayOf(false) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var graph by remember { mutableStateOf<MemGraph?>(null) }
    // laid-out names, kept between frames: measuring hundreds of names every frame was what made it lag
    val labels = remember(graph) { HashMap<Long, androidx.compose.ui.text.TextLayoutResult>() }
    var scale by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var selected by remember { mutableIntStateOf(-1) }
    var tick by remember { mutableIntStateOf(0) }
    var wake by remember { mutableIntStateOf(0) }
    // opening the page: the memory unfolds from you outwards, a wave that reaches the far shelves last
    val appear = remember { androidx.compose.animation.core.Animatable(0f) }
    val motion = app.ocmobile.ui.theme.rememberMotionEnabled()
    LaunchedEffect(graph != null) {
        if (graph == null) return@LaunchedEffect
        if (motion) appear.animateTo(1f, androidx.compose.animation.core.tween(720, easing = androidx.compose.animation.core.LinearEasing)) else appear.snapTo(1f)
    }

    LaunchedEffect(rev) {
        val seen = runCatching { seenFile.readLines().toMutableSet() }.getOrDefault(mutableSetOf())
        val first = !seenFile.exists()
        graph = MemGraph.read(dir, graph, seen, first).also { it.heat = if (graph == null) 1f else 0.5f }
        if (graph!!.nodes.any { it.born > 0 && System.currentTimeMillis() - it.born < 1000 }) onNew()
        runCatching { seenFile.parentFile?.mkdirs(); seenFile.writeText(seen.joinToString("\n")) }
        wake++
    }
    // the layout runs while something moves and rests when it's still (no frames, no battery)
    LaunchedEffect(graph, wake) {
        val g = graph ?: return@LaunchedEffect
        g.heat = maxOf(g.heat, if (g.nodes.any { it.held }) 0.5f else 0.35f)
        running[0] = true
        try { while (true) {
            withFrameNanos { }
            g.step()
            val ringing = g.nodes.any { it.born > 0 && System.currentTimeMillis() - it.born < RING_MS }
            val held = g.nodes.any { it.held }
            g.heat = if (held) maxOf(g.heat, 0.5f) else g.heat * 0.965f
            tick++
            if (g.heat < 0.01f && !ringing && !held) break
        } } finally { running[0] = false }
    }

    fun toWorld(p: Offset) = Offset((p.x - size.width / 2f - pan.x) / scale, (p.y - size.height / 2f - pan.y) / scale)
    fun hit(p: Offset): Int {
        val g = graph ?: return -1
        val w = toWorld(p)
        var best = -1; var bd = Float.MAX_VALUE
        g.nodes.forEachIndexed { i, n ->
            val d = hypot(n.x - w.x, n.y - w.y)
            if (d < (n.r + 14f / scale) && d < bd) { best = i; bd = d }
        }
        return best
    }

    Box(
        // clipped: dragged far or zoomed in, the dots must not paint over the bar above
        modifier.fillMaxSize().clipToBounds().onSizeChanged { size = it }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    var grab = -1; var start = Offset.Zero; var moved = false
                    var lastSpan = 0f; var lastCenter = Offset.Zero
                    while (true) {
                        val e = awaitPointerEvent()
                        val g = graph
                        if (e.type == PointerEventType.Scroll) {
                            // mouse wheel: zoom around the pointer
                            val ch = e.changes.first()
                            val f = if (ch.scrollDelta.y > 0) 0.9f else 1.1f
                            val c = ch.position - Offset(size.width / 2f, size.height / 2f)
                            val ns = (scale * f).coerceIn(0.3f, 4f)
                            pan = c - (c - pan) * (ns / scale); scale = ns
                            ch.consume(); continue
                        }
                        val down = e.changes.filter { it.pressed }
                        when {
                            down.size >= 2 -> {
                                val a = down[0].position; val b = down[1].position
                                val span = (a - b).getDistance(); val center = (a + b) / 2f
                                if (lastSpan > 0f) {
                                    val c = center - Offset(size.width / 2f, size.height / 2f)
                                    val ns = (scale * span / lastSpan).coerceIn(0.3f, 4f)
                                    pan = c - (c - pan) * (ns / scale) + (center - lastCenter); scale = ns
                                }
                                lastSpan = span; lastCenter = center; moved = true
                                if (grab >= 0) { g?.nodes?.getOrNull(grab)?.held = false; grab = -1 }
                                down.forEach { it.consume() }
                            }
                            down.size == 1 -> {
                                val ch = down[0]
                                lastSpan = 0f
                                if (ch.previousPressed.not()) {
                                    start = ch.position; moved = false
                                    grab = hit(ch.position)
                                    if (grab >= 0) { g?.nodes?.get(grab)?.held = true; if (!running[0]) wake++ }
                                } else if (ch.positionChanged()) {
                                    val d = ch.position - ch.previousPosition
                                    if ((ch.position - start).getDistance() > 8f) moved = true
                                    if (grab >= 0 && g != null) { val n = g.nodes[grab]; n.x += d.x / scale; n.y += d.y / scale; if (!running[0]) wake++ }
                                    else pan += d
                                    tick++
                                }
                                ch.consume()
                            }
                            else -> {
                                // all fingers up: a short touch without moving is a tap
                                if (e.changes.any { it.previousPressed } && !moved) {
                                    val i = hit(start)
                                    selected = if (i == selected) -1 else i
                                    onSelect(graph?.nodes?.getOrNull(selected))
                                }
                                if (grab >= 0) { g?.nodes?.getOrNull(grab)?.held = false; grab = -1; wake++ }
                                lastSpan = 0f
                            }
                        }
                    }
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            tick // redraw on every layout step
            val g = graph ?: return@Canvas
            val now = System.currentTimeMillis()
            val sel = selected
            val lit = if (sel >= 0) (g.neighbours(sel) + sel).toSet() else emptySet()
            // how far each node has come out: the near ones start first, each eases out over 40% of the wave
            val a0 = appear.value
            val far = g.nodes.maxOfOrNull { hypot(it.x, it.y) }?.coerceAtLeast(1f) ?: 1f
            val ev = FloatArray(g.nodes.size) { i ->
                if (a0 >= 1f) 1f else {
                    val k = ((a0 - hypot(g.nodes[i].x, g.nodes[i].y) / far * 0.6f) / 0.4f).coerceIn(0f, 1f)
                    1f - (1f - k) * (1f - k) * (1f - k)
                }
            }
            // a node slides out from the middle of the way to its place
            fun px(i: Int) = g.nodes[i].x * (0.55f + 0.45f * ev[i])
            fun py(i: Int) = g.nodes[i].y * (0.55f + 0.45f * ev[i])
            withTransform({ translate(size.width / 2f + pan.x, size.height / 2f + pan.y); scale(scale, scale, Offset.Zero) }) {
                val w = 1f / scale
                // each shelf's district: a thin circle round it
                g.nodes.forEachIndexed { i, n ->
                    if (n.kind != 1) return@forEachIndexed
                    val on = sel >= 0 && (i == sel || g.nodes.getOrNull(sel)?.shelf == i)
                    drawCircle((if (on) colors.accent.copy(alpha = 0.6f) else colors.line.copy(alpha = 0.7f)).let { it.copy(alpha = it.alpha * ev[i]) }, n.room * (0.7f + 0.3f * ev[i]), Offset(px(i), py(i)), style = Stroke(w))
                }
                for ((i, j) in g.links) {
                    val a = g.nodes[i]; val b = g.nodes[j]
                    val on = sel >= 0 && (i == sel || j == sel)
                    val cross = a.kind == 2 && b.kind == 2 || (a.kind == 2 && a.shelf != j) || (b.kind == 2 && b.shelf != i)
                    // the web between districts only for the lit node, or it turns everything into a mesh
                    if (cross && !on) continue
                    // you to a shelf: only for the lit one (drawn for all, they cut through the other districts),
                    // from the edge of its district, not through it
                    if (a.kind == 0 || b.kind == 0) {
                        if (!on) continue
                        val si = if (a.kind == 1) i else j; val s = g.nodes[si]
                        val sx = px(si); val sy = py(si)
                        val d = hypot(sx, sy).coerceAtLeast(0.1f)
                        drawLine(colors.accent, Offset.Zero, Offset(sx - sx / d * s.room, sy - sy / d * s.room), strokeWidth = (if (on) 1.6f else 1f) * w)
                        continue
                    }
                    // a shelf to its own facts: the district says it already, the lines show for the lit one
                    if (!on) continue
                    drawLine(
                        colors.accent,
                        Offset(px(i), py(i)), Offset(px(j), py(j)), strokeWidth = (if (on) 1.6f else 1f) * w,
                    )
                }
                g.nodes.forEachIndexed { i, n ->
                    val dim = sel >= 0 && i !in lit
                    val col = when { i == sel || n.kind == 0 -> colors.accent; n.kind == 1 -> colors.node; else -> colors.dim }
                    // a new fact: pops in, then a thin ring goes out from it twice
                    val age = if (n.born > 0) now - n.born else Long.MAX_VALUE
                    val pop = if (age < 260) (age / 260f).let { 0.4f + 0.6f * it + 0.25f * sin(it * Math.PI.toFloat()) } else 1f
                    drawCircle(col.copy(alpha = (if (dim) 0.25f else 1f) * ev[i]), n.r * pop * ev[i], Offset(px(i), py(i)))
                    if (age < RING_MS) {
                        val k = (age % 1200) / 1200f
                        drawCircle(colors.accent.copy(alpha = (1f - k) * 0.9f), n.r + 4f + k * 26f, Offset(px(i), py(i)), style = Stroke(1.4f * w))
                    }
                }
            }
            // names, in screen space: you and the shelves always, facts when zoomed in or lit. Each name is
            // laid out once (per size step) and kept; ones off the screen aren't drawn at all
            val f = (scale / 0.6f).coerceAtMost(1f).let { (it * 10).roundToInt() / 10f }.coerceAtLeast(0.1f)
            val cx = size.width / 2f + pan.x; val cy = size.height / 2f + pan.y
            // names never pile up: the lit ones first, then you and the shelves, then facts; a name that would
            // cover one already drawn is left out (zoom in and there is room for it)
            val taken = ArrayList<androidx.compose.ui.geometry.Rect>()
            val order = g.nodes.indices.sortedBy { i -> when { i == sel -> 0; i in lit -> 1; g.nodes[i].kind < 2 -> 2; else -> 3 } }
            order.forEach { i ->
                val n = g.nodes[i]
                val show = n.kind < 2 || i in lit || scale > 1.4f || (n.born > 0 && now - n.born < RING_MS)
                if (!show) return@forEach
                if (ev[i] < 0.05f) return@forEach
                val sx = cx + px(i) * scale; val sy = cy + (py(i) + n.r) * scale + 3f * scale.coerceAtMost(1f)
                if (sx < -260 * density || sx > size.width + 260 * density || sy < -60 * density || sy > size.height) return@forEach
                val big = i == sel
                val key = (i.toLong() shl 8) or ((f * 10).toLong() shl 1) or (if (big) 1L else 0L)
                val t = labels.getOrPut(key) {
                    measurer.measure(
                        n.label, TextStyle(fontSize = (if (n.kind == 2) 11 else if (n.kind == 1) 13 else 14).sp * f),
                        maxLines = if (n.kind == 2 && !big) 1 else 3, overflow = TextOverflow.Ellipsis,
                        constraints = Constraints(maxWidth = ((if (big) 260 else 170) * density * f).toInt().coerceAtLeast(10)),
                    )
                }
                val box = androidx.compose.ui.geometry.Rect(sx - t.size.width / 2f - 3f, sy - 1f, sx + t.size.width / 2f + 3f, sy + t.size.height + 1f)
                if (taken.any { it.overlaps(box) }) return@forEach
                taken += box
                drawText(t, color = if (n.kind == 2) colors.dim else colors.text, topLeft = Offset(sx - t.size.width / 2f, sy), alpha = (if (sel >= 0 && i !in lit) 0.3f else 1f) * ev[i])
            }
        }
    }
}

private const val RING_MS = 2400L


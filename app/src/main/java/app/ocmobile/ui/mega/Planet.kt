package app.ocmobile.ui.mega

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Mega search's sky: a pixel solar system that spins down, a flight to Earth, then Earth turning
 * to each site's city and leaning in when something was found there. Everything is drawn into a
 * small ARGB buffer (one cell = one screen "pixel" of the look) with flat colors and an ordered
 * dither on the shadow side: no gradients, no glow.
 */
class Planet {
    var w = 0; private set
    var h = 0; private set
    var buf = IntArray(0); private set
    private var stars = FloatArray(0)

    /** Where Earth sits once it's there, in cells: set by the screen's layout. */
    var ax = 0f; var ay = 0f; var ar = 30f

    enum class Mode { Idle, Intro, Run, Rest }
    var mode = Mode.Idle; private set
    private var introFull = false
    private var t = 0f
    private var theta = 0f

    var lam0 = (-40 * D).toFloat(); private set
    var phi0 = (12 * D).toFloat(); private set
    private var cloudOff = 0f
    private var speed = 1f
    var speedTarget = 1f
    private var zoom = 1f
    var zoomTarget = 1f

    private var rot: FloatArray? = null   // t, dur, l0, dl, p0, p1

    class Mark(val lat: Double, val lon: Double, val current: Boolean)
    var marks: List<Mark> = emptyList()

    fun resize(cols: Int, rows: Int) {
        if (cols == w && rows == h) return
        w = max(1, cols); h = max(1, rows)
        buf = IntArray(w * h)
        val n = w * h / 300
        stars = FloatArray(n * 4)
        for (i in 0 until n) {
            val b = hash(i, 7, 3)
            stars[i * 4] = (hash(i, 1, 2) * w).toFloat()
            stars[i * 4 + 1] = (hash(i, 5, 9) * h).toFloat()
            stars[i * 4 + 2] = if (b > 0.93) 2f else if (b > 0.6) 1f else 0f
            stars[i * 4 + 3] = if (hash(i, 3, 3) > 0.85) 1f else 0f
        }
    }

    /** Full: the solar system spins down, then the flight. Short: only the flight. */
    fun startIntro(full: Boolean) { mode = Mode.Intro; introFull = full; t = 0f; theta = 0f; zoom = 1f; zoomTarget = 1f; speed = 1f; speedTarget = 1f }
    fun skipIntro() { if (mode == Mode.Intro) mode = Mode.Run }
    fun run() { mode = Mode.Run }
    /** Earth stays but stops turning (the search is over). */
    fun rest() { mode = Mode.Rest; speedTarget = 0f; zoomTarget = 1f }
    val introDone get() = mode != Mode.Intro

    private val spinDur get() = if (introFull) 1.1f else 0f
    private val zoomDur get() = if (introFull) 0.62f else 0.5f

    fun turnTo(lat: Double, lon: Double, instant: Boolean = false) {
        val target = (lon * D).toFloat()
        var dl = (target - lam0) % (2 * PI).toFloat()
        if (dl > PI) dl -= (2 * PI).toFloat(); if (dl < -PI) dl += (2 * PI).toFloat()
        val p1 = (lat.coerceIn(-55.0, 55.0) * D).toFloat()
        rot = floatArrayOf(0f, if (instant) 0.01f else 0.75f, lam0, dl, phi0, p1)
    }

    fun step(dt: Float) {
        when (mode) {
            Mode.Intro -> {
                t += dt
                val wSpin = if (introFull) 15f * exp(-t / 0.3f) + 0.25f else 0.25f
                theta += wSpin * dt
                lam0 += wSpin * 0.8f * dt
                if (t >= spinDur + zoomDur) mode = Mode.Run
            }
            Mode.Run, Mode.Rest -> {
                speed += (speedTarget - speed) * min(1f, dt * (if (mode == Mode.Rest) 2.2f else 6f))
                zoom += (zoomTarget - zoom) * min(1f, dt * 3.2f)
                val r = rot
                if (r != null) {
                    r[0] += dt
                    val k = ease(min(1f, r[0] / r[1]))
                    lam0 = r[2] + r[3] * k; phi0 = r[4] + (r[5] - r[4]) * k
                    if (r[0] >= r[1]) rot = null
                } else lam0 += 0.07f * speed * dt
                cloudOff += 0.025f * speed * dt
            }
            Mode.Idle -> {}
        }
    }

    fun render(timeMs: Long, showPlanet: Boolean = true) {
        buf.fill(BG)
        val n = stars.size / 4
        for (i in 0 until n) {
            var b = stars[i * 4 + 2].toInt()
            if (stars[i * 4 + 3] > 0f && sin(timeMs / 700.0 + stars[i * 4]) > 0.6) b = min(2, b + 1)
            put(stars[i * 4].toInt(), stars[i * 4 + 1].toInt(), STAR[b])
        }
        if (!showPlanet) return
        when (mode) {
            Mode.Intro -> renderIntro()
            Mode.Run, Mode.Rest -> renderEarth(timeMs)
            Mode.Idle -> {}
        }
    }

    // ---------- drawing ----------

    private fun put(x: Int, y: Int, c: Int) { if (x in 0 until w && y in 0 until h) buf[y * w + x] = c }

    private fun renderEarth(timeMs: Long) {
        val r = ar * zoom
        drawEarth(ax, ay, r, lam0, phi0, L_RUN, cloudOff)
        for (m in marks) {
            if (m.current) continue
            val p = project(m.lat, m.lon)
            if (p[2] > 0.05f) put((ax + p[0] * r).roundToInt(), (ay - p[1] * r).roundToInt(), TRAIL)
        }
        marks.firstOrNull { it.current }?.let { m ->
            val p = project(m.lat, m.lon)
            if (p[2] > 0.05f && (timeMs / 450) % 2 == 0L) {
                val sx = (ax + p[0] * r).roundToInt(); val sy = (ay - p[1] * r).roundToInt()
                for (dy in -2..1) for (dx in -2..1) put(sx + dx, sy + dy, MARK_EDGE)
                for (dy in -1..0) for (dx in -1..0) put(sx + dx, sy + dy, MARK)
            }
        }
    }

    private fun project(lat: Double, lon: Double): FloatArray {
        val p = lat * D; val l = lon * D - lam0
        return floatArrayOf(
            (cos(p) * sin(l)).toFloat(),
            (cos(phi0.toDouble()) * sin(p) - sin(phi0.toDouble()) * cos(p) * cos(l)).toFloat(),
            (sin(phi0.toDouble()) * sin(p) + cos(phi0.toDouble()) * cos(p) * cos(l)).toFloat(),
        )
    }

    private fun drawEarth(cx: Float, cy: Float, r: Float, lam0: Float, phi0: Float, L: FloatArray, cloudOff: Float) {
        val rr = max(1f, r)
        val x0 = max(0, floor(cx - rr - 1).toInt()); val x1 = min(w - 1, ceil(cx + rr + 1).toInt())
        val y0 = max(0, floor(cy - rr - 1).toInt()); val y1 = min(h - 1, ceil(cy + rr + 1).toInt())
        val s0 = sin(phi0); val c0 = cos(phi0)
        val clouds = rr >= 6
        val map = WorldMap.cells
        for (y in y0..y1) {
            val ny = -(y + 0.5f - cy) / rr
            for (x in x0..x1) {
                val nx = (x + 0.5f - cx) / rr
                val d = nx * nx + ny * ny
                if (d > 1f) continue
                val nz = sqrt(1f - d)
                val sphi = nz * s0 + ny * c0
                val phi = asin(sphi.coerceIn(-1f, 1f))
                val lam = lam0 + atan2(nx, nz * c0 - ny * s0)
                var u = ((lam / (2 * PI) + 0.5) % 1.0).toFloat(); if (u < 0) u += 1f
                val ui = min(WorldMap.W - 1, (u * WorldMap.W).toInt())
                val vi = ((0.5 - phi / PI) * WorldMap.H).toInt().coerceIn(0, WorldMap.H - 1)
                val lat = phi / D; val lon = u * 360 - 180
                val land = map[vi * WorldMap.W + ui]
                var kind = if (land) {
                    if (lat > 72 || lat < -60 || (lat > 59 && lon > -75 && lon < -15)) ICE else LAND
                } else if (lat > 79) ICE else OCEAN
                if (clouds) {
                    val cp = cos(phi); val lc = lam + cloudOff
                    val n = fbm(cp * cos(lc) * 3.6 + 7, sphi * 5.4, cp * sin(lc) * 3.6)
                    if (n > 0.665 || (n > 0.635 && ((x + y) and 1) == 0)) kind = CLOUD
                }
                val lum = nx * L[0] + ny * L[1] + nz * L[2] + (BAYER[(y and 3) * 4 + (x and 3)] / 16f - 0.47f) * 0.2f
                buf[y * w + x] = PAL[kind][if (lum > 0.2f) 0 else if (lum > -0.06f) 1 else 2]
            }
        }
    }

    private fun disc(cx: Float, cy: Float, r: Float, lit: Int, dark: Int, sx: Float, sy: Float) {
        val x0 = max(0, floor(cx - r).toInt()); val x1 = min(w - 1, ceil(cx + r).toInt())
        val y0 = max(0, floor(cy - r).toInt()); val y1 = min(h - 1, ceil(cy + r).toInt())
        for (y in y0..y1) for (x in x0..x1) {
            val dx = x + 0.5f - cx; val dy = y + 0.5f - cy
            if (dx * dx + dy * dy > r * r) continue
            val tt = (dx * sx + dy * sy) / max(r, 0.5f) + (BAYER[(y and 3) * 4 + (x and 3)] / 16f - 0.47f) * 0.5f
            buf[y * w + x] = if (tt > -0.25f) lit else dark
        }
    }

    private fun ring(cx: Float, cy: Float, r: Float, front: Boolean) {
        val n = ceil(r * 14).toInt()
        for (k in 0 until n) {
            val a = k.toFloat() / n * 2 * PI.toFloat(); val y = sin(a)
            if ((y >= 0) != front) continue
            put((cx + cos(a) * r * 2.1f).roundToInt(), (cy + y * r * 0.5f).roundToInt(), RING)
        }
    }

    private fun renderIntro() {
        val s = min(w, h) / 190f; val k = 0.42f
        val e = ease(((t - spinDur) / zoomDur).coerceIn(0f, 1f))
        val cxs = w / 2f; val cys = h / 2f
        fun pos(o: Orb): FloatArray { val a = o.a + theta * o.sp; return floatArrayOf(cos(a) * o.r * s, sin(a) * o.r * s * k) }
        val earth = ORBS[2]; val ew = pos(earth)
        val z = exp(ln(ar / (earth.s * s)) * e)
        val esx = cxs + ew[0] + (ax - cxs - ew[0]) * e
        val esy = cys + ew[1] + (ay - cys - ew[1]) * e
        fun scrX(px: Float) = esx + (px - ew[0]) * z
        fun scrY(py: Float) = esy + (py - ew[1]) * z
        if (e < 0.22f) for (o in ORBS) {
            val n = ceil(2 * PI * o.r * s * z / 1.2).toInt()
            var q = 0
            while (q < n) {
                val a = q.toFloat() / n * 2 * PI.toFloat()
                put(scrX(cos(a) * o.r * s).roundToInt(), scrY(sin(a) * o.r * s * k).roundToInt(), ORBIT)
                q += 3
            }
        }
        val sunX = scrX(0f); val sunY = scrY(0f)
        fun body(o: Orb) {
            val wp = pos(o); val px = scrX(wp[0]); val py = scrY(wp[1]); val r = o.s * s * z
            var dx = sunX - px; var dy = sunY - py
            val dn = hypot(dx, dy).takeIf { it > 0f } ?: 1f; dx /= dn; dy /= dn
            if (o.earth) {
                val lv = floatArrayOf(dx * 0.9f, -dy * 0.9f, 0.38f); val ln = sqrt(lv[0] * lv[0] + lv[1] * lv[1] + lv[2] * lv[2])
                val l = FloatArray(3) { i -> (lv[i] / ln) * (1 - e) + L_RUN[i] * e }
                drawEarth(px, py, r, lam0, phi0 * e, l, cloudOff)
            } else {
                if (o.ring) ring(px, py, r, false)
                disc(px, py, max(0.6f, r), o.lit, o.dark, dx, dy)
                if (o.ring) ring(px, py, r, true)
            }
        }
        val behind = ORBS.filter { sin(it.a + theta * it.sp) < 0 }
        behind.forEach(::body)
        val sr = 7 * s * z
        disc(sunX, sunY, sr, SUN_LIT, SUN_RIM, 0f, 0f)
        if (sr > 3) disc(sunX, sunY, sr * 0.72f, SUN_LIT, SUN_LIT, 0f, 0f)
        ORBS.filter { it !in behind }.forEach(::body)
    }

    private class Orb(val r: Float, val s: Float, val sp: Float, val a: Float, lit: String? = null, val earth: Boolean = false, val ring: Boolean = false) {
        val lit = lit?.let(::col) ?: 0
        val dark = lit?.let { col(mix(it, "#04070c", 0.62f)) } ?: 0
    }

    private companion object {
        const val D = PI / 180
        const val OCEAN = 0; const val LAND = 1; const val ICE = 2; const val CLOUD = 3
        fun col(hex: String): Int = (0xFF000000 or hex.removePrefix("#").toLong(16)).toInt()
        fun mix(a: String, b: String, t: Float): String {
            val pa = a.removePrefix("#").toInt(16); val pb = b.removePrefix("#").toInt(16)
            fun ch(sh: Int) = (((pa shr sh) and 255) * (1 - t) + ((pb shr sh) and 255) * t).roundToInt()
            return "#%06x".format((ch(16) shl 16) or (ch(8) shl 8) or ch(0))
        }
        val BG = col("#04070c")
        val PAL = arrayOf(
            intArrayOf(col("#1f3d60"), col("#152c47"), col("#0b1829")),
            intArrayOf(col("#62805a"), col("#465f40"), col("#24331f")),
            intArrayOf(col("#d3d8df"), col("#9ea6b1"), col("#4f5764")),
            intArrayOf(col("#eceae4"), col("#b2aea6"), col("#4a4a4c")),
        )
        val STAR = intArrayOf(col("#5b616a"), col("#8b9199"), col("#c9cfd8"))
        val MARK = col("#f3f4f6"); val MARK_EDGE = col("#04070c"); val TRAIL = col("#c9cfd8")
        val SUN_LIT = col("#efdca0"); val SUN_RIM = col("#d6b26a"); val ORBIT = col("#1d2129"); val RING = col("#8f846c")
        val BAYER = intArrayOf(0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5)
        val L_RUN = floatArrayOf(-0.55f, 0.35f, 0.76f).let { v -> val n = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]); FloatArray(3) { v[it] / n } }
        val ORBS = listOf(
            Orb(16f, 1.1f, 4.1f, 1.0f, "#9a948c"),
            Orb(24f, 1.8f, 1.6f, 3.9f, "#c9b48a"),
            Orb(34f, 2.6f, 1.0f, 0.2f, earth = true),
            Orb(44f, 1.7f, 0.53f, 2.4f, "#b46a4e"),
            Orb(62f, 4.6f, 0.084f, 4.6f, "#c2a587"),
            Orb(82f, 3.8f, 0.034f, 5.6f, "#d8c79a", ring = true),
        )

        fun ease(x: Float) = if (x < 0.5f) 4 * x * x * x else 1 - (-2 * x + 2).pow(3) / 2

        fun hash(x: Int, y: Int, z: Int): Double {
            var hh = (x * 374761393) xor (y * 668265263) xor (z * 1274126177)
            hh = (hh xor (hh ushr 13)) * 1274126177
            hh = hh xor (hh ushr 16)
            return (hh.toLong() and 0xFFFFFFFFL) / 4294967296.0
        }
        fun noise(x: Double, y: Double, z: Double): Double {
            val xi = floor(x).toInt(); val yi = floor(y).toInt(); val zi = floor(z).toInt()
            var xf = x - xi; var yf = y - yi; var zf = z - zi
            xf = xf * xf * (3 - 2 * xf); yf = yf * yf * (3 - 2 * yf); zf = zf * zf * (3 - 2 * zf)
            fun l(a: Double, b: Double, t: Double) = a + (b - a) * t
            return l(
                l(l(hash(xi, yi, zi), hash(xi + 1, yi, zi), xf), l(hash(xi, yi + 1, zi), hash(xi + 1, yi + 1, zi), xf), yf),
                l(l(hash(xi, yi, zi + 1), hash(xi + 1, yi, zi + 1), xf), l(hash(xi, yi + 1, zi + 1), hash(xi + 1, yi + 1, zi + 1), xf), yf), zf,
            )
        }
        fun fbm(a: Double, b: Double, c: Double): Double =
            noise(a, b, c) * 0.55 + noise(a * 2.1, b * 2.1, c * 2.1) * 0.3 + noise(a * 4.3, b * 4.3, c * 4.3) * 0.15
    }
}

/** Rough coastlines (lon, lat) rasterized once into a 256×128 land mask. */
object WorldMap {
    const val W = 256; const val H = 128
    val cells: BooleanArray by lazy {
        val out = BooleanArray(W * H)
        val polys = LAND.map { p -> p.toList().chunked(2).map { (a, b) -> a.toDouble() to b.toDouble() } }
        fun inside(poly: List<Pair<Double, Double>>, x: Double, y: Double): Boolean {
            var c = false; var j = poly.size - 1
            for (i in poly.indices) {
                val (xi, yi) = poly[i]; val (xj, yj) = poly[j]
                if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) c = !c
                j = i
            }
            return c
        }
        for (v in 0 until H) {
            val lat = 90 - (v + 0.5) * 180 / H
            for (u in 0 until W) {
                val lon = -180 + (u + 0.5) * 360 / W
                if (polys.any { inside(it, lon, lat) }) out[v * W + u] = true
            }
        }
        out
    }

    private val LAND = listOf(
        intArrayOf(-168,66,-162,70,-156,71,-140,70,-128,70,-115,68,-95,72,-82,73,-80,63,-94,59,-92,57,-82,55,-79,52,-77,60,-70,62,-64,60,-56,52,-60,47,-66,44,-70,42,-74,40,-76,35,-81,31,-80,26,-82,26,-84,30,-90,30,-97,27,-97,22,-94,18,-90,21,-87,21,-88,16,-84,15,-83,10,-79,9,-77,8,-80,7,-85,11,-92,14,-98,16,-105,20,-106,23,-112,29,-110,23,-115,30,-117,33,-121,35,-124,40,-124,46,-123,49,-130,54,-135,58,-142,60,-150,60,-155,57,-160,56,-165,54,-158,58,-162,60,-165,62),
        intArrayOf(-73,78,-60,82,-30,83,-20,80,-18,75,-22,70,-30,68,-40,65,-44,60,-50,62,-54,67,-56,72,-66,76),
        intArrayOf(-120,75,-100,78,-85,80,-75,80,-80,74,-95,74,-110,72),
        intArrayOf(-80,73,-68,70,-62,66,-72,62,-78,64),
        intArrayOf(-80,9,-75,11,-72,12,-63,10,-60,8,-52,5,-50,0,-44,-2,-35,-5,-35,-9,-39,-14,-41,-22,-48,-26,-53,-33,-58,-38,-62,-39,-65,-42,-66,-47,-69,-51,-72,-54,-68,-55,-74,-50,-75,-44,-73,-37,-71,-30,-70,-18,-75,-15,-81,-6,-80,-2,-78,2,-77,7),
        intArrayOf(-10,36,-9,43,-2,44,-5,48,2,51,8,54,10,57,5,58,5,62,12,66,20,70,28,71,40,67,44,68,55,69,60,70,70,73,80,73,90,76,105,78,115,74,130,72,140,73,160,70,170,70,180,68,180,65,178,62,170,60,163,58,162,55,156,51,156,58,150,59,140,58,135,54,141,52,140,47,135,43,130,42,129,36,126,37,125,40,121,39,118,38,122,32,121,28,117,23,110,21,107,17,109,12,105,9,103,10,100,13,100,7,103,2,101,3,98,8,98,16,94,17,92,22,88,22,86,20,80,15,78,8,76,10,73,17,72,21,67,24,62,25,57,26,56,24,59,22,55,17,52,16,45,13,43,15,39,22,35,28,34,31,36,36,30,36,27,37,26,40,29,41,22,40,24,37,21,38,19,42,13,46,12,44,15,41,16,38,18,40,12,41,9,44,3,43,0,39,-5,36),
        intArrayOf(-180,68,-170,66,-175,64,-180,65),
        intArrayOf(-17,21,-17,15,-15,11,-8,5,-4,5,5,6,9,4,10,2,9,-1,12,-6,13,-12,12,-17,15,-27,18,-34,20,-35,26,-34,32,-29,35,-24,36,-18,40,-15,40,-10,39,-5,42,0,48,5,51,11,44,11,43,12,39,16,37,21,35,24,33,30,30,31,20,32,19,30,10,34,11,37,3,37,-5,36,-10,33,-10,30,-13,27),
        intArrayOf(44,-25,47,-25,50,-15,49,-12,44,-16,43,-22),
        intArrayOf(-6,50,1,51,2,53,-2,56,-2,58,-5,58,-6,56,-3,54,-5,52),
        intArrayOf(-10,52,-6,52,-6,55,-10,54),
        intArrayOf(-24,64,-14,64,-14,66,-22,66),
        intArrayOf(130,31,135,34,140,35,142,40,141,43,145,44,142,46,140,42,136,37,131,34),
        intArrayOf(120,18,122,18,126,8,125,6,122,8,120,14),
        intArrayOf(95,5,98,4,104,-2,106,-6,102,-4),
        intArrayOf(109,2,115,5,119,6,118,1,116,-4,110,-3),
        intArrayOf(105,-7,114,-8,114,-7,106,-6),
        intArrayOf(131,-1,138,-2,147,-6,150,-10,141,-9,137,-5),
        intArrayOf(114,-22,114,-27,115,-34,118,-35,124,-33,131,-31,135,-35,138,-35,141,-38,146,-39,150,-37,153,-31,153,-25,146,-19,145,-15,142,-11,141,-17,136,-15,137,-12,131,-11,126,-14,122,-17),
        intArrayOf(172,-35,175,-37,178,-38,175,-41,171,-44,167,-46,170,-42,174,-40),
        intArrayOf(-85,22,-80,23,-74,20,-78,20),
        intArrayOf(-180,-90,180,-90,180,-70,160,-70,140,-66,100,-66,60,-67,20,-70,0,-70,-30,-75,-60,-74,-58,-64,-65,-66,-75,-72,-100,-73,-140,-75,-180,-78),
    )
}

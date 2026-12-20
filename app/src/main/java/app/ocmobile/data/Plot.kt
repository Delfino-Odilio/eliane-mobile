package app.ocmobile.data

import kotlin.math.*

/**
 * Math graphs in the chat: a ```plot block in a reply is drawn as a graph instead of code. The format is
 * small on purpose, so any model writes it right:
 *   title: Parabola and a line
 *   x: -5..5            (optional, default -10..10)
 *   y: -2..10           (optional, picked from the curves)
 *   y = x^2 - 3
 *   y = 2x + 1
 *   points: (1, 2) (2, 3.5) (3, 5)
 * Functions: sin cos tan asin acos atan sinh cosh tanh sqrt cbrt abs ln log log2 exp floor ceil round sign,
 * constants pi and e, ^ for powers, 2x and 3(x+1) mean multiplication. The same on both apps.
 */
object Plot {
    /** Told to the model once per chat, short so it doesn't weigh on small prompt limits. */
    const val INSTRUCTION = "To draw a math graph, write a ```plot block: optional `title: ...`, `x: -5..5`, `y: -2..10`, then one `y = <expression in x>` per line (^, sin, cos, sqrt, ln, abs, pi, e), and optionally `points: (1, 2) (3, 4)`. The app draws it."

    class Curve(val label: String, val f: (Double) -> Double)
    class Spec(val title: String?, val x0: Double, val x1: Double, val y0: Double?, val y1: Double?, val curves: List<Curve>, val points: List<Pair<Double, Double>>, val errors: List<String>)

    fun parse(src: String): Spec {
        var title: String? = null
        var x0 = -10.0; var x1 = 10.0
        var y0: Double? = null; var y1: Double? = null
        val curves = ArrayList<Curve>(); val points = ArrayList<Pair<Double, Double>>(); val errors = ArrayList<String>()
        fun range(v: String): Pair<Double, Double>? = v.split("..").takeIf { it.size == 2 }?.let { (a, b) ->
            val lo = runCatching { eval(a.trim(), 0.0) }.getOrNull(); val hi = runCatching { eval(b.trim(), 0.0) }.getOrNull()
            if (lo != null && hi != null && hi > lo) lo to hi else null
        }
        src.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") && !it.startsWith("//") }.forEach { line ->
            val low = line.lowercase()
            when {
                low.startsWith("title:") -> title = line.substringAfter(':').trim()
                low.startsWith("x:") -> range(line.substringAfter(':'))?.let { x0 = it.first; x1 = it.second } ?: errors.add(line)
                low.startsWith("y:") -> range(line.substringAfter(':'))?.let { y0 = it.first; y1 = it.second } ?: errors.add(line)
                low.startsWith("points:") -> Regex("\\(\\s*([-+0-9.eE]+)\\s*[,;]\\s*([-+0-9.eE]+)\\s*\\)").findAll(line).forEach { m ->
                    val a = m.groupValues[1].toDoubleOrNull(); val b = m.groupValues[2].toDoubleOrNull()
                    if (a != null && b != null) points.add(a to b)
                }
                else -> {
                    // "y = ...", "f(x) = ...", or a bare expression
                    val expr = if (line.contains('=')) line.substringAfter('=').trim() else line
                    val f = compile(expr)
                    if (f == null) errors.add(line) else curves.add(Curve(if (line.contains('=')) line else "y = $line", f))
                }
            }
        }
        return Spec(title, x0, x1, y0, y1, curves, points, errors)
    }

    fun compile(expr: String): ((Double) -> Double)? {
        val e = prepare(expr)
        // checked once so a broken formula shows as an error, not as an empty graph
        return runCatching { Parser(e, 1.0).parse(); { x: Double -> runCatching { Parser(e, x).parse() }.getOrDefault(Double.NaN) } }.getOrNull()
    }

    fun eval(expr: String, x: Double): Double = Parser(prepare(expr), x).parse()

    /** 2x → 2*x, 3(x+1) → 3*(x+1), )( → )*(, x(…) → x*(…); "·" and "×" are multiplication, "−" a minus. */
    private fun prepare(s: String): String {
        val t = s.replace('·', '*').replace('×', '*').replace('−', '-').replace("**", "^").replace(" ", "").lowercase()
        val out = StringBuilder()
        for (i in t.indices) {
            val ch = t[i]
            if (i > 0) {
                val p = t[i - 1]
                val pEnds = p.isDigit() || p == ')' || p == '.' || (p == 'x' && !(i >= 2 && t[i - 2].isLetter()))
                val starts = ch == '(' || ch.isLetter()
                if (pEnds && starts && !(p.isDigit() && (ch == 'e') && i + 1 < t.length && (t[i + 1].isDigit() || t[i + 1] == '-'))) {
                    // a function name right after a letter is part of the name, not a product (so "exp" stays)
                    if (!(p.isLetter() && ch.isLetter())) out.append('*')
                }
            }
            out.append(ch)
        }
        return out.toString()
    }

    private class Parser(val s: String, val x: Double) {
        var i = 0
        fun parse(): Double { val v = sum(); if (i < s.length) error("unexpected '${s[i]}'"); return v }
        fun sum(): Double {
            var v = product()
            while (i < s.length && (s[i] == '+' || s[i] == '-')) { val op = s[i++]; val r = product(); v = if (op == '+') v + r else v - r }
            return v
        }
        fun product(): Double {
            var v = unary()
            while (i < s.length && (s[i] == '*' || s[i] == '/')) { val op = s[i++]; val r = unary(); v = if (op == '*') v * r else v / r }
            return v
        }
        fun unary(): Double = when {
            i < s.length && s[i] == '-' -> { i++; -unary() }
            i < s.length && s[i] == '+' -> { i++; unary() }
            else -> power()
        }
        fun power(): Double {
            val b = atom()
            if (i < s.length && s[i] == '^') { i++; return b.pow(unary()) }
            return b
        }
        fun atom(): Double {
            if (i >= s.length) error("formula ends too early")
            val ch = s[i]
            if (ch == '(') { i++; val v = sum(); if (i >= s.length || s[i] != ')') error("missing )"); i++; return v }
            if (ch == '|') { i++; val v = sum(); if (i >= s.length || s[i] != '|') error("missing |"); i++; return abs(v) }
            if (ch.isDigit() || ch == '.') {
                val st = i
                while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
                if (i < s.length && s[i] == 'e' && i + 1 < s.length && (s[i + 1].isDigit() || s[i + 1] == '-')) { i++; if (s[i] == '-') i++; while (i < s.length && s[i].isDigit()) i++ }
                return s.substring(st, i).toDouble()
            }
            if (ch.isLetter()) {
                val st = i
                while (i < s.length && (s[i].isLetterOrDigit())) i++
                val name = s.substring(st, i)
                when (name) { "x" -> return x; "pi", "π" -> return PI; "e" -> return E }
                if (i < s.length && s[i] == '*' && i + 1 < s.length && s[i + 1] == '(') i++   // "sin*(x)" left by prepare
                if (i >= s.length || s[i] != '(') error("$name needs (…)")
                i++; val a = sum(); if (i >= s.length || s[i] != ')') error("missing )"); i++
                return when (name) {
                    "sin" -> sin(a); "cos" -> cos(a); "tan", "tg" -> tan(a); "cot", "ctg" -> 1 / tan(a)
                    "asin", "arcsin" -> asin(a); "acos", "arccos" -> acos(a); "atan", "arctan", "arctg" -> atan(a)
                    "sinh" -> sinh(a); "cosh" -> cosh(a); "tanh" -> tanh(a)
                    "sqrt" -> sqrt(a); "cbrt" -> cbrt(a); "abs" -> abs(a); "ln" -> ln(a); "log", "lg" -> log10(a); "log2" -> log2(a)
                    "exp" -> exp(a); "floor" -> floor(a); "ceil" -> ceil(a); "round" -> round(a); "sign", "sgn" -> sign(a)
                    else -> error("unknown function $name")
                }
            }
            error("unexpected '$ch'")
        }
    }

    /** Nice tick step for a span: 1, 2 or 5 times a power of ten, about [n] ticks. */
    fun step(span: Double, n: Int = 6): Double {
        val raw = span / n
        val p = 10.0.pow(floor(log10(raw)))
        return listOf(1.0, 2.0, 5.0, 10.0).map { it * p }.first { it >= raw }
    }

    fun label(v: Double): String {
        val r = (v * 1e6).roundToLong() / 1e6
        return if (r == floor(r) && abs(r) < 1e9) r.toLong().toString() else "%.3g".format(java.util.Locale.US, r)
    }

    /** The y range for curves without one given: the middle 90% of the values, so tan's asymptotes don't flatten all. */
    fun autoY(s: Spec): Pair<Double, Double> {
        val vs = ArrayList<Double>()
        s.curves.forEach { c -> for (k in 0..200) { val v = c.f(s.x0 + (s.x1 - s.x0) * k / 200); if (v.isFinite()) vs.add(v) } }
        s.points.forEach { vs.add(it.second) }
        if (vs.isEmpty()) return -10.0 to 10.0
        vs.sort()
        var lo = vs[(vs.size * 0.05).toInt()]; var hi = vs[((vs.size - 1) * 0.95).toInt()]
        if (s.curves.isEmpty() || vs.size < 20) { lo = vs.first(); hi = vs.last() }
        if (hi - lo < 1e-9) { lo -= 1; hi += 1 }
        val pad = (hi - lo) * 0.08
        return (lo - pad) to (hi + pad)
    }
}

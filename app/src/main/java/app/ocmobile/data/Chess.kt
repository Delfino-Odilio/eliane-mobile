package app.ocmobile.data

/**
 * Chess rules and a small engine, with nothing Android in it (the computer has the same file).
 *
 * Squares are 0..63, a1 = 0, h1 = 7, a8 = 56. A piece is its kind (1 pawn … 6 king) plus 8 for black.
 * A move is an Int: from, to, the piece a pawn turns into, and flags. [Position] keeps the game: it makes
 * and takes back moves, lists the legal ones, writes them as "Nf3" and tells when the game is over.
 * [Engine] plays: alpha-beta over material and piece-square tables, deeper and less random at higher levels.
 */
object Chess {
    const val PAWN = 1; const val KNIGHT = 2; const val BISHOP = 3; const val ROOK = 4; const val QUEEN = 5; const val KING = 6
    const val BLACK = 8
    const val START = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1" // i18n-ignore

    const val CAPTURE = 1; const val EN_PASSANT = 2; const val CASTLE = 4; const val DOUBLE = 8

    fun kind(p: Int) = p and 7
    fun isBlack(p: Int) = p and BLACK != 0
    fun move(from: Int, to: Int, promo: Int = 0, flags: Int = 0) = from or (to shl 6) or (promo shl 12) or (flags shl 16)
    fun from(m: Int) = m and 63
    fun dest(m: Int) = (m shr 6) and 63
    fun promo(m: Int) = (m shr 12) and 7
    fun flags(m: Int) = m shr 16
    fun file(sq: Int) = sq and 7
    fun rank(sq: Int) = sq shr 3
    fun name(sq: Int) = "${'a' + file(sq)}${rank(sq) + 1}"
    fun square(s: String): Int = if (s.length == 2 && s[0] in 'a'..'h' && s[1] in '1'..'8') (s[1] - '1') * 8 + (s[0] - 'a') else -1
    fun uci(m: Int) = name(from(m)) + name(dest(m)) + (if (promo(m) != 0) "nbrq"[promo(m) - 2].toString() else "")

    private val KNIGHT_STEPS = arrayOf(intArrayOf(1, 2), intArrayOf(2, 1), intArrayOf(2, -1), intArrayOf(1, -2), intArrayOf(-1, -2), intArrayOf(-2, -1), intArrayOf(-2, 1), intArrayOf(-1, 2))
    private val KING_STEPS = arrayOf(intArrayOf(1, 0), intArrayOf(1, 1), intArrayOf(0, 1), intArrayOf(-1, 1), intArrayOf(-1, 0), intArrayOf(-1, -1), intArrayOf(0, -1), intArrayOf(1, -1))
    private val ROOK_DIRS = arrayOf(intArrayOf(1, 0), intArrayOf(-1, 0), intArrayOf(0, 1), intArrayOf(0, -1))
    private val BISHOP_DIRS = arrayOf(intArrayOf(1, 1), intArrayOf(1, -1), intArrayOf(-1, 1), intArrayOf(-1, -1))

    enum class End { None, Checkmate, Stalemate, FiftyMoves, Repetition, Material }

    class Position(fen: String = START) {
        val board = IntArray(64)
        var black = false               // whose move
        var castling = 0                // 1 white short, 2 white long, 4 black short, 8 black long
        var ep = -1                     // the square a pawn can take on en passant
        var halfmove = 0
        var fullmove = 1
        private val undo = ArrayList<LongArray>()
        private val keys = ArrayList<String>()   // positions seen, for threefold repetition

        init { load(fen) }

        fun load(fen: String) {
            board.fill(0); undo.clear(); keys.clear()
            val f = fen.trim().split(Regex("\\s+"))
            var sq = 56
            for (ch in f[0]) when {
                ch == '/' -> sq -= 16
                ch.isDigit() -> sq += ch - '0'
                else -> { board[sq] = pieceOf(ch); sq++ }
            }
            black = f.getOrNull(1) == "b"
            castling = f.getOrNull(2).orEmpty().sumOf { when (it) { 'K' -> 1; 'Q' -> 2; 'k' -> 4; 'q' -> 8; else -> 0 }.toInt() }
            ep = square(f.getOrNull(3).orEmpty())
            halfmove = f.getOrNull(4)?.toIntOrNull() ?: 0
            fullmove = f.getOrNull(5)?.toIntOrNull() ?: 1
            keys.add(key())
        }

        fun fen(): String = buildString {
            for (r in 7 downTo 0) {
                var empty = 0
                for (fl in 0..7) {
                    val p = board[r * 8 + fl]
                    if (p == 0) empty++ else { if (empty > 0) append(empty); empty = 0; append(charOf(p)) }
                }
                if (empty > 0) append(empty)
                if (r > 0) append('/')
            }
            append(if (black) " b " else " w ")
            append(if (castling == 0) "-" else buildString { if (castling and 1 != 0) append('K'); if (castling and 2 != 0) append('Q'); if (castling and 4 != 0) append('k'); if (castling and 8 != 0) append('q') })
            append(' ').append(if (ep >= 0) name(ep) else "-").append(' ').append(halfmove).append(' ').append(fullmove)
        }

        private fun key() = fen().substringBeforeLast(' ').substringBeforeLast(' ')

        fun king(blackKing: Boolean): Int = board.indexOfFirst { it == KING or (if (blackKing) BLACK else 0) }

        /** Is [sq] attacked by the pieces of that colour? */
        fun attacked(sq: Int, byBlack: Boolean): Boolean {
            val side = if (byBlack) BLACK else 0
            val f = file(sq); val r = rank(sq)
            // pawns attack forward diagonally, so look one rank back from the attacker's point of view
            val pr = if (byBlack) r + 1 else r - 1
            if (pr in 0..7) for (df in intArrayOf(-1, 1)) { val pf = f + df; if (pf in 0..7 && board[pr * 8 + pf] == PAWN or side) return true }
            for (s in KNIGHT_STEPS) { val nf = f + s[0]; val nr = r + s[1]; if (nf in 0..7 && nr in 0..7 && board[nr * 8 + nf] == KNIGHT or side) return true }
            for (s in KING_STEPS) { val nf = f + s[0]; val nr = r + s[1]; if (nf in 0..7 && nr in 0..7 && board[nr * 8 + nf] == KING or side) return true }
            for (d in ROOK_DIRS) {
                var nf = f + d[0]; var nr = r + d[1]
                while (nf in 0..7 && nr in 0..7) {
                    val p = board[nr * 8 + nf]
                    if (p != 0) { if (p == ROOK or side || p == QUEEN or side) return true; break }
                    nf += d[0]; nr += d[1]
                }
            }
            for (d in BISHOP_DIRS) {
                var nf = f + d[0]; var nr = r + d[1]
                while (nf in 0..7 && nr in 0..7) {
                    val p = board[nr * 8 + nf]
                    if (p != 0) { if (p == BISHOP or side || p == QUEEN or side) return true; break }
                    nf += d[0]; nr += d[1]
                }
            }
            return false
        }

        fun inCheck(): Boolean = king(black).let { it >= 0 && attacked(it, !black) }

        /** Moves by the rules of piece movement, some of which may leave the own king in check. */
        fun pseudo(capturesOnly: Boolean = false): IntArray {
            val out = IntArray(256); var n = 0
            val me = if (black) BLACK else 0
            fun add(m: Int) { out[n++] = m }
            for (sq in 0..63) {
                val p = board[sq]
                if (p == 0 || isBlack(p) != black) continue
                val f = file(sq); val r = rank(sq)
                when (kind(p)) {
                    PAWN -> {
                        val dir = if (black) -1 else 1
                        val last = if (black) 0 else 7
                        val one = sq + dir * 8
                        if (rank(one) in 0..7 && one in 0..63) {
                            if (board[one] == 0 && !capturesOnly) {
                                if (rank(one) == last) for (pr in QUEEN downTo KNIGHT) add(move(sq, one, pr)) else add(move(sq, one))
                                val two = one + dir * 8
                                if (r == (if (black) 6 else 1) && board[two] == 0) add(move(sq, two, 0, DOUBLE))
                            } else if (board[one] == 0 && rank(one) == last) add(move(sq, one, QUEEN))
                            for (df in intArrayOf(-1, 1)) {
                                val tf = f + df; if (tf !in 0..7) continue
                                val t = one + df
                                val q = board[t]
                                if (q != 0 && isBlack(q) != black) {
                                    if (rank(t) == last) for (pr in QUEEN downTo KNIGHT) add(move(sq, t, pr, CAPTURE)) else add(move(sq, t, 0, CAPTURE))
                                } else if (t == ep) add(move(sq, t, 0, CAPTURE or EN_PASSANT))
                            }
                        }
                    }
                    KNIGHT, KING -> {
                        for (s in if (kind(p) == KNIGHT) KNIGHT_STEPS else KING_STEPS) {
                            val nf = f + s[0]; val nr = r + s[1]
                            if (nf !in 0..7 || nr !in 0..7) continue
                            val t = nr * 8 + nf; val q = board[t]
                            if (q == 0) { if (!capturesOnly) add(move(sq, t)) } else if (isBlack(q) != black) add(move(sq, t, 0, CAPTURE))
                        }
                        if (kind(p) == KING && !capturesOnly) {
                            val base = if (black) 56 else 0
                            val short = if (black) 4 else 1; val long = if (black) 8 else 2
                            if (sq == base + 4 && castling and short != 0 && board[base + 5] == 0 && board[base + 6] == 0 && board[base + 7] == ROOK or me &&
                                !attacked(base + 4, !black) && !attacked(base + 5, !black) && !attacked(base + 6, !black)) add(move(sq, base + 6, 0, CASTLE))
                            if (sq == base + 4 && castling and long != 0 && board[base + 3] == 0 && board[base + 2] == 0 && board[base + 1] == 0 && board[base] == ROOK or me &&
                                !attacked(base + 4, !black) && !attacked(base + 3, !black) && !attacked(base + 2, !black)) add(move(sq, base + 2, 0, CASTLE))
                        }
                    }
                    else -> {
                        val dirs = when (kind(p)) { BISHOP -> BISHOP_DIRS; ROOK -> ROOK_DIRS; else -> BISHOP_DIRS + ROOK_DIRS }
                        for (d in dirs) {
                            var nf = f + d[0]; var nr = r + d[1]
                            while (nf in 0..7 && nr in 0..7) {
                                val t = nr * 8 + nf; val q = board[t]
                                if (q == 0) { if (!capturesOnly) add(move(sq, t)) } else { if (isBlack(q) != black) add(move(sq, t, 0, CAPTURE)); break }
                                nf += d[0]; nr += d[1]
                            }
                        }
                    }
                }
            }
            return out.copyOf(n)
        }

        fun legal(): List<Int> = pseudo().filter { m -> make(m); val ok = !attacked(king(!black), black); unmake(); ok }

        fun make(m: Int) {
            val f = from(m); val t = dest(m); val p = board[f]
            var captured = board[t]
            undo.add(longArrayOf(m.toLong(), captured.toLong(), castling.toLong(), ep.toLong(), halfmove.toLong(), fullmove.toLong()))
            board[t] = if (promo(m) != 0) promo(m) or (p and BLACK) else p
            board[f] = 0
            if (flags(m) and EN_PASSANT != 0) { val cap = t + (if (black) 8 else -8); captured = board[cap]; board[cap] = 0; undo.last()[1] = captured.toLong() }
            if (flags(m) and CASTLE != 0) {
                val base = if (black) 56 else 0
                if (t == base + 6) { board[base + 5] = board[base + 7]; board[base + 7] = 0 } else { board[base + 3] = board[base]; board[base] = 0 }
            }
            // castling rights go when the king or a rook moves, or a rook is taken at home
            for (sq in intArrayOf(f, t)) when (sq) { 4 -> castling = castling and 3.inv(); 60 -> castling = castling and 12.inv(); 0 -> castling = castling and 2.inv(); 7 -> castling = castling and 1.inv(); 56 -> castling = castling and 8.inv(); 63 -> castling = castling and 4.inv() }
            ep = if (flags(m) and DOUBLE != 0) (f + t) / 2 else -1
            halfmove = if (kind(p) == PAWN || captured != 0) 0 else halfmove + 1
            if (black) fullmove++
            black = !black
        }

        fun unmake() {
            val u = undo.removeAt(undo.size - 1)
            val m = u[0].toInt(); val f = from(m); val t = dest(m)
            black = !black
            val p = board[t]
            board[f] = if (promo(m) != 0) PAWN or (p and BLACK) else p
            board[t] = 0
            if (flags(m) and EN_PASSANT != 0) board[t + (if (black) 8 else -8)] = u[1].toInt() else board[t] = u[1].toInt()
            if (flags(m) and CASTLE != 0) {
                val base = if (black) 56 else 0
                if (t == base + 6) { board[base + 7] = board[base + 5]; board[base + 5] = 0 } else { board[base] = board[base + 3]; board[base + 3] = 0 }
            }
            castling = u[2].toInt(); ep = u[3].toInt(); halfmove = u[4].toInt(); fullmove = u[5].toInt()
        }

        /** A move played in the game: remembered for repetition. */
        fun play(m: Int) { make(m); keys.add(key()) }
        fun takeBack() { if (undo.isNotEmpty()) { unmake(); if (keys.size > 1) keys.removeAt(keys.size - 1) } }

        fun end(): End {
            if (legal().isEmpty()) return if (inCheck()) End.Checkmate else End.Stalemate
            if (halfmove >= 100) return End.FiftyMoves
            if (keys.count { it == keys.last() } >= 3) return End.Repetition
            val rest = board.filter { it != 0 && kind(it) != KING }
            if (rest.isEmpty() || rest.size == 1 && kind(rest[0]) in setOf(KNIGHT, BISHOP)) return End.Material
            return End.None
        }

        /** "Nf3", "exd5", "O-O", "e8=Q+", "Qh7#": the move as people write it, in this position. */
        fun san(m: Int): String {
            val f = from(m); val t = dest(m); val p = board[f]
            val s = StringBuilder()
            if (flags(m) and CASTLE != 0) s.append(if (file(t) == 6) "O-O" else "O-O-O")
            else {
                val k = kind(p)
                if (k != PAWN) {
                    s.append(" NBRQK"[k - 1])
                    val same = legal().filter { it != m && dest(it) == t && board[from(it)] == p }
                    if (same.isNotEmpty()) {
                        if (same.none { file(from(it)) == file(f) }) s.append('a' + file(f))
                        else if (same.none { rank(from(it)) == rank(f) }) s.append('1' + rank(f))
                        else s.append(name(f))
                    }
                } else if (flags(m) and CAPTURE != 0) s.append('a' + file(f))
                if (flags(m) and CAPTURE != 0) s.append('x')
                s.append(name(t))
                if (promo(m) != 0) s.append('=').append(" NBRQ"[promo(m) - 1])
            }
            make(m)
            val check = inCheck()
            val mate = check && legal().isEmpty()
            unmake()
            if (mate) s.append('#') else if (check) s.append('+')
            return s.toString()
        }

        /** A move given as "e2e4" or "e7e8q", if it is legal here. */
        fun parse(uci: String): Int? {
            val u = uci.trim().lowercase()
            if (u.length < 4) return null
            val f = square(u.substring(0, 2)); val t = square(u.substring(2, 4))
            val pr = when (u.getOrNull(4)) { 'n' -> KNIGHT; 'b' -> BISHOP; 'r' -> ROOK; 'q' -> QUEEN; else -> 0 }
            val all = legal().filter { from(it) == f && dest(it) == t }
            return all.firstOrNull { promo(it) == pr } ?: all.firstOrNull { promo(it) == QUEEN }
        }

        fun copy(): Position = Position(fen()).also { c -> c.keys.clear(); c.keys.addAll(keys) }
    }

    fun pieceOf(ch: Char): Int {
        val k = when (ch.lowercaseChar()) { 'p' -> PAWN; 'n' -> KNIGHT; 'b' -> BISHOP; 'r' -> ROOK; 'q' -> QUEEN; 'k' -> KING; else -> 0 }
        return if (ch.isLowerCase()) k or BLACK else k
    }

    fun charOf(p: Int): Char = " pnbrqk"[kind(p)].let { if (isBlack(p)) it else it.uppercaseChar() }

    /** Points of material, for "+3" next to the captured pieces. */
    fun worth(k: Int) = when (k) { PAWN -> 1; KNIGHT, BISHOP -> 3; ROOK -> 5; QUEEN -> 9; else -> 0 }

    /**
     * The engine. Level 1 sees one move ahead and often picks a weaker one; level 5 thinks for up to two seconds.
     * Call [best] off the main thread.
     */
    object Engine {
        private val VALUE = intArrayOf(0, 100, 320, 330, 500, 900, 0)

        // piece-square tables from white's side, a1 first (simplified, the usual ones)
        private val PST = arrayOf(
            IntArray(64),
            intArrayOf(0, 0, 0, 0, 0, 0, 0, 0, 5, 10, 10, -20, -20, 10, 10, 5, 5, -5, -10, 0, 0, -10, -5, 5, 0, 0, 0, 20, 20, 0, 0, 0,
                5, 5, 10, 25, 25, 10, 5, 5, 10, 10, 20, 30, 30, 20, 10, 10, 50, 50, 50, 50, 50, 50, 50, 50, 0, 0, 0, 0, 0, 0, 0, 0),
            intArrayOf(-50, -40, -30, -30, -30, -30, -40, -50, -40, -20, 0, 5, 5, 0, -20, -40, -30, 5, 10, 15, 15, 10, 5, -30, -30, 0, 15, 20, 20, 15, 0, -30,
                -30, 5, 15, 20, 20, 15, 5, -30, -30, 0, 10, 15, 15, 10, 0, -30, -40, -20, 0, 0, 0, 0, -20, -40, -50, -40, -30, -30, -30, -30, -40, -50),
            intArrayOf(-20, -10, -10, -10, -10, -10, -10, -20, -10, 5, 0, 0, 0, 0, 5, -10, -10, 10, 10, 10, 10, 10, 10, -10, -10, 0, 10, 10, 10, 10, 0, -10,
                -10, 5, 5, 10, 10, 5, 5, -10, -10, 0, 5, 10, 10, 5, 0, -10, -10, 0, 0, 0, 0, 0, 0, -10, -20, -10, -10, -10, -10, -10, -10, -20),
            intArrayOf(0, 0, 0, 5, 5, 0, 0, 0, -5, 0, 0, 0, 0, 0, 0, -5, -5, 0, 0, 0, 0, 0, 0, -5, -5, 0, 0, 0, 0, 0, 0, -5,
                -5, 0, 0, 0, 0, 0, 0, -5, -5, 0, 0, 0, 0, 0, 0, -5, 5, 10, 10, 10, 10, 10, 10, 5, 0, 0, 0, 0, 0, 0, 0, 0),
            intArrayOf(-20, -10, -10, -5, -5, -10, -10, -20, -10, 0, 5, 0, 0, 0, 0, -10, -10, 5, 5, 5, 5, 5, 0, -10, 0, 0, 5, 5, 5, 5, 0, -5,
                -5, 0, 5, 5, 5, 5, 0, -5, -10, 0, 5, 5, 5, 5, 0, -10, -10, 0, 0, 0, 0, 0, 0, -10, -20, -10, -10, -5, -5, -10, -10, -20),
            intArrayOf(20, 30, 10, 0, 0, 10, 30, 20, 20, 20, 0, 0, 0, 0, 20, 20, -10, -20, -20, -20, -20, -20, -20, -10, -20, -30, -30, -40, -40, -30, -30, -20,
                -30, -40, -40, -50, -50, -40, -40, -30, -30, -40, -40, -50, -50, -40, -40, -30, -30, -40, -40, -50, -50, -40, -40, -30, -30, -40, -40, -50, -50, -40, -40, -30),
        )
        // in the endgame the king walks to the middle
        private val KING_END = intArrayOf(-50, -30, -30, -30, -30, -30, -30, -50, -30, -30, 0, 0, 0, 0, -30, -30, -30, -10, 20, 30, 30, 20, -10, -30, -30, -10, 30, 40, 40, 30, -10, -30,
            -30, -10, 30, 40, 40, 30, -10, -30, -30, -10, 20, 30, 30, 20, -10, -30, -30, -20, -10, 0, 0, -10, -20, -30, -50, -40, -30, -20, -20, -30, -40, -50)

        /** The score for the side to move, in centipawns. */
        fun eval(p: Position): Int {
            var score = 0
            var heavy = 0
            for (sq in 0..63) { val x = p.board[sq]; if (x != 0 && kind(x) in KNIGHT..QUEEN) heavy += VALUE[kind(x)] }
            val endgame = heavy <= 1300
            for (sq in 0..63) {
                val x = p.board[sq]; if (x == 0) continue
                val k = kind(x); val b = isBlack(x)
                val i = if (b) (7 - rank(sq)) * 8 + file(sq) else sq
                val v = VALUE[k] + if (k == KING && endgame) KING_END[i] else PST[k][i]
                score += if (b) -v else v
            }
            return if (p.black) -score else score
        }

        private const val MATE = 100_000

        private class Stop : RuntimeException()

        private var deadline = 0L
        private var nodes = 0

        private fun order(p: Position, moves: IntArray, first: Int): IntArray {
            fun gain(m: Int): Int = when {
                m == first -> 1_000_000
                flags(m) and CAPTURE != 0 -> 10 * VALUE[kind(p.board[dest(m)]).coerceAtLeast(1)] - VALUE[kind(p.board[from(m)])] + 10_000
                promo(m) != 0 -> 9_000
                else -> 0
            }
            return moves.sortedByDescending { gain(it) }.toIntArray()
        }

        private fun quiesce(p: Position, alpha0: Int, beta: Int, ply: Int): Int {
            if (++nodes and 1023 == 0 && System.currentTimeMillis() > deadline) throw Stop()
            var alpha = alpha0
            val stand = eval(p)
            if (stand >= beta) return beta
            if (stand > alpha) alpha = stand
            if (ply > 8) return alpha
            for (m in order(p, p.pseudo(capturesOnly = true), 0)) {
                p.make(m)
                if (p.attacked(p.king(!p.black), p.black)) { p.unmake(); continue }
                val s = -quiesce(p, -beta, -alpha, ply + 1)
                p.unmake()
                if (s >= beta) return beta
                if (s > alpha) alpha = s
            }
            return alpha
        }

        private fun search(p: Position, depth: Int, alpha0: Int, beta: Int, ply: Int): Int {
            if (++nodes and 1023 == 0 && System.currentTimeMillis() > deadline) throw Stop()
            if (depth <= 0) return quiesce(p, alpha0, beta, 0)
            var alpha = alpha0
            var any = false
            for (m in order(p, p.pseudo(), 0)) {
                p.make(m)
                if (p.attacked(p.king(!p.black), p.black)) { p.unmake(); continue }
                any = true
                val s = -search(p, depth - 1, -beta, -alpha, ply + 1)
                p.unmake()
                if (s >= beta) return beta
                if (s > alpha) alpha = s
            }
            if (!any) return if (p.inCheck()) -MATE + ply else 0
            if (p.halfmove >= 100) return 0
            return alpha
        }

        /** The engine's move at [level] 1..5, or null when there is none. */
        fun best(position: Position, level: Int): Int? {
            val p = position.copy()
            val moves = p.legal()
            if (moves.isEmpty()) return null
            val (maxDepth, ms, slack) = when (level) {
                1 -> Triple(1, 300L, 180)
                2 -> Triple(2, 500L, 70)
                3 -> Triple(3, 900L, 25)
                4 -> Triple(4, 1500L, 0)
                else -> Triple(6, 2500L, 0)
            }
            deadline = System.currentTimeMillis() + ms
            nodes = 0
            var scored = moves.map { it to 0 }
            var bestMove = moves.first()
            try {
                for (d in 1..maxDepth) {
                    val list = ArrayList<Pair<Int, Int>>()
                    for (m in order(p, moves.toIntArray(), bestMove)) {
                        p.make(m)
                        val s = -search(p, d - 1, -MATE - 1, MATE + 1, 1)
                        p.unmake()
                        list.add(m to s)
                    }
                    scored = list.sortedByDescending { it.second }
                    bestMove = scored.first().first
                    if (scored.first().second > MATE - 100) break
                }
            } catch (_: Stop) { }
            // the lower levels pick among the moves that are almost as good, so they make human mistakes
            if (slack > 0) {
                val top = scored.first().second
                val near = scored.filter { it.second >= top - slack }
                return near.random().first
            }
            return bestMove
        }
    }
}

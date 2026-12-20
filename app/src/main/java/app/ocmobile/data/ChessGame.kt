package app.ocmobile.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.ocmobile.Graph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** One game in the history: who played what, its moves, and how it ended ("win", "loss", "draw", "resigned", "" = going on). */
data class ChessEntry(
    val id: String, val black: Boolean, val rival: String, val level: Int, val moves: List<String>,
    val resigned: Boolean?, val result: String, val started: Long, val updated: Long,
)

/**
 * The chess games with the cloud. Every game is kept in a history (up to [KEEP]) with its moves, so any of
 * them can be opened again, finished ones to look at, unfinished ones to play on; one of them is the current
 * game. Every move is saved, so it waits for you after the app is closed. The rival is the built-in engine at
 * a level, or a model you pick: then the model chooses its moves itself and talks like an opponent across the
 * board. Talk can be turned off; the engine also talks, with ready lines, which costs nothing.
 */
object ChessGame {
    private const val KEEP = 60
    /** Bumped on every change, so the board redraws. */
    var version by mutableIntStateOf(0)
        private set
    var pos = Chess.Position()
        private set
    /** The moves so far, as "e2e4", for saving, and as "Nf3", for the list. */
    val moves = ArrayList<String>()
    val sans = ArrayList<String>()
    private val played = ArrayList<Int>()
    var youBlack by mutableStateOf(false)
        private set
    /** "engine" or "provider/model". */
    var rival by mutableStateOf("engine")
        private set
    var level by mutableIntStateOf(3)
        private set
    var talk by mutableStateOf(true)
        private set
    var thinking by mutableStateOf(false)
        private set
    /** What the rival said last, and the mood its face shows. */
    var line by mutableStateOf("")
        private set
    var mood by mutableStateOf("idle")
        private set
    var resigned by mutableStateOf<Boolean?>(null)   // who resigned: true = you
        private set
    /** The history, newest first, and which of it is on the board ("" = none yet). */
    var games by mutableStateOf<List<ChessEntry>>(emptyList())
        private set
    var current by mutableStateOf("")
        private set
    /** When the game on the board started. */
    var started = 0L
        private set
    /** The piece the last move took and the square it stood on; [captures] counts them, for the board to animate. */
    var captured = 0
        private set
    var capturedAt = -1
        private set
    var captures by mutableIntStateOf(0)
        private set
    /** Counts games that ended while being played (not opened finished), for the result page. */
    var ended by mutableIntStateOf(0)
        private set
    private var job: Job? = null
    private var turns = 0
    private var loaded = false

    val hasGame: Boolean get() = current.isNotEmpty()

    fun load() {
        if (loaded) return
        loaded = true
        val o = runCatching { Json.parseToJsonElement(Graph.prefs.chessGame) as JsonObject }.getOrNull() ?: return
        talk = o.s("talk") != "false"
        line = o.s("line").orEmpty()
        games = if (o["games"] != null) (o["games"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let(::entryOf) }
            // the first version kept one game, flat
            else listOfNotNull(entryOf(o, "g" + System.currentTimeMillis()))
        val cur = o.s("current") ?: games.firstOrNull()?.id.orEmpty()
        games.firstOrNull { it.id == cur }?.let { show(it) }
    }

    private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.content

    private fun entryOf(o: JsonObject, fallbackId: String? = null): ChessEntry? {
        val moves = (o["moves"] as? JsonArray)?.map { (it as JsonPrimitive).content } ?: return null
        val now = System.currentTimeMillis()
        return ChessEntry(
            id = o.s("id") ?: fallbackId ?: return null, black = o.s("black") == "true", rival = o.s("rival") ?: "engine",
            level = o.s("level")?.toIntOrNull() ?: 3, moves = moves, resigned = o.s("resigned")?.toBooleanStrictOrNull(),
            result = o.s("result").orEmpty(), started = o.s("started")?.toLongOrNull() ?: now, updated = o.s("updated")?.toLongOrNull() ?: now,
        )
    }

    /** Puts a game from the history on the board. */
    private fun show(e: ChessEntry) {
        job?.cancel(); thinking = false
        current = e.id; youBlack = e.black; rival = e.rival; level = e.level; resigned = e.resigned; started = e.started
        pos = Chess.Position()
        moves.clear(); sans.clear(); played.clear()
        e.moves.forEach { u ->
            val m = pos.parse(u) ?: return@forEach
            sans.add(pos.san(m)); moves.add(Chess.uci(m)); played.add(m); pos.play(m)
        }
        mood = "idle"; captured = 0; capturedAt = -1
        version++
        rivalTurnIfDue()
    }

    /** Opens a game from the history: a finished one to look at, an unfinished one to play on. */
    fun open(id: String) {
        val e = games.firstOrNull { it.id == id } ?: return
        if (id != current) { line = ""; show(e); save() }
    }

    /** Removes a game from the history; if it was on the board, the board goes to the newest one left. */
    fun delete(id: String) {
        games = games.filter { it.id != id }
        if (id == current) {
            job?.cancel(); thinking = false
            val next = games.firstOrNull()
            if (next != null) show(next) else { current = ""; pos = Chess.Position(); moves.clear(); sans.clear(); played.clear(); resigned = null; version++ }
        }
        save()
    }

    /** How the game on the board stands, from your side. */
    fun outcome(): String = when {
        resigned == true -> "resigned"
        pos.end() == Chess.End.Checkmate -> if (pos.black == youBlack) "loss" else "win"
        pos.end() != Chess.End.None -> "draw"
        else -> ""
    }

    private fun save() {
        if (current.isNotEmpty()) {
            val now = System.currentTimeMillis()
            val e = ChessEntry(current, youBlack, rival, level, moves.toList(), resigned, outcome(), started, now)
            games = (listOf(e) + games.filter { it.id != current }).sortedByDescending { it.updated }.take(KEEP)
        }
        Graph.prefs.chessGame = buildJsonObject {
            put("talk", talk); put("line", line); put("current", current)
            put("games", buildJsonArray {
                games.forEach { g ->
                    add(buildJsonObject {
                        put("id", g.id); put("black", g.black); put("rival", g.rival); put("level", g.level)
                        g.resigned?.let { put("resigned", it) }
                        put("result", g.result); put("started", g.started); put("updated", g.updated)
                        put("moves", buildJsonArray { g.moves.forEach { add(it) } })
                    })
                }
            })
        }.toString()
    }

    fun newGame(black: Boolean, rival: String, level: Int) {
        job?.cancel(); thinking = false
        current = "g" + System.currentTimeMillis(); started = System.currentTimeMillis()
        youBlack = black; this.rival = rival; this.level = level.coerceIn(1, 5)
        pos = Chess.Position(); moves.clear(); sans.clear(); played.clear(); resigned = null
        mood = "idle"; captured = 0; capturedAt = -1
        line = if (talk) say(ChessTalk.hello) else ""
        version++; save()
        rivalTurnIfDue()
    }

    fun talkOn(on: Boolean) { talk = on; if (!on) line = ""; save() }

    val over: Chess.End get() = pos.end()
    val finished: Boolean get() = resigned != null || over != Chess.End.None
    val yourTurn: Boolean get() = !finished && !thinking && pos.black == youBlack

    fun lastMove(): Int? = played.lastOrNull()

    /** The player's move; the rival answers on its own. */
    fun play(m: Int) {
        if (!yourTurn) return
        val before = pos.copy()
        record(m)
        react(before, m, mine = true)
        rivalTurnIfDue()
    }

    private fun record(m: Int) {
        val at = if (Chess.flags(m) and Chess.EN_PASSANT != 0) Chess.dest(m) + (if (pos.black) 8 else -8) else Chess.dest(m)
        if (pos.board[at] != 0) { captured = pos.board[at]; capturedAt = at; captures++ }
        sans.add(pos.san(m)); moves.add(Chess.uci(m)); played.add(m); pos.play(m)
        version++; save()
    }

    /** Takes back your last move and the rival's answer. */
    fun takeBack() {
        if (moves.isEmpty()) return
        // while the rival thinks, only your move goes back
        if (thinking) { job?.cancel(); thinking = false }
        val n = if (pos.black == youBlack) 2 else 1
        repeat(n.coerceAtMost(moves.size)) { pos.takeBack(); moves.removeAt(moves.size - 1); sans.removeAt(sans.size - 1); played.removeAt(played.size - 1) }
        resigned = null
        version++; save()
        rivalTurnIfDue()
    }

    fun resign() {
        if (finished) return
        job?.cancel(); thinking = false
        resigned = true
        mood = "happy"
        ended++
        if (talk) line = say(ChessTalk.youResigned)
        version++; save()
    }

    private fun rivalTurnIfDue() {
        if (finished || pos.black == youBlack || thinking) return
        thinking = true
        val turn = ++turns
        job = Graph.scope.launch {
            try {
                val started = System.currentTimeMillis()
                val snapshot = pos.copy()
                val (m, said) = if (rival == "engine") withContext(Dispatchers.Default) { Chess.Engine.best(snapshot, level) } to null
                    else askModel(snapshot)
                // a move that comes at once feels like a machine: wait a little
                val left = 450 - (System.currentTimeMillis() - started)
                if (left > 0) delay(left)
                val move = m ?: return@launch
                val before = pos.copy()
                record(move)
                react(before, move, mine = false)
                if (said != null && talk) { line = said; save() }
            } finally {
                // a cancelled turn must not clear the flag of the one that replaced it
                if (turn == turns) thinking = false
                version++
            }
        }
    }

    /** The engine's ready lines: after captures, checks and the end of the game. */
    private fun react(before: Chess.Position, m: Int, mine: Boolean) {
        val end = pos.end()
        if (end != Chess.End.None) ended++
        val youWon = end == Chess.End.Checkmate && pos.black != youBlack
        mood = when {
            end == Chess.End.Checkmate -> if (youWon) "angry" else "happy"
            end != Chess.End.None -> "idle"
            mine && Chess.flags(m) and Chess.CAPTURE != 0 -> "surprised"
            !mine && Chess.flags(m) and Chess.CAPTURE != 0 -> "happy"
            else -> mood
        }
        if (!talk || rival != "engine" && end == Chess.End.None) { version++; return }
        val taken = before.board[Chess.dest(m)].let { Chess.kind(it) }
        val pick = when {
            end == Chess.End.Checkmate -> if (youWon) ChessTalk.youWon else ChessTalk.iWon
            end != Chess.End.None -> ChessTalk.draw
            mine && taken == Chess.QUEEN -> ChessTalk.lostQueen
            mine && taken != 0 && Chess.worth(taken) >= 3 -> ChessTalk.lostPiece
            !mine && taken != 0 && Chess.worth(taken) >= 3 -> ChessTalk.tookPiece
            pos.inCheck() && !mine -> ChessTalk.check
            pos.inCheck() && mine -> ChessTalk.inCheck
            Math.random() < 0.18 && !mine -> ChessTalk.idle
            else -> null
        }
        if (pick != null) { line = say(pick); save() }
        version++
    }

    private fun say(list: List<String>) = I18n.t(list.random())

    // ---------- a model as the rival ----------

    private const val DIR = "/tmp"

    private fun language() = when (I18n.code) { "ru" -> "Russian"; "pt" -> "Brazilian Portuguese"; "id" -> "Indonesian"; "zh" -> "Simplified Chinese"; else -> "English" } // i18n-ignore

    /** Asks the picked model for its move; an answer it can't play is replaced by the engine's move. */
    private suspend fun askModel(p: Chess.Position): Pair<Int?, String?> {
        val (pid, mid) = rival.split('/', limit = 2).let { (it.getOrNull(0) ?: "") to (it.getOrNull(1) ?: "") }
        val legal = p.legal()
        val you = if (youBlack) "Black" else "White"
        val me = if (youBlack) "White" else "Black"
        // i18n-ignore-start
        val prompt = buildString {
            appendLine("We are playing chess. You are $me, the user is $you. It is your move.")
            appendLine("Position (FEN): ${p.fen()}")
            appendLine("Moves so far: " + (sans.chunked(2).mapIndexed { i, pair -> "${i + 1}. " + pair.joinToString(" ") }.joinToString(" ").ifBlank { "none" }))
            appendLine("Your legal moves (UCI): " + legal.joinToString(" ") { Chess.uci(it) })
            if (line.isNotBlank()) appendLine("You said last: \"$line\"")
            appendLine()
            if (talk) {
                appendLine("Answer with JSON only: {\"move\": \"<one move from the list>\", \"say\": \"<one short line to your opponent>\"}.")
                appendLine("The line is friendly trash talk across the board, like a cheeky rival: react to the position and the user's last move, at most 15 words, in ${language()}, no emoji.")
            } else appendLine("Answer with JSON only: {\"move\": \"<one move from the list>\"}.")
            appendLine("Play to win. Do not use tools.")
        }
        // i18n-ignore-end
        val text = ask(pid, mid, prompt) ?: return withContext(Dispatchers.Default) { Chess.Engine.best(p, 3) } to null
        val move = Regex("\"move\"\\s*:\\s*\"([a-h][1-8][a-h][1-8][nbrq]?)\"", RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1)
            ?: Regex("\\b([a-h][1-8][a-h][1-8][nbrq]?)\\b").find(text)?.groupValues?.get(1)
        val said = Regex("\"say\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").find(text)?.groupValues?.get(1)?.replace("\\\"", "\"")?.trim()?.take(160)
        val m = move?.let { p.parse(it) } ?: withContext(Dispatchers.Default) { Chess.Engine.best(p, 3) }
        return m to said?.takeIf { it.isNotBlank() }
    }

    /** One question in a session of its own, deleted right after, so nothing shows in the chat list. */
    private suspend fun ask(pid: String, mid: String, prompt: String): String? {
        val api = Graph.api
        val s = runCatching { api.createSession(DIR, "Chess") }.getOrNull() ?: return null
        HiddenSessions.add(s.id)
        try {
            api.promptAsync(s.id, DIR, buildJsonArray { add(buildJsonObject { put("type", "text"); put("text", prompt) }) }, pid, mid, null, null)
            return withTimeoutOrNull(60_000) {
                var text: String? = null
                while (text == null) {
                    delay(1200)
                    val a = runCatching { api.messages(s.id, DIR, 10) }.getOrNull()?.lastOrNull { !it.info.isUser } ?: continue
                    if (a.info.errorMessage != null) break
                    if (a.info.time.completed != null) text = a.parts.filter { it.type == "text" }.joinToString("\n") { it.text }
                }
                text
            }
        } catch (_: Exception) {
            return null
        } finally {
            runCatching { api.abort(s.id, DIR) }
            runCatching { api.deleteSession(s.id, DIR) }
        }
    }
}

/** What the cloud says across the board when the engine plays. */
object ChessTalk {
    val hello = listOf("Let's play. I've been practising my blinks.", "Your move. No pressure. Some pressure.", "I'll go easy on you. Maybe.", "Chess? My favourite weather.")
    val lostPiece = listOf("Hey, I needed that!", "Okay, that one hurt.", "I'll remember this.", "Fine. Take it. See if I care.")
    val lostQueen = listOf("My queen! You monster.", "That was my favourite piece.", "Not the queen…")
    val tookPiece = listOf("Mine now.", "Thanks for the snack.", "You left that one for me, right?", "Oops. For you.")
    val check = listOf("Check.", "Check! Where to now?", "Knock knock. Check.")
    val inCheck = listOf("Rude.", "I see you.", "Okay, okay, I'm moving.")
    val idle = listOf("Hmm. Interesting.", "I see what you're doing.", "Brave move.", "Is that your final answer?", "I've seen worse. Not often.")
    val youWon = listOf("Checkmate… You got me. Rematch?", "Well played. I'm raining now.", "You win. I demand a rematch.")
    val iWon = listOf("Checkmate! Eliane wins.", "Checkmate. Good game, though.", "And that's mate. Again?")
    val draw = listOf("A draw. Nobody cries today.", "Draw. Fair enough.")
    val youResigned = listOf("Giving up already? I'll take it.", "A win is a win. Again?")
}

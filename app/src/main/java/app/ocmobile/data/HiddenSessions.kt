package app.ocmobile.data

import app.ocmobile.api.str
import kotlinx.serialization.json.JsonObject
import java.util.concurrent.ConcurrentHashMap

/**
 * Sessions the app opens for itself (a chess move, a reasoning level test): they never show as chats, in the
 * busy notification or the "task is running" chip. The id is added when the session is made; the created event
 * can come before that answer, so a session in [DIR] with one of these titles is taken as hidden too.
 */
object HiddenSessions {
    private val ids: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val titles = setOf("Chess", "Reasoning level test") // i18n-ignore

    fun add(id: String) { ids += id }
    fun has(id: String?) = id != null && id in ids

    /** For session.created / session.updated: true when [info] is one of ours, remembering its id. */
    fun claim(info: JsonObject?, dir: String): Boolean {
        val id = info?.str("id") ?: return false
        if (id in ids) return true
        if (info.str("directory") != dir || info.str("title") !in titles) return false
        ids += id
        return true
    }
}

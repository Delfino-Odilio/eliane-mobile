package app.ocmobile.data

import app.ocmobile.Graph
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/**
 * Custom instructions: the user's own words to the model with every message, in named sets to switch between
 * ("Short answers", "Teacher", "Code reviewer"). One set is active, or none. They go as they are: what they say
 * is the user's choice and responsibility; the model and its provider still decide what they answer.
 */
object Instructions {
    @Serializable
    data class Set(val id: String, val name: String, val text: String)

    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

    /** All sets; the single text of the first version becomes a set named "My instructions". */
    fun sets(): List<Set> {
        val prefs = Graph.prefs
        val raw = prefs.instructionSets
        if (raw.isBlank()) {
            val old = prefs.customInstructions.trim()
            if (old.isEmpty()) return emptyList()
            val s = Set("main", I18n.t("My instructions"), old)
            save(listOf(s)); prefs.activeInstructions = s.id; prefs.customInstructions = ""
            return listOf(s)
        }
        return runCatching { json.decodeFromString(ListSerializer(Set.serializer()), raw) }.getOrDefault(emptyList())
    }

    fun save(list: List<Set>) { Graph.prefs.instructionSets = json.encodeToString(ListSerializer(Set.serializer()), list) }

    /** Replaces the set with the same id in place, or adds it at the end. */
    fun upsert(s: Set) {
        val l = sets()
        save(if (l.any { it.id == s.id }) l.map { if (it.id == s.id) s else it } else l + s)
    }

    fun remove(id: String) {
        save(sets().filter { it.id != id })
        if (Graph.prefs.activeInstructions == id) Graph.prefs.activeInstructions = ""
    }

    fun newId() = "s" + System.currentTimeMillis().toString(36)

    /** The active set, when instructions are on and it has text. */
    fun active(): Set? {
        val prefs = Graph.prefs
        if (!prefs.instructionsOn) return null
        return sets().firstOrNull { it.id == prefs.activeInstructions }?.takeIf { it.text.isNotBlank() }
    }

    /** The block for the system text; null when off. */
    fun block(): String? = active()?.let {
        "The user's own instructions for every reply (from their settings, their choice):\n" + it.text.trim() // i18n-ignore
    }

    /** Eliane's own character is left out while a set is active and "Instead of Eliane's character" is on. */
    fun replacesPersona() = Graph.prefs.instructionsReplacePersona && active() != null
}

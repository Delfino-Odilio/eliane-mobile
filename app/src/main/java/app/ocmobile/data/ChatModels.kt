package app.ocmobile.data

import app.ocmobile.Graph

/**
 * Each chat keeps its own model. The picked model lives in Prefs (providerId, modelId, variant), and everything
 * reads it from there; this swaps it as you move between chats: opening a chat puts its model in, leaving puts
 * back the one picked last, which is also what a new chat starts with. A chat's model is saved when you pick
 * one in it and on every message sent from it; a chat from before this has its model read from its last reply.
 * Off in Settings ("Model per chat"): then one model for all chats, as it used to be.
 */
object ChatModels {
    @Volatile var open: String? = null
        private set

    private fun key() = Graph.prefs.run { if (providerId.isBlank() || modelId.isBlank()) null else "$providerId\t$modelId\t$variant" }

    private fun apply(k: String) {
        val p = k.split('\t')
        if (p.size < 2 || p[0].isBlank() || p[1].isBlank()) return
        // a model that is gone (its provider logged out) leaves the current one in place
        if (Graph.catalog.providers.value.isNotEmpty() && Graph.catalog.model(p[0], p[1]) == null) return
        Graph.prefs.providerId = p[0]; Graph.prefs.modelId = p[1]; Graph.prefs.variant = p.getOrElse(2) { "" }
    }

    fun enter(id: String) {
        open = id
        val prefs = Graph.prefs
        if (!prefs.modelPerChat) return
        // the model in use before the first chat is opened becomes the default
        if (prefs.defaultModel.isBlank()) key()?.let { prefs.defaultModel = it }
        val k = prefs.chatModel(id).ifBlank { fromHistory(id) ?: return }
        apply(k)
    }

    fun leave(id: String) {
        if (open != id) return
        open = null
        if (Graph.prefs.modelPerChat) Graph.prefs.defaultModel.takeIf { it.isNotBlank() }?.let(::apply)
    }

    /** A model picked by hand: this chat's from now on, and the one new chats start with. */
    fun picked() {
        val k = key() ?: return
        Graph.prefs.defaultModel = k
        open?.let { Graph.prefs.setChatModel(it, k) }
    }

    fun sent(id: String) {
        key()?.let { Graph.prefs.setChatModel(id, it) }
    }

    private fun fromHistory(id: String): String? {
        val m = Graph.chats.chat(id).messages.lastOrNull { it.info.providerName != null && it.info.modelName != null } ?: return null
        return "${m.info.providerName}\t${m.info.modelName}\t"
    }
}

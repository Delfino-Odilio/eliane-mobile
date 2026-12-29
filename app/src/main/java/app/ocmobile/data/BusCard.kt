package app.ocmobile.data

/** Legacy cleanup only: strips old bus-card payloads from saved chats. No bus access. */
object BusCard {
    private const val PREFIX = "<!--eliane-bus-card:v1:"
    private const val SUFFIX = "-->"
    fun strip(content: String): String {
        val start = content.indexOf(PREFIX)
        if (start < 0) return content
        val end = content.indexOf(SUFFIX, start + PREFIX.length)
        if (end < 0) return content.substring(0, start).trimEnd()
        return (content.substring(0, start) + content.substring(end + SUFFIX.length)).trim()
    }
}

package app.ocmobile.runtime

import app.ocmobile.Graph

/**
 * What is installed in the phone's Ubuntu, read straight from its files (no proot call): the agent is told
 * with every message, so it uses what is there instead of guessing and failing on a missing tool (issue #30).
 */
object Toolbox {
    private val TOOLS = listOf(
        "git", "rg", "curl", "wget", "ssh", "unzip", "zip", "jq", "sqlite3", "python3", "pip3", "node", "npm", "bun",
        "gcc", "g++", "make", "cmake", "java", "go", "rustc", "cargo",
    )
    private val DIRS = listOf("/usr/bin", "/usr/local/bin", "/bin", "/root/.bun/bin", "/root/.cargo/bin", "/usr/local/go/bin")

    @Volatile private var cached: Pair<Long, List<String>>? = null

    /** The tools from [TOOLS] found in the guest, looked up at most every 30 seconds. */
    fun installed(): List<String> {
        val now = System.currentTimeMillis()
        cached?.let { (t, l) -> if (now - t < 30_000) return l }
        val paths = Graph.paths
        val l = TOOLS.filter { t -> DIRS.any { d -> paths.host("$d/$t").exists() } }
        cached = now to l
        return l
    }

    fun forget() { cached = null }

    /** Dev tools (git, ripgrep, python3…) are in: the Server screen offers to update them instead. */
    fun devTools() = installed().let { "git" in it && "python3" in it }
    fun compilers() = installed().let { "gcc" in it && "make" in it }

    /** The line for the agent; null on a remote computer, which has its own. */
    fun instruction(): String? {
        if (Graph.devices.isRemote || !Graph.paths.localSupported) return null
        val have = installed()
        val missing = TOOLS.filter { it !in have && it in setOf("git", "rg", "curl", "python3", "node", "gcc", "make") }
        return buildString {
            append("The phone's Ubuntu (24.04, arm64, proot, you are root) has these tools installed: ") // i18n-ignore
            append(have.ifEmpty { listOf("only the base system") }.joinToString(", ")) // i18n-ignore
            append(".")
            if (missing.isNotEmpty()) append(" Not installed: ${missing.joinToString(", ")}. Install what you need with apt-get install -y before using it, instead of assuming it is there.") // i18n-ignore
        }
    }
}

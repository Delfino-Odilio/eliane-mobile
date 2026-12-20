package app.ocmobile.data

import app.ocmobile.api.Session
import java.util.Calendar

/**
 * "Reflect": what your chats over a week, a month or a year look like, counted on the phone from the chat
 * list alone (when each started, what kind it is, which folder). Nothing is sent anywhere; the written
 * summary is a normal chat you start yourself from the screen.
 */
object Reflect {
    class Stats(
        val days: Int,
        /** Chats started on each day, oldest first. */
        val perDay: IntArray,
        val total: Int,
        val activeDays: Int,
        /** Calendar.SUNDAY..SATURDAY, or null with no chats. */
        val topWeekday: Int?,
        val peakHour: Int?,
        val longestStreak: Int,
        val kinds: List<Pair<ChatKind, Int>>,
        val projects: List<Pair<String, Int>>,
        val titles: List<String>,
    )

    fun daysOf(period: String) = when (period) { "week" -> 7; "year" -> 365; else -> 30 }

    fun of(all: Collection<Session>, period: String, now: Long = System.currentTimeMillis()): Stats {
        val days = daysOf(period)
        val cal = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val start = cal.timeInMillis - (days - 1) * 86_400_000L
        val list = all.filter { it.parentID == null && it.time.created >= start }.sortedBy { it.time.created }
        val perDay = IntArray(days)
        val weekdays = IntArray(8)
        val hours = IntArray(24)
        val c = Calendar.getInstance()
        list.forEach { s ->
            val i = ((s.time.created - start) / 86_400_000L).toInt().coerceIn(0, days - 1)
            perDay[i]++
            c.timeInMillis = s.time.created
            weekdays[c.get(Calendar.DAY_OF_WEEK)]++
            hours[c.get(Calendar.HOUR_OF_DAY)]++
        }
        var streak = 0; var run = 0
        perDay.forEach { n -> run = if (n > 0) run + 1 else 0; streak = maxOf(streak, run) }
        return Stats(
            days = days,
            perDay = perDay,
            total = list.size,
            activeDays = perDay.count { it > 0 },
            topWeekday = (1..7).maxByOrNull { weekdays[it] }?.takeIf { weekdays[it] > 0 },
            peakHour = hours.indices.maxByOrNull { hours[it] }?.takeIf { hours[it] > 0 },
            longestStreak = streak,
            kinds = list.groupingBy { ChatKind.of(it) }.eachCount().toList().sortedByDescending { it.second },
            projects = list.filter { it.directory.isNotBlank() && it.directory.trimEnd('/') != CHAT_DIR }
                .groupingBy { it.directory.trimEnd('/').substringAfterLast('/') }.eachCount().toList().sortedByDescending { it.second }.take(5),
            titles = list.map { it.displayTitle }.filter { it.isNotBlank() },
        )
    }

    /** The message for "write my summary": the numbers and the chat names, for the model to put into words. */
    fun prompt(s: Stats, period: String): String = buildString {
        val span = when (period) { "week" -> "week"; "year" -> "year"; else -> "month" }
        appendLine("Look back at my last $span with you and sum it up in a few short paragraphs: what I was building or figuring out, what connected the chats, what I could do next. Plain words, no lists of numbers, no praise.") // i18n-ignore
        appendLine()
        appendLine("Chats: ${s.total}, on ${s.activeDays} of ${s.days} days, longest streak ${s.longestStreak} days.") // i18n-ignore
        if (s.kinds.isNotEmpty()) appendLine("Kinds: " + s.kinds.joinToString { "${it.first.name.lowercase()} ${it.second}" }) // i18n-ignore
        if (s.projects.isNotEmpty()) appendLine("Folders: " + s.projects.joinToString { "${it.first} ${it.second}" }) // i18n-ignore
        appendLine("Chat names:") // i18n-ignore
        s.titles.takeLast(120).forEach { appendLine("- $it") }
        // the app's language, so a Brazilian or Russian user doesn't get the summary in English
        when (I18n.code) { "pt" -> "Brazilian Portuguese"; "ru" -> "Russian"; "id" -> "Indonesian"; "zh" -> "Simplified Chinese"; else -> null }?.let { appendLine(); appendLine("Write it in $it.") } // i18n-ignore
    }
}

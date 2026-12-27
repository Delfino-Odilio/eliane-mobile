package app.ocmobile.data

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import app.ocmobile.Graph
import app.ocmobile.MainActivity
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.UUID

/** Plugin registry: real built-ins + honest prepared connectors (never faked as connected). */
object Plugins {
    data class Plugin(val id: String, val name: String, val category: String, val desc: String,
                      val real: Boolean, val needs: String)
    val catalog = listOf(
        Plugin("github", "GitHub", "Desenvolvimento", "Conta e repositórios já conectados no app.", true, ""),
        Plugin("arquivos", "Arquivos autorizados", "Produtividade", "Pasta escolhida por você (SAF), IA local com confirmação.", true, ""),
        Plugin("lembretes", "Lembretes e tarefas", "Produtividade", "Alarmes e notificações locais, sem internet.", true, ""),
        Plugin("conhecimento", "Base de conhecimento", "Produtividade", "Documentos autorizados pesquisáveis.", true, ""),
        Plugin("backup", "Backup e atualização", "Sistema", "Backup JSON e atualização pelo GitHub Releases.", true, ""),
        Plugin(ElianeModules.SCREEN_ID, "Assistente de tela (Controle do celular)", "Automação", "Módulo independente do Ônibus. Desligado por padrão: com a acessibilidade ativada por você, a Eliane lê a tela e mexe nos outros apps (abre, toca, rola, digita, print), confirmação obrigatória em ação sensível e botão Parar na tela.", true, ""),
        Plugin(ElianeModules.BUS_ID, "Ônibus Teresina (SIU)", "Transporte", "Módulo independente do Assistente de tela. Ônibus ao vivo do SIU Mobile/TACOM, ativo: pergunte naturalmente “qual ônibus tá perto de mim?” — cartão Controle de Ônibus com mapa e tabela, linha, destino, parada e alerta mesmo com o app fechado.", true, ""),
        Plugin("gmail", "Gmail", "Google", "Conector preparado.", false, "Depende de OAuth do Google com sua conta."),
        Plugin("calendar", "Google Calendar", "Google", "Conector preparado.", false, "Depende de OAuth do Google com sua conta."),
        Plugin("drive", "Google Drive", "Google", "Conector preparado.", false, "Depende de OAuth do Google com sua conta."),
        Plugin("gtasks", "Google Tasks", "Google", "Conector preparado.", false, "Depende de OAuth do Google com sua conta."),
        Plugin("telegram", "Telegram", "Comunicação", "Conector preparado.", false, "Depende de bot/API oficial configurado por você."),
        Plugin("whatsapp", "WhatsApp", "Comunicação", "Conector preparado.", false, "Depende de API oficial compatível e conta comercial."),
    )
    fun enabled(id: String): Boolean =
        // Phone control is opt-in twice over: off by default, never implied by absence from the off-list.
        if (id == PhoneControl.PLUGIN_ID) Graph.prefs.phoneControlOn
        else id !in Graph.prefs.elianePluginsOff.split(",").filter { it.isNotBlank() }
    fun setEnabled(id: String, on: Boolean) {
        if (id == PhoneControl.PLUGIN_ID) {
            Graph.prefs.phoneControlOn = on
            if (!on) runCatching { PhoneControl.stop() }
            return
        }
        val off = Graph.prefs.elianePluginsOff.split(",").filter { it.isNotBlank() }.toMutableSet()
        if (on) off.remove(id) else off.add(id)
        Graph.prefs.elianePluginsOff = off.joinToString(",")
        // Turning the bus plugin off/on must stop/revive the persistent alert machinery.
        if (id == ElianeModules.BUS_ID) runCatching { BusAlerts.reconcile() }
    }
    fun status(p: Plugin): String = when {
        !p.real -> p.needs
        p.id == PhoneControl.PLUGIN_ID && enabled(p.id) && !PhoneControl.serviceConnected() ->
            "Ligado, falta ativar a acessibilidade da Eliane"
        enabled(p.id) -> "Ativo neste aparelho"
        p.id == PhoneControl.PLUGIN_ID -> "Desligado por padrão"
        else -> "Desativado por você"
    }
}

data class Reminder(val id: String, val text: String, val at: Long, val repeat: String = "",
                    val done: Boolean = false, val priority: String = "normal")
data class TaskItem(val id: String, val text: String, val due: Long = 0, val priority: String = "normal",
                    val category: String = "", val project: String = "", val done: Boolean = false)
data class Automation(val id: String, val name: String, val trigger: String, val action: String,
                      val on: Boolean = true, val lastRun: Long = 0, val log: String = "")
data class KnowledgeDoc(val id: String, val name: String, val text: String, val added: Long)

object Centers {
    private fun arr(raw: String) = runCatching { JSONArray(raw.ifBlank { "[]" }) }.getOrDefault(JSONArray())
    fun reminders(): List<Reminder> = buildList { val a = arr(Graph.prefs.elianeReminders)
        for (i in 0 until a.length()) a.optJSONObject(i)?.let { add(Reminder(it.optString("id"), it.optString("text"), it.optLong("at"), it.optString("repeat"), it.optBoolean("done"), it.optString("priority", "normal"))) } }
    fun saveReminders(all: List<Reminder>) { val a = JSONArray(); all.forEach { a.put(JSONObject().put("id", it.id).put("text", it.text).put("at", it.at).put("repeat", it.repeat).put("done", it.done).put("priority", it.priority)) }; Graph.prefs.elianeReminders = a.toString() }
    fun addReminder(ctx: Context, text: String, at: Long, repeat: String = ""): Reminder {
        val r = Reminder("rem-" + UUID.randomUUID(), text.trim().take(300), at, repeat)
        saveReminders(reminders() + r); schedule(ctx, r); return r
    }
    fun updateReminder(ctx: Context, r: Reminder) { saveReminders(reminders().map { if (it.id == r.id) r else it }); if (!r.done && r.at > System.currentTimeMillis()) schedule(ctx, r) }
    fun removeReminder(id: String) = saveReminders(reminders().filter { it.id != id })

    fun schedule(ctx: Context, r: Reminder) {
        if (r.at <= System.currentTimeMillis()) return
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = PendingIntent.getBroadcast(ctx, r.id.hashCode(),
            Intent(ctx, ReminderReceiver::class.java).putExtra("id", r.id).putExtra("text", r.text),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        runCatching {
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms())
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.at, pi)
            else am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.at, pi)
        }
    }
    fun rescheduleAll(ctx: Context) = reminders().filter { !it.done }.forEach { schedule(ctx, it) }

    fun tasks(): List<TaskItem> = buildList { val a = arr(Graph.prefs.elianeTasks)
        for (i in 0 until a.length()) a.optJSONObject(i)?.let { add(TaskItem(it.optString("id"), it.optString("text"), it.optLong("due"), it.optString("priority", "normal"), it.optString("category"), it.optString("project"), it.optBoolean("done"))) } }
    fun saveTasks(all: List<TaskItem>) { val a = JSONArray(); all.forEach { a.put(JSONObject().put("id", it.id).put("text", it.text).put("due", it.due).put("priority", it.priority).put("category", it.category).put("project", it.project).put("done", it.done)) }; Graph.prefs.elianeTasks = a.toString() }
    fun addTask(text: String, due: Long = 0, priority: String = "normal", category: String = "", project: String = ""): TaskItem {
        val t = TaskItem("task-" + UUID.randomUUID(), text.trim().take(300), due, priority, category, project)
        saveTasks(tasks() + t); return t
    }

    fun automations(): List<Automation> = buildList { val a = arr(Graph.prefs.elianeAutomations)
        for (i in 0 until a.length()) a.optJSONObject(i)?.let { add(Automation(it.optString("id"), it.optString("name"), it.optString("trigger"), it.optString("action"), it.optBoolean("on", true), it.optLong("lastRun"), it.optString("log"))) } }
    fun saveAutomations(all: List<Automation>) { val a = JSONArray(); all.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("trigger", it.trigger).put("action", it.action).put("on", it.on).put("lastRun", it.lastRun).put("log", it.log)) }; Graph.prefs.elianeAutomations = a.toString() }
    fun addAutomation(name: String, trigger: String, action: String): Automation {
        val a = Automation("auto-" + UUID.randomUUID(), name.take(80), trigger.take(120), action.take(200))
        saveAutomations(automations() + a); return a
    }
    /** Runs safe local automations for [trigger]; returns human log lines. No external sends. */
    fun runAutomations(ctx: Context, trigger: String): List<String> {
        val out = mutableListOf<String>()
        val updated = automations().map { a ->
            if (!a.on || a.trigger != trigger) a else {
                val line = when {
                    a.action.startsWith("lembrete:") -> { addReminder(ctx, a.action.removePrefix("lembrete:").trim(), System.currentTimeMillis() + 3600_000); "Lembrete criado" }
                    a.action.startsWith("tarefa:") -> { addTask(a.action.removePrefix("tarefa:").trim()); "Tarefa criada" }
                    a.action == "resumo" -> "Resumo: ${tasks().count { !it.done }} tarefa(s) aberta(s), ${reminders().count { !it.done && it.at > System.currentTimeMillis() }} lembrete(s) futuro(s)"
                    else -> "Ação registrada (sem envio externo)"
                }
                out.add("${a.name}: $line")
                a.copy(lastRun = System.currentTimeMillis(), log = line)
            }
        }
        saveAutomations(updated); return out
    }

    fun knowledge(): List<KnowledgeDoc> = buildList { val a = arr(Graph.prefs.elianeKnowledge)
        for (i in 0 until a.length()) a.optJSONObject(i)?.let { add(KnowledgeDoc(it.optString("id"), it.optString("name"), it.optString("text"), it.optLong("added"))) } }
    fun saveKnowledge(all: List<KnowledgeDoc>) { val a = JSONArray(); all.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("text", it.text).put("added", it.added)) }; Graph.prefs.elianeKnowledge = a.toString() }
    fun addKnowledge(name: String, text: String): KnowledgeDoc {
        val d = KnowledgeDoc("doc-" + UUID.randomUUID(), name.take(120), text.take(60_000), System.currentTimeMillis())
        saveKnowledge(knowledge() + d); return d
    }
    /** Selective context: best matching excerpts with source name, capped. */
    fun knowledgeContext(message: String, cap: Int = 3): String {
        val words = Conversations.fold(message).split(Regex("[^a-z0-9]+")).filter { it.length >= 4 }.toSet()
        if (words.isEmpty()) return ""
        val hits = knowledge().map { d -> d to words.count { w -> Conversations.fold(d.text).contains(w) } }
            .filter { it.second > 0 }.sortedByDescending { it.second }.take(cap)
        if (hits.isEmpty()) return ""
        return " Documentos autorizados relevantes: " + hits.joinToString(" | ") { (d, _) ->
            val at = words.map { Conversations.fold(d.text).indexOf(it) }.filter { it >= 0 }.minOrNull() ?: 0
            "[${d.name}] " + d.text.substring((at - 80).coerceAtLeast(0), (at + 320).coerceAtMost(d.text.length)).replace(Regex("\\s+"), " ")
        }
    }

    /** Natural pt-BR reminder parse: "me lembre amanhã às 8 de estudar", "daqui a 2 horas …", "todo domingo …". */
    fun parseReminder(raw: String, now: Long = System.currentTimeMillis()): Pair<String, Long>? {
        val t = Conversations.fold(raw)
        if (!t.contains("lembr") && !t.contains("avise")) return null
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        var repeat = ""
        val inHours = Regex("daqui a (\\d+) horas?").find(t)?.groupValues?.get(1)?.toIntOrNull()
        val inMins = Regex("daqui a (\\d+) minutos?").find(t)?.groupValues?.get(1)?.toIntOrNull()
        val hour = Regex("(?:as|a) (\\d{1,2})(?::(\\d{2}))?\\s*(?:horas|h)?\\b").find(t)
        when {
            inHours != null -> cal.add(Calendar.HOUR_OF_DAY, inHours)
            inMins != null -> cal.add(Calendar.MINUTE, inMins)
            t.contains("amanha") -> { cal.add(Calendar.DAY_OF_YEAR, 1); cal.set(Calendar.HOUR_OF_DAY, hour?.groupValues?.get(1)?.toIntOrNull() ?: 8); cal.set(Calendar.MINUTE, hour?.groupValues?.get(2)?.toIntOrNull() ?: 0) }
            t.contains("todo dia") || t.contains("diariamente") -> { repeat = "daily"; cal.add(Calendar.DAY_OF_YEAR, 1); cal.set(Calendar.HOUR_OF_DAY, hour?.groupValues?.get(1)?.toIntOrNull() ?: 8); cal.set(Calendar.MINUTE, 0) }
            t.contains("domingo") -> { repeat = if (t.contains("todo")) "weekly" else ""; val d = (Calendar.SUNDAY - cal.get(Calendar.DAY_OF_WEEK) + 7) % 7; cal.add(Calendar.DAY_OF_YEAR, if (d == 0) 7 else d); cal.set(Calendar.HOUR_OF_DAY, hour?.groupValues?.get(1)?.toIntOrNull() ?: 8); cal.set(Calendar.MINUTE, 0) }
            hour != null -> { cal.set(Calendar.HOUR_OF_DAY, hour.groupValues[1].toInt()); cal.set(Calendar.MINUTE, hour.groupValues[2].toIntOrNull() ?: 0); if (cal.timeInMillis <= now) cal.add(Calendar.DAY_OF_YEAR, 1) }
            else -> cal.add(Calendar.HOUR_OF_DAY, 1)
        }
        val text = raw.replace(Regex("(?i)^(me\\s+)?(lembre|lembra|avise-me|avisa)(\\s+de)?\\s*"), "")
            .replace(Regex("(?i)\\b(amanhã|amanha|hoje|daqui a \\d+ (horas|minutos)|todo domingo|todo dia|às \\d{1,2}(:\\d{2})?( horas)?|as \\d{1,2}(:\\d{2})?( horas)?)\\b"), "")
            .trim().trim(',', ' ').ifBlank { "Lembrete" }
        return text to cal.timeInMillis
    }
    fun repeatOf(raw: String): String { val t = Conversations.fold(raw); return when {
        t.contains("todo dia") || t.contains("diariamente") -> "daily"
        t.contains("toda semana") || t.contains("todo domingo") -> "weekly"
        t.contains("todo mes") || t.contains("mensalmente") -> "monthly"
        else -> "" } }
}

/** Fires reminders with the app closed; snooze/done actions; reschedules repeats + boot. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) { Centers.rescheduleAll(ctx); return }
        val id = intent.getStringExtra("id") ?: return
        val r = Centers.reminders().firstOrNull { it.id == id } ?: return
        when (intent.action) {
            "app.ocmobile.REMINDER_DONE" -> Centers.updateReminder(ctx, r.copy(done = true)); 
            "app.ocmobile.REMINDER_SNOOZE" -> Centers.updateReminder(ctx, r.copy(at = System.currentTimeMillis() + 600_000))
            else -> {
                val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.createNotificationChannel(NotificationChannel("lembretes", "Lembretes da Eliane", NotificationManager.IMPORTANCE_HIGH))
                fun act(action: String, code: Int) = PendingIntent.getBroadcast(ctx, code,
                    Intent(ctx, ReminderReceiver::class.java).setAction(action).putExtra("id", id),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                val open = PendingIntent.getActivity(ctx, id.hashCode(), Intent(ctx, MainActivity::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                nm.notify(id.hashCode(), NotificationCompat.Builder(ctx, "lembretes")
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle("Lembrete da Eliane").setContentText(r.text)
                    .setContentIntent(open).setAutoCancel(true)
                    .addAction(0, "Concluir", act("app.ocmobile.REMINDER_DONE", id.hashCode() + 1))
                    .addAction(0, "Adiar 10 min", act("app.ocmobile.REMINDER_SNOOZE", id.hashCode() + 2))
                    .build())
                if (r.repeat.isNotBlank()) {
                    val cal = Calendar.getInstance().apply { timeInMillis = r.at }
                    when (r.repeat) { "daily" -> cal.add(Calendar.DAY_OF_YEAR, 1); "weekly" -> cal.add(Calendar.DAY_OF_YEAR, 7); "monthly" -> cal.add(Calendar.MONTH, 1) }
                    Centers.updateReminder(ctx, r.copy(at = cal.timeInMillis))
                }
            }
        }
    }
}

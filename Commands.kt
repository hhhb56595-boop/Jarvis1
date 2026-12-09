package com.jarvis.assistant

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Commands are recognised by this local, deterministic parser only. AI output is never executed. */
sealed interface Command {
    data class OpenApp(val query: String) : Command
    data class Remember(val text: String) : Command
    data class Forget(val query: String) : Command
    data class SetName(val name: String) : Command
    data class AddReminder(val text: String, val at: Long) : Command
    data class CancelReminder(val query: String) : Command
    data object ListReminders : Command
    data object ListMemories : Command
    data class Invalid(val message: String) : Command
}

object CommandParser {
    private val I = RegexOption.IGNORE_CASE

    fun parse(input: String, now: ZonedDateTime): Command? {
        var s = input.trim().trimEnd('.', '!', '?').replace(Regex("\\s+"), " ")
        s = s.replace(Regex("^jarvis[, ]+", I), "").replace(Regex("^please\\s+", I), "").trim()
        if (s.isEmpty()) return null

        Regex("^(?:open|launch)\\s+(?:the\\s+|my\\s+)?(.+?)(?:\\s+app|\\s+application)?$", I).find(s)
            ?.let { return Command.OpenApp(it.groupValues[1].trim()) }

        Regex("^(?:what do you remember|what do you know about me|show (?:my )?memor(?:y|ies)|list (?:my )?memor(?:y|ies))", I)
            .find(s)?.let { return Command.ListMemories }

        Regex("^(?:cancel|delete|remove)\\s+(?:my\\s+|the\\s+)?reminder(?:\\s+(?:to|about|for))?\\s*(.*)$", I).find(s)
            ?.let { return Command.CancelReminder(it.groupValues[1].trim()) }

        if (!Regex("^remind me", I).containsMatchIn(s) &&
            Regex("^(?:show|list|view|read)\\b.*\\breminders?\\b|^what(?:'s| is| are)\\b.*\\breminders?\\b|^(?:do i have|any)\\b.*\\breminders?\\b|^upcoming reminders", I).containsMatchIn(s)
        ) return Command.ListReminders

        Regex("^(?:remind me|set (?:a )?reminder)\\b(.*)$", I).find(s)
            ?.let { return parseReminder(it.groupValues[1], now) }

        Regex("^(?:forget|delete memory|remove memory)(?:\\s+(?:that|about))?\\s+(.+)$", I).find(s)
            ?.let { return Command.Forget(it.groupValues[1].trim()) }

        Regex("^(?:call me|my name is)\\s+(.+)$", I).find(s)
            ?.let { return Command.SetName(it.groupValues[1].trim().replaceFirstChar { c -> c.uppercase() }) }

        Regex("^(?:remember|save|note)(?:\\s+that)?\\s+(.{3,})$", I).find(s)
            ?.let { return Command.Remember(it.groupValues[1].trim()) }

        return null
    }

    private fun parseReminder(rest: String, now: ZonedDateTime): Command {
        var r = " ${rest.trim()} "
        val zone = now.zone
        val today = now.toLocalDate()
        var date: LocalDate? = null
        var time: LocalTime? = null
        var hasMeridiem = false
        var tonight = false
        var relMinutes: Long? = null

        Regex("\\bin\\s+(\\d+|an?)\\s*(minutes?|mins?|hours?|hrs?|days?)\\b", I).find(r)?.let { m ->
            val n = m.groupValues[1].toLongOrNull() ?: 1L
            val unit = m.groupValues[2].lowercase()
            relMinutes = n * when { unit.startsWith("m") -> 1L; unit.startsWith("h") -> 60L; else -> 1440L }
            r = r.replace(m.value, " ")
        }

        if (relMinutes == null) {
            val a = Regex("\\bat\\s+(\\d{1,2})(?::(\\d{2}))?\\s*(a\\.?m\\.?|p\\.?m\\.?)?(?![\\d:])", I)
            val b = Regex("\\b(\\d{1,2})(?::(\\d{2}))?\\s*(a\\.?m\\.?|p\\.?m\\.?)(?![a-z])", I)
            val c = Regex("\\b(\\d{1,2}):(\\d{2})()(?!\\d)", I)
            val m = a.find(r) ?: b.find(r) ?: c.find(r)
            if (m != null) {
                var h = m.groupValues[1].toInt()
                val min = m.groupValues[2].ifEmpty { "0" }.toInt()
                val mer = m.groupValues[3].lowercase()
                if (mer.isNotEmpty()) {
                    hasMeridiem = true
                    if (mer.startsWith("p") && h < 12) h += 12
                    if (mer.startsWith("a") && h == 12) h = 0
                }
                if (h !in 0..23 || min !in 0..59) return Command.Invalid("That doesn't look like a valid time. Try “remind me to study at 7 PM”.")
                time = LocalTime.of(h, min)
                r = r.replace(m.value, " ")
            } else Regex("\\bat\\s+noon\\b", I).find(r)?.let { time = LocalTime.NOON; hasMeridiem = true; r = r.replace(it.value, " ") }
        }

        Regex("\\bday after tomorrow\\b", I).find(r)?.let { date = today.plusDays(2); r = r.replace(it.value, " ") }
        Regex("\\btomorrow\\b", I).find(r)?.let { date = today.plusDays(1); r = r.replace(it.value, " ") }
        Regex("\\btonight\\b", I).find(r)?.let { date = today; tonight = true; r = r.replace(it.value, " ") }
        Regex("\\btoday\\b", I).find(r)?.let { date = today; r = r.replace(it.value, " ") }
        Regex("\\b(?:on\\s+)?(monday|tuesday|wednesday|thursday|friday|saturday|sunday)\\b", I).find(r)?.let {
            val dow = DayOfWeek.valueOf(it.groupValues[1].uppercase(Locale.ROOT))
            var d = today.plusDays(1)
            while (d.dayOfWeek != dow) d = d.plusDays(1)
            date = d; r = r.replace(it.value, " ")
        }

        val at: ZonedDateTime
        if (relMinutes != null) {
            at = now.plusMinutes(relMinutes!!)
        } else {
            if (time == null && date == null)
                return Command.Invalid("When should I remind you? For example: “remind me to study at 7 PM”.")
            var t = time ?: LocalTime.of(9, 0)
            if (tonight && !hasMeridiem && t.hour in 1..11) t = t.plusHours(12)
            if (date != null) {
                at = date!!.atTime(t).atZone(zone)
            } else {
                var dt = today.atTime(t).atZone(zone)
                if (!dt.isAfter(now)) {
                    val alt = dt.plusHours(12)
                    dt = if (!hasMeridiem && t.hour < 12 && alt.isAfter(now)) alt else dt.plusDays(1)
                }
                at = dt
            }
        }
        if (!at.isAfter(now)) return Command.Invalid("That time has already passed. Tell me a time in the future.")
        if (at.isAfter(now.plusYears(1))) return Command.Invalid("I can only set reminders up to a year ahead.")

        var text = r.trim().replace(Regex("\\s+"), " ")
        text = text.replace(Regex("^(?:me\\s+)?(?:to|that|about)\\s+", I), "")
            .replace(Regex("\\s+(?:at|on|in|by)$", I), "").trim(' ', ',', '.')
        if (text.isBlank()) text = "Reminder"
        return Command.AddReminder(text.replaceFirstChar { it.uppercase() }, at.toInstant().toEpochMilli())
    }
}

data class AppTarget(val label: String, val intent: Intent)

object AppLauncher {
    private val known: Map<String, List<String>> = mapOf(
        "youtube" to listOf("com.google.android.youtube"),
        "chrome" to listOf("com.android.chrome"),
        "whatsapp" to listOf("com.whatsapp", "com.whatsapp.w4b"),
        "instagram" to listOf("com.instagram.android"),
        "gmail" to listOf("com.google.android.gm"),
        "maps" to listOf("com.google.android.apps.maps"),
        "photos" to listOf("com.google.android.apps.photos"),
        "play store" to listOf("com.android.vending"),
        "spotify" to listOf("com.spotify.music"),
        "telegram" to listOf("org.telegram.messenger"),
        "facebook" to listOf("com.facebook.katana"),
        "x" to listOf("com.twitter.android"),
        "twitter" to listOf("com.twitter.android")
    )
    private val aliases = mapOf(
        "you tube" to "youtube", "google chrome" to "chrome", "browser" to "chrome", "whats app" to "whatsapp",
        "insta" to "instagram", "google play" to "play store", "playstore" to "play store",
        "setting" to "settings", "phone settings" to "settings", "google maps" to "maps"
    )

    @Suppress("DEPRECATION")
    fun resolve(ctx: Context, raw: String): AppTarget? {
        val pm = ctx.packageManager
        var q = raw.lowercase().trim()
        q = aliases[q] ?: q
        if (q == "settings") return AppTarget("Settings", Intent(Settings.ACTION_SETTINGS))
        known[q]?.forEach { pkg ->
            pm.getLaunchIntentForPackage(pkg)?.let { return AppTarget(q.replaceFirstChar { c -> c.uppercase() }, it) }
        }
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = try { pm.queryIntentActivities(main, 0) } catch (e: Exception) { emptyList() }
        val labelled = apps.map { it to it.loadLabel(pm).toString() }
        val best = labelled.firstOrNull { it.second.equals(q, true) }
            ?: labelled.firstOrNull { it.second.startsWith(q, true) }
            ?: labelled.firstOrNull { q.length >= 3 && it.second.contains(q, true) }
            ?: return null
        val launch = pm.getLaunchIntentForPackage(best.first.activityInfo.packageName) ?: return null
        return AppTarget(best.second, launch)
    }
}

fun fmtWhen(ms: Long): String {
    val z = ZoneId.systemDefault()
    val dt = Instant.ofEpochMilli(ms).atZone(z)
    val d = dt.toLocalDate(); val today = LocalDate.now(z)
    val time = dt.format(DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()))
    return when (d) {
        today -> "today at $time"
        today.plusDays(1) -> "tomorrow at $time"
        else -> dt.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault())) + " at $time"
    }
}

package com.jarvis.assistant

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

data class Turn(val fromUser: Boolean, val text: String)
data class AiContext(val userName: String, val memories: List<String>, val now: ZonedDateTime)

interface AiProvider {
    suspend fun reply(history: List<Turn>, ctx: AiContext): Result<String>
}

/** Built-in rule-based brain. Works with no internet and no key. */
object OfflineProvider : AiProvider {
    private val jokes = listOf(
        "Why do programmers prefer dark mode? Because light attracts bugs.",
        "I would tell you a UDP joke, but you might not get it.",
        "There are ten kinds of people: those who understand binary, and those who don't.",
        "My battery is at one percent, but my enthusiasm is fully charged.",
        "Why did the phone wear glasses? It lost its contacts."
    )

    override suspend fun reply(history: List<Turn>, ctx: AiContext): Result<String> = runCatching {
        respond(history, ctx)
    }

    private fun respond(history: List<Turn>, ctx: AiContext): String {
        val raw = history.lastOrNull { it.fromUser }?.text ?: ""
        val t = raw.lowercase().trim().trimEnd('.', '!', '?')
        val who = if (ctx.userName.isBlank()) "" else ", ${ctx.userName}"

        val lastBot = history.lastOrNull { !it.fromUser }?.text
        if (t in setOf("another one", "again", "one more", "another") && lastBot != null && jokes.contains(lastBot))
            return jokes[(jokes.indexOf(lastBot) + 1) % jokes.size]

        Regex("(-?\\d+(?:\\.\\d+)?)\\s*(\\+|-|x|\\*|×|/|÷|plus|minus|times|multiplied by|divided by|over)\\s*(-?\\d+(?:\\.\\d+)?)")
            .find(t)?.takeIf { t.length < 60 }?.let { m ->
                val a = m.groupValues[1].toDouble(); val b = m.groupValues[3].toDouble()
                val v = when (m.groupValues[2]) {
                    "+", "plus" -> a + b
                    "-", "minus" -> a - b
                    "x", "*", "×", "times", "multiplied by" -> a * b
                    else -> { if (b == 0.0) return "I can't divide by zero$who."; a / b }
                }
                val out = if (v == Math.floor(v) && Math.abs(v) < 1e12) v.toLong().toString()
                else String.format(Locale.US, "%.4f", v).trimEnd('0').trimEnd('.')
                return "That comes to $out."
            }

        if (Regex("\\b(what|tell).*\\btime\\b|^time$").containsMatchIn(t))
            return "It's ${ctx.now.format(DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()))}."
        if (Regex("\\b(date|day is it|today's date|what day)\\b").containsMatchIn(t))
            return "Today is ${ctx.now.format(DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", Locale.getDefault()))}."
        if (Regex("^(hi|hello|hey|good (morning|afternoon|evening))\\b").containsMatchIn(t))
            return "Hello$who. How can I help?"
        if (t.contains("how are you")) return "All systems nominal$who. Thank you for asking. How can I help?"
        if (Regex("who are you|your name|what are you").containsMatchIn(t))
            return "I'm JARVIS, your personal voice assistant. Right now I'm running in offline mode."
        if (Regex("what can you do|\\bhelp\\b|capabilities").containsMatchIn(t))
            return "I can open apps (“open YouTube”), set reminders (“remind me to study at 7 PM”), " +
                "remember things (“remember that my exam is on Friday”), and chat. " +
                "For richer conversation, add a Claude API key in Settings."
        if (Regex("^(thanks|thank you|cheers)").containsMatchIn(t)) return "You're welcome$who."
        if (t.contains("joke")) return jokes.random()
        if (Regex("^(bye|goodbye|good night|see you)").containsMatchIn(t)) return "Goodbye$who. I'll be here when you need me."
        if (Regex("my name|who am i").containsMatchIn(t))
            return if (ctx.userName.isBlank()) "I don't know your name yet. Say “call me” followed by your name." else "You're ${ctx.userName}."

        val stop = setOf("what", "that", "this", "with", "have", "does", "your", "about", "remember", "know", "tell", "which", "when", "where")
        val words = t.split(Regex("\\W+")).filter { it.length > 3 && it !in stop }
        if (t.startsWith("what") || t.startsWith("do you") || t.contains("remember")) {
            val hits = ctx.memories.filter { m -> words.any { w -> m.contains(w, true) } }.take(3)
            if (hits.isNotEmpty()) return "Here's what you told me: " + hits.joinToString("; ") + "."
        }
        return "I'm in offline mode, so my conversation is limited. I can still open apps, set reminders and " +
            "remember things for you. To chat more freely, add a Claude API key in Settings."
    }
}

/** Optional online provider. Needs the user's own API key; calls api.anthropic.com directly. */
class ClaudeProvider(private val key: String, private val model: String) : AiProvider {

    private fun systemPrompt(ctx: AiContext): String = buildString {
        append("You are JARVIS, a personal voice assistant on the user's Android phone with a calm, polite, friendly, slightly futuristic personality. ")
        append("Your replies are spoken aloud, so keep them concise (1 to 3 sentences unless asked for more) and use plain text with no markdown, lists or emoji. ")
        append("You cannot open apps or set reminders yourself; the app handles commands such as “open YouTube” or “remind me to X at 7 PM” separately, so if asked, tell the user to say those phrases. ")
        append("Never claim to have performed an action on the phone. ")
        if (ctx.userName.isNotBlank()) append("The user's name is ${ctx.userName}. ")
        append("Current time: ${ctx.now.format(DateTimeFormatter.ofPattern("EEEE d MMMM yyyy, h:mm a"))}. ")
        if (ctx.memories.isNotEmpty()) append("Things the user asked you to remember: " + ctx.memories.joinToString("; ") + ". ")
    }

    override suspend fun reply(history: List<Turn>, ctx: AiContext): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val norm = mutableListOf<Pair<String, String>>()
            for (t in history) {
                val role = if (t.fromUser) "user" else "assistant"
                if (norm.isNotEmpty() && norm.last().first == role)
                    norm[norm.lastIndex] = role to (norm.last().second + "\n" + t.text)
                else norm.add(role to t.text)
            }
            while (norm.isNotEmpty() && norm.first().first != "user") norm.removeAt(0)
            if (norm.isEmpty()) error("nothing to send")
            val msgs = JSONArray()
            norm.forEach { msgs.put(JSONObject().put("role", it.first).put("content", it.second)) }
            val body = JSONObject().put("model", model).put("max_tokens", 400)
                .put("system", systemPrompt(ctx)).put("messages", msgs)

            val conn = (URL("https://api.anthropic.com/v1/messages").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"; connectTimeout = 15000; readTimeout = 30000; doOutput = true
                setRequestProperty("content-type", "application/json")
                setRequestProperty("x-api-key", key)
                setRequestProperty("anthropic-version", "2023-06-01")
            }
            try {
                conn.outputStream.use { it.write(body.toString().toByteArray()) }
                val code = conn.responseCode
                val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code !in 200..299) {
                    val msg = runCatching { JSONObject(text).getJSONObject("error").getString("message") }.getOrDefault("HTTP $code")
                    throw IOException(when (code) {
                        401 -> "the API key was rejected"
                        403 -> "the API key isn't allowed to do that"
                        404 -> "model not found — check the model name in Settings"
                        429 -> "rate or usage limit reached"
                        else -> msg
                    })
                }
                val content = JSONObject(text).getJSONArray("content")
                val out = StringBuilder()
                for (i in 0 until content.length()) {
                    val b = content.getJSONObject(i)
                    if (b.optString("type") == "text") out.append(b.getString("text"))
                }
                out.toString().trim().ifEmpty { throw IOException("empty response") }
            } finally { conn.disconnect() }
        }.recoverCatching { e ->
            throw when (e) {
                is UnknownHostException, is ConnectException, is SocketTimeoutException ->
                    IOException("no internet connection or the server timed out")
                else -> e
            }
        }
    }
}

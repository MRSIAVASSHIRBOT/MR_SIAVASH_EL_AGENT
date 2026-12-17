package ir.mrsiavash.elagent

import java.util.Locale

/**
 * Converts natural Persian/English phrases into a small set of explicit app capabilities.
 * Unknown phrases are questions for the assistant, never shell commands or arbitrary intents.
 */
object VoiceIntentResolver {
    private val browserPhrases = setOf(
        "مرورگر را باز کن", "مرورگر باز کن", "اینترنت را باز کن", "برو توی اینترنت",
        "وب را باز کن", "باز کردن مرورگر", "مرورگر را اجرا کن",
        "open browser", "open the browser", "launch browser", "start browser"
    )
    private val chatPhrases = setOf(
        "چت جی پی تی را باز کن", "چت جی پی تی باز کن", "چت جی پی تی را اجرا کن",
        "open chatgpt", "open chat gpt", "launch chatgpt", "start chatgpt"
    )
    private val fatherCallPhrases = setOf(
        "با پدر تماس بگیر", "با پدرم تماس بگیر", "به پدر زنگ بزن", "به پدرم زنگ بزن",
        "با بابا تماس بگیر", "با بابام تماس بگیر", "به بابا زنگ بزن", "به بابام زنگ بزن",
        "با پدر تماس بگیر لطفا", "با بابا تماس بگیر لطفا", "call father", "call dad"
    )
    private val timePhrases = setOf(
        "ساعت چنده", "ساعت چند است", "ساعت چند هست", "ساعت چند هستش",
        "الان ساعت چنده", "الان ساعت چند است", "زمان فعلی", "زمان الان چنده",
        "ساعت را بگو", "what time is it", "tell me the time", "what is the time"
    )
    private val datePhrases = setOf(
        "امروز چندمه", "تاریخ امروز", "تاریخ امروز چیه", "تاریخ امروز چندمه",
        "امروز چه تاریخیه", "تاریخ چندمه", "امروز تاریخ چنده",
        "what is today's date", "what's the date", "what is the date today"
    )
    private val weekdayPhrases = setOf(
        "امروز چه روزیه", "امروز چندشنبه است", "امروز چند شنبه است",
        "امروز چندشنبه هست", "امروز چندشنبه هستش", "روز هفته چیه",
        "امروز چه روزی است", "what day is it", "what day is today"
    )
    private val batteryPhrases = setOf(
        "باتری چقدره", "شارژ باتری چقدره", "درصد باتری", "وضعیت باتری",
        "باتری چند درصده", "battery level", "battery percentage"
    )

    /** Returns the natural-language question following an explicit "ask the assistant" phrase. */
    fun extractAssistantQuestion(transcript: String): String? {
        val normalized = normalize(transcript)
        val prefixes = listOf(
            "ازش دستیار بپرس ",
            "از دستیار بپرس ",
            "از دستیار سوال کن ",
            "از دستیار سؤال کن ",
            "از هوش مصنوعی بپرس ",
            "از هوش مصنوعی سوال کن ",
            "از هوش مصنوعی سؤال کن ",
            "از ai بپرس ",
            "از چت جی پی تی بپرس ",
            "ask the assistant ",
            "ask assistant ",
            "ask ai ",
            "ask chatgpt "
        )
        val prefix = prefixes.firstOrNull { normalized.startsWith(it) } ?: return null
        val question = normalized.removePrefix(prefix).trim().removePrefix("که ").trim()
        return question.takeIf { it.length in 2..4_000 }
    }

    /** Resolves only app capabilities implemented by this app. No arbitrary Android or shell command. */
    fun resolve(transcript: String): String? {
        val command = normalize(transcript)
        if (command.isEmpty() || command.length > 160) return null

        return when {
            command in fatherCallPhrases && hasWakeWord(transcript) -> "call_father"
            command in browserPhrases -> "browser"
            command in chatPhrases -> "chatgpt"
            command in timePhrases || command.matches(Regex("^(الان )?ساعت چند(ه| است| هست| هستش)$")) -> "time"
            command in datePhrases -> "date"
            command in weekdayPhrases || command.matches(Regex("^امروز چند\\s*شنبه( است| هست| هستش)?$")) -> "weekday"
            command in batteryPhrases -> "battery"
            else -> null
        }
    }

    private fun hasWakeWord(transcript: String): Boolean {
        val raw = transcript.lowercase(Locale.ROOT)
            .replace("ي", "ی")
            .replace("ى", "ی")
            .replace("‌", " ")
            .trim()
        return listOf("سیا", "سيا", "سیاوش", "sia").any { prefix ->
            raw == prefix ||
                raw.startsWith("$prefix ") ||
                raw.startsWith("$prefix،") ||
                raw.startsWith("$prefix,") ||
                raw.startsWith("$prefix:")
        }
    }

    internal fun normalize(transcript: String): String {
        var command = transcript.lowercase(Locale.ROOT)
            .replace("ي", "ی")
            .replace("ى", "ی")
            .replace("ك", "ک")
            .replace("‌", " ")
            .replace(Regex("[!?؟،,.؛:]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

        listOf("سیا ", "سيا ", "سیاوش ", "sia ").firstOrNull { command.startsWith(it) }?.let {
            command = command.removePrefix(it).trim()
        }
        listOf("لطفاً ", "لطفا ", "خواهش می‌کنم ").firstOrNull { command.startsWith(it) }?.let {
            command = command.removePrefix(it).trim()
        }

        // Treat colloquial "رو" as an independent word only.
        return Regex("(^|\\s)رو(?=\\s|$)").replace(command) { match ->
            match.groupValues[1] + "را"
        }.replace(Regex("\\s+"), " ").trim()
    }
}

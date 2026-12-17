package ir.mrsiavash.elagent

import java.util.Locale

/** Resolves supported voice intents; unknown speech is handed to the AI planner, never executed as code. */
object VoiceIntentResolver {
    private val wakePrefixes = listOf("سیا ", "سيا ", "سیاوش ")
    private val browserPhrases = setOf(
        "مرورگر رو باز کن", "مرورگر را باز کن", "مرورگر باز کن",
        "اینترنت رو باز کن", "اینترنت را باز کن", "برو توی اینترنت",
        "وب رو باز کن", "open browser", "open the browser", "launch browser", "start browser"
    )
    private val chatPhrases = setOf(
        "چت جی پی تی رو باز کن", "چت جی پی تی را باز کن", "چت جی پی تی باز کن",
        "چت جی پی تی رو اجرا کن", "open chatgpt", "open chat gpt",
        "launch chatgpt", "start chatgpt"
    )
    private val fatherCallPhrases = setOf(
        "با پدر تماس بگیر", "با پدرم تماس بگیر", "به پدر زنگ بزن", "به پدرم زنگ بزن",
        "با بابا تماس بگیر", "با بابام تماس بگیر", "به بابا زنگ بزن", "به بابام زنگ بزن",
        "call father", "call dad"
    )
    private val timePhrases = setOf("ساعت چنده", "ساعت چند است", "ساعت رو بگو", "زمان فعلی", "what time is it", "tell me the time")
    private val datePhrases = setOf("امروز چندمه", "تاریخ امروز", "امروز چه تاریخیه", "what is today's date", "what's the date")
    private val weekdayPhrases = setOf("امروز چه روزیه", "امروز چندشنبه است", "روز هفته چیه", "what day is it", "what day is today")
    private val batteryPhrases = setOf("باتری چقدره", "شارژ باتری چقدره", "درصد باتری", "وضعیت باتری", "battery level", "battery percentage")

    fun resolve(transcript: String): String? {
        var command = transcript.lowercase(Locale.ROOT)
            .replace("ي", "ی")
            .replace("ى", "ی")
            .replace("ك", "ک")
            .replace("‌", " ")
            .replace(Regex("[!?؟،,.؛:]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (command.isEmpty() || command.length > 160) return null

        wakePrefixes.firstOrNull { command.startsWith(it) }?.let {
            command = command.removePrefix(it).trim()
        }
        listOf("لطفاً ", "لطفا ", "خواهش می‌کنم ").firstOrNull { command.startsWith(it) }?.let {
            command = command.removePrefix(it).trim()
        }
        // Normalize colloquial "رو" only as a standalone word; do not corrupt words like "روزیه".
        command = Regex("(^|\\s)رو(?=\\s|$)").replace(command) { match ->
            match.groupValues[1] + "را"
        }.replace(Regex("\\s+"), " ").trim()

        return when {
            command in fatherCallPhrases -> "call_father"
            command in browserPhrases -> "browser"
            command in chatPhrases -> "chatgpt"
            command in timePhrases -> "time"
            command in datePhrases -> "date"
            command in weekdayPhrases -> "weekday"
            command in batteryPhrases -> "battery"
            else -> null
        }
    }
}
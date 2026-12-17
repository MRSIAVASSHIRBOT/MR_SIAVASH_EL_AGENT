package ir.mrsiavash.elagent

import java.util.Locale

/**
 * Interprets natural Persian/English phrasing for implemented app capabilities.
 * This is intent parsing, not an enumerated list of complete allowed sentences.
 * Unknown phrases are questions for the assistant, never shell commands or arbitrary intents.
 */
object VoiceIntentResolver {
    private val browserRequest = Regex(
        "^(?:مرورگر|اینترنت|وب)(?: را)? (?:باز کن|بازش کن|اجرا کن|راه اندازی کن)$"
    )
    private val browserReverseRequest = Regex(
        "^(?:باز کن|بازش کن|اجرا کن) (?:مرورگر|اینترنت|وب)$"
    )
    private val browserEnglishRequest = Regex(
        "^(?:open|launch|start) (?:the )?(?:browser|web browser)$"
    )
    private val chatGptRequest = Regex(
        "^(?:چت جی پی تی|چت جیپیتی|chat ?gpt)(?: را)? (?:باز کن|بازش کن|اجرا کن|راه اندازی کن)$"
    )
    private val chatGptEnglishRequest = Regex(
        "^(?:open|launch|start) (?:the )?chat ?gpt$"
    )
    private val fatherCallRequest = Regex(
        "^(?:با (?:پدرم?|بابام?) تماس بگیر|به (?:پدرم?|بابام?) زنگ بزن|call (?:my )?(?:father|dad))$"
    )
    private val timeRequest = Regex(
        "^(?:الان )?(?:ساعت چند(?:ه| است| هست| هستش)?|زمان فعلی|زمان الان چنده|what time is it|tell me the time|what is the time)$"
    )
    private val dateRequest = Regex(
        "^(?:امروز چندمه|تاریخ امروز(?: چیه| چندمه)?|امروز چه تاریخیه|تاریخ چندمه|امروز تاریخ چنده|what is today's date|what's the date|what is the date today)$"
    )
    private val weekdayRequest = Regex(
        "^(?:امروز چه روزیه|امروز چند\\s*شنبه(?: است| هست| هستش)?|روز هفته چیه|امروز چه روزی است|what day is it|what day is today)$"
    )
    private val batteryRequest = Regex(
        "^(?:باتری چقدره|شارژ باتری چقدره|درصد باتری|وضعیت باتری|باتری چند درصده|battery level|battery percentage)$"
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

    /** Resolves implemented capabilities without requiring users to memorize exact full phrases. */
    fun resolve(transcript: String): String? {
        val command = normalize(transcript)
        if (command.isEmpty() || command.length > 160) return null

        return when {
            fatherCallRequest.matches(command) && hasWakeWord(transcript) -> "call_father"
            browserRequest.matches(command) ||
                browserReverseRequest.matches(command) ||
                command == "برو توی اینترنت" ||
                command == "برو اینترنت" ||
                browserEnglishRequest.matches(command) -> "browser"
            chatGptRequest.matches(command) || chatGptEnglishRequest.matches(command) -> "chatgpt"
            timeRequest.matches(command) -> "time"
            dateRequest.matches(command) -> "date"
            weekdayRequest.matches(command) -> "weekday"
            batteryRequest.matches(command) -> "battery"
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

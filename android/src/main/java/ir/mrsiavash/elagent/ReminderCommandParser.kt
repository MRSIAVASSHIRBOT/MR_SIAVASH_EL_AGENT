package ir.mrsiavash.elagent

data class ReminderDraft(val delayMillis: Long, val message: String)

/**
 * Parses only explicit owner-addressed relative reminders.
 * Delays are bounded to one minute through seven days.
 */
object ReminderCommandParser {
    private const val MIN_DELAY_MILLIS = 60_000L
    private const val MAX_DELAY_MILLIS = 7L * 24L * 60L * 60L * 1000L
    private const val MAX_MESSAGE_LENGTH = 120

    private val persianFirst = Regex(
        "^(?:به من )?(\\d{1,5})\\s*(دقیقهٔ?|ساعت|روز)\\s*(?:دیگه|بعد)\\s*(?:یادم بنداز|یادم بیار|یادآوری کن)\\s+(.+)$"
    )
    private val persianSecond = Regex(
        "^(?:یادم بنداز|یادم بیار|یادآوری کن)\\s+(?:که )?(\\d{1,5})\\s*(دقیقهٔ?|ساعت|روز)\\s*(?:دیگه|بعد)\\s+(.+)$"
    )
    private val english = Regex(
        "^remind me in (\\d{1,5})\\s+(minutes?|hours?|days?)\\s+(?:to )?(.+)$"
    )

    fun parse(transcript: String): ReminderDraft? {
        if (!VoiceIntentResolver.hasWakeWord(transcript) || transcript.length > 240) return null

        val command = normalizeDigits(VoiceIntentResolver.normalize(transcript))
        val match = persianFirst.matchEntire(command)
            ?: persianSecond.matchEntire(command)
            ?: english.matchEntire(command)
            ?: return null

        val amount = match.groupValues[1].toLongOrNull() ?: return null
        if (amount <= 0L) return null

        val unit = match.groupValues[2]
        val delay = when (unit) {
            "دقیقه", "دقیقهٔ", "minute", "minutes" -> amount * 60_000L
            "ساعت", "hour", "hours" -> amount * 60L * 60_000L
            "روز", "day", "days" -> amount * 24L * 60L * 60_000L
            else -> return null
        }
        if (delay !in MIN_DELAY_MILLIS..MAX_DELAY_MILLIS) return null

        val message = match.groupValues[3].trim().trimEnd('.', '!', '?', '؟', '،', ',').trim()
        if (message.length !in 2..MAX_MESSAGE_LENGTH) return null
        return ReminderDraft(delay, message)
    }

    private fun normalizeDigits(value: String): String = buildString(value.length) {
        value.forEach { ch ->
            when (ch) {
                in '۰'..'۹' -> append(('0'.code + (ch.code - '۰'.code)).toChar())
                in '٠'..'٩' -> append(('0'.code + (ch.code - '٠'.code)).toChar())
                else -> append(ch)
            }
        }
    }
}

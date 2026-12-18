package ir.mrsiavash.elagent

import java.util.Locale

/**
 * Resolves explicit, local device intents. Unknown phrases remain questions and are never
 * converted into shell commands or arbitrary Android intents.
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
    private val contactCallRequest = Regex(
        "^(?:با|به) (.+?) (?:تماس بگیر|زنگ بزن|تلفن کن)$"
    )
    private val contactCallEnglishRequest = Regex(
        "^(?:call|phone) (?:my )?(.+)$"
    )
    private val appOpenRequest = Regex(
        "^(?:(?:برنامه|اپلیکیشن|اپ) )?(.+?) (?:را )?(?:باز کن|بازش کن|اجرا کن|راه اندازی کن|بالا بیار)$"
    )
    private val appOpenEnglishRequest = Regex(
        "^(?:open|launch|start) (?:the )?(.+)$"
    )
    private val appOpenReverseRequest = Regex(
        "^(?:باز کن|بازش کن|اجرا کن) (?:برنامه )?(.+)$"
    )
    private val flashlightOnRequest = Regex(
        "^(?:(?:چراغ(?: قوه)?|فلش|فلاش)(?: را)? (?:روشن|فعال) کن|(?:روشن|فعال) کن (?:چراغ(?: قوه)?|فلش|فلاش))$"
    )
    private val flashlightOffRequest = Regex(
        "^(?:(?:چراغ(?: قوه)?|فلش|فلاش)(?: را)? (?:خاموش|غیرفعال) کن|(?:خاموش|غیرفعال) کن (?:چراغ(?: قوه)?|فلش|فلاش))$"
    )
    private val timeRequest = Regex(
        "^(?:(?:الان )?(?:ساعت چند(?:ه| است| هست| هستش)?|ساعت (?:را بگو|بگو)|زمان فعلی|زمان الان چنده|زمان را بگو)|what time is it|tell me the time|what is the time)$"
    )
    private val dateRequest = Regex(
        "^(?:امروز چندمه|تاریخ امروز(?: چیه| چندمه)?|امروز چه تاریخیه|تاریخ چندمه|امروز تاریخ چنده|what is today's date|what's the date|what is the date today)$"
    )
    private val weekdayRequest = Regex(
        "^(?:امروز چه روزیه|امروز چند\\s*شنبه(?: است| هست| هستش)?|روز هفته چیه|امروز چه روزی است|what day is it|what day is today)$"
    )
    private val googleSearchRequest = Regex("^(?:گوگل|google)(?: را)? (?:سرچ کن|جستجو کن|باز کن|برو)$")
    private val readPageRequest = Regex("^(?:صفحه را (?:بخوان|بخون)|این صفحه را (?:بخوان|بخون)|متن صفحه را (?:بخوان|بخون)|محتوای صفحه را (?:بخوان|بخون)|صفحه را برایم (?:بخوان|بخون)|read page|read this page)$")
    private val batteryRequest = Regex(
        "^(?:باتری چقدره|شارژ باتری چقدره|درصد باتری|وضعیت باتری|باتری چند درصده|battery level|battery percentage)$"
    )
    private val globalActionPatterns = listOf(
        "access_back" to Regex("^(?:برگرد|برگرد عقب|برو عقب|بازگشت|دکمه برگشت|go back|back)$"),
        "access_home" to Regex("^(?:برو خانه|برو صفحه اصلی|صفحه خانه|خانه را باز کن|go home|home screen)$"),
        "access_recents" to Regex("^(?:برنامه های اخیر|برنامه های باز|اپ های اخیر|recent apps|open recents)$"),
        "access_notifications" to Regex("^(?:اعلان ها را باز کن|پنل اعلان ها|اعلان ها|notifications|open notifications)$"),
        "access_quick_settings" to Regex("^(?:تنظیمات سریع را باز کن|پنل تنظیمات سریع|quick settings|open quick settings)$"),
        "access_scroll_down" to Regex("^(?:صفحه را پایین ببر|پایین برو|اسکرول پایین|scroll down)$"),
        "access_scroll_up" to Regex("^(?:صفحه را بالا ببر|بالا برو|اسکرول بالا|scroll up)$"),
        "notification_digest" to Regex("^(?:اعلان های اخیر را نشون بده|اعلان های اخیر را بخون|اعلان ها را نمایش بده|show recent notifications)$"),
        "volume_up" to Regex("^(?:صدای گوشی را زیاد کن|صدا را زیاد کن|صدای رسانه را زیاد کن|volume up|turn volume up)$"),
        "volume_down" to Regex("^(?:صدای گوشی را کم کن|صدا را کم کن|صدای رسانه را کم کن|volume down|turn volume down)$"),
        "volume_mute" to Regex("^(?:صدا را قطع کن|صدای گوشی را قطع کن|سایلنت کن|mute volume|mute)$"),
        "brightness_up" to Regex("^(?:نور صفحه را زیاد کن|روشنایی را زیاد کن|brightness up|increase brightness)$"),
        "brightness_down" to Regex("^(?:نور صفحه را کم کن|روشنایی را کم کن|brightness down|decrease brightness)$"),
        "wifi_panel" to Regex("^(?:تنظیمات وای ?فای را باز کن|پنل وای ?فای|wifi settings|open wifi settings)$"),
        "internet_panel" to Regex("^(?:پنل اینترنت را باز کن|تنظیمات اینترنت|اتصال اینترنت را باز کن|internet panel|open internet settings)$"),
        "bluetooth_panel" to Regex("^(?:تنظیمات بلوتوث را باز کن|بلوتوث را باز کن|bluetooth settings|open bluetooth settings)$"),
        "volume_panel" to Regex("^(?:پنل صدا را باز کن|تنظیمات صدا را باز کن|volume panel|open volume settings)$"),
        "show_reminders" to Regex("^(?:یادآوری ها|یادآوری های من|فهرست یادآوری ها)(?: را)? (?:نشون بده|نمایش بده|بگو)$|^(?:show|list) reminders$"),
        "cancel_all_reminders" to Regex("^(?:همه یادآوری ها را لغو کن|تمام یادآوری ها را پاک کن|یادآوری ها را لغو کن|cancel all reminders)$"),
        "usage_insights" to Regex("^(?:آمار استفاده از برنامه ها را (?:نشون بده|نمایش بده)|گزارش استفاده از برنامه ها|show app usage|show usage stats)$"),
        "dnd_on" to Regex("^(?:مزاحم نشوید را روشن کن|حالت مزاحم نشوید را روشن کن|حالت مزاحم نشوید را فعال کن|do not disturb on|enable do not disturb)$"),
        "dnd_off" to Regex("^(?:مزاحم نشوید را خاموش کن|حالت مزاحم نشوید را غیرفعال کن|do not disturb off|disable do not disturb)$"),
        "capture_photo" to Regex("^(?:عکس بگیر|یه عکس بگیر|یه عکس بنداز|یک عکس بگیر|عکس بنداز|take a photo|take photo|take a picture)$"),
        "media_play" to Regex("^(?:ادامه پخش|ادامه موسیقی|موسیقی را پخش کن|پخش موسیقی|play music|resume playback|resume)$"),
        "media_pause" to Regex("^(?:موسیقی را متوقف کن|آهنگ را متوقف کن|پخش را متوقف کن|مکث کن|pause music|pause playback|pause)$"),
        "media_next" to Regex("^(?:آهنگ بعدی|قطعه بعدی|برو آهنگ بعدی|next track|skip track)$"),
        "media_previous" to Regex("^(?:آهنگ قبلی|قطعه قبلی|برو آهنگ قبلی|previous track|previous song)$")
    )

    /** Returns a contact name only for a command beginning with the explicit wake word. */
    fun extractContactCallTarget(transcript: String): String? {
        if (!hasWakeWord(transcript)) return null
        val command = normalize(transcript)
        val match = contactCallRequest.matchEntire(command)
            ?: contactCallEnglishRequest.matchEntire(command)
            ?: return null
        val target = match.groupValues[1].trim()
            .removePrefix("مخاطب ")
            .removePrefix("contact ")
            .trim()
        return target.takeIf { it.length in 2..80 && it.any(Char::isLetterOrDigit) }
    }

    /** Extracts a requested app label, not a package name or executable instruction. */
    fun extractAppLaunchTarget(transcript: String): String? {
        val command = normalize(transcript)
        if (command.isEmpty() || command.length > 160) return null
        val match = appOpenRequest.matchEntire(command)
            ?: appOpenEnglishRequest.matchEntire(command)
            ?: appOpenReverseRequest.matchEntire(command)
            ?: return null
        val target = match.groupValues[1].trim()
            .removePrefix("برنامه ")
            .removePrefix("اپلیکیشن ")
            .removePrefix("اپ ")
            .trim()
            .removeSuffix(" را")
            .trim()
        return target.takeIf { it.length in 2..80 && it.any(Char::isLetterOrDigit) }
    }

    /** Resolves implemented local capabilities without requiring one memorized sentence. */
    fun resolve(transcript: String): String? {
        val command = normalize(transcript)
        if (command.isEmpty() || command.length > 160) return null

        return when {
            hasWakeWord(transcript) && globalActionPatterns.any { it.second.matches(command) } ->
                globalActionPatterns.first { it.second.matches(command) }.first
            flashlightOnRequest.matches(command) -> "flashlight_on"
            flashlightOffRequest.matches(command) -> "flashlight_off"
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
            hasWakeWord(transcript) && googleSearchRequest.matches(command) -> "google_search"
            hasWakeWord(transcript) && readPageRequest.matches(command) -> "read_page"
            else -> null
        }
    }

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

    internal fun hasWakeWord(transcript: String): Boolean {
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

        return Regex("(^|\\s)رو(?=\\s|$)").replace(command) { match ->
            match.groupValues[1] + "را"
        }.replace(Regex("\\s+"), " ").trim()
    }
}

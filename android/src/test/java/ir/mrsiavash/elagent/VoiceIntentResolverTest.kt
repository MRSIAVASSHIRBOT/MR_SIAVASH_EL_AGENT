package ir.mrsiavash.elagent

import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceIntentResolverTest {
    @Test fun resolvesPersianChatGptPhrase() {
        assertEquals("chatgpt", VoiceIntentResolver.resolve("لطفاً چت‌جی‌پی‌تی را باز کن"))
    }

    @Test fun resolvesEnglishChatGptPhrase() {
        assertEquals("chatgpt", VoiceIntentResolver.resolve("open ChatGPT"))
    }

    @Test fun resolvesSpacedEnglishChatGptPhrase() {
        assertEquals("chatgpt", VoiceIntentResolver.resolve("open Chat GPT"))
    }

    @Test fun resolvesPersianBrowserPhrase() {
        assertEquals("browser", VoiceIntentResolver.resolve("مرورگر را باز کن"))
    }

    @Test fun resolvesColloquialBrowserWithWakePrefix() {
        assertEquals("browser", VoiceIntentResolver.resolve("سیا، مرورگر رو باز کن"))
    }

    @Test fun resolvesNaturalBrowserAndChatGptVariations() {
        assertEquals("browser", VoiceIntentResolver.resolve("سیا، اینترنت رو اجرا کن"))
        assertEquals("browser", VoiceIntentResolver.resolve("باز کن مرورگر"))
        assertEquals("browser", VoiceIntentResolver.resolve("open the web browser"))
        assertEquals("chatgpt", VoiceIntentResolver.resolve("سیا، چت جی پی تی رو باز کن"))
        assertEquals("chatgpt", VoiceIntentResolver.resolve("launch Chat GPT"))
    }

    @Test fun resolvesEnglishBrowserPhrase() {
        assertEquals("browser", VoiceIntentResolver.resolve("open browser"))
    }

    @Test fun resolvesFatherCallOnlyWithExplicitWakePhrase() {
        assertEquals(null, VoiceIntentResolver.resolve("با پدر تماس بگیر"))
        assertEquals("call_father", VoiceIntentResolver.resolve("سیا، با پدر تماس بگیر"))
        assertEquals("call_father", VoiceIntentResolver.resolve("سیا، به بابا زنگ بزن"))
        assertEquals("call_father", VoiceIntentResolver.resolve("سیاوش با پدرم تماس بگیر"))
        assertEquals(null, VoiceIntentResolver.resolve("call dad"))
    }

    @Test fun extractsArbitraryContactNameOnlyWithWakeWord() {
        assertEquals("سیاوش رضایی", VoiceIntentResolver.extractContactCallTarget("سیا، با سیاوش رضایی تماس بگیر"))
        assertEquals("مامان", VoiceIntentResolver.extractContactCallTarget("سیا، به مامان زنگ بزن"))
        assertEquals("alex morgan", VoiceIntentResolver.extractContactCallTarget("Sia, call Alex Morgan"))
        assertEquals(null, VoiceIntentResolver.extractContactCallTarget("با مامان تماس بگیر"))
        assertEquals(null, VoiceIntentResolver.extractContactCallTarget("سیا، پیام مامان را بخوان"))
    }

    @Test fun extractsArbitraryInstalledAppName() {
        assertEquals("تلگرام", VoiceIntentResolver.extractAppLaunchTarget("سیا، تلگرام رو باز کن"))
        assertEquals("واتساپ", VoiceIntentResolver.extractAppLaunchTarget("برنامه واتساپ را اجرا کن"))
        assertEquals("spotify", VoiceIntentResolver.extractAppLaunchTarget("open Spotify"))
        assertEquals("دوربین", VoiceIntentResolver.extractAppLaunchTarget("باز کن دوربین"))
    }

    @Test fun resolvesFlashlightAndSpokenTimeCommands() {
        assertEquals("flashlight_on", VoiceIntentResolver.resolve("سیا، چراغ رو روشن کن"))
        assertEquals("flashlight_on", VoiceIntentResolver.resolve("چراغ قوه را روشن کن"))
        assertEquals("flashlight_off", VoiceIntentResolver.resolve("سیا فلش را خاموش کن"))
        assertEquals("time", VoiceIntentResolver.resolve("سیا، ساعت رو بگو"))
        assertEquals("time", VoiceIntentResolver.resolve("ساعت را بگو"))
    }

    @Test fun resolvesExplicitOwnerDeviceControlCommands() {
        assertEquals("access_back", VoiceIntentResolver.resolve("سیا، برگرد"))
        assertEquals("access_home", VoiceIntentResolver.resolve("سیا برو خانه"))
        assertEquals("access_recents", VoiceIntentResolver.resolve("سیا برنامه‌های اخیر"))
        assertEquals("access_notifications", VoiceIntentResolver.resolve("سیا اعلان‌ها رو باز کن"))
        assertEquals("access_quick_settings", VoiceIntentResolver.resolve("سیا تنظیمات سریع رو باز کن"))
        assertEquals("access_scroll_down", VoiceIntentResolver.resolve("سیا صفحه رو پایین ببر"))
        assertEquals("access_scroll_up", VoiceIntentResolver.resolve("سیا صفحه رو بالا ببر"))
        assertEquals("notification_digest", VoiceIntentResolver.resolve("سیا اعلان‌های اخیر رو نشون بده"))
    }

    @Test fun resolvesSystemPanelVolumeAndBrightnessCommands() {
        assertEquals("volume_up", VoiceIntentResolver.resolve("سیا صدای گوشی رو زیاد کن"))
        assertEquals("volume_down", VoiceIntentResolver.resolve("سیا صدا رو کم کن"))
        assertEquals("volume_mute", VoiceIntentResolver.resolve("سیا صدا رو قطع کن"))
        assertEquals("brightness_up", VoiceIntentResolver.resolve("سیا نور صفحه رو زیاد کن"))
        assertEquals("brightness_down", VoiceIntentResolver.resolve("سیا روشنایی رو کم کن"))
        assertEquals("wifi_panel", VoiceIntentResolver.resolve("سیا تنظیمات وای فای رو باز کن"))
        assertEquals("internet_panel", VoiceIntentResolver.resolve("سیا پنل اینترنت رو باز کن"))
        assertEquals("bluetooth_panel", VoiceIntentResolver.resolve("سیا تنظیمات بلوتوث رو باز کن"))
        assertEquals("volume_panel", VoiceIntentResolver.resolve("سیا پنل صدا رو باز کن"))
    }

    @Test fun requiresWakeWordForCrossAppNavigationAndPanelActions() {
        assertEquals(null, VoiceIntentResolver.resolve("برگرد"))
        assertEquals(null, VoiceIntentResolver.resolve("تنظیمات سریع رو باز کن"))
        assertEquals(null, VoiceIntentResolver.resolve("صدای گوشی رو زیاد کن"))
        assertEquals(null, VoiceIntentResolver.resolve("اعلان‌های اخیر رو نشون بده"))
    }

    @Test fun resolvesReminderListAndCancelCommands() {
        assertEquals("show_reminders", VoiceIntentResolver.resolve("سیا، یادآوری‌های من را نمایش بده"))
        assertEquals("cancel_all_reminders", VoiceIntentResolver.resolve("سیا، همه یادآوری‌ها را لغو کن"))
        assertEquals(null, VoiceIntentResolver.resolve("همه یادآوری‌ها را لغو کن"))
    }

    @Test fun resolvesUsageInsightsAndDoNotDisturbCommands() {
        assertEquals("usage_insights", VoiceIntentResolver.resolve("سیا، آمار استفاده از برنامه‌ها رو نشون بده"))
        assertEquals("dnd_on", VoiceIntentResolver.resolve("سیا، حالت مزاحم نشوید رو روشن کن"))
        assertEquals("dnd_off", VoiceIntentResolver.resolve("سیا، مزاحم نشوید رو خاموش کن"))
        assertEquals(null, VoiceIntentResolver.resolve("مزاحم نشوید را روشن کن"))
        assertEquals(null, VoiceIntentResolver.resolve("آمار استفاده از برنامه‌ها رو نشون بده"))
    }

    @Test fun resolvesExplicitCameraCaptureOnlyWithWakeWord() {
        assertEquals("capture_photo", VoiceIntentResolver.resolve("سیا، عکس بگیر"))
        assertEquals("capture_photo", VoiceIntentResolver.resolve("سیا، یه عکس بنداز"))
        assertEquals("capture_photo", VoiceIntentResolver.resolve("Sia, take a picture"))
        assertEquals(null, VoiceIntentResolver.resolve("عکس بگیر"))
    }

    @Test fun resolvesMediaSessionCommandsOnlyWithWakeWord() {
        assertEquals("media_play", VoiceIntentResolver.resolve("سیا، ادامه پخش"))
        assertEquals("media_pause", VoiceIntentResolver.resolve("سیا، موسیقی رو متوقف کن"))
        assertEquals("media_next", VoiceIntentResolver.resolve("سیا، آهنگ بعدی"))
        assertEquals("media_previous", VoiceIntentResolver.resolve("سیا، آهنگ قبلی"))
        assertEquals(null, VoiceIntentResolver.resolve("ادامه پخش"))
        assertEquals(null, VoiceIntentResolver.resolve("آهنگ بعدی"))
    }

    @Test fun resolvesUsefulLocalDeviceQueries() {
        assertEquals("time", VoiceIntentResolver.resolve("سیا ساعت چنده"))
        assertEquals("date", VoiceIntentResolver.resolve("امروز چندمه"))
        assertEquals("weekday", VoiceIntentResolver.resolve("امروز چه روزیه"))
        assertEquals("battery", VoiceIntentResolver.resolve("باتری چقدره"))
    }

    @Test fun extractsAssistantQuestionsFromPersianAndEnglishCommands() {
        assertEquals("پایتون چیه", VoiceIntentResolver.extractAssistantQuestion("سیا، از دستیار بپرس پایتون چیه"))
        assertEquals("پایتون چیه", VoiceIntentResolver.extractAssistantQuestion("ازش دستیار بپرس که پایتون چیه"))
        assertEquals("what is python", VoiceIntentResolver.extractAssistantQuestion("Sia, ask assistant what is Python?"))
        assertEquals(null, VoiceIntentResolver.extractAssistantQuestion("سیا، مرورگر رو باز کن"))
        assertEquals(null, VoiceIntentResolver.extractAssistantQuestion("از دستیار بپرس"))
    }

    @Test fun resolvesFlexiblePersianTimeAndWeekdayPhrases() {
        assertEquals("time", VoiceIntentResolver.resolve("سیا، الان ساعت چند هستش؟"))
        assertEquals("weekday", VoiceIntentResolver.resolve("سیا امروز چند شنبه هستش؟"))
        assertEquals("date", VoiceIntentResolver.resolve("سیا، تاریخ امروز چیه؟"))
        assertEquals("date", VoiceIntentResolver.resolve("سیا امروز تاریخ چنده"))
    }

    @Test fun rejectsUnknownAndAmbiguousCommands() {
        assertEquals(null, VoiceIntentResolver.resolve("برنامه تنظیمات را باز کن"))
        assertEquals(null, VoiceIntentResolver.resolve("ChatGPT and browser"))
        assertEquals(null, VoiceIntentResolver.resolve("من ChatGPT را دوست دارم"))
        assertEquals(null, VoiceIntentResolver.resolve("browser is useful"))
        assertEquals(null, VoiceIntentResolver.resolve("   "))
    }

    @Test fun resolvesGoogleSearchAndPageReadingCommands() {
        assertEquals("google_search", VoiceIntentResolver.resolve("سیا گوگل رو سرچ کن"))
        assertEquals("google_search", VoiceIntentResolver.resolve("سیا گوگل را جستجو کن"))
        assertEquals("read_page", VoiceIntentResolver.resolve("سیا صفحه رو بخون"))
        assertEquals("read_page", VoiceIntentResolver.resolve("سیا این صفحه را بخوان"))
        assertEquals(null, VoiceIntentResolver.resolve("صفحه را بخوان"))
    }
}

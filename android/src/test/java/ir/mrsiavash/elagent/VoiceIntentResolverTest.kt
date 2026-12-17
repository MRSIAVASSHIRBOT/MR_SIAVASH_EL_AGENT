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
}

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

    @Test fun resolvesEnglishBrowserPhrase() {
        assertEquals("browser", VoiceIntentResolver.resolve("open browser"))
    }

    @Test fun resolvesPersianFatherCallPhrases() {
        assertEquals("call_father", VoiceIntentResolver.resolve("با پدر تماس بگیر"))
        assertEquals("call_father", VoiceIntentResolver.resolve("سیا، به بابا زنگ بزن"))
    }

    @Test fun resolvesUsefulLocalDeviceQueries() {
        assertEquals("time", VoiceIntentResolver.resolve("سیا ساعت چنده"))
        assertEquals("date", VoiceIntentResolver.resolve("امروز چندمه"))
        assertEquals("weekday", VoiceIntentResolver.resolve("امروز چه روزیه"))
        assertEquals("battery", VoiceIntentResolver.resolve("باتری چقدره"))
    }

    @Test fun rejectsUnknownAndAmbiguousCommands() {
        assertEquals(null, VoiceIntentResolver.resolve("برنامه تنظیمات را باز کن"))
        assertEquals(null, VoiceIntentResolver.resolve("ChatGPT and browser"))
        assertEquals(null, VoiceIntentResolver.resolve("من ChatGPT را دوست دارم"))
        assertEquals(null, VoiceIntentResolver.resolve("browser is useful"))
        assertEquals(null, VoiceIntentResolver.resolve("   "))
    }
}
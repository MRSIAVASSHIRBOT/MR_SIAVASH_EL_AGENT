package ir.mrsiavash.elagent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReminderCommandParserTest {
    @Test fun parsesPersianDigitsAndMinuteDelay() {
        val result = ReminderCommandParser.parse("سیا، ۵ دقیقه دیگه یادم بنداز آب بخور")
        assertEquals(5L * 60_000L, result?.delayMillis)
        assertEquals("آب بخور", result?.message)
    }

    @Test fun parsesArabicIndicDigitsAndHours() {
        val result = ReminderCommandParser.parse("سیا ٢ ساعت بعد یادآوری کن تکلیف را بررسی کنم")
        assertEquals(2L * 60L * 60_000L, result?.delayMillis)
        assertEquals("تکلیف را بررسی کنم", result?.message)
    }

    @Test fun parsesEnglishReminder() {
        val result = ReminderCommandParser.parse("Sia, remind me in 15 minutes to check the oven")
        assertEquals(15L * 60_000L, result?.delayMillis)
        assertEquals("check the oven", result?.message)
    }

    @Test fun acceptsAlternatePersianWordOrder() {
        val result = ReminderCommandParser.parse("سیا، یادآوری کن ۲ روز دیگه با معلم تماس بگیرم")
        assertEquals(2L * 24L * 60L * 60_000L, result?.delayMillis)
        assertEquals("با معلم تماس بگیرم", result?.message)
    }

    @Test fun rejectsCommandsWithoutWakeWord() {
        assertNull(ReminderCommandParser.parse("۵ دقیقه دیگه یادم بنداز آب بخور"))
    }

    @Test fun rejectsZeroAndBeyondSevenDays() {
        assertNull(ReminderCommandParser.parse("سیا، ۰ دقیقه دیگه یادم بنداز آب بخور"))
        assertNull(ReminderCommandParser.parse("سیا، ۸ روز دیگه یادم بنداز آب بخور"))
        assertNull(ReminderCommandParser.parse("سیا، ۱۰۰۸۱ دقیقه دیگه یادم بنداز آب بخور"))
    }

    @Test fun rejectsEmptyOrOverlongReminderText() {
        assertNull(ReminderCommandParser.parse("سیا، ۵ دقیقه دیگه یادم بنداز"))
        assertNull(ReminderCommandParser.parse("سیا، ۵ دقیقه دیگه یادم بنداز " + "آ".repeat(140)))
    }
}

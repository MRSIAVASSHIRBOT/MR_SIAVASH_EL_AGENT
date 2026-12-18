package ir.mrsiavash.elagent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PersianSpeechFrontendTest {
    @Test
    fun convertsPersianNumbersAndTimesForSpeech() {
        assertEquals("ساعت چهارده و سی دقیقه و باتری هشتاد و پنج درصد",
            PersianTextNormalizer.convertNumbersToPersian("ساعت ۱۴:۳۰ و باتری ۸۵٪"))
    }

    @Test
    fun normalizesArabicLettersAndCommonUiTerms() {
        assertEquals("وای‌فای روشن است", PersianTextNormalizer.normalize("Wi-Fi روشن است"))
        assertEquals("سلام و کِتاب", PersianTextNormalizer.normalize("سلام و كِتاب"))
    }

    @Test
    fun byt5EncodingRoundTripsPersianUtf8() {
        val text = "بارانِ ریزی روی آسفالتِ خیسِ خیابان می‌بارد"
        val ids = PersianPhonemeMapper.byt5Encode(text)
        assertEquals(1L, ids.last())
        assertEquals(text, PersianPhonemeMapper.byt5Decode(ids.dropLast(1).map { it.toInt() }))
    }

    @Test
    fun phonemeSequenceHasMatchingTokenAndStressLengths() {
        val words = PersianPhonemeMapper.repr1ToWords("ketAb-e jadid-e ?az ba?d")
        assertEquals(4, words.size)
        val sequence = PersianPhonemeMapper.buildTokenSequence(listOf(false to words, true to "."))
        assertNotNull(sequence)
        assertEquals(sequence!!.symbols.size, sequence.tokenIds.size)
        assertEquals(sequence.symbols.size, sequence.stressIds.size)
        assertEquals("<bos>", sequence.symbols.first())
        assertEquals("<eos>", sequence.symbols.last())
    }

    @Test
    fun mixedLanguageTextSplitsIntoPersianAndEnglishSpans() {
        val spans = LanguageSpanSplitter.split("Captain Phoenix در تهران")
        assertEquals(2, spans.size)
        assertEquals(LanguageSpanSplitter.Lang.EN, spans[0].lang)
        assertEquals(LanguageSpanSplitter.Lang.FA, spans[1].lang)
    }
}

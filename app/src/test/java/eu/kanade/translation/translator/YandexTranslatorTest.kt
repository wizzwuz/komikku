package eu.kanade.translation.translator

import eu.kanade.translation.model.PageTranslation
import eu.kanade.translation.model.TranslationBlock
import eu.kanade.translation.recognizer.TextRecognizerLanguage
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.InMemoryPreferenceStore
import tachiyomi.domain.translation.TranslationPreferences

class YandexTranslatorTest {

    @Test
    fun `buildLangParam uses target only when source is AUTO`() {
        val param = YandexTranslator.buildLangParam(
            fromLang = TextRecognizerLanguage.AUTO,
            toLang = TextTranslatorLanguage.ENGLISH,
        )
        assertEquals("en", param)
    }

    @Test
    fun `buildLangParam formats explicit source-target pair`() {
        assertEquals(
            "ja-en",
            YandexTranslator.buildLangParam(TextRecognizerLanguage.JAPANESE, TextTranslatorLanguage.ENGLISH),
        )
        assertEquals(
            "ko-es",
            YandexTranslator.buildLangParam(TextRecognizerLanguage.KOREAN, TextTranslatorLanguage.SPANISH_CASTILIAN),
        )
        assertEquals(
            "zh-en",
            YandexTranslator.buildLangParam(TextRecognizerLanguage.CHINESE, TextTranslatorLanguage.ENGLISH),
        )
    }

    @Test
    fun `mapLangCode converts Bokmal nb to no`() {
        assertEquals("no", YandexTranslator.mapLangCode(TextTranslatorLanguage.BOKMAL_NORWEGIAN.code))
        assertEquals("en", YandexTranslator.mapLangCode(TextTranslatorLanguage.ENGLISH.code))
    }

    @Test
    fun `buildTranslateUrl includes android srv and session id`() {
        val url = YandexTranslator.buildTranslateUrl(
            endpoint = "https://translate.yandex.net/api/v1/tr.json/translate",
            sessionId = "0123456789abcdef0123456789abcdef",
            langParam = "ja-en",
        )
        assertEquals(
            "https://translate.yandex.net/api/v1/tr.json/translate?id=0123456789abcdef0123456789abcdef-0-0&srv=android&lang=ja-en&reason=auto&format=text",
            url,
        )
    }

    @Test
    fun `parseResponse extracts batch translations on HTTP 200`() {
        val json = """{"code":200,"lang":"ja-en","nmt_code":200,"text":["Hello","Thank you"]}"""
        val parsed = YandexTranslator.parseResponse(json)
        assertEquals(200, parsed.errorCode)
        assertEquals(listOf("Hello", "Thank you"), parsed.translations)
    }

    @Test
    fun `parseResponse captures API error code and message`() {
        val json = """{"code":405,"message":"Session is invalid"}"""
        val parsed = YandexTranslator.parseResponse(json)
        assertEquals(405, parsed.errorCode)
        assertEquals("Session is invalid", parsed.errorMessage)
        assertTrue(parsed.translations.isEmpty())
    }

    @Test
    fun `TextTranslators builds keyless YandexTranslator when selected`() {
        val prefs = TranslationPreferences(InMemoryPreferenceStore())
        prefs.translationEngine().set(TextTranslators.YANDEX.ordinal)
        prefs.translationEngineApiKey().set("")

        val selected = TextTranslators.fromPref(prefs.translationEngine())
        assertEquals(TextTranslators.YANDEX, selected)

        val translator = selected.build(
            pref = prefs,
            fromLang = TextRecognizerLanguage.JAPANESE,
            toLang = TextTranslatorLanguage.ENGLISH,
        )
        assertTrue(translator is YandexTranslator)
        assertEquals(TextRecognizerLanguage.JAPANESE, translator.fromLang)
        assertEquals(TextTranslatorLanguage.ENGLISH, translator.toLang)
        translator.close()
    }

    @Test
    fun `PageTranslation blocks preserve shape for batch translator`() {
        val page = PageTranslation(
            imgWidth = 100f,
            imgHeight = 100f,
            blocks = mutableListOf(
                TranslationBlock(
                    text = "こんにちは",
                    width = 20f,
                    height = 10f,
                    x = 5f,
                    y = 5f,
                    symWidth = 10f,
                    symHeight = 10f,
                    angle = 0f,
                ),
            ),
        )
        assertEquals(1, page.blocks.size)
        assertEquals("こんにちは", page.blocks[0].text)
    }
}

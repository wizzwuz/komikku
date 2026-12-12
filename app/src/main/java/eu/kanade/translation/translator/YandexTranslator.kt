package eu.kanade.translation.translator

import eu.kanade.tachiyomi.network.await
import eu.kanade.translation.model.PageTranslation
import eu.kanade.translation.model.TranslationBlock
import eu.kanade.translation.model.TranslationContext
import eu.kanade.translation.recognizer.TextRecognizerLanguage
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import logcat.LogPriority
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import tachiyomi.core.common.util.system.logcat
import java.io.IOException
import java.util.UUID

/**
 * Keyless Yandex Translate client using Yandex's mobile tr.json batch endpoint.
 */
class YandexTranslator(
    override val fromLang: TextRecognizerLanguage,
    override val toLang: TextTranslatorLanguage,
    private val okHttpClient: OkHttpClient = OkHttpClient(),
    private val endpoint: String = DEFAULT_ENDPOINT,
) : TextTranslator {

    private var sessionId: String = newSessionId()

    override suspend fun translate(pages: MutableMap<String, PageTranslation>) {
        translate(pages, TranslationContext())
    }

    override suspend fun translate(
        pages: MutableMap<String, PageTranslation>,
        context: TranslationContext,
    ) {
        val langParam = buildLangParam(fromLang, toLang)
        var pageIdx = 0
        for ((_, page) in pages) {
            val blocksToTranslate = page.blocks.filter { it.text.isNotBlank() }
            if (blocksToTranslate.isNotEmpty()) {
                translateBlocks(langParam, blocksToTranslate)
            }
            pageIdx++
            context.onPageProgress?.invoke(pageIdx, pages.size)
        }
    }

    private suspend fun translateBlocks(
        langParam: String,
        blocks: List<TranslationBlock>,
    ) {
        val translated = translateBatch(langParam, blocks.map { it.text })
        if (translated != null && translated.size == blocks.size) {
            for (i in blocks.indices) {
                blocks[i].translation = translated[i].ifBlank { blocks[i].text }
            }
            return
        }

        // Fall back to per-block requests if batch cardinality did not align
        for (block in blocks) {
            val single = translateBatch(langParam, listOf(block.text))?.firstOrNull()
            block.translation = single?.ifBlank { block.text } ?: block.text
        }
    }

    private suspend fun translateBatch(
        langParam: String,
        texts: List<String>,
        retriedSession: Boolean = false,
    ): List<String>? {
        val url = buildTranslateUrl(endpoint, sessionId, langParam)
        val body = FormBody.Builder().apply {
            texts.forEach { add("text", it) }
        }.build()
        val request = Request.Builder()
            .url(url)
            .post(body)
            .build()

        val responseBody = try {
            okHttpClient.newCall(request).await().use { response ->
                val raw = response.body.string()
                if (!response.isSuccessful) {
                    val parsedCode = runCatching {
                        json.parseToJsonElement(raw).jsonObject["code"]?.jsonPrimitive?.intOrNull ?: response.code
                    }.getOrDefault(response.code)
                    if (!retriedSession && parsedCode == SESSION_INVALID_CODE) {
                        sessionId = newSessionId()
                        return translateBatch(langParam, texts, retriedSession = true)
                    }
                    throw IOException("Yandex Translate HTTP ${response.code}: $raw")
                }
                raw
            }
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Yandex translation request failed" }
            return null
        }

        val parsed = parseResponse(responseBody)
        if (!retriedSession && parsed.errorCode == SESSION_INVALID_CODE) {
            sessionId = newSessionId()
            return translateBatch(langParam, texts, retriedSession = true)
        }
        if (parsed.errorCode != 200) {
            throw IOException("Yandex Translate error ${parsed.errorCode}: ${parsed.errorMessage}")
        }
        return parsed.translations
    }

    override fun close() {}

    internal data class ParsedResponse(
        val errorCode: Int,
        val errorMessage: String,
        val translations: List<String>,
    )

    companion object {
        private const val DEFAULT_ENDPOINT = "https://translate.yandex.net/api/v1/tr.json/translate"
        private const val SESSION_INVALID_CODE = 405
        private val json = Json { ignoreUnknownKeys = true }

        private fun newSessionId(): String = UUID.randomUUID().toString().replace("-", "")

        internal fun buildLangParam(
            fromLang: TextRecognizerLanguage,
            toLang: TextTranslatorLanguage,
        ): String {
            val target = mapLangCode(toLang.code)
            return if (fromLang == TextRecognizerLanguage.AUTO) {
                target
            } else {
                "${fromLang.toCloudApiCode()}-$target"
            }
        }

        internal fun mapLangCode(code: String): String {
            return when (code) {
                "nb" -> "no"
                else -> code
            }
        }

        internal fun buildTranslateUrl(
            endpoint: String,
            sessionId: String,
            langParam: String,
        ): String {
            return "$endpoint?id=$sessionId-0-0&srv=android&lang=$langParam&reason=auto&format=text"
        }

        internal fun parseResponse(jsonString: String): ParsedResponse {
            val obj = json.parseToJsonElement(jsonString).jsonObject
            val code = obj["code"]?.jsonPrimitive?.intOrNull ?: -1
            val message = obj["message"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val translations = obj["text"]?.jsonArray
                ?.map { it.jsonPrimitive.contentOrNull.orEmpty() }
                .orEmpty()
            return ParsedResponse(
                errorCode = code,
                errorMessage = message,
                translations = translations,
            )
        }
    }
}

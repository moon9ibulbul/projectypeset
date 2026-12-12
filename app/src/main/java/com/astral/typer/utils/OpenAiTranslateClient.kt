package com.astral.typer.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.Base64
import android.util.Log
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.max
import kotlin.math.min

/**
 * OpenAI-Compatible API client for comic/manga/webtoon OCR, visual-context detection,
 * and translation. Works with OpenAI, Google Gemini (OpenAI-compat), OpenRouter, DeepSeek,
 * Qwen/DashScope, Groq, Ollama, LM Studio, or any custom `/v1/chat/completions` endpoint.
 */
class OpenAiTranslateClient(private val context: Context) {

    enum class ProviderPreset(
        val displayName: String,
        val defaultBaseUrl: String,
        val defaultModel: String,
        val defaultVision: Boolean
    ) {
        OPENAI("OpenAI", "https://api.openai.com/v1", "gpt-4o-mini", true),
        GEMINI("Google Gemini (OpenAI-compat)", "https://generativelanguage.googleapis.com/v1beta/openai", "gemini-2.5-flash", true),
        OPENROUTER("OpenRouter", "https://openrouter.ai/api/v1", "google/gemini-2.5-flash", true),
        QWEN("Alibaba Qwen (DashScope)", "https://dashscope-intl.aliyuncs.com/compatible-mode/v1", "qwen-vl-max", true),
        DEEPSEEK("DeepSeek (Text-Only)", "https://api.deepseek.com/v1", "deepseek-chat", false),
        OLLAMA("Local Ollama", "http://127.0.0.1:11434/v1", "qwen2.5vl:7b", true),
        CUSTOM("Custom OpenAI-Compatible", "", "", true)
    }

    data class TranslatedRegion(
        val id: Int,
        val rect: RectF,
        val category: String, // dialogue, thought, narration, shout, outside, sfx
        val originalText: String,
        val translatedText: String,
        val isOutsideBubble: Boolean,
        val suggestedTextColor: Int? = null
    )

    class ApiException(message: String, val httpCode: Int = 0) : Exception(message)

    companion object {
        private const val TAG = "OpenAiTranslateClient"
        private const val PREFS_NAME = "settings_prefs"

        const val KEY_PROVIDER = "auto_translate_provider"
        const val KEY_BASE_URL = "auto_translate_base_url"
        const val KEY_API_KEY = "auto_translate_api_key"
        const val KEY_MODEL = "auto_translate_model"
        const val KEY_IS_VISION = "auto_translate_is_vision"
        const val KEY_OCR_BASE_URL = "auto_translate_ocr_base_url"
        const val KEY_OCR_API_KEY = "auto_translate_ocr_api_key"
        const val KEY_OCR_MODEL = "auto_translate_ocr_model"
        const val KEY_TARGET_LANG = "auto_translate_target_lang"
        const val KEY_TONE = "auto_translate_tone"
        const val KEY_CUSTOM_PROMPT = "auto_translate_custom_prompt"
        const val KEY_GLOSSARY = "auto_translate_glossary"

        private const val CONNECT_TIMEOUT_MS = 30_000
        private const val READ_TIMEOUT_MS = 120_000
        private const val MAX_RETRIES = 3
    }

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getProviderPreset(): ProviderPreset {
        val saved = prefs.getString(KEY_PROVIDER, ProviderPreset.GEMINI.name) ?: ProviderPreset.GEMINI.name
        return try {
            ProviderPreset.valueOf(saved)
        } catch (_: Exception) {
            ProviderPreset.CUSTOM
        }
    }

    fun getBaseUrl(): String {
        val raw = prefs.getString(KEY_BASE_URL, "")?.trim().orEmpty()
        val fallback = getProviderPreset().defaultBaseUrl
        return (if (raw.isNotEmpty()) raw else fallback).trimEnd('/')
    }

    fun getApiKey(): String = prefs.getString(KEY_API_KEY, "")?.trim().orEmpty()

    fun getModel(): String {
        val raw = prefs.getString(KEY_MODEL, "")?.trim().orEmpty()
        return if (raw.isNotEmpty()) raw else getProviderPreset().defaultModel
    }

    fun isVisionModel(): Boolean = prefs.getBoolean(KEY_IS_VISION, getProviderPreset().defaultVision)

    fun getOcrBaseUrl(): String {
        val raw = prefs.getString(KEY_OCR_BASE_URL, "")?.trim().orEmpty()
        return (if (raw.isNotEmpty()) raw else getBaseUrl()).trimEnd('/')
    }

    fun getOcrApiKey(): String {
        val raw = prefs.getString(KEY_OCR_API_KEY, "")?.trim().orEmpty()
        return if (raw.isNotEmpty()) raw else getApiKey()
    }

    fun getOcrModel(): String {
        val raw = prefs.getString(KEY_OCR_MODEL, "")?.trim().orEmpty()
        return if (raw.isNotEmpty()) raw else getModel()
    }

    fun getTargetLanguage(): String =
        prefs.getString(KEY_TARGET_LANG, "Indonesian")?.trim().orEmpty().ifEmpty { "Indonesian" }

    fun getTone(): String =
        prefs.getString(KEY_TONE, "Natural Comic / Webtoon")?.trim().orEmpty().ifEmpty { "Natural Comic / Webtoon" }

    fun getCustomPrompt(): String = prefs.getString(KEY_CUSTOM_PROMPT, "")?.trim().orEmpty()

    fun getGlossary(): String = prefs.getString(KEY_GLOSSARY, "")?.trim().orEmpty()

    fun isConfigured(): Boolean = getBaseUrl().isNotEmpty() && getModel().isNotEmpty()

    /**
     * Verifies the configured endpoint and credentials.
     */
    suspend fun testConnection(): Result<String> = withContext(Dispatchers.IO) {
        try {
            val baseUrl = getBaseUrl()
            val model = getModel()
            if (baseUrl.isEmpty()) return@withContext Result.failure(ApiException("Base URL is empty"))
            if (model.isEmpty()) return@withContext Result.failure(ApiException("Model name is empty"))

            val messages = JsonArray().apply {
                add(JsonObject().apply {
                    addProperty("role", "user")
                    addProperty("content", "Reply with only: OK")
                })
            }
            val content = callChatCompletions(
                baseUrl = baseUrl,
                apiKey = getApiKey(),
                model = model,
                messages = messages,
                maxTokens = 16,
                temperature = 0.0
            )
            Result.success("Connected ($model): ${content.trim().take(40)}")
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Fetches available model IDs from `{baseUrl}/models`.
     */
    suspend fun fetchModels(
        baseUrlOverride: String? = null,
        apiKeyOverride: String? = null
    ): Result<List<String>> = withContext(Dispatchers.IO) {
        try {
            val baseUrl = (baseUrlOverride ?: getBaseUrl()).trim().trimEnd('/')
            val apiKey = (apiKeyOverride ?: getApiKey()).trim()
            if (baseUrl.isEmpty()) return@withContext Result.failure(ApiException("Base URL is empty"))

            val url = URL("$baseUrl/models")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = 30_000
                setRequestProperty("Accept", "application/json")
                if (apiKey.isNotEmpty()) {
                    setRequestProperty("Authorization", "Bearer $apiKey")
                }
            }
            val code = conn.responseCode
            val body = readResponseBody(conn)
            conn.disconnect()

            if (code !in 200..299) {
                return@withContext Result.failure(ApiException("HTTP $code: ${extractErrorMessage(body)}", code))
            }

            val root = JsonParser.parseString(body).asJsonObject
            val data = root.getAsJsonArray("data") ?: return@withContext Result.success(emptyList())
            val models = mutableListOf<String>()
            for (el in data) {
                if (el.isJsonObject) {
                    val id = el.asJsonObject.get("id")?.asString
                    if (!id.isNullOrBlank()) models.add(id)
                }
            }
            models.sort()
            Result.success(models)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Cloud-Only Vision Mode: sends a full strip to a Vision-capable OpenAI-compatible API
     * and asks it to detect all text regions (inside & outside bubbles) with normalized 0..1000
     * bounding boxes (`box_2d: [ymin, xmin, ymax, xmax]`), category, original text, and translation.
     */
    suspend fun detectAndTranslateStrip(
        stripBitmap: Bitmap,
        includeOutsideText: Boolean,
        includeSfx: Boolean,
        useVisualContext: Boolean,
        storyHistory: List<String>,
        targetLanguage: String = getTargetLanguage(),
        tone: String = getTone(),
        glossary: String = getGlossary(),
        customPrompt: String = getCustomPrompt()
    ): List<TranslatedRegion> = withContext(Dispatchers.IO) {
        val baseUrl = if (isVisionModel()) getBaseUrl() else getOcrBaseUrl()
        val apiKey = if (isVisionModel()) getApiKey() else getOcrApiKey()
        val model = if (isVisionModel()) getModel() else getOcrModel()

        val encoded = encodeBitmapJpegBase64(stripBitmap, maxSide = 1440, quality = 88)
        val systemPrompt = buildCloudDetectionSystemPrompt(
            targetLanguage = targetLanguage,
            tone = tone,
            includeOutsideText = includeOutsideText,
            includeSfx = includeSfx,
            useVisualContext = useVisualContext,
            glossary = glossary,
            customPrompt = customPrompt
        )

        val userPrompt = buildString {
            if (storyHistory.isNotEmpty()) {
                append("Recent translated dialogue for continuity:\n")
                storyHistory.takeLast(8).forEachIndexed { idx, line ->
                    append("${idx + 1}. $line\n")
                }
                append("\n")
            }
            append("Analyze this comic/webtoon strip, detect every readable text block")
            if (!includeOutsideText) append(" inside speech bubbles/narration boxes only")
            if (!includeSfx) append(" (skip purely decorative SFX)")
            append(", and return ONLY a valid JSON object matching the schema.")
        }

        val messages = buildVisionMessages(systemPrompt, userPrompt, encoded)
        val rawResponse = callChatCompletions(
            baseUrl = baseUrl,
            apiKey = apiKey,
            model = model,
            messages = messages,
            maxTokens = 4096,
            temperature = 0.2
        )

        var regions = parseCloudDetectedRegions(rawResponse, stripBitmap.width, stripBitmap.height)

        // If the primary model is text-only and we used a separate OCR vision model to get boxes/OCR,
        // re-translate the extracted texts using the primary text-only LLM for higher translation quality.
        if (!isVisionModel() && regions.isNotEmpty() &&
            (getModel() != model || getBaseUrl() != baseUrl)
        ) {
            val retranslated = translateTextBatch(
                items = regions.map { it.id to it.originalText.ifBlank { it.translatedText } },
                storyHistory = storyHistory,
                targetLanguage = targetLanguage,
                tone = tone,
                glossary = glossary,
                customPrompt = customPrompt
            )
            regions = regions.map { r ->
                val better = retranslated[r.id]
                if (!better.isNullOrBlank()) r.copy(translatedText = better) else r
            }
        }

        regions
    }

    /**
     * Hybrid Mode: receives pre-detected bounding boxes from `BubbleDetectorProcessor` on a strip,
     * annotates them with Set-of-Mark IDs (`[1]`, `[2]`, ...) or packs crops when visual context is off,
     * and translates every region via OpenAI-compatible API.
     */
    suspend fun translateDetectedRegions(
        stripBitmap: Bitmap,
        regions: List<Pair<RectF, Boolean>>, // (localRect, isOutsideBubble)
        useVisualContext: Boolean,
        storyHistory: List<String>,
        targetLanguage: String = getTargetLanguage(),
        tone: String = getTone(),
        glossary: String = getGlossary(),
        customPrompt: String = getCustomPrompt()
    ): List<TranslatedRegion> = withContext(Dispatchers.IO) {
        if (regions.isEmpty()) return@withContext emptyList()

        val ocrBaseUrl = if (isVisionModel()) getBaseUrl() else getOcrBaseUrl()
        val ocrApiKey = if (isVisionModel()) getApiKey() else getOcrApiKey()
        val ocrModel = if (isVisionModel()) getModel() else getOcrModel()

        val visualBitmap = if (useVisualContext) {
            drawSetOfMarkOverlay(stripBitmap, regions.map { it.first })
        } else {
            buildCropContactSheet(stripBitmap, regions.map { it.first })
        }

        val encoded = try {
            encodeBitmapJpegBase64(visualBitmap, maxSide = 1440, quality = 88)
        } finally {
            if (visualBitmap != stripBitmap) visualBitmap.recycle()
        }

        val needSecondPassTranslate = !isVisionModel() &&
            (getModel() != ocrModel || getBaseUrl() != ocrBaseUrl)

        val systemPrompt = buildHybridSystemPrompt(
            targetLanguage = targetLanguage,
            tone = tone,
            useVisualContext = useVisualContext,
            ocrOnlyMode = needSecondPassTranslate,
            glossary = glossary,
            customPrompt = customPrompt
        )

        val userPrompt = buildString {
            if (storyHistory.isNotEmpty() && !needSecondPassTranslate) {
                append("Recent translated dialogue for continuity:\n")
                storyHistory.takeLast(8).forEachIndexed { idx, line ->
                    append("${idx + 1}. $line\n")
                }
                append("\n")
            }
            append("There are ${regions.size} numbered text boxes labeled 1 to ${regions.size}.\n")
            append("Match EACH number strictly to the text INSIDE its colored rectangle.\n")
            val imgH = stripBitmap.height.coerceAtLeast(1)
            val imgW = stripBitmap.width.coerceAtLeast(1)
            regions.forEachIndexed { i, (rect, isOutside) ->
                val hint = if (isOutside) "outside_bubble" else "inside_bubble"
                val xPct = ((rect.centerX() / imgW) * 100f).toInt().coerceIn(0, 100)
                val yPct = ((rect.centerY() / imgH) * 100f).toInt().coerceIn(0, 100)
                append("Box ${i + 1}: $hint (pos x=${xPct}%, y=${yPct}%)\n")
            }
            append("Return ONLY valid JSON with an array `items` containing an entry for each box ID that has readable text.")
        }

        val messages = buildVisionMessages(systemPrompt, userPrompt, encoded)
        val rawResponse = callChatCompletions(
            baseUrl = ocrBaseUrl,
            apiKey = ocrApiKey,
            model = ocrModel,
            messages = messages,
            maxTokens = 4096,
            temperature = 0.2
        )

        var parsed = parseHybridRegions(rawResponse, regions)

        if (needSecondPassTranslate && parsed.isNotEmpty()) {
            val retranslated = translateTextBatch(
                items = parsed.map { it.id to it.originalText.ifBlank { it.translatedText } },
                storyHistory = storyHistory,
                targetLanguage = targetLanguage,
                tone = tone,
                glossary = glossary,
                customPrompt = customPrompt
            )
            parsed = parsed.map { r ->
                val better = retranslated[r.id]
                if (!better.isNullOrBlank()) r.copy(translatedText = better) else r
            }
        }

        parsed
    }

    /**
     * Text-only translation pass (used when the primary translation model is a text-only LLM
     * like DeepSeek/Llama paired with a separate Vision/OCR endpoint).
     */
    suspend fun translateTextBatch(
        items: List<Pair<Int, String>>,
        storyHistory: List<String>,
        targetLanguage: String = getTargetLanguage(),
        tone: String = getTone(),
        glossary: String = getGlossary(),
        customPrompt: String = getCustomPrompt()
    ): Map<Int, String> = withContext(Dispatchers.IO) {
        if (items.isEmpty()) return@withContext emptyMap()

        val systemPrompt = buildString {
            append("You are an expert manga/webtoon/comic translator.\n")
            append("Translate every numbered line naturally into $targetLanguage with tone: $tone.\n")
            append("Keep translations concise so they fit comfortably inside comic speech bubbles.\n")
            if (glossary.isNotBlank()) {
                append("Glossary / Character Names (MUST follow consistently):\n$glossary\n")
            }
            if (customPrompt.isNotBlank()) {
                append("Additional instructions:\n$customPrompt\n")
            }
            append("Return ONLY a valid JSON object: {\"items\": [{\"id\": 1, \"translation\": \"...\"}]}")
        }

        val userPrompt = buildString {
            if (storyHistory.isNotEmpty()) {
                append("Previous dialogue context:\n")
                storyHistory.takeLast(8).forEachIndexed { idx, line ->
                    append("${idx + 1}. $line\n")
                }
                append("\n")
            }
            append("Translate these lines:\n")
            for ((id, text) in items) {
                append("[$id] $text\n")
            }
        }

        val messages = JsonArray().apply {
            add(JsonObject().apply {
                addProperty("role", "system")
                addProperty("content", systemPrompt)
            })
            add(JsonObject().apply {
                addProperty("role", "user")
                addProperty("content", userPrompt)
            })
        }

        val raw = callChatCompletions(
            baseUrl = getBaseUrl(),
            apiKey = getApiKey(),
            model = getModel(),
            messages = messages,
            maxTokens = 4096,
            temperature = 0.25
        )

        val result = mutableMapOf<Int, String>()
        try {
            val jsonObj = extractJsonObject(raw)
            val arr = jsonObj?.getAsJsonArray("items")
            if (arr != null) {
                for (el in arr) {
                    if (!el.isJsonObject) continue
                    val obj = el.asJsonObject
                    val id = obj.get("id")?.asInt ?: continue
                    val tr = obj.get("translation")?.asString?.trim().orEmpty()
                    if (tr.isNotEmpty()) result[id] = tr
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse text batch translation response", e)
        }
        result
    }

    private fun buildCloudDetectionSystemPrompt(
        targetLanguage: String,
        tone: String,
        includeOutsideText: Boolean,
        includeSfx: Boolean,
        useVisualContext: Boolean,
        glossary: String,
        customPrompt: String
    ): String = buildString {
        append("You are an expert comic/manga/webtoon typesetter and translator.\n")
        append("Detect every text region in the image and translate it into $targetLanguage (tone: $tone).\n")
        if (useVisualContext) {
            append("Use the full visual context (character expressions, speaker gender, action, mood) to choose accurate pronouns, honorifics, and emotional nuance.\n")
        }
        if (includeOutsideText) {
            append("Include BOTH text inside speech bubbles/narration boxes AND floating/outside text outside bubbles.\n")
        } else {
            append("Include ONLY text inside speech bubbles and narration boxes. Ignore text outside bubbles.\n")
        }
        if (includeSfx) {
            append("Also include readable sound effects (SFX) with category \"sfx\".\n")
        } else {
            append("Skip purely decorative sound effects (SFX) unless they contain meaningful dialogue or narration.\n")
        }
        append("Group multi-line text belonging to the SAME bubble into ONE region.\n")
        append("Keep translations concise and natural so they fit well inside speech bubbles.\n")
        if (glossary.isNotBlank()) {
            append("Glossary / Character Names (MUST follow consistently):\n$glossary\n")
        }
        if (customPrompt.isNotBlank()) {
            append("Extra user instructions:\n$customPrompt\n")
        }
        append("\nOutput ONLY valid JSON (no markdown explanation) with this exact schema:\n")
        append("{\n")
        append("  \"items\": [\n")
        append("    {\n")
        append("      \"id\": 1,\n")
        append("      \"box_2d\": [ymin, xmin, ymax, xmax],\n")
        append("      \"category\": \"dialogue\" | \"thought\" | \"narration\" | \"shout\" | \"outside\" | \"sfx\",\n")
        append("      \"is_outside\": false,\n")
        append("      \"original\": \"source text\",\n")
        append("      \"translation\": \"translated text\"\n")
        append("    }\n")
        append("  ]\n")
        append("}\n")
        append("Coordinates in `box_2d` MUST be integers normalized to 0..1000 relative to image height (ymin, ymax) and width (xmin, xmax), tightly enclosing the text/bubble interior.\n")
        append("Order items in natural comic reading order (top-to-bottom). If no text exists, return {\"items\": []}.")
    }

    private fun buildHybridSystemPrompt(
        targetLanguage: String,
        tone: String,
        useVisualContext: Boolean,
        ocrOnlyMode: Boolean,
        glossary: String,
        customPrompt: String
    ): String = buildString {
        append("You are an expert comic/manga/webtoon OCR and translation assistant.\n")
        append("The image shows numbered red/blue boxes labeled [1], [2], ... corresponding to detected text regions.\n")
        if (ocrOnlyMode) {
            append("Accurately transcribe the original text inside each numbered box.\n")
        } else {
            append("For each numbered box, read the original text and translate it into $targetLanguage (tone: $tone).\n")
            if (useVisualContext) {
                append("Use the surrounding artwork (character expressions, speaker, mood) to make the translation natural and context-accurate.\n")
            }
            append("Keep translations concise so they fit cleanly in comic bubbles.\n")
            if (glossary.isNotBlank()) {
                append("Glossary / Character Names:\n$glossary\n")
            }
            if (customPrompt.isNotBlank()) {
                append("Extra user instructions:\n$customPrompt\n")
            }
        }
        append("If a numbered box contains no readable text (false positive), omit it or set translation to empty string.\n")
        append("Output ONLY valid JSON:\n")
        append("{\"items\": [{\"id\": 1, \"category\": \"dialogue\"|\"thought\"|\"narration\"|\"shout\"|\"outside\"|\"sfx\", \"original\": \"...\", \"translation\": \"...\"}]}")
    }

    private fun buildVisionMessages(systemPrompt: String, userPrompt: String, base64Jpeg: String): JsonArray {
        val userContent = JsonArray().apply {
            add(JsonObject().apply {
                addProperty("type", "text")
                addProperty("text", userPrompt)
            })
            add(JsonObject().apply {
                addProperty("type", "image_url")
                add("image_url", JsonObject().apply {
                    addProperty("url", "data:image/jpeg;base64,$base64Jpeg")
                    addProperty("detail", "high")
                })
            })
        }
        return JsonArray().apply {
            add(JsonObject().apply {
                addProperty("role", "system")
                addProperty("content", systemPrompt)
            })
            add(JsonObject().apply {
                addProperty("role", "user")
                add("content", userContent)
            })
        }
    }

    private suspend fun callChatCompletions(
        baseUrl: String,
        apiKey: String,
        model: String,
        messages: JsonArray,
        maxTokens: Int,
        temperature: Double
    ): String {
        val endpoint = "$baseUrl/chat/completions"
        val payload = JsonObject().apply {
            addProperty("model", model)
            add("messages", messages)
            addProperty("temperature", temperature)
            addProperty("max_tokens", maxTokens)
        }
        val bodyBytes = payload.toString().toByteArray(Charsets.UTF_8)

        var lastException: Exception? = null
        for (attempt in 0 until MAX_RETRIES) {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("Accept", "application/json")
                    if (apiKey.isNotEmpty()) {
                        setRequestProperty("Authorization", "Bearer $apiKey")
                    }
                    // OpenRouter recommended headers (harmless on other providers)
                    setRequestProperty("X-Title", "Astral Typer")
                }

                conn.outputStream.use { os ->
                    os.write(bodyBytes)
                    os.flush()
                }

                val code = conn.responseCode
                val respBody = readResponseBody(conn)
                conn.disconnect()

                if (code in 200..299) {
                    val root = JsonParser.parseString(respBody).asJsonObject
                    val choices = root.getAsJsonArray("choices")
                    if (choices != null && choices.size() > 0) {
                        val message = choices[0].asJsonObject.getAsJsonObject("message")
                        val contentEl = message?.get("content")
                        if (contentEl != null) {
                            return when {
                                contentEl.isJsonPrimitive -> contentEl.asString
                                contentEl.isJsonArray -> {
                                    contentEl.asJsonArray.joinToString("\n") { part ->
                                        if (part.isJsonObject) part.asJsonObject.get("text")?.asString.orEmpty() else ""
                                    }
                                }
                                else -> ""
                            }
                        }
                    }
                    throw ApiException("Empty choices in API response", code)
                }

                val errMsg = extractErrorMessage(respBody)
                if (code == 429 || code in 500..599) {
                    lastException = ApiException("HTTP $code: $errMsg", code)
                    if (attempt < MAX_RETRIES - 1) {
                        delay(1500L * (1L shl attempt))
                        continue
                    }
                }
                throw ApiException("HTTP $code: $errMsg", code)
            } catch (e: ApiException) {
                throw e
            } catch (e: Exception) {
                conn?.disconnect()
                lastException = e
                if (attempt < MAX_RETRIES - 1) {
                    delay(1200L * (1L shl attempt))
                }
            }
        }
        throw lastException ?: ApiException("Request failed after $MAX_RETRIES attempts")
    }

    private fun readResponseBody(conn: HttpURLConnection): String {
        val stream = try {
            if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
        } catch (_: Exception) {
            conn.errorStream
        } ?: return ""
        return BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
    }

    private fun extractErrorMessage(body: String): String {
        if (body.isBlank()) return "Empty error response"
        return try {
            val root = JsonParser.parseString(body).asJsonObject
            val err = root.get("error")
            when {
                err != null && err.isJsonObject -> err.asJsonObject.get("message")?.asString ?: body.take(200)
                err != null && err.isJsonPrimitive -> err.asString
                else -> body.take(200)
            }
        } catch (_: Exception) {
            body.take(200)
        }
    }

    private fun extractJsonObject(raw: String): JsonObject? {
        var cleaned = raw.trim()
        // Strip ```json ... ``` fences if present
        if (cleaned.startsWith("```")) {
            val firstNewline = cleaned.indexOf('\n')
            if (firstNewline != -1) {
                cleaned = cleaned.substring(firstNewline + 1)
            }
            val lastFence = cleaned.lastIndexOf("```")
            if (lastFence != -1) {
                cleaned = cleaned.substring(0, lastFence)
            }
            cleaned = cleaned.trim()
        }

        val startObj = cleaned.indexOf('{')
        val endObj = cleaned.lastIndexOf('}')
        if (startObj != -1 && endObj > startObj) {
            val slice = cleaned.substring(startObj, endObj + 1)
            return try {
                JsonParser.parseString(slice).asJsonObject
            } catch (e: Exception) {
                Log.w(TAG, "JSON parse warning: ${e.message}")
                null
            }
        }

        // Fallback if model returned a bare JSON array
        val startArr = cleaned.indexOf('[')
        val endArr = cleaned.lastIndexOf(']')
        if (startArr != -1 && endArr > startArr) {
            val slice = cleaned.substring(startArr, endArr + 1)
            return try {
                val arr = JsonParser.parseString(slice).asJsonArray
                JsonObject().apply { add("items", arr) }
            } catch (_: Exception) {
                null
            }
        }
        return null
    }

    private fun parseCloudDetectedRegions(raw: String, imgW: Int, imgH: Int): List<TranslatedRegion> {
        val root = extractJsonObject(raw) ?: return emptyList()
        val items = root.getAsJsonArray("items") ?: return emptyList()
        val out = mutableListOf<TranslatedRegion>()

        for ((idx, el) in items.withIndex()) {
            if (!el.isJsonObject) continue
            val obj = el.asJsonObject
            val translation = obj.get("translation")?.asString?.trim().orEmpty()
            val original = obj.get("original")?.asString?.trim().orEmpty()
            if (translation.isEmpty() && original.isEmpty()) continue

            val boxArr = obj.getAsJsonArray("box_2d") ?: continue
            if (boxArr.size() < 4) continue

            val ymin = boxArr[0].asFloat.coerceIn(0f, 1000f)
            val xmin = boxArr[1].asFloat.coerceIn(0f, 1000f)
            val ymax = boxArr[2].asFloat.coerceIn(0f, 1000f)
            val xmax = boxArr[3].asFloat.coerceIn(0f, 1000f)
            if (ymax <= ymin + 2f || xmax <= xmin + 2f) continue

            val rect = RectF(
                (xmin / 1000f) * imgW,
                (ymin / 1000f) * imgH,
                (xmax / 1000f) * imgW,
                (ymax / 1000f) * imgH
            )
            val category = obj.get("category")?.asString?.lowercase()?.trim().orEmpty().ifEmpty { "dialogue" }
            val isOutside = obj.get("is_outside")?.asBoolean ?: (category == "outside" || category == "sfx")
            val id = obj.get("id")?.asInt ?: (idx + 1)

            out.add(
                TranslatedRegion(
                    id = id,
                    rect = rect,
                    category = category,
                    originalText = original,
                    translatedText = translation.ifEmpty { original },
                    isOutsideBubble = isOutside
                )
            )
        }
        return out
    }

    private fun parseHybridRegions(
        raw: String,
        regions: List<Pair<RectF, Boolean>>
    ): List<TranslatedRegion> {
        val root = extractJsonObject(raw) ?: return emptyList()
        val items = root.getAsJsonArray("items") ?: return emptyList()
        val out = mutableListOf<TranslatedRegion>()

        for (el in items) {
            if (!el.isJsonObject) continue
            val obj = el.asJsonObject
            val id = obj.get("id")?.asInt ?: continue
            val idx = id - 1
            if (idx !in regions.indices) continue

            val translation = obj.get("translation")?.asString?.trim().orEmpty()
            val original = obj.get("original")?.asString?.trim().orEmpty()
            if (translation.isEmpty() && original.isEmpty()) continue

            val (rect, isOutsideDefault) = regions[idx]
            val category = obj.get("category")?.asString?.lowercase()?.trim().orEmpty()
                .ifEmpty { if (isOutsideDefault) "outside" else "dialogue" }
            val isOutside = isOutsideDefault || category == "outside" || category == "sfx"

            out.add(
                TranslatedRegion(
                    id = id,
                    rect = RectF(rect),
                    category = category,
                    originalText = original,
                    translatedText = translation.ifEmpty { original },
                    isOutsideBubble = isOutside
                )
            )
        }
        return out
    }

    private fun drawSetOfMarkOverlay(source: Bitmap, rects: List<RectF>): Bitmap {
        val copy = source.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(copy)
        val palette = intArrayOf(
            Color.rgb(220, 38, 38),   // Red
            Color.rgb(37, 99, 235),   // Blue
            Color.rgb(22, 163, 74),   // Green
            Color.rgb(217, 119, 6),   // Amber
            Color.rgb(147, 51, 234),  // Purple
            Color.rgb(13, 148, 136)   // Teal
        )
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(3f, source.width / 260f)
        }
        val badgeBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        val badgeBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.WHITE
            strokeWidth = 2.5f
        }
        val badgeText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = (source.width / 38f).coerceIn(20f, 34f)
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
        }

        rects.forEachIndexed { idx, r ->
            val col = palette[idx % palette.size]
            strokePaint.color = col
            badgeBg.color = col
            canvas.drawRect(r, strokePaint)

            val label = "${idx + 1}"
            val radius = (badgeText.textSize * 0.68f).coerceIn(14f, 24f)
            // Place badge just above top-left corner so it doesn't cover text inside the box
            val preferredCx = r.left + radius * 0.6f
            val preferredCy = if (r.top >= radius * 2.2f) r.top - radius * 0.7f else r.top + radius * 0.8f
            val cx = preferredCx.coerceIn(radius + 2f, copy.width - radius - 2f)
            val cy = preferredCy.coerceIn(radius + 2f, copy.height - radius - 2f)

            canvas.drawCircle(cx, cy, radius, badgeBg)
            canvas.drawCircle(cx, cy, radius, badgeBorder)
            val fm = badgeText.fontMetrics
            canvas.drawText(label, cx, cy - (fm.ascent + fm.descent) / 2f, badgeText)
        }
        return copy
    }

    /**
     * Packs individual detected text crops into a compact numbered contact sheet
     * (used when Visual Context is OFF to minimize token usage).
     */
    private fun buildCropContactSheet(source: Bitmap, rects: List<RectF>): Bitmap {
        val padding = 16
        val labelH = 28
        val cols = min(3, max(1, rects.size))
        val cellW = 360

        val crops = rects.map { r ->
            val l = (r.left.toInt() - 6).coerceIn(0, source.width - 1)
            val t = (r.top.toInt() - 6).coerceIn(0, source.height - 1)
            val ri = (r.right.toInt() + 6).coerceIn(l + 1, source.width)
            val b = (r.bottom.toInt() + 6).coerceIn(t + 1, source.height)
            Bitmap.createBitmap(source, l, t, ri - l, b - t)
        }

        val scaledCrops = crops.map { crop ->
            val scale = min(1f, (cellW - padding * 2).toFloat() / max(1, crop.width))
            val nw = max(1, (crop.width * scale).toInt())
            val nh = max(1, (crop.height * scale).toInt())
            val scaled = if (nw != crop.width || nh != crop.height) {
                Bitmap.createScaledBitmap(crop, nw, nh, true).also { crop.recycle() }
            } else crop
            scaled
        }

        val rows = (scaledCrops.size + cols - 1) / cols
        val rowHeights = IntArray(rows) { r ->
            var mh = 80
            for (c in 0 until cols) {
                val idx = r * cols + c
                if (idx < scaledCrops.size) {
                    mh = max(mh, scaledCrops[idx].height + labelH + padding * 2)
                }
            }
            mh
        }

        val totalW = cols * cellW
        val totalH = rowHeights.sum().coerceAtLeast(100)
        val sheet = Bitmap.createBitmap(totalW, totalH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        canvas.drawColor(Color.rgb(245, 245, 245))

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(200, 20, 20)
            textSize = 22f
            isFakeBoldText = true
        }
        val borderPaint = Paint().apply {
            style = Paint.Style.STROKE
            color = Color.LTGRAY
            strokeWidth = 2f
        }

        var curY = 0
        for (r in 0 until rows) {
            val rh = rowHeights[r]
            for (c in 0 until cols) {
                val idx = r * cols + c
                if (idx >= scaledCrops.size) break
                val x = c * cellW
                canvas.drawRect(x.toFloat(), curY.toFloat(), (x + cellW).toFloat(), (curY + rh).toFloat(), borderPaint)
                canvas.drawText("[${idx + 1}]", (x + padding).toFloat(), (curY + 24).toFloat(), textPaint)
                canvas.drawBitmap(scaledCrops[idx], (x + padding).toFloat(), (curY + labelH + 6).toFloat(), null)
                scaledCrops[idx].recycle()
            }
            curY += rh
        }
        return sheet
    }

    private fun encodeBitmapJpegBase64(bitmap: Bitmap, maxSide: Int, quality: Int): String {
        val maxDim = max(bitmap.width, bitmap.height)
        val toEncode = if (maxDim > maxSide) {
            val scale = maxSide.toFloat() / maxDim
            Bitmap.createScaledBitmap(
                bitmap,
                max(1, (bitmap.width * scale).toInt()),
                max(1, (bitmap.height * scale).toInt()),
                true
            )
        } else {
            bitmap
        }

        val baos = ByteArrayOutputStream()
        toEncode.compress(Bitmap.CompressFormat.JPEG, quality, baos)
        if (toEncode != bitmap) toEncode.recycle()
        return Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
    }
}

package com.example.core.ai

import android.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

/**
 * Gemini quick-preview image client v2.3 — turns a live-view screenshot
 * into a photorealistic kitchen image ("Nano Banana" image editing).
 *
 * API facts verified against Google's official docs on 2026-12-10
 * (ai.google.dev/gemini-api/docs/image-generation, /rate-limits and the
 * per-model pages) — they CONTRADICT the "500 free images/day" claim
 * from third-party guides, so the in-app copy must not repeat it:
 *
 *  - Current API: the Interactions API, POST
 *    `https://generativelanguage.googleapis.com/v1beta/interactions`,
 *    header `x-goog-api-key` + header `Api-Revision: 2026-05-20`,
 *    body `{model, input:[{type:"text",text},{type:"image",
 *    data:base64,mime_type:"image/jpeg"}], response_format:
 *    {type:"image", aspect_ratio:"16:9", image_size:"1K"}}`. The image
 *    comes back in `steps[]` model_output content blocks of type
 *    "image" (base64 `data`); the SDK exposes the same as
 *    `interaction.output_image.data`.
 *  - `gemini-2.5-flash-image` is now the LEGACY Nano Banana model
 *    ("Recommended migration path is Nano Banana 2 Lite") and, per the
 *    pricing page checked 2026-11-25, it shuts down 2027-03-15. It is
 *    kept here only as the last fallback, via the classic
 *    `generateContent` endpoint with
 *    `generationConfig.responseModalities: ["TEXT","IMAGE"]` and the
 *    image in `candidates[0].content.parts[].inlineData.data`.
 *  - FREE TIER: there is NONE for any Nano Banana image model through
 *    the API. The official pricing pages list Free Tier "Not available"
 *    for gemini-2.5-flash-image ($0.039/image paid), for
 *    gemini-3.1-flash-lite-image ($0.0336/image paid) and for
 *    gemini-nano-banana-3 (rate limits: Free "Not supported"; Tier 1
 *    needs $5 prepay). Free image generation exists only inside the
 *    consumer Gemini app / Flow, not through an API key. A free key
 *    calling these models fails — mapped here to BILLING_REQUIRED so
 *    the user gets an honest Arabic explanation, not a raw error.
 *  - Output is 1K by default (1024x1024 for the legacy model; the
 *    Interactions models match the input aspect ratio). All generated
 *    images carry a SynthID watermark. Complex outputs can take
 *    minutes — the docs recommend a 300s+ client timeout.
 *
 * Model churn is fast (gemini-2.0-flash already 404s), so the client
 * tries a chain and only treats 404 as "try the next model", the same
 * pattern as [GeminiDirectClient]. The key travels in the
 * `x-goog-api-key` header only — it never appears in a request body
 * and is never logged.
 */
enum class AiImageFailure {
    INVALID_KEY,
    BILLING_REQUIRED,
    QUOTA_EXCEEDED,
    MODEL_UNAVAILABLE,
    NETWORK,
    TIMEOUT,
    EMPTY_RESPONSE,
    SERVER_ERROR
}

sealed interface AiImageResult {
    data class Success(val imageBytes: ByteArray, val modelUsed: String) : AiImageResult
    data class Failure(val kind: AiImageFailure, val detail: String? = null) : AiImageResult
}

object GeminiImagePreviewClient {

    /** English prompt: model instructions, kept in English on purpose. */
    const val PREVIEW_PROMPT =
        "Turn this 3D kitchen model screenshot into a photorealistic interior photograph. " +
            "Keep the exact layout, cabinets, colours, materials and proportions. " +
            "Realistic warm lighting, no text, no watermark, no people."

    private const val INTERACTIONS_URL =
        "https://generativelanguage.googleapis.com/v1beta/interactions"
    private const val API_REVISION = "2026-05-20"
    private const val GENERATE_CONTENT_TEMPLATE =
        "https://generativelanguage.googleapis.com/v1beta/models/%s:generateContent"

    /** Tried in order on the Interactions API; a 404 falls through. */
    val INTERACTIONS_MODELS = listOf("gemini-nano-banana-2.1", "gemini-nano-banana-3")

    /** Legacy model, last resort via generateContent (shuts down 2027-03-15). */
    const val LEGACY_MODEL = "gemini-2.5-flash-image"

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            // Docs: complex image outputs can take minutes; 300s+ recommended.
            .readTimeout(300, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    suspend fun generatePreview(jpegBytes: ByteArray, apiKey: String): AiImageResult =
        withContext(Dispatchers.IO) {
            val base64Jpeg = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
            for (model in INTERACTIONS_MODELS) {
                val request = Request.Builder()
                    .url(INTERACTIONS_URL)
                    .header("x-goog-api-key", apiKey)
                    .header("Api-Revision", API_REVISION)
                    .post(
                        buildInteractionsRequestBody(PREVIEW_PROMPT, base64Jpeg, model)
                            .toRequestBody("application/json".toMediaType())
                    )
                    .build()
                when (val attempt = executeImageRequest(request, ::extractImageFromInteractionsResponse)) {
                    is ImageAttempt.Found -> return@withContext AiImageResult.Success(attempt.bytes, model)
                    is ImageAttempt.NextModel -> continue
                    is ImageAttempt.Failed -> return@withContext AiImageResult.Failure(attempt.kind, attempt.detail)
                }
            }
            val legacyRequest = Request.Builder()
                .url(GENERATE_CONTENT_TEMPLATE.format(LEGACY_MODEL))
                .header("x-goog-api-key", apiKey)
                .post(
                    buildGenerateContentRequestBody(PREVIEW_PROMPT, base64Jpeg)
                        .toRequestBody("application/json".toMediaType())
                )
                .build()
            when (val attempt = executeImageRequest(legacyRequest, ::extractImageFromGenerateContentResponse)) {
                is ImageAttempt.Found -> AiImageResult.Success(attempt.bytes, LEGACY_MODEL)
                is ImageAttempt.NextModel -> AiImageResult.Failure(AiImageFailure.MODEL_UNAVAILABLE)
                is ImageAttempt.Failed -> AiImageResult.Failure(attempt.kind, attempt.detail)
            }
        }

    private sealed interface ImageAttempt {
        data class Found(val bytes: ByteArray) : ImageAttempt
        data object NextModel : ImageAttempt
        data class Failed(val kind: AiImageFailure, val detail: String? = null) : ImageAttempt
    }

    private fun executeImageRequest(
        request: Request,
        extract: (String) -> ByteArray?
    ): ImageAttempt {
        try {
            httpClient.newCall(request).execute().use { response ->
                val bodyText = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    val bytes = extract(bodyText)
                    if (bytes != null) return ImageAttempt.Found(bytes)
                    val errorCode = runCatching {
                        JSONObject(bodyText).optJSONObject("error")?.optInt("code", 0)
                    }.getOrNull() ?: 0
                    return if (errorCode != 0) {
                        ImageAttempt.Failed(mapErrorToFailure(errorCode, bodyText), errorCode.toString())
                    } else {
                        ImageAttempt.Failed(AiImageFailure.EMPTY_RESPONSE)
                    }
                }
                return when (response.code) {
                    404 -> ImageAttempt.NextModel
                    else -> ImageAttempt.Failed(
                        mapErrorToFailure(response.code, bodyText),
                        response.code.toString()
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SocketTimeoutException) {
            return ImageAttempt.Failed(AiImageFailure.TIMEOUT)
        } catch (_: IOException) {
            return ImageAttempt.Failed(AiImageFailure.NETWORK)
        }
    }

    /**
     * Interactions API request body. The API key is deliberately NOT in
     * here — it travels in the `x-goog-api-key` header only.
     */
    fun buildInteractionsRequestBody(prompt: String, base64Jpeg: String, model: String): String {
        return JSONObject().apply {
            put("model", model)
            put(
                "input",
                JSONArray().apply {
                    put(JSONObject().apply {
                        put("type", "text")
                        put("text", prompt)
                    })
                    put(JSONObject().apply {
                        put("type", "image")
                        put("data", base64Jpeg)
                        put("mime_type", "image/jpeg")
                    })
                }
            )
            put(
                "response_format",
                JSONObject().apply {
                    put("type", "image")
                    put("aspect_ratio", "16:9")
                    put("image_size", "1K")
                }
            )
        }.toString()
    }

    /** Classic generateContent body for the legacy image model. */
    fun buildGenerateContentRequestBody(prompt: String, base64Jpeg: String): String {
        return JSONObject().apply {
            put(
                "contents",
                JSONArray().put(
                    JSONObject().put(
                        "parts",
                        JSONArray().apply {
                            put(JSONObject().put("text", prompt))
                            put(
                                JSONObject().put(
                                    "inlineData",
                                    JSONObject().apply {
                                        put("mimeType", "image/jpeg")
                                        put("data", base64Jpeg)
                                    }
                                )
                            )
                        }
                    )
                )
            )
            put(
                "generationConfig",
                JSONObject().apply {
                    put(
                        "responseModalities",
                        JSONArray().apply {
                            put("TEXT")
                            put("IMAGE")
                        }
                    )
                }
            )
        }.toString()
    }

    /**
     * Interactions API response: the image lives in `steps[]` model_output
     * content blocks of type "image" (base64 `data`); the SDK shortcut
     * `interaction.output_image.data` is checked first. Returns null when
     * the response carries no image at all.
     */
    fun extractImageFromInteractionsResponse(responseBody: String): ByteArray? {
        return try {
            val root = JSONObject(responseBody)
            val shortcut = root.optJSONObject("interaction")
                ?.optJSONObject("output_image")
                ?.optString("data")
                .takeIf { !it.isNullOrBlank() }
                ?: root.optJSONObject("output_image")
                    ?.optString("data")
                    .takeIf { !it.isNullOrBlank() }
            if (shortcut != null) {
                decodeImage(shortcut)?.let { return it }
            }
            val steps = root.optJSONArray("steps") ?: return scanForImageData(root)
            for (i in 0 until steps.length()) {
                val step = steps.optJSONObject(i) ?: continue
                if (step.optString("type") != "model_output") continue
                val content = step.optJSONArray("content") ?: continue
                for (j in 0 until content.length()) {
                    val block = content.optJSONObject(j) ?: continue
                    if (block.optString("type") != "image") continue
                    val data = block.optString("data")
                    if (data.isNotBlank()) return decodeImage(data)
                }
            }
            scanForImageData(root)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Last-resort scan: any object anywhere in the JSON that carries a
     * base64 image payload (a `data` string with an image mime type, or
     * a block typed "image"). Guards against Google renaming the
     * documented envelope while keeping the same block shape.
     */
    private fun scanForImageData(node: Any?): ByteArray? {
        when (node) {
            is JSONObject -> {
                val data = node.optString("data")
                val mime = node.optString("mime_type").ifBlank { node.optString("mimeType") }
                val type = node.optString("type")
                if (data.length > 100 && (mime.startsWith("image/") || type == "image")) {
                    runCatching { return decodeImage(data) }
                }
                val keys = node.keys()
                while (keys.hasNext()) {
                    val hit = scanForImageData(node.opt(keys.next()))
                    if (hit != null) return hit
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    val hit = scanForImageData(node.opt(i))
                    if (hit != null) return hit
                }
            }
        }
        return null
    }

    /** Classic generateContent response: `candidates[0].content.parts[].inlineData.data`. */
    fun extractImageFromGenerateContentResponse(responseBody: String): ByteArray? {
        return try {
            val root = JSONObject(responseBody)
            val candidates = root.optJSONArray("candidates") ?: return null
            val first = candidates.optJSONObject(0) ?: return null
            val content = first.optJSONObject("content") ?: return null
            val parts = content.optJSONArray("parts") ?: return null
            for (i in 0 until parts.length()) {
                val part = parts.optJSONObject(i) ?: continue
                val inline = part.optJSONObject("inlineData")
                    ?: part.optJSONObject("inline_data")
                    ?: continue
                val data = inline.optString("data")
                if (data.isNotBlank()) return decodeImage(data)
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun decodeImage(base64: String): ByteArray? {
        return try {
            Base64.decode(base64, Base64.DEFAULT)
                .takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * HTTP status + error body -> failure kind. A 400/401/403 whose body
     * mentions billing means the key has no billing enabled (image models
     * have no free tier) — that is a different message from "wrong key".
     */
    fun mapErrorToFailure(code: Int, body: String): AiImageFailure {
        return when (code) {
            429 -> AiImageFailure.QUOTA_EXCEEDED
            404 -> AiImageFailure.MODEL_UNAVAILABLE
            400, 401, 403 -> {
                val lower = body.lowercase()
                if ("billing" in lower || "not enabled" in lower) AiImageFailure.BILLING_REQUIRED
                else AiImageFailure.INVALID_KEY
            }
            else -> AiImageFailure.SERVER_ERROR
        }
    }
}

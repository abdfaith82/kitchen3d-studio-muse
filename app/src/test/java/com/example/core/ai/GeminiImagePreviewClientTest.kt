package com.example.core.ai

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * v2.3 — Gemini quick preview client tests.
 *
 * The live API cannot be tested here (no key on this machine and the
 * image models need billing enabled); these tests cover the pure parts:
 * the request bodies, the response parsing and the error mapping.
 * A sample image payload is a 1x1 transparent PNG, base64-encoded.
 *
 * Robolectric is required: `org.json.JSONObject` and
 * `android.util.Base64` live in android.jar, whose methods are stubs
 * that throw RuntimeException("Stub!") in a plain JVM unit test — the
 * first CI run failed exactly that way (8 of 10 tests).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GeminiImagePreviewClientTest {

    private val samplePngBase64 =
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8Xw8AAwMCAO+ip1sAAAAASUVORK5CYII="

    @Test
    fun interactionsBodyHasModelInputAndImagePart() {
        val body = GeminiImagePreviewClient.buildInteractionsRequestBody(
            prompt = GeminiImagePreviewClient.PREVIEW_PROMPT,
            base64Jpeg = "AAAABBBB",
            model = "gemini-nano-banana-2.1"
        )
        val json = JSONObject(body)
        assertEquals("gemini-nano-banana-2.1", json.getString("model"))
        val input = json.getJSONArray("input")
        assertEquals(2, input.length())
        assertEquals("text", input.getJSONObject(0).getString("type"))
        assertTrue(input.getJSONObject(0).getString("text").contains("photorealistic"))
        val image = input.getJSONObject(1)
        assertEquals("image", image.getString("type"))
        assertEquals("AAAABBBB", image.getString("data"))
        assertEquals("image/jpeg", image.getString("mime_type"))
        val format = json.getJSONObject("response_format")
        assertEquals("image", format.getString("type"))
        // The API key must never appear in a request body: it travels in
        // the x-goog-api-key header only.
        assertFalse(body.contains("AIza"))
        assertFalse(body.contains("api_key"))
        assertFalse(body.contains("apiKey"))
    }

    @Test
    fun generateContentBodyHasImageAndTextPartsAndNoKey() {
        val body = GeminiImagePreviewClient.buildGenerateContentRequestBody(
            prompt = GeminiImagePreviewClient.PREVIEW_PROMPT,
            base64Jpeg = "AAAABBBB"
        )
        val json = JSONObject(body)
        val parts = json.getJSONArray("contents")
            .getJSONObject(0).getJSONArray("parts")
        assertEquals(2, parts.length())
        assertTrue(parts.getJSONObject(0).getString("text").contains("photorealistic"))
        val inline = parts.getJSONObject(1).getJSONObject("inlineData")
        assertEquals("image/jpeg", inline.getString("mimeType"))
        assertEquals("AAAABBBB", inline.getString("data"))
        val modalities = json.getJSONObject("generationConfig")
            .getJSONArray("responseModalities")
        assertTrue((0 until modalities.length()).any { modalities.getString(it) == "IMAGE" })
        assertFalse(body.contains("AIza"))
    }

    @Test
    fun interactionsResponseExtractsImageFromModelOutputSteps() {
        val response = JSONObject().apply {
            put(
                "steps",
                org.json.JSONArray().apply {
                    put(JSONObject().apply {
                        put("type", "reasoning")
                        put("content", org.json.JSONArray())
                    })
                    put(JSONObject().apply {
                        put("type", "model_output")
                        put(
                            "content",
                            org.json.JSONArray().apply {
                                put(JSONObject().apply {
                                    put("type", "text")
                                    put("text", "Here is your kitchen.")
                                })
                                put(JSONObject().apply {
                                    put("type", "image")
                                    put("mime_type", "image/png")
                                    put("data", samplePngBase64)
                                })
                            }
                        )
                    })
                }
            )
        }.toString()
        val bytes = GeminiImagePreviewClient.extractImageFromInteractionsResponse(response)
        assertNotNull(bytes)
        // PNG magic: 89 50 4E 47.
        assertEquals(0x89, bytes!![0].toInt() and 0xFF)
        assertEquals(0x50, bytes[1].toInt() and 0xFF)
        assertEquals(0x4E, bytes[2].toInt() and 0xFF)
        assertEquals(0x47, bytes[3].toInt() and 0xFF)
    }

    @Test
    fun interactionsResponseExtractsImageFromOutputImageShortcut() {
        val response = JSONObject().apply {
            put(
                "interaction",
                JSONObject().put(
                    "output_image",
                    JSONObject().apply {
                        put("mime_type", "image/png")
                        put("data", samplePngBase64)
                    }
                )
            )
        }.toString()
        val bytes = GeminiImagePreviewClient.extractImageFromInteractionsResponse(response)
        assertNotNull(bytes)
        assertEquals(0x89, bytes!![0].toInt() and 0xFF)
    }

    @Test
    fun interactionsResponseWithNoImageReturnsNull() {
        val response = JSONObject().apply {
            put(
                "steps",
                org.json.JSONArray().put(
                    JSONObject().apply {
                        put("type", "model_output")
                        put(
                            "content",
                            org.json.JSONArray().put(
                                JSONObject().apply {
                                    put("type", "text")
                                    put("text", "I cannot generate images.")
                                }
                            )
                        )
                    }
                )
            )
        }.toString()
        assertNull(GeminiImagePreviewClient.extractImageFromInteractionsResponse(response))
    }

    @Test
    fun interactionsResponseWithGarbageReturnsNullWithoutCrashing() {
        assertNull(GeminiImagePreviewClient.extractImageFromInteractionsResponse("not json at all"))
        assertNull(GeminiImagePreviewClient.extractImageFromInteractionsResponse("{}"))
        assertNull(GeminiImagePreviewClient.extractImageFromInteractionsResponse("{\"steps\": []}"))
    }

    @Test
    fun generateContentResponseExtractsInlineDataImage() {
        val response = JSONObject().apply {
            put(
                "candidates",
                org.json.JSONArray().put(
                    JSONObject().put(
                        "content",
                        JSONObject().put(
                            "parts",
                            org.json.JSONArray().apply {
                                put(JSONObject().put("text", "Here it is."))
                                put(
                                    JSONObject().put(
                                        "inlineData",
                                        JSONObject().apply {
                                            put("mimeType", "image/png")
                                            put("data", samplePngBase64)
                                        }
                                    )
                                )
                            }
                        )
                    )
                )
            )
        }.toString()
        val bytes = GeminiImagePreviewClient.extractImageFromGenerateContentResponse(response)
        assertNotNull(bytes)
        assertEquals(0x89, bytes!![0].toInt() and 0xFF)
    }

    @Test
    fun generateContentResponseWithTextOnlyReturnsNull() {
        val response = JSONObject().apply {
            put(
                "candidates",
                org.json.JSONArray().put(
                    JSONObject().put(
                        "content",
                        JSONObject().put(
                            "parts",
                            org.json.JSONArray().put(
                                JSONObject().put("text", "No image for you.")
                            )
                        )
                    )
                )
            )
        }.toString()
        assertNull(GeminiImagePreviewClient.extractImageFromGenerateContentResponse(response))
    }

    @Test
    fun generateContentErrorJsonReturnsNullWithoutCrashing() {
        val error = JSONObject().apply {
            put(
                "error",
                JSONObject().apply {
                    put("code", 400)
                    put("message", "API key not valid.")
                    put("status", "INVALID_ARGUMENT")
                }
            )
        }.toString()
        assertNull(GeminiImagePreviewClient.extractImageFromGenerateContentResponse(error))
        assertNull(GeminiImagePreviewClient.extractImageFromGenerateContentResponse("garbage"))
    }

    @Test
    fun errorMappingCoversAllKnownStatuses() {
        assertEquals(
            AiImageFailure.INVALID_KEY,
            GeminiImagePreviewClient.mapErrorToFailure(
                400, """{"error":{"message":"API key not valid."}}"""
            )
        )
        assertEquals(
            AiImageFailure.INVALID_KEY,
            GeminiImagePreviewClient.mapErrorToFailure(401, "{}")
        )
        assertEquals(
            AiImageFailure.BILLING_REQUIRED,
            GeminiImagePreviewClient.mapErrorToFailure(
                403,
                """{"error":{"message":"Billing account not found. Enable billing for this project."}}"""
            )
        )
        assertEquals(
            AiImageFailure.BILLING_REQUIRED,
            GeminiImagePreviewClient.mapErrorToFailure(
                400,
                """{"error":{"message":"This API is not enabled for this project."}}"""
            )
        )
        assertEquals(
            AiImageFailure.QUOTA_EXCEEDED,
            GeminiImagePreviewClient.mapErrorToFailure(429, "{}")
        )
        assertEquals(
            AiImageFailure.MODEL_UNAVAILABLE,
            GeminiImagePreviewClient.mapErrorToFailure(404, "{}")
        )
        assertEquals(
            AiImageFailure.SERVER_ERROR,
            GeminiImagePreviewClient.mapErrorToFailure(500, "{}")
        )
    }
}

package com.example.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.data.CameraMotion
import com.example.data.ShotSpec
import com.example.data.StoryboardPlan
import com.example.data.VideoAspectRatio
import com.example.data.VisualStyle
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.AspectRatio
import com.google.firebase.ai.type.ImageConfig
import com.google.firebase.ai.type.ImagePart
import com.google.firebase.ai.type.ImageSize
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "DiffusionAiService"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val IMAGE_GEN_TIMEOUT_MS = 60_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

class DiffusionAiService {

    private val storyboardSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string(description = "Short poetic 2-4 word title for the video"),
            "logline" to Schema.string(description = "One concise sentence describing the visual narrative arc"),
            "colorPalette" to Schema.string(description = "Concise color grading description e.g. teal shadows, amber highlights"),
            "shots" to Schema.array(
                description = "Ordered sequence of consecutive video keyframes",
                items = Schema.obj(
                    properties = mapOf(
                        "title" to Schema.string(description = "2-3 word shot label"),
                        "diffusionPrompt" to Schema.string(
                            description = "Rich self-contained visual prompt describing exact composition, subject pose, motion moment, environment, lens, and lighting for this single video frame"
                        ),
                        "cameraMotion" to Schema.enumeration(
                            values = listOf("zoom_in", "zoom_out", "pan_right", "pan_left", "drift_up", "orbit"),
                            description = "Camera movement across this shot"
                        ),
                        "lightingCue" to Schema.string(description = "Brief lighting note for continuity")
                    )
                )
            )
        )
    )

    private fun directorConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = storyboardSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private fun textConfig(level: ThinkingLevel) = generationConfig {
        maxOutputTokens = 1024
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryDirectorModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = directorConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackDirectorModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = directorConfig(ThinkingLevel.MINIMAL)
        )
    }

    private val primaryEnhanceModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = textConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackEnhanceModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = textConfig(ThinkingLevel.MINIMAL)
        )
    }

    private fun imageModelForRatio(ratio: VideoAspectRatio): GenerativeModel {
        val config = generationConfig {
            responseModalities = listOf(ResponseModality.IMAGE)
            when (ratio) {
                VideoAspectRatio.LANDSCAPE -> {
                    imageConfig = ImageConfig.builder()
                        .setAspectRatio(AspectRatio.LANDSCAPE_16x9)
                        .setImageSize(ImageSize.SIZE_1K)
                        .build()
                }
                VideoAspectRatio.PORTRAIT -> {
                    imageConfig = ImageConfig.builder()
                        .setAspectRatio(AspectRatio.PORTRAIT_9x16)
                        .setImageSize(ImageSize.SIZE_1K)
                        .build()
                }
                VideoAspectRatio.SQUARE -> {
                    // Omitting imageConfig defaults safely to 1:1 square at 1K resolution.
                }
            }
        }
        return Firebase.ai.generativeModel(
            modelName = "gemini-nano-banana-2.1",
            generationConfig = config
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    suspend fun enhancePrompt(
        rawPrompt: String,
        style: VisualStyle,
        onStream: (String) -> Unit
    ): String {
        val instruction = """
            Rewrite the user's video idea into one vivid, cinematic diffusion prompt (max 55 words).
            Incorporate visual style cues from: ${style.descriptor}.
            Focus on subject motion, lens depth, atmosphere, and lighting. Output only the prompt text, no quotes or preamble.
            User idea: $rawPrompt
        """.trimIndent()

        return runWithFallback(primaryEnhanceModel, fallbackEnhanceModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(instruction).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    onStream(buffer.toString().trim())
                }
            }
            buffer.toString().trim().ifEmpty {
                error("AI Director returned an empty prompt enhancement.")
            }
        }
    }

    suspend fun planStoryboard(
        userPrompt: String,
        negativePrompt: String,
        style: VisualStyle,
        aspectRatio: VideoAspectRatio,
        frameCount: Int,
        seed: Long,
        onStreamText: (String) -> Unit
    ): StoryboardPlan {
        val negativeClause = if (negativePrompt.isNotBlank()) {
            "Avoid these elements: $negativePrompt."
        } else {
            "Avoid text, watermarks, distorted anatomy, or abrupt jarring jumps."
        }

        val directorPrompt = """
            You are a film director designing a cohesive $frameCount-shot AI diffusion video sequence.
            User concept: "$userPrompt"
            Visual style: ${style.label} — ${style.descriptor}
            Aspect ratio: ${aspectRatio.id}
            Visual seed reference: $seed
            $negativeClause

            Create EXACTLY $frameCount sequential keyframes that feel like continuous moments from the SAME single film scene with consistent subject appearance, environment, and color grading. Progress the motion naturally from shot 1 to shot $frameCount.
            Return JSON matching the configured schema.
        """.trimIndent()

        val jsonString = runWithFallback(primaryDirectorModel, fallbackDirectorModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(directorPrompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    onStreamText(buffer.toString())
                }
            }
            buffer.toString()
        }

        if (jsonString.isBlank()) {
            error("AI Director returned an empty storyboard.")
        }

        val json = JSONObject(jsonString)
        val title = json.optString("title", "Untitled Diffusion").ifBlank { "Untitled Diffusion" }
        val logline = json.optString("logline", userPrompt)
        val colorPalette = json.optString("colorPalette", style.label)
        val shotsArray = json.getJSONArray("shots")
        val shots = (0 until shotsArray.length()).map { idx ->
            val item = shotsArray.getJSONObject(idx)
            ShotSpec(
                index = idx,
                title = item.optString("title", "Shot ${idx + 1}").ifBlank { "Shot ${idx + 1}" },
                diffusionPrompt = item.getString("diffusionPrompt"),
                cameraMotion = CameraMotion.fromId(item.optString("cameraMotion", "zoom_in")),
                lightingCue = item.optString("lightingCue", style.label)
            )
        }

        if (shots.isEmpty()) {
            error("Storyboard did not contain any shots.")
        }

        return StoryboardPlan(
            title = title,
            logline = logline,
            colorPalette = colorPalette,
            shots = shots.take(frameCount)
        )
    }

    suspend fun synthesizeKeyframe(
        shot: ShotSpec,
        style: VisualStyle,
        aspectRatio: VideoAspectRatio,
        negativePrompt: String,
        seed: Long,
        previousFrame: Bitmap?
    ): Bitmap {
        val model = imageModelForRatio(aspectRatio)
        val negativeLine = if (negativePrompt.isNotBlank()) {
            "Do NOT include: $negativePrompt, text, captions, logos, watermarks."
        } else {
            "Do NOT include text, captions, logos, borders, or watermarks."
        }

        val fullPrompt = buildString {
            append("High-resolution cinematic video keyframe (frame #${shot.index + 1}, seed $seed). ")
            append(shot.diffusionPrompt)
            append(". Style direction: ")
            append(style.descriptor)
            append(". Lighting continuity: ")
            append(shot.lightingCue)
            append(". ")
            append(negativeLine)
        }

        val response = withTimeout(IMAGE_GEN_TIMEOUT_MS) {
            if (previousFrame != null) {
                model.generateContent(
                    content {
                        image(previousFrame)
                        text(
                            "Keep the exact same world, character/subject identity, art medium, and color grading as this previous video frame, advancing the camera and motion smoothly to the next moment: $fullPrompt"
                        )
                    }
                )
            } else {
                model.generateContent(fullPrompt)
            }
        }

        val imagePart = response.candidates.firstOrNull()
            ?.content?.parts?.filterIsInstance<ImagePart>()
            ?.firstOrNull()

        return imagePart?.image
            ?: error("Diffusion model returned no image for shot ${shot.index + 1}.")
    }
}

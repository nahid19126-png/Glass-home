package com.example.ai

import android.graphics.Bitmap
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.AspectRatio
import com.google.firebase.ai.type.ImageConfig
import com.google.firebase.ai.type.ImagePart
import com.google.firebase.ai.type.ImageSize
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * Generates vertical 3-Layer Depth wallpaper artwork via Firebase AI Logic (Gemini image model).
 * Never synthesizes fake fallback bitmaps on error; failures propagate directly to the UI state.
 */
class AiWallpaperRepository(
    private val modelProvider: () -> GenerativeModel = { defaultModel }
) {
    private val model: GenerativeModel by lazy { modelProvider() }

    suspend fun generateWallpaperBitmap(
        prompt: String,
        styleTag: String
    ): Bitmap {
        val cleanPrompt = prompt.trim()
        val fullPrompt = buildDepthPrompt(cleanPrompt, styleTag)
        val response = withTimeout(60_000L) {
            withContext(Dispatchers.IO) {
                model.generateContent(fullPrompt)
            }
        }
        val imagePart = response.candidates.firstOrNull()
            ?.content
            ?.parts
            ?.filterIsInstance<ImagePart>()
            ?.firstOrNull()
        return imagePart?.image
            ?: throw IllegalStateException("No image was returned by Gemini.")
    }

    companion object {
        private val defaultModel: GenerativeModel by lazy {
            val config = generationConfig {
                responseModalities = listOf(ResponseModality.IMAGE)
                imageConfig = ImageConfig.builder()
                    .setAspectRatio(AspectRatio.PORTRAIT_9x16)
                    .setImageSize(ImageSize.SIZE_1K)
                    .build()
            }
            Firebase.ai.generativeModel(
                modelName = "gemini-nano-banana-2.1",
                generationConfig = config
            )
        }

        fun buildDepthPrompt(userPrompt: String, styleTag: String): String {
            val subjectDesc = userPrompt.ifBlank {
                "dramatic misty obsidian mountain peak rising into atmospheric glow"
            }
            val styleDesc = styleTag.ifBlank { "Minimalist" }
            return "Vertical smartphone home screen wallpaper, clean uncluttered dark atmospheric sky in the upper fifth for crisp clock readability, prominent centered foreground subject silhouette rising softly into the upper-middle horizon for 3-layer parallax depth separation, $styleDesc aesthetic, $subjectDesc, ultra-clean lighting, no text, no clock, no icons, no watermark."
        }
    }
}

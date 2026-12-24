package com.example.ui.settings

import android.app.Application
import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.AiWallpaperRepository
import com.example.ai.DepthWallpaperComposer
import com.example.data.LauncherPreferences
import com.example.model.GeneratedWallpaperItem
import com.google.firebase.ai.type.QuotaExceededException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

sealed interface WallpaperGenUiState {
    data object Idle : WallpaperGenUiState
    data class Loading(val prompt: String, val styleTag: String) : WallpaperGenUiState
    data class Success(
        val id: String,
        val prompt: String,
        val styleTag: String,
        val backgroundBitmap: Bitmap,
        val foregroundBitmap: Bitmap,
        val savedItem: GeneratedWallpaperItem? = null
    ) : WallpaperGenUiState
    data class Error(val message: String) : WallpaperGenUiState
}

class WallpaperStudioViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = LauncherPreferences.getInstance(application)
    private val repository = AiWallpaperRepository()

    private val _uiState = MutableStateFlow<WallpaperGenUiState>(WallpaperGenUiState.Idle)
    val uiState: StateFlow<WallpaperGenUiState> = _uiState.asStateFlow()

    val history: StateFlow<List<GeneratedWallpaperItem>> = prefs.generatedWallpaperHistory
    val activeWallpaperId: StateFlow<String?> = prefs.activeGeneratedWallpaperId

    fun generateWallpaper(prompt: String, styleTag: String) {
        val trimmed = prompt.trim()
        val effectivePrompt = trimmed.ifEmpty { "$styleTag depth horizon" }
        val appContext = getApplication<Application>()
        if (com.google.firebase.FirebaseApp.getApps(appContext).isEmpty() &&
            com.google.firebase.FirebaseOptions.fromResource(appContext) == null
        ) {
            _uiState.value = WallpaperGenUiState.Error(
                "Firebase AI Logic is not provisioned yet. Accept the Firebase setup prompt in AI Studio to enable Gemini wallpaper generation."
            )
            return
        }
        viewModelScope.launch {
            _uiState.value = WallpaperGenUiState.Loading(effectivePrompt, styleTag)
            try {
                val rawBitmap = repository.generateWallpaperBitmap(trimmed, styleTag)
                val pair = withContext(Dispatchers.Default) {
                    DepthWallpaperComposer.composeDepthPair(rawBitmap)
                }
                _uiState.value = WallpaperGenUiState.Success(
                    id = "ai_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}",
                    prompt = effectivePrompt,
                    styleTag = styleTag,
                    backgroundBitmap = pair.background,
                    foregroundBitmap = pair.foregroundSubject
                )
            } catch (e: TimeoutCancellationException) {
                _uiState.value = WallpaperGenUiState.Error(
                    "Wallpaper generation timed out after 60 seconds. Check your connection and retry."
                )
            } catch (e: QuotaExceededException) {
                _uiState.value = WallpaperGenUiState.Error(
                    "Gemini image generation quota exceeded. Please try again shortly."
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI wallpaper generation failed", e)
                _uiState.value = WallpaperGenUiState.Error(
                    e.localizedMessage?.takeIf { it.isNotBlank() }
                        ?: "Unable to generate wallpaper right now."
                )
            }
        }
    }

    fun saveCurrentToHistory(setActive: Boolean = false): GeneratedWallpaperItem? {
        val current = _uiState.value as? WallpaperGenUiState.Success ?: return null
        current.savedItem?.let { existing ->
            if (setActive) {
                prefs.setActiveGeneratedWallpaper(existing.id)
            }
            return existing
        }
        val (bgPath, fgPath) = DepthWallpaperComposer.saveWallpaperPair(
            context = getApplication(),
            id = current.id,
            background = current.backgroundBitmap,
            foreground = current.foregroundBitmap
        )
        val item = GeneratedWallpaperItem(
            id = current.id,
            prompt = current.prompt,
            styleTag = current.styleTag,
            backgroundPath = bgPath,
            foregroundPath = fgPath,
            createdAtMs = System.currentTimeMillis()
        )
        prefs.addGeneratedWallpaper(item, setActive = setActive)
        _uiState.value = current.copy(savedItem = item)
        return item
    }

    fun applyCurrentAsActiveDepthWallpaper(): GeneratedWallpaperItem? {
        return saveCurrentToHistory(setActive = true)
    }

    fun applySavedWallpaper(item: GeneratedWallpaperItem) {
        prefs.setActiveGeneratedWallpaper(item.id)
    }

    fun deleteSavedWallpaper(item: GeneratedWallpaperItem) {
        DepthWallpaperComposer.deleteWallpaperFiles(item.backgroundPath, item.foregroundPath)
        prefs.deleteGeneratedWallpaper(item.id)
    }

    fun clearError() {
        if (_uiState.value is WallpaperGenUiState.Error) {
            _uiState.value = WallpaperGenUiState.Idle
        }
    }

    companion object {
        private const val TAG = "WallpaperStudioVM"
    }
}

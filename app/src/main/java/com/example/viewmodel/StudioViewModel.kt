package com.example.viewmodel

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.util.Log
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.ai.DiffusionAiService
import com.example.data.AppTab
import com.example.data.GenerationState
import com.example.data.KeyframeUi
import com.example.data.PromptPreset
import com.example.data.ShotSpec
import com.example.data.TransitionStyle
import com.example.data.VideoAspectRatio
import com.example.data.VideoProjectRepository
import com.example.data.VideoProjectUi
import com.example.data.VisualStyle
import com.example.video.CompileShotInput
import com.example.video.Mp4VideoCompiler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import kotlin.random.Random

private const val TAG = "StudioViewModel"

data class StudioUiState(
    val activeTab: AppTab = AppTab.STUDIO,
    val prompt: String = "",
    val negativePrompt: String = "",
    val selectedStyle: VisualStyle = VisualStyle.CINEMATIC,
    val aspectRatio: VideoAspectRatio = VideoAspectRatio.LANDSCAPE,
    val frameCount: Int = 4,
    val secondsPerShot: Float = 2.0f,
    val transitionStyle: TransitionStyle = TransitionStyle.CROSS_DISSOLVE,
    val fps: Int = 24,
    val temporalLock: Boolean = true,
    val seed: Long = Random.nextLong(100_000L, 999_999L),
    val isEnhancingPrompt: Boolean = false,
    val enhanceError: String? = null,
    val generationState: GenerationState = GenerationState.Idle,
    val activeProjectId: Long? = null,
    val selectedShotIndex: Int = 0,
    val snackbarMessage: String? = null
)

class StudioViewModel(
    private val repository: VideoProjectRepository,
    private val aiService: DiffusionAiService = DiffusionAiService()
) : ViewModel() {

    private val _uiState = MutableStateFlow(StudioUiState())
    val uiState: StateFlow<StudioUiState> = _uiState.asStateFlow()

    val projects: StateFlow<List<VideoProjectUi>> = repository.projects
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList()
        )

    private var activeJob: Job? = null

    fun selectTab(tab: AppTab) {
        _uiState.update { it.copy(activeTab = tab) }
    }

    fun updatePrompt(value: String) {
        _uiState.update { it.copy(prompt = value, enhanceError = null) }
    }

    fun updateNegativePrompt(value: String) {
        _uiState.update { it.copy(negativePrompt = value) }
    }

    fun selectStyle(style: VisualStyle) {
        _uiState.update { it.copy(selectedStyle = style) }
    }

    fun selectAspectRatio(ratio: VideoAspectRatio) {
        _uiState.update { it.copy(aspectRatio = ratio) }
    }

    fun updateFrameCount(count: Int) {
        _uiState.update { it.copy(frameCount = count.coerceIn(3, 6)) }
    }

    fun updateSecondsPerShot(seconds: Float) {
        _uiState.update { it.copy(secondsPerShot = seconds.coerceIn(1.5f, 3.5f)) }
    }

    fun selectTransition(style: TransitionStyle) {
        _uiState.update { it.copy(transitionStyle = style) }
    }

    fun selectFps(fps: Int) {
        _uiState.update { it.copy(fps = if (fps >= 30) 30 else 24) }
    }

    fun toggleTemporalLock(enabled: Boolean) {
        _uiState.update { it.copy(temporalLock = enabled) }
    }

    fun randomizeSeed() {
        _uiState.update { it.copy(seed = Random.nextLong(100_000L, 999_999L)) }
    }

    fun applyPreset(preset: PromptPreset) {
        _uiState.update {
            it.copy(
                prompt = preset.prompt,
                selectedStyle = preset.style,
                aspectRatio = preset.ratio,
                enhanceError = null
            )
        }
    }

    fun selectProject(project: VideoProjectUi, switchToPlayer: Boolean = true) {
        _uiState.update {
            it.copy(
                activeProjectId = project.id,
                selectedShotIndex = 0,
                activeTab = if (switchToPlayer) AppTab.PLAYER else it.activeTab
            )
        }
    }

    fun selectShot(index: Int) {
        _uiState.update { it.copy(selectedShotIndex = index) }
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    fun dismissGenerationError() {
        _uiState.update { it.copy(generationState = GenerationState.Idle) }
    }

    fun enhancePrompt() {
        val current = _uiState.value
        val sourcePrompt = current.prompt.trim()
        if (sourcePrompt.isEmpty() || current.isEnhancingPrompt) return

        viewModelScope.launch {
            _uiState.update { it.copy(isEnhancingPrompt = true, enhanceError = null) }
            try {
                val refined = aiService.enhancePrompt(
                    rawPrompt = sourcePrompt,
                    style = current.selectedStyle,
                    onStream = { streamed ->
                        _uiState.update { it.copy(prompt = streamed) }
                    }
                )
                _uiState.update { it.copy(prompt = refined, isEnhancingPrompt = false) }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Prompt enhancement timed out", e)
                _uiState.update {
                    it.copy(
                        isEnhancingPrompt = false,
                        enhanceError = "Prompt enhancement timed out. Try again."
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Prompt enhancement failed", e)
                _uiState.update {
                    it.copy(
                        isEnhancingPrompt = false,
                        enhanceError = e.localizedMessage ?: "Could not enhance prompt."
                    )
                }
            }
        }
    }

    fun startGeneration() {
        val state = _uiState.value
        val promptText = state.prompt.trim()
        if (promptText.isEmpty()) {
            _uiState.update { it.copy(snackbarMessage = "Enter a scene prompt first.") }
            return
        }
        if (state.generationState is GenerationState.Planning ||
            state.generationState is GenerationState.Diffusing ||
            state.generationState is GenerationState.Compiling
        ) {
            return
        }

        activeJob?.cancel()
        activeJob = viewModelScope.launch {
            var stageLabel = "Storyboard Planning"
            val generatedBitmaps = mutableListOf<Bitmap>()
            val savedPaths = mutableListOf<String>()

            try {
                _uiState.update {
                    it.copy(
                        generationState = GenerationState.Planning(
                            streamingLog = "",
                            prompt = promptText
                        )
                    )
                }

                // Stage 1: AI Director plans cohesive multi-shot storyboard
                val plan = aiService.planStoryboard(
                    userPrompt = promptText,
                    negativePrompt = state.negativePrompt.trim(),
                    style = state.selectedStyle,
                    aspectRatio = state.aspectRatio,
                    frameCount = state.frameCount,
                    seed = state.seed,
                    onStreamText = { partial ->
                        _uiState.update {
                            val currentGen = it.generationState
                            if (currentGen is GenerationState.Planning) {
                                it.copy(generationState = currentGen.copy(streamingLog = partial))
                            } else it
                        }
                    }
                )

                // Stage 2: Diffusion Keyframe Synthesis with optional temporal conditioning
                stageLabel = "Diffusion Synthesis"
                var previousBitmap: Bitmap? = null
                for (shot in plan.shots) {
                    _uiState.update {
                        it.copy(
                            generationState = GenerationState.Diffusing(
                                plan = plan,
                                currentFrameIndex = shot.index,
                                totalFrames = plan.shots.size,
                                completedPaths = savedPaths.toList(),
                                currentShotPrompt = shot.diffusionPrompt
                            )
                        )
                    }

                    val bitmap = aiService.synthesizeKeyframe(
                        shot = shot,
                        style = state.selectedStyle,
                        aspectRatio = state.aspectRatio,
                        negativePrompt = state.negativePrompt.trim(),
                        seed = state.seed,
                        previousFrame = if (state.temporalLock) previousBitmap else null
                    )

                    val savedPath = repository.saveKeyframeBitmap(bitmap, "shot_${shot.index}")
                    generatedBitmaps.add(bitmap)
                    savedPaths.add(savedPath)
                    previousBitmap = bitmap
                }

                // Stage 3: On-device H.264 MP4 Video Compilation
                stageLabel = "MP4 Encoding"
                _uiState.update {
                    it.copy(
                        generationState = GenerationState.Compiling(
                            plan = plan,
                            completedPaths = savedPaths.toList(),
                            progress = 0f
                        )
                    )
                }

                val outputFile = repository.createOutputVideoFile("lumadiff")
                val shotInputs = plan.shots.zip(generatedBitmaps).map { (shot, bmp) ->
                    CompileShotInput(bitmap = bmp, cameraMotion = shot.cameraMotion)
                }

                Mp4VideoCompiler.compileToMp4(
                    shots = shotInputs,
                    outputFile = outputFile,
                    aspectRatio = state.aspectRatio,
                    secondsPerShot = state.secondsPerShot,
                    fps = state.fps,
                    transitionStyle = state.transitionStyle,
                    onProgress = { progress ->
                        _uiState.update {
                            val currentGen = it.generationState
                            if (currentGen is GenerationState.Compiling) {
                                it.copy(generationState = currentGen.copy(progress = progress))
                            } else it
                        }
                    }
                )

                val projectId = repository.saveProject(
                    plan = plan,
                    prompt = promptText,
                    negativePrompt = state.negativePrompt.trim(),
                    style = state.selectedStyle,
                    aspectRatio = state.aspectRatio,
                    transitionStyle = state.transitionStyle,
                    secondsPerShot = state.secondsPerShot,
                    fps = state.fps,
                    seed = state.seed,
                    temporalLock = state.temporalLock,
                    framePaths = savedPaths,
                    videoPath = outputFile.absolutePath
                )

                _uiState.update {
                    it.copy(
                        generationState = GenerationState.Idle,
                        activeProjectId = projectId,
                        selectedShotIndex = 0,
                        activeTab = AppTab.PLAYER,
                        snackbarMessage = "Video rendered: ${plan.title}"
                    )
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Pipeline timed out at $stageLabel", e)
                _uiState.update {
                    it.copy(
                        generationState = GenerationState.Error(
                            message = "$stageLabel timed out. Check your connection and retry.",
                            stageLabel = stageLabel
                        )
                    )
                }
            } catch (e: CancellationException) {
                _uiState.update {
                    it.copy(
                        generationState = GenerationState.Idle,
                        snackbarMessage = "Render cancelled."
                    )
                }
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Generation failed at $stageLabel", e)
                _uiState.update {
                    it.copy(
                        generationState = GenerationState.Error(
                            message = e.localizedMessage ?: "$stageLabel failed unexpectedly.",
                            stageLabel = stageLabel
                        )
                    )
                }
            } finally {
                generatedBitmaps.forEach { runCatching { it.recycle() } }
            }
        }
    }

    fun cancelGeneration() {
        activeJob?.cancel()
        activeJob = null
    }

    fun regenerateShot(project: VideoProjectUi, keyframe: KeyframeUi) {
        if (_uiState.value.generationState !is GenerationState.Idle) return

        activeJob = viewModelScope.launch {
            var prevBmp: Bitmap? = null
            var newBmp: Bitmap? = null
            val allBmps = mutableListOf<Bitmap>()

            try {
                _uiState.update {
                    it.copy(
                        generationState = GenerationState.RegeneratingShot(
                            projectId = project.id,
                            frameIndex = keyframe.frameIndex,
                            message = "Diffusing Shot ${keyframe.frameIndex + 1}…"
                        )
                    )
                }

                if (project.temporalLock && keyframe.frameIndex > 0) {
                    val previousKf = project.keyframes.getOrNull(keyframe.frameIndex - 1)
                    if (previousKf != null) {
                        prevBmp = repository.loadBitmap(previousKf.imagePath)
                    }
                }

                val shotSpec = ShotSpec(
                    index = keyframe.frameIndex,
                    title = keyframe.title,
                    diffusionPrompt = keyframe.prompt,
                    cameraMotion = keyframe.cameraMotion,
                    lightingCue = keyframe.lightingCue
                )

                val regenSeed = Random.nextLong(100_000L, 999_999L)
                newBmp = aiService.synthesizeKeyframe(
                    shot = shotSpec,
                    style = project.style,
                    aspectRatio = project.aspectRatio,
                    negativePrompt = project.negativePrompt,
                    seed = regenSeed,
                    previousFrame = prevBmp
                )

                val newPath = repository.saveKeyframeBitmap(newBmp, "shot_${keyframe.frameIndex}_v")
                repository.updateKeyframeImage(keyframe.id, keyframe.imagePath, newPath)

                _uiState.update {
                    it.copy(
                        generationState = GenerationState.RegeneratingShot(
                            projectId = project.id,
                            frameIndex = keyframe.frameIndex,
                            message = "Recompiling MP4 reel…"
                        )
                    )
                }

                val inputs = project.keyframes.map { kf ->
                    val bmp = if (kf.id == keyframe.id) {
                        newBmp
                    } else {
                        repository.loadBitmap(kf.imagePath)?.also { allBmps.add(it) }
                    }
                    bmp?.let { CompileShotInput(it, kf.cameraMotion) }
                }.filterNotNull()

                val outputFile = repository.createOutputVideoFile("lumadiff")
                Mp4VideoCompiler.compileToMp4(
                    shots = inputs,
                    outputFile = outputFile,
                    aspectRatio = project.aspectRatio,
                    secondsPerShot = project.secondsPerShot,
                    fps = project.fps,
                    transitionStyle = project.transitionStyle,
                    onProgress = {}
                )

                repository.updateProjectVideo(
                    projectId = project.id,
                    oldVideoPath = project.videoPath,
                    newVideoPath = outputFile.absolutePath,
                    transitionStyle = project.transitionStyle,
                    secondsPerShot = project.secondsPerShot
                )

                _uiState.update {
                    it.copy(
                        generationState = GenerationState.Idle,
                        snackbarMessage = "Shot ${keyframe.frameIndex + 1} updated and MP4 recompiled."
                    )
                }
            } catch (e: CancellationException) {
                _uiState.update { it.copy(generationState = GenerationState.Idle) }
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Shot regeneration failed", e)
                _uiState.update {
                    it.copy(
                        generationState = GenerationState.Error(
                            message = e.localizedMessage ?: "Failed to regenerate shot.",
                            stageLabel = "Shot Regeneration"
                        )
                    )
                }
            } finally {
                runCatching { prevBmp?.recycle() }
                runCatching { newBmp?.recycle() }
                allBmps.forEach { runCatching { it.recycle() } }
            }
        }
    }

    fun recompileProject(
        project: VideoProjectUi,
        transitionStyle: TransitionStyle,
        secondsPerShot: Float
    ) {
        if (_uiState.value.generationState !is GenerationState.Idle) return

        activeJob = viewModelScope.launch {
            val bitmaps = mutableListOf<Bitmap>()
            try {
                _uiState.update {
                    it.copy(
                        generationState = GenerationState.RegeneratingShot(
                            projectId = project.id,
                            frameIndex = -1,
                            message = "Re-encoding MP4 (${transitionStyle.label})…"
                        )
                    )
                }
                val inputs = project.keyframes.mapNotNull { kf ->
                    repository.loadBitmap(kf.imagePath)?.let { bmp ->
                        bitmaps.add(bmp)
                        CompileShotInput(bmp, kf.cameraMotion)
                    }
                }
                val outputFile = repository.createOutputVideoFile("lumadiff")
                Mp4VideoCompiler.compileToMp4(
                    shots = inputs,
                    outputFile = outputFile,
                    aspectRatio = project.aspectRatio,
                    secondsPerShot = secondsPerShot,
                    fps = project.fps,
                    transitionStyle = transitionStyle,
                    onProgress = {}
                )
                repository.updateProjectVideo(
                    projectId = project.id,
                    oldVideoPath = project.videoPath,
                    newVideoPath = outputFile.absolutePath,
                    transitionStyle = transitionStyle,
                    secondsPerShot = secondsPerShot
                )
                _uiState.update {
                    it.copy(
                        generationState = GenerationState.Idle,
                        snackbarMessage = "MP4 recompiled with ${transitionStyle.label}."
                    )
                }
            } catch (e: CancellationException) {
                _uiState.update { it.copy(generationState = GenerationState.Idle) }
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Recompile failed", e)
                _uiState.update {
                    it.copy(
                        generationState = GenerationState.Error(
                            message = e.localizedMessage ?: "Failed to recompile MP4.",
                            stageLabel = "MP4 Encoding"
                        )
                    )
                }
            } finally {
                bitmaps.forEach { runCatching { it.recycle() } }
            }
        }
    }

    fun deleteProject(project: VideoProjectUi) {
        viewModelScope.launch {
            repository.deleteProject(project)
            _uiState.update { current ->
                val remaining = projects.value.filter { it.id != project.id }
                current.copy(
                    activeProjectId = if (current.activeProjectId == project.id) {
                        remaining.firstOrNull()?.id
                    } else {
                        current.activeProjectId
                    },
                    snackbarMessage = "Deleted \"${project.title}\""
                )
            }
        }
    }

    fun shareMp4(context: Context, project: VideoProjectUi) {
        val file = File(project.videoPath)
        if (!file.exists()) {
            _uiState.update { it.copy(snackbarMessage = "MP4 file not found on device.") }
            return
        }
        try {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "video/mp4"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, project.title)
                putExtra(Intent.EXTRA_TEXT, project.prompt)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Share MP4 Reel"))
        } catch (e: Exception) {
            Log.e(TAG, "Failed to share MP4", e)
            _uiState.update { it.copy(snackbarMessage = "Could not open share sheet.") }
        }
    }

    fun openMp4Externally(context: Context, project: VideoProjectUi) {
        val file = File(project.videoPath)
        if (!file.exists()) {
            _uiState.update { it.copy(snackbarMessage = "MP4 file not found on device.") }
            return
        }
        try {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "video/mp4")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Play MP4 Video"))
        } catch (e: Exception) {
            Log.e(TAG, "No MP4 viewer found", e)
            _uiState.update { it.copy(snackbarMessage = "No external video player available.") }
        }
    }

    companion object {
        fun provideFactory(repository: VideoProjectRepository): ViewModelProvider.Factory =
            viewModelFactory {
                initializer { StudioViewModel(repository = repository) }
            }
    }
}

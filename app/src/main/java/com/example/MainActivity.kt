package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.AppDatabase
import com.example.data.AppTab
import com.example.data.GenerationState
import com.example.data.VideoProjectRepository
import com.example.ui.components.LumaDiffBottomBar
import com.example.ui.components.LumaDiffNavRail
import com.example.ui.screens.GenerationOverlay
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.PlayerScreen
import com.example.ui.screens.StudioScreen
import com.example.ui.theme.LumaDiffTheme
import com.example.viewmodel.StudioViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Configure Firebase App Check with launch intent before UI, ViewModels, or Firebase calls
        configureAppCheck(this, intent)

        enableEdgeToEdge()

        val database = AppDatabase.getInstance(applicationContext)
        val repository = VideoProjectRepository(applicationContext, database.videoDao())

        setContent {
            LumaDiffTheme {
                val studioViewModel: StudioViewModel = viewModel(
                    factory = StudioViewModel.provideFactory(repository)
                )
                LumaDiffApp(viewModel = studioViewModel)
            }
        }
    }
}

@Composable
private fun LumaDiffApp(viewModel: StudioViewModel) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val projects by viewModel.projects.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.snackbarMessage) {
        val message = uiState.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.clearSnackbar()
    }

    val activeProject = remember(projects, uiState.activeProjectId) {
        projects.firstOrNull { it.id == uiState.activeProjectId } ?: projects.firstOrNull()
    }

    // Back handler on secondary tabs returns cleanly to Studio
    if (uiState.activeTab != AppTab.STUDIO && uiState.generationState is GenerationState.Idle) {
        BackHandler {
            viewModel.selectTab(AppTab.STUDIO)
        }
    }

    val ambientBrush = Brush.verticalGradient(
        colors = listOf(
            MaterialTheme.colorScheme.surfaceContainerLow,
            MaterialTheme.colorScheme.background,
            MaterialTheme.colorScheme.background
        )
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(ambientBrush)
    ) {
        val useNavRail = maxWidth >= 680.dp

        Box(modifier = Modifier.fillMaxSize()) {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background.copy(alpha = 0f),
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                bottomBar = {
                    if (!useNavRail) {
                        LumaDiffBottomBar(
                            activeTab = uiState.activeTab,
                            reelCount = projects.size,
                            onSelectTab = viewModel::selectTab
                        )
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (useNavRail) {
                        LumaDiffNavRail(
                            activeTab = uiState.activeTab,
                            reelCount = projects.size,
                            onSelectTab = viewModel::selectTab
                        )
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                        when (uiState.activeTab) {
                            AppTab.STUDIO -> StudioScreen(
                                uiState = uiState,
                                reelCount = projects.size,
                                onPromptChange = viewModel::updatePrompt,
                                onNegativePromptChange = viewModel::updateNegativePrompt,
                                onEnhancePrompt = viewModel::enhancePrompt,
                                onSelectStyle = viewModel::selectStyle,
                                onSelectRatio = viewModel::selectAspectRatio,
                                onFrameCountChange = viewModel::updateFrameCount,
                                onSecondsPerShotChange = viewModel::updateSecondsPerShot,
                                onSelectTransition = viewModel::selectTransition,
                                onSelectFps = viewModel::selectFps,
                                onToggleTemporalLock = viewModel::toggleTemporalLock,
                                onRandomizeSeed = viewModel::randomizeSeed,
                                onApplyPreset = viewModel::applyPreset,
                                onGenerate = viewModel::startGeneration
                            )

                            AppTab.PLAYER -> PlayerScreen(
                                project = activeProject,
                                selectedShotIndex = uiState.selectedShotIndex,
                                onSelectShot = viewModel::selectShot,
                                onRegenerateShot = viewModel::regenerateShot,
                                onRecompile = viewModel::recompileProject,
                                onShareMp4 = { proj -> viewModel.shareMp4(context, proj) },
                                onOpenMp4 = { proj -> viewModel.openMp4Externally(context, proj) },
                                onOpenStudio = { viewModel.selectTab(AppTab.STUDIO) }
                            )

                            AppTab.LIBRARY -> LibraryScreen(
                                projects = projects,
                                activeProjectId = activeProject?.id,
                                onSelectProject = { proj -> viewModel.selectProject(proj, switchToPlayer = true) },
                                onShareProject = { proj -> viewModel.shareMp4(context, proj) },
                                onDeleteProject = viewModel::deleteProject,
                                onOpenStudio = { viewModel.selectTab(AppTab.STUDIO) }
                            )
                        }
                    }
                }
            }

            // Full-screen real-time diffusion synthesis & compile overlay
            AnimatedVisibility(
                visible = uiState.generationState !is GenerationState.Idle,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                GenerationOverlay(
                    state = uiState.generationState,
                    onCancel = viewModel::cancelGeneration,
                    onRetry = viewModel::startGeneration,
                    onDismissError = viewModel::dismissGenerationError,
                    modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing)
                )
            }
        }
    }
}

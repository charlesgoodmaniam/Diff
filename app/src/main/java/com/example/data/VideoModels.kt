package com.example.data

enum class AppTab {
    STUDIO,
    PLAYER,
    LIBRARY
}

enum class VideoAspectRatio(
    val id: String,
    val label: String,
    val ratioValue: Float,
    val videoWidth: Int,
    val videoHeight: Int
) {
    LANDSCAPE("16:9", "16:9", 16f / 9f, 960, 540),
    PORTRAIT("9:16", "9:16", 9f / 16f, 540, 960),
    SQUARE("1:1", "1:1", 1f, 720, 720);

    companion object {
        fun fromId(id: String): VideoAspectRatio =
            entries.firstOrNull { it.id == id } ?: LANDSCAPE
    }
}

enum class VisualStyle(
    val id: String,
    val label: String,
    val descriptor: String,
    val accentHex: Long
) {
    CINEMATIC(
        id = "cinematic",
        label = "Anamorphic",
        descriptor = "35mm anamorphic cinema lens, volumetric atmospheric haze, dramatic chiaroscuro rim lighting, shallow depth of field, rich film grain, color graded teal and amber",
        accentHex = 0xFF38E8D6
    ),
    CYBER_NOIR(
        id = "cyber_noir",
        label = "Cyber Noir",
        descriptor = "neon-drenched rain-slicked surfaces, moody reflections, high-contrast cyan and warm sodium vapor lighting, futuristic atmospheric realism",
        accentHex = 0xFF9C8CFF
    ),
    DREAMSCAPE(
        id = "dreamscape",
        label = "Surreal",
        descriptor = "ethereal painterly diffusion aesthetic, luminous floating particles, impossible serene architecture, soft golden hour bloom, poetic atmosphere",
        accentHex = 0xFFFFB547
    ),
    STOP_MOTION(
        id = "stop_motion",
        label = "Clay Diorama",
        descriptor = "handcrafted miniature stop-motion diorama, tactile sculpted clay and felt textures, warm macro tabletop studio lighting, tilt-shift bokeh",
        accentHex = 0xFFFF8F6B
    ),
    ANIME_FILM(
        id = "anime_film",
        label = "Painted Anime",
        descriptor = "hand-painted theatrical anime cinema background, luminous sky clouds, expressive light shafts, crisp cel-shaded character silhouette, nostalgic palette",
        accentHex = 0xFF66C7FF
    ),
    MONOCHROME(
        id = "monochrome",
        label = "Silver Noir",
        descriptor = "high-contrast black and white 65mm silver gelatin photography, sculpted shadows, glowing specular highlights, timeless cinema composition",
        accentHex = 0xFFC7D0E0
    );

    companion object {
        fun fromId(id: String): VisualStyle =
            entries.firstOrNull { it.id == id } ?: CINEMATIC
    }
}

enum class CameraMotion(val id: String, val label: String) {
    ZOOM_IN("zoom_in", "Dolly In"),
    ZOOM_OUT("zoom_out", "Pull Back"),
    PAN_RIGHT("pan_right", "Pan Right"),
    PAN_LEFT("pan_left", "Pan Left"),
    DRIFT_UP("drift_up", "Crane Up"),
    ORBIT("orbit", "Subtle Drift");

    companion object {
        fun fromId(id: String): CameraMotion =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: ZOOM_IN
    }
}

enum class TransitionStyle(val id: String, val label: String) {
    CROSS_DISSOLVE("dissolve", "Dissolve"),
    DIP_BLACK("dip_black", "Dip Black"),
    HARD_CUT("cut", "Clean Cut"),
    LIGHT_FLASH("flash", "Light Leak");

    companion object {
        fun fromId(id: String): TransitionStyle =
            entries.firstOrNull { it.id == id } ?: CROSS_DISSOLVE
    }
}

data class PromptPreset(
    val title: String,
    val prompt: String,
    val style: VisualStyle,
    val ratio: VideoAspectRatio
)

val PromptPresets = listOf(
    PromptPreset(
        title = "Orbital Lanterns",
        prompt = "A lone glass observatory drifting above cloud seas at twilight while hundreds of warm golden lanterns rise slowly past its frosted dome, slow crane tilt upward",
        style = VisualStyle.DREAMSCAPE,
        ratio = VideoAspectRatio.LANDSCAPE
    ),
    PromptPreset(
        title = "Rainy Alley Synth",
        prompt = "Steam curling from a midnight ramen stall in a narrow neon alley during soft rain, glowing puddles reflecting cyan signs as a silhouetted figure walks into the mist",
        style = VisualStyle.CYBER_NOIR,
        ratio = VideoAspectRatio.PORTRAIT
    ),
    PromptPreset(
        title = "Tide Clock",
        prompt = "An antique brass astrolabe half-submerged in crystal-clear turquoise tidal pools as sunlight ripples across wet basalt stones at golden hour, sweeping macro dolly in",
        style = VisualStyle.CINEMATIC,
        ratio = VideoAspectRatio.SQUARE
    ),
    PromptPreset(
        title = "Paper Harbor",
        prompt = "A tiny handcrafted paper sailboat gliding across a miniature harbor lit by warm harbor lamp beads at dusk, soft fog drifting between wooden piers",
        style = VisualStyle.STOP_MOTION,
        ratio = VideoAspectRatio.LANDSCAPE
    )
)

data class ShotSpec(
    val index: Int,
    val title: String,
    val diffusionPrompt: String,
    val cameraMotion: CameraMotion,
    val lightingCue: String
)

data class StoryboardPlan(
    val title: String,
    val logline: String,
    val colorPalette: String,
    val shots: List<ShotSpec>
)

data class KeyframeUi(
    val id: Long,
    val projectId: Long,
    val frameIndex: Int,
    val title: String,
    val prompt: String,
    val cameraMotion: CameraMotion,
    val lightingCue: String,
    val imagePath: String
)

data class VideoProjectUi(
    val id: Long,
    val title: String,
    val prompt: String,
    val negativePrompt: String,
    val logline: String,
    val colorPalette: String,
    val style: VisualStyle,
    val aspectRatio: VideoAspectRatio,
    val transitionStyle: TransitionStyle,
    val secondsPerShot: Float,
    val fps: Int,
    val seed: Long,
    val temporalLock: Boolean,
    val videoPath: String,
    val createdAt: Long,
    val keyframes: List<KeyframeUi>
) {
    val totalDurationSeconds: Float
        get() = (keyframes.size.coerceAtLeast(1)) * secondsPerShot

    val thumbnailPath: String?
        get() = keyframes.firstOrNull()?.imagePath
}

sealed interface GenerationState {
    data object Idle : GenerationState
    data class Planning(
        val streamingLog: String = "",
        val prompt: String
    ) : GenerationState

    data class Diffusing(
        val plan: StoryboardPlan,
        val currentFrameIndex: Int,
        val totalFrames: Int,
        val completedPaths: List<String>,
        val currentShotPrompt: String
    ) : GenerationState

    data class Compiling(
        val plan: StoryboardPlan,
        val completedPaths: List<String>,
        val progress: Float
    ) : GenerationState

    data class RegeneratingShot(
        val projectId: Long,
        val frameIndex: Int,
        val message: String
    ) : GenerationState

    data class Error(
        val message: String,
        val stageLabel: String
    ) : GenerationState
}

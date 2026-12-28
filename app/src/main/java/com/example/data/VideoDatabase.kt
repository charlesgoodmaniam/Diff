package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

@Entity(tableName = "video_projects")
data class VideoProjectEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val prompt: String,
    val negativePrompt: String,
    val logline: String,
    val colorPalette: String,
    val styleId: String,
    val aspectRatioId: String,
    val transitionStyleId: String,
    val secondsPerShot: Float,
    val fps: Int,
    val seed: Long,
    val temporalLock: Boolean,
    val videoPath: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "keyframes",
    foreignKeys = [
        ForeignKey(
            entity = VideoProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("projectId")]
)
data class KeyframeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val frameIndex: Int,
    val title: String,
    val prompt: String,
    val cameraMotionId: String,
    val lightingCue: String,
    val imagePath: String
)

data class ProjectWithKeyframes(
    @Embedded val project: VideoProjectEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "projectId"
    )
    val keyframes: List<KeyframeEntity>
)

@Dao
interface VideoDao {
    @Transaction
    @Query("SELECT * FROM video_projects ORDER BY createdAt DESC")
    fun observeAllProjects(): Flow<List<ProjectWithKeyframes>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProject(project: VideoProjectEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertKeyframes(keyframes: List<KeyframeEntity>)

    @Query("UPDATE video_projects SET videoPath = :videoPath, transitionStyleId = :transitionId, secondsPerShot = :secondsPerShot WHERE id = :projectId")
    suspend fun updateCompiledVideo(
        projectId: Long,
        videoPath: String,
        transitionId: String,
        secondsPerShot: Float
    )

    @Query("UPDATE keyframes SET imagePath = :imagePath WHERE id = :keyframeId")
    suspend fun updateKeyframePath(keyframeId: Long, imagePath: String)

    @Query("DELETE FROM video_projects WHERE id = :projectId")
    suspend fun deleteProjectById(projectId: Long)
}

@Database(
    entities = [VideoProjectEntity::class, KeyframeEntity::class],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun videoDao(): VideoDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "lumadiff_studio.db"
                ).build().also { INSTANCE = it }
            }
    }
}

class VideoProjectRepository(
    private val context: Context,
    private val videoDao: VideoDao
) {
    private val framesDir: File by lazy {
        File(context.filesDir, "frames").apply { mkdirs() }
    }

    private val videosDir: File by lazy {
        File(context.filesDir, "videos").apply { mkdirs() }
    }

    val projects: Flow<List<VideoProjectUi>> = videoDao.observeAllProjects().map { rows ->
        rows.map { row ->
            VideoProjectUi(
                id = row.project.id,
                title = row.project.title,
                prompt = row.project.prompt,
                negativePrompt = row.project.negativePrompt,
                logline = row.project.logline,
                colorPalette = row.project.colorPalette,
                style = VisualStyle.fromId(row.project.styleId),
                aspectRatio = VideoAspectRatio.fromId(row.project.aspectRatioId),
                transitionStyle = TransitionStyle.fromId(row.project.transitionStyleId),
                secondsPerShot = row.project.secondsPerShot,
                fps = row.project.fps,
                seed = row.project.seed,
                temporalLock = row.project.temporalLock,
                videoPath = row.project.videoPath,
                createdAt = row.project.createdAt,
                keyframes = row.keyframes
                    .sortedBy { it.frameIndex }
                    .map { kf ->
                        KeyframeUi(
                            id = kf.id,
                            projectId = kf.projectId,
                            frameIndex = kf.frameIndex,
                            title = kf.title,
                            prompt = kf.prompt,
                            cameraMotion = CameraMotion.fromId(kf.cameraMotionId),
                            lightingCue = kf.lightingCue,
                            imagePath = kf.imagePath
                        )
                    }
            )
        }
    }

    suspend fun saveKeyframeBitmap(bitmap: Bitmap, tag: String): String =
        withContext(Dispatchers.IO) {
            val file = File(framesDir, "${tag}_${System.currentTimeMillis()}.png")
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 95, out)
            }
            file.absolutePath
        }

    fun createOutputVideoFile(prefix: String): File =
        File(videosDir, "${prefix}_${System.currentTimeMillis()}.mp4")

    suspend fun loadBitmap(path: String): Bitmap? = withContext(Dispatchers.IO) {
        val file = File(path)
        if (!file.exists()) return@withContext null
        BitmapFactory.decodeFile(file.absolutePath)
    }

    suspend fun saveProject(
        plan: StoryboardPlan,
        prompt: String,
        negativePrompt: String,
        style: VisualStyle,
        aspectRatio: VideoAspectRatio,
        transitionStyle: TransitionStyle,
        secondsPerShot: Float,
        fps: Int,
        seed: Long,
        temporalLock: Boolean,
        framePaths: List<String>,
        videoPath: String
    ): Long {
        val projectId = videoDao.insertProject(
            VideoProjectEntity(
                title = plan.title,
                prompt = prompt,
                negativePrompt = negativePrompt,
                logline = plan.logline,
                colorPalette = plan.colorPalette,
                styleId = style.id,
                aspectRatioId = aspectRatio.id,
                transitionStyleId = transitionStyle.id,
                secondsPerShot = secondsPerShot,
                fps = fps,
                seed = seed,
                temporalLock = temporalLock,
                videoPath = videoPath
            )
        )
        val entities = plan.shots.zip(framePaths).map { (shot, path) ->
            KeyframeEntity(
                projectId = projectId,
                frameIndex = shot.index,
                title = shot.title,
                prompt = shot.diffusionPrompt,
                cameraMotionId = shot.cameraMotion.id,
                lightingCue = shot.lightingCue,
                imagePath = path
            )
        }
        videoDao.insertKeyframes(entities)
        return projectId
    }

    suspend fun updateKeyframeImage(keyframeId: Long, oldPath: String, newPath: String) {
        videoDao.updateKeyframePath(keyframeId, newPath)
        withContext(Dispatchers.IO) {
            runCatching {
                val oldFile = File(oldPath)
                if (oldFile.exists() && oldPath != newPath) oldFile.delete()
            }
        }
    }

    suspend fun updateProjectVideo(
        projectId: Long,
        oldVideoPath: String,
        newVideoPath: String,
        transitionStyle: TransitionStyle,
        secondsPerShot: Float
    ) {
        videoDao.updateCompiledVideo(projectId, newVideoPath, transitionStyle.id, secondsPerShot)
        withContext(Dispatchers.IO) {
            runCatching {
                val oldFile = File(oldVideoPath)
                if (oldFile.exists() && oldVideoPath != newVideoPath) oldFile.delete()
            }
        }
    }

    suspend fun deleteProject(project: VideoProjectUi) {
        videoDao.deleteProjectById(project.id)
        withContext(Dispatchers.IO) {
            runCatching {
                val videoFile = File(project.videoPath)
                if (videoFile.exists()) videoFile.delete()
                project.keyframes.forEach { kf ->
                    val frameFile = File(kf.imagePath)
                    if (frameFile.exists()) frameFile.delete()
                }
            }
        }
    }
}

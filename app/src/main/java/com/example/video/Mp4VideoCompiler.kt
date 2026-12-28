package com.example.video

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.util.Log
import com.example.data.CameraMotion
import com.example.data.TransitionStyle
import com.example.data.VideoAspectRatio
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

private const val TAG = "Mp4VideoCompiler"
private const val MIME_TYPE = MediaFormat.MIMETYPE_VIDEO_AVC
private const val I_FRAME_INTERVAL = 1
private const val TIMEOUT_US = 10_000L

data class CompileShotInput(
    val bitmap: Bitmap,
    val cameraMotion: CameraMotion
)

/**
 * Compiles temporally sequenced keyframe bitmaps into a real H.264 MP4 file on device
 * using Android's MediaCodec + MediaMuxer with smooth camera motion interpolation and
 * transitions between shots.
 */
object Mp4VideoCompiler {

    suspend fun compileToMp4(
        shots: List<CompileShotInput>,
        outputFile: File,
        aspectRatio: VideoAspectRatio,
        secondsPerShot: Float,
        fps: Int,
        transitionStyle: TransitionStyle,
        onProgress: (Float) -> Unit
    ): File = withContext(Dispatchers.Default) {
        require(shots.isNotEmpty()) { "At least one keyframe is required to compile video." }

        val width = ensureEven(aspectRatio.videoWidth)
        val height = ensureEven(aspectRatio.videoHeight)
        val safeFps = fps.coerceIn(15, 30)
        val bitRate = width * height * 6
        val framesPerShot = (secondsPerShot * safeFps).toInt().coerceAtLeast(safeFps)
        val transitionFrames = when (transitionStyle) {
            TransitionStyle.HARD_CUT -> 0
            TransitionStyle.DIP_BLACK -> (safeFps * 0.45f).toInt()
            TransitionStyle.LIGHT_FLASH -> (safeFps * 0.3f).toInt()
            TransitionStyle.CROSS_DISSOLVE -> (safeFps * 0.55f).toInt()
        }.coerceAtMost(framesPerShot / 2)

        val totalFrames = shots.size * framesPerShot
        val frameDurationUs = 1_000_000L / safeFps

        outputFile.parentFile?.mkdirs()
        if (outputFile.exists()) outputFile.delete()

        val format = MediaFormat.createVideoFormat(MIME_TYPE, width, height).apply {
            setInteger(
                MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
            )
            setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
            setInteger(MediaFormat.KEY_FRAME_RATE, safeFps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, I_FRAME_INTERVAL)
        }

        val codec = MediaCodec.createEncoderByType(MIME_TYPE)
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var trackIndex = -1

        val composedBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(composedBitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val overlayPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val vignettePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            val radius = max(width, height) * 0.78f
            shader = RadialGradient(
                width / 2f,
                height / 2f,
                radius,
                intArrayOf(Color.TRANSPARENT, Color.argb(95, 5, 7, 12)),
                floatArrayOf(0.55f, 1.0f),
                Shader.TileMode.CLAMP
            )
        }
        val argbPixels = IntArray(width * height)
        val bufferInfo = MediaCodec.BufferInfo()

        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            var globalFrameIndex = 0
            for (shotIdx in shots.indices) {
                val currentShot = shots[shotIdx]
                val nextShot = shots.getOrNull(shotIdx + 1)

                for (localFrame in 0 until framesPerShot) {
                    coroutineContext.ensureActive()

                    val t = if (framesPerShot > 1) {
                        localFrame.toFloat() / (framesPerShot - 1).toFloat()
                    } else 0f
                    val easedT = easeInOutSine(t)

                    canvas.drawColor(Color.BLACK)
                    paint.alpha = 255
                    drawShotWithMotion(canvas, currentShot.bitmap, currentShot.cameraMotion, easedT, width, height, paint)

                    // Apply transition near end of current shot if there's a next shot
                    if (nextShot != null && transitionFrames > 0 && localFrame >= framesPerShot - transitionFrames) {
                        val trT = (localFrame - (framesPerShot - transitionFrames) + 1).toFloat() / transitionFrames.toFloat()
                        val easedTr = easeInOutSine(trT.coerceIn(0f, 1f))
                        when (transitionStyle) {
                            TransitionStyle.CROSS_DISSOLVE -> {
                                paint.alpha = (easedTr * 255f).toInt().coerceIn(0, 255)
                                drawShotWithMotion(canvas, nextShot.bitmap, nextShot.cameraMotion, 0f, width, height, paint)
                                paint.alpha = 255
                            }
                            TransitionStyle.DIP_BLACK -> {
                                val alpha = if (trT < 0.5f) trT * 2f else (1f - trT) * 2f
                                if (trT >= 0.5f) {
                                    paint.alpha = 255
                                    drawShotWithMotion(canvas, nextShot.bitmap, nextShot.cameraMotion, 0f, width, height, paint)
                                }
                                overlayPaint.color = Color.argb((alpha * 255f).toInt().coerceIn(0, 255), 0, 0, 0)
                                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), overlayPaint)
                            }
                            TransitionStyle.LIGHT_FLASH -> {
                                val flare = sin(trT * PI).toFloat().coerceIn(0f, 1f)
                                if (trT >= 0.5f) {
                                    paint.alpha = 255
                                    drawShotWithMotion(canvas, nextShot.bitmap, nextShot.cameraMotion, 0f, width, height, paint)
                                }
                                overlayPaint.color = Color.argb((flare * 220f).toInt().coerceIn(0, 255), 255, 232, 198)
                                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), overlayPaint)
                            }
                            TransitionStyle.HARD_CUT -> Unit
                        }
                    }

                    // Subtle cinema vignette polish
                    canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), vignettePaint)

                    // Encode composed frame into MediaCodec
                    val inputIndex = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (inputIndex >= 0) {
                        val ptsUs = globalFrameIndex * frameDurationUs
                        val image = codec.getInputImage(inputIndex)
                        if (image != null) {
                            composedBitmap.getPixels(argbPixels, 0, width, 0, 0, width, height)
                            writeArgbToYuv420Image(argbPixels, width, height, image)
                            codec.queueInputBuffer(inputIndex, 0, width * height * 3 / 2, ptsUs, 0)
                        } else {
                            val inputBuffer = codec.getInputBuffer(inputIndex)
                            if (inputBuffer != null) {
                                composedBitmap.getPixels(argbPixels, 0, width, 0, 0, width, height)
                                val yuvBytes = argbToI420(argbPixels, width, height)
                                inputBuffer.clear()
                                inputBuffer.put(yuvBytes, 0, minOf(yuvBytes.size, inputBuffer.remaining()))
                                codec.queueInputBuffer(inputIndex, 0, minOf(yuvBytes.size, inputBuffer.capacity()), ptsUs, 0)
                            }
                        }
                    }

                    val outputResult = drainEncoder(codec, muxer, bufferInfo, trackIndex, muxerStarted, endOfStream = false)
                    trackIndex = outputResult.first
                    muxerStarted = outputResult.second

                    globalFrameIndex++
                    if (globalFrameIndex % 4 == 0 || globalFrameIndex == totalFrames) {
                        onProgress(globalFrameIndex.toFloat() / totalFrames.toFloat())
                    }
                }
            }

            // Signal end of stream
            val eosIndex = codec.dequeueInputBuffer(TIMEOUT_US)
            if (eosIndex >= 0) {
                codec.queueInputBuffer(
                    eosIndex,
                    0,
                    0,
                    totalFrames * frameDurationUs,
                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                )
            }
            val finalResult = drainEncoder(codec, muxer, bufferInfo, trackIndex, muxerStarted, endOfStream = true)
            trackIndex = finalResult.first
            muxerStarted = finalResult.second

            Log.d(TAG, "Compiled MP4 (${outputFile.length()} bytes, ${width}x${height} @ ${safeFps}fps)")
            onProgress(1f)
            outputFile
        } finally {
            composedBitmap.recycle()
            runCatching { codec.stop() }
            runCatching { codec.release() }
            if (muxerStarted) {
                runCatching { muxer?.stop() }
            }
            runCatching { muxer?.release() }
        }
    }

    private fun drainEncoder(
        codec: MediaCodec,
        muxer: MediaMuxer,
        bufferInfo: MediaCodec.BufferInfo,
        currentTrackIndex: Int,
        currentMuxerStarted: Boolean,
        endOfStream: Boolean
    ): Pair<Int, Boolean> {
        var trackIndex = currentTrackIndex
        var muxerStarted = currentMuxerStarted
        var loops = 0

        while (loops < 200) {
            loops++
            val outputIndex = codec.dequeueOutputBuffer(bufferInfo, TIMEOUT_US)
            when {
                outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream) break
                }
                outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (!muxerStarted) {
                        trackIndex = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                        muxerStarted = true
                    }
                }
                outputIndex >= 0 -> {
                    val encodedData = codec.getOutputBuffer(outputIndex)
                    if (encodedData != null && bufferInfo.size > 0 &&
                        (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 &&
                        muxerStarted
                    ) {
                        encodedData.position(bufferInfo.offset)
                        encodedData.limit(bufferInfo.offset + bufferInfo.size)
                        muxer.writeSampleData(trackIndex, encodedData, bufferInfo)
                    }
                    codec.releaseOutputBuffer(outputIndex, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        break
                    }
                }
            }
        }
        return trackIndex to muxerStarted
    }

    private fun drawShotWithMotion(
        canvas: Canvas,
        bitmap: Bitmap,
        motion: CameraMotion,
        easedT: Float,
        canvasW: Int,
        canvasH: Int,
        paint: Paint
    ) {
        val baseScale = max(
            canvasW.toFloat() / bitmap.width.toFloat(),
            canvasH.toFloat() / bitmap.height.toFloat()
        )
        val zoomFactor: Float
        val panXFraction: Float
        val panYFraction: Float

        when (motion) {
            CameraMotion.ZOOM_IN -> {
                zoomFactor = 1.04f + 0.14f * easedT
                panXFraction = 0f
                panYFraction = -0.01f * easedT
            }
            CameraMotion.ZOOM_OUT -> {
                zoomFactor = 1.18f - 0.14f * easedT
                panXFraction = 0f
                panYFraction = 0.01f * (1f - easedT)
            }
            CameraMotion.PAN_RIGHT -> {
                zoomFactor = 1.14f
                panXFraction = -0.045f + 0.09f * easedT
                panYFraction = 0f
            }
            CameraMotion.PAN_LEFT -> {
                zoomFactor = 1.14f
                panXFraction = 0.045f - 0.09f * easedT
                panYFraction = 0f
            }
            CameraMotion.DRIFT_UP -> {
                zoomFactor = 1.14f
                panXFraction = 0f
                panYFraction = 0.04f - 0.08f * easedT
            }
            CameraMotion.ORBIT -> {
                zoomFactor = 1.12f + 0.04f * sin(easedT * PI).toFloat()
                panXFraction = -0.025f + 0.05f * easedT
                panYFraction = 0.02f * cos(easedT * PI).toFloat()
            }
        }

        val scale = baseScale * zoomFactor
        val matrix = Matrix()
        matrix.postTranslate(-bitmap.width / 2f, -bitmap.height / 2f)
        matrix.postScale(scale, scale)
        matrix.postTranslate(
            canvasW / 2f + panXFraction * canvasW,
            canvasH / 2f + panYFraction * canvasH
        )
        canvas.drawBitmap(bitmap, matrix, paint)
    }

    private fun writeArgbToYuv420Image(
        argb: IntArray,
        width: Int,
        height: Int,
        image: android.media.Image
    ) {
        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]

        val yBuf = yPlane.buffer
        val uBuf = uPlane.buffer
        val vBuf = vPlane.buffer

        val yRowStride = yPlane.rowStride
        val yPixelStride = yPlane.pixelStride
        val uRowStride = uPlane.rowStride
        val uPixelStride = uPlane.pixelStride
        val vRowStride = vPlane.rowStride
        val vPixelStride = vPlane.pixelStride

        for (y in 0 until height) {
            val rowOffset = y * width
            val yPlaneRow = y * yRowStride
            val uvRow = (y shr 1) * uRowStride
            val vPlaneRow = (y shr 1) * vRowStride

            for (x in 0 until width) {
                val pixel = argb[rowOffset + x]
                val r = (pixel shr 16) and 0xFF
                val g = (pixel shr 8) and 0xFF
                val b = pixel and 0xFF

                val luma = (((66 * r + 129 * g + 25 * b + 128) shr 8) + 16).coerceIn(0, 255)
                yBuf.put(yPlaneRow + x * yPixelStride, luma.toByte())

                if ((y and 1) == 0 && (x and 1) == 0) {
                    val uvCol = x shr 1
                    val u = (((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128).coerceIn(0, 255)
                    val v = (((112 * r - 94 * g - 18 * b + 128) shr 8) + 128).coerceIn(0, 255)
                    uBuf.put(uvRow + uvCol * uPixelStride, u.toByte())
                    vBuf.put(vPlaneRow + uvCol * vPixelStride, v.toByte())
                }
            }
        }
    }

    private fun argbToI420(argb: IntArray, width: Int, height: Int): ByteArray {
        val ySize = width * height
        val uvSize = ySize / 4
        val yuv = ByteArray(ySize + uvSize * 2)
        var yIndex = 0
        var uIndex = ySize
        var vIndex = ySize + uvSize

        for (y in 0 until height) {
            val rowOffset = y * width
            for (x in 0 until width) {
                val pixel = argb[rowOffset + x]
                val r = (pixel shr 16) and 0xFF
                val g = (pixel shr 8) and 0xFF
                val b = pixel and 0xFF
                val luma = (((66 * r + 129 * g + 25 * b + 128) shr 8) + 16).coerceIn(0, 255)
                yuv[yIndex++] = luma.toByte()
                if ((y and 1) == 0 && (x and 1) == 0) {
                    val u = (((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128).coerceIn(0, 255)
                    val v = (((112 * r - 94 * g - 18 * b + 128) shr 8) + 128).coerceIn(0, 255)
                    yuv[uIndex++] = u.toByte()
                    yuv[vIndex++] = v.toByte()
                }
            }
        }
        return yuv
    }

    private fun easeInOutSine(x: Float): Float =
        -(cos(PI * x).toFloat() - 1f) / 2f

    private fun ensureEven(value: Int): Int =
        if (value % 2 == 0) value else value - 1
}

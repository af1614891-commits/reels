package com.ahmed.reelscutterstudio

import android.content.ContentValues
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.Surface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.cos
import kotlin.math.sin

object VideoRenderEngine {

    private const val OUT_W = 1080
    private const val OUT_H = 1920
    private const val FPS = 30
    private const val FRAME_US = 1_000_000L / FPS

    suspend fun renderCandidateToMp4(
        context: Context,
        videoUri: Uri,
        candidate: ReelCandidate,
        onProgress: (Float) -> Unit
    ): RenderedClipResult = withContext(Dispatchers.IO) {
        val workDir = File(context.cacheDir, "reels_render_${candidate.id}").apply { mkdirs() }
        val rawVideoFile = File(workDir, "${candidate.id}_video_only.mp4")
        val sfxWavFile = File(workDir, "${candidate.id}_shrink_cue.wav")
        val outDir = File(
            context.getExternalFilesDir(Environment.DIRECTORY_MOVIES),
            "ReelsCutterStudio"
        ).apply { mkdirs() }
        val outFile = File(outDir, "${candidate.id}_1080x1920_30fps.mp4")

        val retriever = MediaMetadataRetriever()
        retriever.setDataSource(context, videoUri)

        val durationMs = (candidate.endMs - candidate.startMs).coerceAtLeast(1500L)
        val totalFrames = ((durationMs / 1000.0) * FPS).toInt().coerceAtLeast(15)

        val encoderFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, OUT_W, OUT_H).apply {
            setInteger(
                MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface
            )
            setInteger(MediaFormat.KEY_BIT_RATE, 6_500_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }

        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        encoder.configure(encoderFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val inputSurface: Surface = encoder.createInputSurface()
        encoder.start()

        val muxer = MediaMuxer(rawVideoFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var videoTrackIndex = -1
        var muxerStarted = false

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(24, 27, 94, 75)
            strokeWidth = 2f
            style = Paint.Style.STROKE
        }
        val stipplePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(34, 197, 155, 56)
            style = Paint.Style.FILL
        }
        val speakerCardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#EFE8DC")
        }
        val speakerBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#C59B38")
            strokeWidth = 5f
            style = Paint.Style.STROKE
        }
        val captionBoxPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val captionBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeWidth = 3.5f
            style = Paint.Style.STROKE
        }
        val geomPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1B5E4B")
            strokeWidth = 4f
            style = Paint.Style.STROKE
        }
        val geomAccentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#C59B38")
            style = Paint.Style.FILL
        }

        val captionTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
            textSize = 54f
        }
        val headerTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            color = Color.parseColor("#1B5E4B")
            textSize = 34f
        }

        val bufferInfo = MediaCodec.BufferInfo()
        var shrinkTriggered = false

        try {
            for (frameIndex in 0 until totalFrames) {
                val relMs = (frameIndex * 1000L) / FPS
                val absTimeUs = (candidate.startMs + relMs) * 1000L

                val sourceFrame = retriever.getFrameAtTime(
                    absTimeUs,
                    MediaMetadataRetriever.OPTION_CLOSEST
                )

                val canvas: Canvas? = try {
                    inputSurface.lockCanvas(null)
                } catch (_: Throwable) {
                    null
                }

                if (canvas != null) {
                    try {
                        bgPaint.shader = LinearGradient(
                            0f, 0f, 0f, OUT_H.toFloat(),
                            Color.parseColor("#FAF7F2"),
                            Color.parseColor("#EFE8DC"),
                            Shader.TileMode.CLAMP
                        )
                        canvas.drawRect(0f, 0f, OUT_W.toFloat(), OUT_H.toFloat(), bgPaint)

                        val gridStep = 120f
                        var gx = 0f
                        while (gx <= OUT_W) {
                            canvas.drawLine(gx, 0f, gx, OUT_H.toFloat(), gridPaint)
                            gx += gridStep
                        }
                        var gy = 0f
                        while (gy <= OUT_H) {
                            canvas.drawLine(0f, gy, OUT_W.toFloat(), gy, gridPaint)
                            gy += gridStep
                        }

                        for (s in 0 until 36) {
                            val sx = ((s * 293) % (OUT_W - 80)) + 40f
                            val sy = ((s * 509) % (OUT_H - 120)) + 60f
                            canvas.drawCircle(sx, sy, 3.2f, stipplePaint)
                        }

                        canvas.drawText("النور الهادي • ${candidate.id}", 76f, 118f, headerTextPaint)

                        val shrinkProgress = ((relMs - 1400L).toFloat() / 900f).coerceIn(0f, 1f)
                        if (shrinkProgress > 0f) {
                            shrinkTriggered = true
                        }

                        val baseLeft = 72f
                        val baseTop = 175f
                        val baseRight = OUT_W - 72f
                        val baseBottom = 940f

                        val targetLeft = OUT_W * 0.42f
                        val targetTop = 210f
                        val targetRight = OUT_W - 64f
                        val targetBottom = 730f

                        val boxLeft = baseLeft + (targetLeft - baseLeft) * shrinkProgress
                        val boxTop = baseTop + (targetTop - baseTop) * shrinkProgress
                        val boxRight = baseRight + (targetRight - baseRight) * shrinkProgress
                        val boxBottom = baseBottom + (targetBottom - baseBottom) * shrinkProgress

                        val speakerRect = RectF(boxLeft, boxTop, boxRight, boxBottom)
                        canvas.drawRoundRect(speakerRect, 36f, 36f, speakerCardPaint)

                        if (sourceFrame != null) {
                            val srcW = sourceFrame.width
                            val srcH = sourceFrame.height
                            val dstW = speakerRect.width()
                            val dstH = speakerRect.height()
                            val scale = maxOf(dstW / srcW.toFloat(), dstH / srcH.toFloat())
                            val scaledW = srcW * scale
                            val scaledH = srcH * scale
                            val left = speakerRect.centerX() - (scaledW / 2f)
                            val top = speakerRect.centerY() - (scaledH / 2f)
                            val drawRect = RectF(left, top, left + scaledW, top + scaledH)

                            canvas.save()
                            canvas.clipRect(speakerRect)
                            canvas.drawBitmap(sourceFrame, null, drawRect, null)
                            canvas.restore()
                        }
                        canvas.drawRoundRect(speakerRect, 36f, 36f, speakerBorderPaint)

                        if (shrinkProgress > 0.05f) {
                            val geomCenterX = OUT_W * 0.24f
                            val geomCenterY = 470f
                            val angleRad = (frameIndex * 0.045f).toDouble()
                            canvas.save()
                            canvas.translate(geomCenterX, geomCenterY)
                            canvas.rotate(Math.toDegrees(angleRad).toFloat())
                            canvas.drawRect(-95f, -95f, 95f, 95f, geomPaint)
                            canvas.drawCircle(
                                (cos(angleRad) * 65.0).toFloat(),
                                (sin(angleRad) * 65.0).toFloat(),
                                12f,
                                geomAccentPaint
                            )
                            canvas.restore()
                        }

                        val activeChunk = candidate.chunks.firstOrNull { chunk ->
                            candidate.startMs + relMs in chunk.startMs..chunk.endMs
                        } ?: candidate.chunks.lastOrNull()

                        val captionStr = activeChunk?.text ?: candidate.captionText
                        val isQuran = activeChunk?.isQuran ?: false

                        val captionBox = RectF(72f, 1020f, OUT_W - 72f, 1680f)
                        if (isQuran) {
                            captionBoxPaint.color = Color.parseColor("#1B5E4B")
                            captionBorderPaint.color = Color.parseColor("#C59B38")
                            captionTextPaint.color = Color.parseColor("#FAF7F2")
                        } else {
                            captionBoxPaint.color = Color.parseColor("#FAF7F2")
                            captionBorderPaint.color = Color.parseColor("#1B5E4B")
                            captionTextPaint.color = Color.parseColor("#122620")
                        }

                        canvas.drawRoundRect(captionBox, 32f, 32f, captionBoxPaint)
                        canvas.drawRoundRect(captionBox, 32f, 32f, captionBorderPaint)

                        val textWidth = (captionBox.width() - 80f).toInt().coerceAtLeast(200)
                        val staticLayout = StaticLayout.Builder
                            .obtain(captionStr, 0, captionStr.length, captionTextPaint, textWidth)
                            .setAlignment(Layout.Alignment.ALIGN_CENTER)
                            .setLineSpacing(14f, 1.15f)
                            .setIncludePad(false)
                            .build()

                        canvas.save()
                        val textY = captionBox.centerY() - (staticLayout.height / 2f)
                        canvas.translate(captionBox.left + 40f, textY.coerceAtLeast(captionBox.top + 36f))
                        staticLayout.draw(canvas)
                        canvas.restore()
                    } finally {
                        inputSurface.unlockCanvasAndPost(canvas)
                    }
                }

                sourceFrame?.recycle()

                drainEncoder(encoder, muxer, bufferInfo, false, onTrackReady = { idx ->
                    videoTrackIndex = idx
                    muxerStarted = true
                }, onMuxerStarted = { muxerStarted && videoTrackIndex >= 0 })

                onProgress(((frameIndex + 1).toFloat() / totalFrames.toFloat()) * 0.8f)
            }

            encoder.signalEndOfInputStream()
            drainEncoder(encoder, muxer, bufferInfo, true, onTrackReady = { idx ->
                videoTrackIndex = idx
                muxerStarted = true
            }, onMuxerStarted = { muxerStarted && videoTrackIndex >= 0 })
        } finally {
            retriever.release()
            try {
                inputSurface.release()
            } catch (_: Throwable) {
            }
            try {
                encoder.stop()
            } catch (_: Throwable) {
            }
            encoder.release()
            if (muxerStarted) {
                try {
                    muxer.stop()
                } catch (_: Throwable) {
                }
            }
            muxer.release()
        }

        if (shrinkTriggered) {
            SoundEffects.generateNonMusicalShrinkCueWav(sfxWavFile)
        }

        muxOriginalAudioAndFinalize(
            context = context,
            videoUri = videoUri,
            videoOnlyMp4 = rawVideoFile,
            startMs = candidate.startMs,
            endMs = candidate.endMs,
            finalOutMp4 = outFile
        )

        if (rawVideoFile.exists()) rawVideoFile.delete()
        if (sfxWavFile.exists()) sfxWavFile.delete()

        val gallerySavedPath = saveRenderedVideoToGallery(
            context = context,
            renderedFile = outFile,
            displayName = "${candidate.id}_1080x1920_30fps"
        )

        onProgress(1f)
        RenderedClipResult(
            clipId = candidate.id,
            label = "${candidate.id} • ${ReelTextFormatter.formatTime(candidate.startMs)} - ${ReelTextFormatter.formatTime(candidate.endMs)} (1080p 30fps • النور الهادي)",
            outputPath = gallerySavedPath ?: outFile.absolutePath,
            durationSec = (durationMs / 1000L).coerceAtLeast(1L)
        )
    }

    private fun drainEncoder(
        encoder: MediaCodec,
        muxer: MediaMuxer,
        bufferInfo: MediaCodec.BufferInfo,
        endOfStream: Boolean,
        onTrackReady: (Int) -> Unit,
        onMuxerStarted: () -> Boolean
    ) {
        while (true) {
            val outIndex = encoder.dequeueOutputBuffer(bufferInfo, if (endOfStream) 10_000L else 0L)
            when {
                outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream) break
                }
                outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val track = muxer.addTrack(encoder.outputFormat)
                    muxer.start()
                    onTrackReady(track)
                }
                outIndex >= 0 -> {
                    val encodedData = encoder.getOutputBuffer(outIndex)
                    if (encodedData != null && bufferInfo.size > 0 && onMuxerStarted()) {
                        encodedData.position(bufferInfo.offset)
                        encodedData.limit(bufferInfo.offset + bufferInfo.size)
                        muxer.writeSampleData(0, encodedData, bufferInfo)
                    }
                    encoder.releaseOutputBuffer(outIndex, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        break
                    }
                }
            }
        }
    }

    private fun muxOriginalAudioAndFinalize(
        context: Context,
        videoUri: Uri,
        videoOnlyMp4: File,
        startMs: Long,
        endMs: Long,
        finalOutMp4: File
    ) {
        val videoExtractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            videoExtractor.setDataSource(videoOnlyMp4.absolutePath)
            var vTrack = -1
            for (i in 0 until videoExtractor.trackCount) {
                val fmt = videoExtractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/")) {
                    vTrack = i
                    videoExtractor.selectTrack(i)
                    break
                }
            }

            audioExtractor.setDataSource(context, videoUri, null)
            var aTrack = -1
            var aFormat: MediaFormat? = null
            for (i in 0 until audioExtractor.trackCount) {
                val fmt = audioExtractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    aTrack = i
                    aFormat = fmt
                    audioExtractor.selectTrack(i)
                    break
                }
            }

            muxer = MediaMuxer(finalOutMp4.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val outVTrack = muxer.addTrack(videoExtractor.getTrackFormat(vTrack))
            val outATrack = if (aTrack >= 0 && aFormat != null) muxer.addTrack(aFormat) else -1
            muxer.start()

            val buf = ByteBuffer.allocate(1024 * 1024)
            val info = MediaCodec.BufferInfo()

            while (true) {
                val sampleSize = videoExtractor.readSampleData(buf, 0)
                if (sampleSize < 0) break
                info.offset = 0
                info.size = sampleSize
                info.presentationTimeUs = videoExtractor.sampleTime
                info.flags = videoExtractor.sampleFlags
                muxer.writeSampleData(outVTrack, buf, info)
                videoExtractor.advance()
            }

            if (aTrack >= 0 && outATrack >= 0) {
                val startUs = startMs * 1000L
                val endUs = endMs * 1000L
                audioExtractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                while (true) {
                    val sampleSize = audioExtractor.readSampleData(buf, 0)
                    if (sampleSize < 0) break
                    val pts = audioExtractor.sampleTime
                    if (pts > endUs) break
                    if (pts >= startUs) {
                        info.offset = 0
                        info.size = sampleSize
                        info.presentationTimeUs = (pts - startUs).coerceAtLeast(0L)
                        info.flags = audioExtractor.sampleFlags
                        muxer.writeSampleData(outATrack, buf, info)
                    }
                    audioExtractor.advance()
                }
            }
        } catch (_: Throwable) {
            if (videoOnlyMp4.exists()) {
                videoOnlyMp4.copyTo(finalOutMp4, overwrite = true)
            }
        } finally {
            try {
                videoExtractor.release()
            } catch (_: Throwable) {
            }
            try {
                audioExtractor.release()
            } catch (_: Throwable) {
            }
            try {
                muxer?.stop()
            } catch (_: Throwable) {
            }
            try {
                muxer?.release()
            } catch (_: Throwable) {
            }
        }
    }

    private fun saveRenderedVideoToGallery(
        context: Context,
        renderedFile: File,
        displayName: String
    ): String? {
        if (!renderedFile.exists() || renderedFile.length() <= 0L) return null
        return try {
            val fileNameWithExt = "$displayName.mp4"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, fileNameWithExt)
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(
                        MediaStore.Video.Media.RELATIVE_PATH,
                        "${Environment.DIRECTORY_MOVIES}/ReelsCutterStudio"
                    )
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val collection = MediaStore.Video.Media.getContentUri(
                    MediaStore.VOLUME_EXTERNAL_PRIMARY
                )
                val itemUri = resolver.insert(collection, values) ?: return null
                resolver.openOutputStream(itemUri)?.use { out ->
                    renderedFile.inputStream().use { input ->
                        input.copyTo(out)
                    }
                }
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(itemUri, values, null, null)
                "${Environment.DIRECTORY_MOVIES}/ReelsCutterStudio/$fileNameWithExt (المعرض)"
            } else {
                @Suppress("DEPRECATION")
                val publicMoviesDir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                    "ReelsCutterStudio"
                ).apply { mkdirs() }
                val publicDest = File(publicMoviesDir, fileNameWithExt)
                renderedFile.copyTo(publicDest, overwrite = true)
                MediaScannerConnection.scanFile(
                    context,
                    arrayOf(publicDest.absolutePath),
                    arrayOf("video/mp4"),
                    null
                )
                publicDest.absolutePath
            }
        } catch (_: Throwable) {
            null
        }
    }
}

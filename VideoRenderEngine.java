package com.ahmed.reelscutterstudio;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.media.MediaMuxer;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.view.Surface;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;

public class VideoRenderEngine {

    private static final int OUT_W = 1080;
    private static final int OUT_H = 1920;
    private static final int FPS = 30;

    public interface ProgressCallback {
        void onProgress(float progress);
    }

    public static ReelModels.RenderedClipResult renderCandidateToMp4(
            Context context,
            Uri videoUri,
            ReelModels.ReelCandidate candidate,
            ProgressCallback callback
    ) throws Exception {
        File workDir = new File(context.getCacheDir(), "reels_render_" + candidate.id);
        workDir.mkdirs();
        File rawVideoFile = new File(workDir, candidate.id + "_video_only.mp4");
        File sfxWavFile = new File(workDir, candidate.id + "_shrink_cue.wav");
        File outDir = new File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES), "ReelsCutterStudio");
        outDir.mkdirs();
        File outFile = new File(outDir, candidate.id + "_1080x1920_30fps.mp4");

        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        retriever.setDataSource(context, videoUri);

        long durationMs = Math.max(1500L, candidate.endMs - candidate.startMs);
        int totalFrames = Math.max(15, (int) ((durationMs / 1000.0) * FPS));

        MediaFormat encoderFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, OUT_W, OUT_H);
        encoderFormat.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        encoderFormat.setInteger(MediaFormat.KEY_BIT_RATE, 6_500_000);
        encoderFormat.setInteger(MediaFormat.KEY_FRAME_RATE, FPS);
        encoderFormat.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);

        MediaCodec encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
        encoder.configure(encoderFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        Surface inputSurface = encoder.createInputSurface();
        encoder.start();

        MediaMuxer muxer = new MediaMuxer(rawVideoFile.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        int[] videoTrackIndex = new int[]{-1};
        boolean[] muxerStarted = new boolean[]{false};

        Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        gridPaint.setColor(Color.argb(24, 27, 94, 75));
        gridPaint.setStrokeWidth(2f);
        gridPaint.setStyle(Paint.Style.STROKE);

        Paint stipplePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        stipplePaint.setColor(Color.argb(34, 197, 155, 56));
        stipplePaint.setStyle(Paint.Style.FILL);

        Paint speakerCardPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        speakerCardPaint.setColor(Color.parseColor("#EFE8DC"));

        Paint speakerBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        speakerBorderPaint.setColor(Color.parseColor("#C59B38"));
        speakerBorderPaint.setStrokeWidth(5f);
        speakerBorderPaint.setStyle(Paint.Style.STROKE);

        Paint captionBoxPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        Paint captionBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        captionBorderPaint.setStrokeWidth(3.5f);
        captionBorderPaint.setStyle(Paint.Style.STROKE);

        Paint geomPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        geomPaint.setColor(Color.parseColor("#1B5E4B"));
        geomPaint.setStrokeWidth(4f);
        geomPaint.setStyle(Paint.Style.STROKE);

        Paint geomAccentPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        geomAccentPaint.setColor(Color.parseColor("#C59B38"));
        geomAccentPaint.setStyle(Paint.Style.FILL);

        TextPaint captionTextPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        captionTextPaint.setTypeface(Typeface.create(Typeface.SERIF, Typeface.BOLD));
        captionTextPaint.setTextSize(54f);

        TextPaint headerTextPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        headerTextPaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        headerTextPaint.setColor(Color.parseColor("#1B5E4B"));
        headerTextPaint.setTextSize(34f);

        MediaCodec.BufferInfo bufferInfo = new MediaCodec.BufferInfo();
        boolean shrinkTriggered = false;

        try {
            for (int frameIndex = 0; frameIndex < totalFrames; frameIndex++) {
                long relMs = (frameIndex * 1000L) / FPS;
                long absTimeUs = (candidate.startMs + relMs) * 1000L;

                Bitmap sourceFrame = retriever.getFrameAtTime(absTimeUs, MediaMetadataRetriever.OPTION_CLOSEST);
                Canvas canvas = null;
                try {
                    canvas = inputSurface.lockCanvas(null);
                } catch (Throwable ignored) {
                }

                if (canvas != null) {
                    try {
                        bgPaint.setShader(new LinearGradient(
                                0f, 0f, 0f, OUT_H,
                                Color.parseColor("#FAF7F2"),
                                Color.parseColor("#EFE8DC"),
                                Shader.TileMode.CLAMP
                        ));
                        canvas.drawRect(0f, 0f, OUT_W, OUT_H, bgPaint);

                        for (float gx = 0f; gx <= OUT_W; gx += 120f) {
                            canvas.drawLine(gx, 0f, gx, OUT_H, gridPaint);
                        }
                        for (float gy = 0f; gy <= OUT_H; gy += 120f) {
                            canvas.drawLine(0f, gy, OUT_W, gy, gridPaint);
                        }

                        for (int s = 0; s < 36; s++) {
                            float sx = ((s * 293) % (OUT_W - 80)) + 40f;
                            float sy = ((s * 509) % (OUT_H - 120)) + 60f;
                            canvas.drawCircle(sx, sy, 3.2f, stipplePaint);
                        }

                        canvas.drawText("النور الهادي • " + candidate.id, 76f, 118f, headerTextPaint);

                        float shrinkProgress = Math.max(0f, Math.min(1f, (relMs - 1400L) / 900f));
                        if (shrinkProgress > 0f) {
                            shrinkTriggered = true;
                        }

                        float baseLeft = 72f;
                        float baseTop = 175f;
                        float baseRight = OUT_W - 72f;
                        float baseBottom = 940f;

                        float targetLeft = OUT_W * 0.42f;
                        float targetTop = 210f;
                        float targetRight = OUT_W - 64f;
                        float targetBottom = 730f;

                        float boxLeft = baseLeft + (targetLeft - baseLeft) * shrinkProgress;
                        float boxTop = baseTop + (targetTop - baseTop) * shrinkProgress;
                        float boxRight = baseRight + (targetRight - baseRight) * shrinkProgress;
                        float boxBottom = baseBottom + (targetBottom - baseBottom) * shrinkProgress;

                        RectF speakerRect = new RectF(boxLeft, boxTop, boxRight, boxBottom);
                        canvas.drawRoundRect(speakerRect, 36f, 36f, speakerCardPaint);

                        if (sourceFrame != null) {
                            int srcW = sourceFrame.getWidth();
                            int srcH = sourceFrame.getHeight();
                            float dstW = speakerRect.width();
                            float dstH = speakerRect.height();
                            float scale = Math.max(dstW / srcW, dstH / srcH);
                            float scaledW = srcW * scale;
                            float scaledH = srcH * scale;
                            float left = speakerRect.centerX() - (scaledW / 2f);
                            float top = speakerRect.centerY() - (scaledH / 2f);
                            RectF drawRect = new RectF(left, top, left + scaledW, top + scaledH);

                            canvas.save();
                            canvas.clipRect(speakerRect);
                            canvas.drawBitmap(sourceFrame, null, drawRect, null);
                            canvas.restore();
                        }
                        canvas.drawRoundRect(speakerRect, 36f, 36f, speakerBorderPaint);

                        if (shrinkProgress > 0.05f) {
                            float geomCenterX = OUT_W * 0.24f;
                            float geomCenterY = 470f;
                            double angleRad = frameIndex * 0.045;
                            canvas.save();
                            canvas.translate(geomCenterX, geomCenterY);
                            canvas.rotate((float) Math.toDegrees(angleRad));
                            canvas.drawRect(-95f, -95f, 95f, 95f, geomPaint);
                            canvas.drawCircle(
                                    (float) (Math.cos(angleRad) * 65.0),
                                    (float) (Math.sin(angleRad) * 65.0),
                                    12f,
                                    geomAccentPaint
                            );
                            canvas.restore();
                        }

                        ReelModels.CaptionChunk activeChunk = null;
                        long absNow = candidate.startMs + relMs;
                        for (ReelModels.CaptionChunk c : candidate.chunks) {
                            if (absNow >= c.startMs && absNow <= c.endMs) {
                                activeChunk = c;
                                break;
                            }
                        }
                        if (activeChunk == null && !candidate.chunks.isEmpty()) {
                            activeChunk = candidate.chunks.get(candidate.chunks.size() - 1);
                        }

                        String captionStr = (activeChunk != null) ? activeChunk.text : candidate.captionText;
                        boolean isQuran = (activeChunk != null) && activeChunk.isQuran;

                        RectF captionBox = new RectF(72f, 1020f, OUT_W - 72f, 1680f);
                        if (isQuran) {
                            captionBoxPaint.setColor(Color.parseColor("#1B5E4B"));
                            captionBorderPaint.setColor(Color.parseColor("#C59B38"));
                            captionTextPaint.setColor(Color.parseColor("#FAF7F2"));
                        } else {
                            captionBoxPaint.setColor(Color.parseColor("#FAF7F2"));
                            captionBorderPaint.setColor(Color.parseColor("#1B5E4B"));
                            captionTextPaint.setColor(Color.parseColor("#122620"));
                        }

                        canvas.drawRoundRect(captionBox, 32f, 32f, captionBoxPaint);
                        canvas.drawRoundRect(captionBox, 32f, 32f, captionBorderPaint);

                        int textWidth = Math.max(200, (int) (captionBox.width() - 80f));
                        StaticLayout staticLayout = StaticLayout.Builder
                                .obtain(captionStr, 0, captionStr.length(), captionTextPaint, textWidth)
                                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                                .setLineSpacing(14f, 1.15f)
                                .setIncludePad(false)
                                .build();

                        canvas.save();
                        float textY = captionBox.centerY() - (staticLayout.getHeight() / 2f);
                        canvas.translate(captionBox.left + 40f, Math.max(captionBox.top + 36f, textY));
                        staticLayout.draw(canvas);
                        canvas.restore();
                    } finally {
                        inputSurface.unlockCanvasAndPost(canvas);
                    }
                }

                if (sourceFrame != null) {
                    sourceFrame.recycle();
                }

                drainEncoder(encoder, muxer, bufferInfo, false, videoTrackIndex, muxerStarted);
                if (callback != null) {
                    callback.onProgress(((frameIndex + 1) / (float) totalFrames) * 0.8f);
                }
            }

            encoder.signalEndOfInputStream();
            drainEncoder(encoder, muxer, bufferInfo, true, videoTrackIndex, muxerStarted);
        } finally {
            retriever.release();
            try { inputSurface.release(); } catch (Throwable ignored) {}
            try { encoder.stop(); } catch (Throwable ignored) {}
            encoder.release();
            if (muxerStarted[0]) {
                try { muxer.stop(); } catch (Throwable ignored) {}
            }
            muxer.release();
        }

        if (shrinkTriggered) {
            try {
                SoundEffects.generateNonMusicalShrinkCueWav(sfxWavFile, 0.28f);
            } catch (Throwable ignored) {}
        }

        muxOriginalAudioAndFinalize(context, videoUri, rawVideoFile, candidate.startMs, candidate.endMs, outFile);

        if (rawVideoFile.exists()) rawVideoFile.delete();
        if (sfxWavFile.exists()) sfxWavFile.delete();

        String gallerySavedPath = saveRenderedVideoToGallery(context, outFile, candidate.id + "_1080x1920_30fps");
        if (callback != null) callback.onProgress(1f);

        String label = candidate.id + " • " + ReelModels.formatTime(candidate.startMs) + " - "
                + ReelModels.formatTime(candidate.endMs) + " (1080p 30fps • النور الهادي)";
        return new ReelModels.RenderedClipResult(
                candidate.id,
                label,
                gallerySavedPath != null ? gallerySavedPath : outFile.getAbsolutePath(),
                Math.max(1L, durationMs / 1000L)
        );
    }

    private static void drainEncoder(
            MediaCodec encoder,
            MediaMuxer muxer,
            MediaCodec.BufferInfo bufferInfo,
            boolean endOfStream,
            int[] videoTrackIndex,
            boolean[] muxerStarted
    ) {
        while (true) {
            int outIndex = encoder.dequeueOutputBuffer(bufferInfo, endOfStream ? 10000L : 0L);
            if (outIndex == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!endOfStream) break;
            } else if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                videoTrackIndex[0] = muxer.addTrack(encoder.getOutputFormat());
                muxer.start();
                muxerStarted[0] = true;
            } else if (outIndex >= 0) {
                ByteBuffer encodedData = encoder.getOutputBuffer(outIndex);
                if (encodedData != null && bufferInfo.size > 0 && muxerStarted[0] && videoTrackIndex[0] >= 0) {
                    encodedData.position(bufferInfo.offset);
                    encodedData.limit(bufferInfo.offset + bufferInfo.size);
                    muxer.writeSampleData(videoTrackIndex[0], encodedData, bufferInfo);
                }
                encoder.releaseOutputBuffer(outIndex, false);
                if ((bufferInfo.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                    break;
                }
            }
        }
    }

    private static void muxOriginalAudioAndFinalize(
            Context context,
            Uri videoUri,
            File videoOnlyMp4,
            long startMs,
            long endMs,
            File finalOutMp4
    ) {
        MediaExtractor videoExtractor = new MediaExtractor();
        MediaExtractor audioExtractor = new MediaExtractor();
        MediaMuxer muxer = null;
        try {
            videoExtractor.setDataSource(videoOnlyMp4.getAbsolutePath());
            int vTrack = -1;
            for (int i = 0; i < videoExtractor.getTrackCount(); i++) {
                MediaFormat fmt = videoExtractor.getTrackFormat(i);
                String mime = fmt.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("video/")) {
                    vTrack = i;
                    videoExtractor.selectTrack(i);
                    break;
                }
            }

            audioExtractor.setDataSource(context, videoUri, null);
            int aTrack = -1;
            MediaFormat aFormat = null;
            for (int i = 0; i < audioExtractor.getTrackCount(); i++) {
                MediaFormat fmt = audioExtractor.getTrackFormat(i);
                String mime = fmt.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) {
                    aTrack = i;
                    aFormat = fmt;
                    audioExtractor.selectTrack(i);
                    break;
                }
            }

            muxer = new MediaMuxer(finalOutMp4.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int outVTrack = muxer.addTrack(videoExtractor.getTrackFormat(vTrack));
            int outATrack = (aTrack >= 0 && aFormat != null) ? muxer.addTrack(aFormat) : -1;
            muxer.start();

            ByteBuffer buf = ByteBuffer.allocate(1024 * 1024);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();

            while (true) {
                int sampleSize = videoExtractor.readSampleData(buf, 0);
                if (sampleSize < 0) break;
                info.offset = 0;
                info.size = sampleSize;
                info.presentationTimeUs = videoExtractor.getSampleTime();
                info.flags = videoExtractor.getSampleFlags();
                muxer.writeSampleData(outVTrack, buf, info);
                videoExtractor.advance();
            }

            if (aTrack >= 0 && outATrack >= 0) {
                long startUs = startMs * 1000L;
                long endUs = endMs * 1000L;
                audioExtractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC);
                while (true) {
                    int sampleSize = audioExtractor.readSampleData(buf, 0);
                    if (sampleSize < 0) break;
                    long pts = audioExtractor.getSampleTime();
                    if (pts > endUs) break;
                    if (pts >= startUs) {
                        info.offset = 0;
                        info.size = sampleSize;
                        info.presentationTimeUs = Math.max(0L, pts - startUs);
                        info.flags = audioExtractor.getSampleFlags();
                        muxer.writeSampleData(outATrack, buf, info);
                    }
                    audioExtractor.advance();
                }
            }
        } catch (Throwable ignored) {
            copyFile(videoOnlyMp4, finalOutMp4);
        } finally {
            try { videoExtractor.release(); } catch (Throwable ignored) {}
            try { audioExtractor.release(); } catch (Throwable ignored) {}
            try { if (muxer != null) muxer.stop(); } catch (Throwable ignored) {}
            try { if (muxer != null) muxer.release(); } catch (Throwable ignored) {}
        }
    }

    private static void copyFile(File src, File dst) {
        try (InputStream in = new FileInputStream(src); OutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[8192];
            int len;
            while ((len = in.read(buf)) > 0) {
                out.write(buf, 0, len);
            }
        } catch (Throwable ignored) {}
    }

    private static String saveRenderedVideoToGallery(Context context, File renderedFile, String displayName) {
        if (!renderedFile.exists() || renderedFile.length() <= 0L) return null;
        try {
            String fileNameWithExt = displayName + ".mp4";
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContentValues values = new ContentValues();
                values.put(MediaStore.Video.Media.DISPLAY_NAME, fileNameWithExt);
                values.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
                values.put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/ReelsCutterStudio");
                values.put(MediaStore.Video.Media.IS_PENDING, 1);

                ContentResolver resolver = context.getContentResolver();
                Uri collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
                Uri itemUri = resolver.insert(collection, values);
                if (itemUri == null) return null;

                try (OutputStream out = resolver.openOutputStream(itemUri);
                     InputStream in = new FileInputStream(renderedFile)) {
                    if (out != null) {
                        byte[] buf = new byte[8192];
                        int len;
                        while ((len = in.read(buf)) > 0) {
                            out.write(buf, 0, len);
                        }
                    }
                }
                values.clear();
                values.put(MediaStore.Video.Media.IS_PENDING, 0);
                resolver.update(itemUri, values, null, null);
                return Environment.DIRECTORY_MOVIES + "/ReelsCutterStudio/" + fileNameWithExt + " (المعرض)";
            } else {
                @SuppressWarnings("deprecation")
                File publicDir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "ReelsCutterStudio");
                publicDir.mkdirs();
                File publicDest = new File(publicDir, fileNameWithExt);
                copyFile(renderedFile, publicDest);
                MediaScannerConnection.scanFile(context, new String[]{publicDest.getAbsolutePath()}, new String[]{"video/mp4"}, null);
                return publicDest.getAbsolutePath();
            }
        } catch (Throwable ignored) {
            return null;
        }
    }
}

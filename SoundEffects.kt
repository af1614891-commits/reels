package com.ahmed.reelscutterstudio

import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

object SoundEffects {

    fun generateNonMusicalShrinkCueWav(outFile: File, durationSec: Float = 0.28f): File {
        val sampleRate = 44100
        val totalSamples = (sampleRate * durationSec).toInt().coerceAtLeast(1000)
        val pcmData = ByteArray(totalSamples * 2)
        val buf = ByteBuffer.wrap(pcmData).order(ByteOrder.LITTLE_ENDIAN)

        for (i in 0 until totalSamples) {
            val t = i.toFloat() / sampleRate.toFloat()
            val progress = i.toFloat() / totalSamples.toFloat()
            val freq = 340f - (150f * progress)
            val envelope = exp((-7.5f * progress).toDouble()).toFloat()
            val sample = (sin(2.0 * PI * freq * t) * envelope * 0.35f)
                .coerceIn(-1f, 1f)
            buf.putShort((sample * Short.MAX_VALUE).toInt().toShort())
        }

        val byteRate = sampleRate * 2
        val dataSize = pcmData.size
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + dataSize)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1)
            putShort(1)
            putInt(sampleRate)
            putInt(byteRate)
            putShort(2)
            putShort(16)
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataSize)
        }.array()

        FileOutputStream(outFile).use { fos ->
            fos.write(header)
            fos.write(pcmData)
            fos.flush()
        }
        return outFile
    }
}

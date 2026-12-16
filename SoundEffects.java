package com.ahmed.reelscutterstudio;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

public class SoundEffects {

    public static File generateNonMusicalShrinkCueWav(File outFile, float durationSec) throws Exception {
        int sampleRate = 44100;
        int totalSamples = Math.max(1000, (int) (sampleRate * durationSec));
        byte[] pcmData = new byte[totalSamples * 2];
        ByteBuffer buf = ByteBuffer.wrap(pcmData).order(ByteOrder.LITTLE_ENDIAN);

        for (int i = 0; i < totalSamples; i++) {
            float t = (float) i / (float) sampleRate;
            float progress = (float) i / (float) totalSamples;
            float freq = 340f - (150f * progress);
            float envelope = (float) Math.exp(-7.5f * progress);
            float sample = (float) (Math.sin(2.0 * Math.PI * freq * t) * envelope * 0.35f);
            sample = Math.max(-1f, Math.min(1f, sample));
            buf.putShort((short) (sample * Short.MAX_VALUE));
        }

        int byteRate = sampleRate * 2;
        int dataSize = pcmData.length;
        ByteBuffer header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        header.put("RIFF".getBytes(StandardCharsets.US_ASCII));
        header.putInt(36 + dataSize);
        header.put("WAVE".getBytes(StandardCharsets.US_ASCII));
        header.put("fmt ".getBytes(StandardCharsets.US_ASCII));
        header.putInt(16);
        header.putShort((short) 1);
        header.putShort((short) 1);
        header.putInt(sampleRate);
        header.putInt(byteRate);
        header.putShort((short) 2);
        header.putShort((short) 16);
        header.put("data".getBytes(StandardCharsets.US_ASCII));
        header.putInt(dataSize);

        try (FileOutputStream fos = new FileOutputStream(outFile)) {
            fos.write(header.array());
            fos.write(pcmData);
            fos.flush();
        }
        return outFile;
    }
}

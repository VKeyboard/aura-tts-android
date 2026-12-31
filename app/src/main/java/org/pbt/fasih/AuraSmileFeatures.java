package org.pbt.fasih;

import android.content.Context;

import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.util.HashMap;
import java.util.Map;

/** The full eGeMAPS set, when this build carries it: written to a wav, measured, and read back by name. */
final class AuraSmileFeatures {

    private AuraSmileFeatures() {
    }

    static boolean available() {
        return AuraSmile.available();
    }

    /** Writes the samples as a 16-bit wav, runs the extractor, and returns the numbers by name. */
    static Map<String, Double> measure(Context context, float[] samples) {
        Map<String, Double> out = new HashMap<>();
        if (!available() || samples == null || samples.length == 0) {
            return out;
        }
        File wav = null;
        try {
            wav = new File(context.getCacheDir(), "aura-analysis.wav");
            try (DataOutputStream out2 = new DataOutputStream(new FileOutputStream(wav))) {
                int rate = AuraAudio.RATE;
                int dataSize = samples.length * 2;
                out2.writeBytes("RIFF");
                writeInt(out2, 36 + dataSize);
                out2.writeBytes("WAVEfmt ");
                writeInt(out2, 16);
                writeShort(out2, 1);
                writeShort(out2, 1);
                writeInt(out2, rate);
                writeInt(out2, rate * 2);
                writeShort(out2, 2);
                writeShort(out2, 16);
                out2.writeBytes("data");
                writeInt(out2, dataSize);
                for (float v : samples) {
                    int s = (int) Math.max(-1, Math.min(1, v)) * 32767;
                    writeShort(out2, s);
                }
            }
            String csv = AuraSmile.extract(context, wav);
            if (csv == null) {
                return out;
            }
            String[] lines = csv.split("\r?\n");
            if (lines.length < 2) {
                return out;
            }
            String[] names = lines[0].split(";");
            String[] values = lines[1].split(";");
            for (int i = 0; i < names.length && i < values.length; i++) {
                String name = names[i].trim();
                if (name.isEmpty()) {
                    continue;
                }
                try {
                    out.put(name, Double.parseDouble(values[i].trim()));
                } catch (NumberFormatException ignored) {
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (wav != null) {
                wav.delete();
            }
        }
        return out;
    }

    private static void writeInt(DataOutputStream out, int value) throws java.io.IOException {
        out.write(value & 0xff);
        out.write((value >> 8) & 0xff);
        out.write((value >> 16) & 0xff);
        out.write((value >> 24) & 0xff);
    }

    private static void writeShort(DataOutputStream out, int value) throws java.io.IOException {
        out.write(value & 0xff);
        out.write((value >> 8) & 0xff);
    }

    /** The pitch the full set reports, 0 when it says nothing. */
    static double pitch(Map<String, Double> features) {
        for (String name : new String[]{"F0semitoneFrom27.5Hz_sma3nz_amean", "F0final_sma_amean", "pcm_fftMag_f0"}) {
            Double v = features.get(name);
            if (v != null && v > 0) {
                return name.startsWith("F0semitone") ? 27.5 * Math.pow(2, v / 12.0) : v;
            }
        }
        return 0;
    }
}

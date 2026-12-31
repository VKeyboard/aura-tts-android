package org.pbt.fasih;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Builds a new voice from a wanted set of numbers: mixes the nearest reference voices, then moves the
 * mix along the pitch, brightness and change axes, measuring again after every move and never pushing
 * it past the limits that keep speech clear.
 */
final class AuraVoiceBuilder {

    static final int WIDTH = 512;
    static final int STEPS = 125;

    private static final double PER_F0_OCTAVE = 0.117;
    private static final double PER_CENTROID_HZ = 420.0;
    private static final double PER_FLUX = 0.02;
    private static final double CAP_F0 = 0.9;
    private static final double CAP_CENTROID = 1.0;
    private static final double CAP_FLUX = 1.0;
    private static final double SAFE_F0_OCTAVE = 0.25;
    private static final double SAFE_CENTROID_HZ = 450;
    private static final double SAFE_FLUX = 0.08;
    private static final int K = 4;
    private static final double TEMPERATURE = 0.5;
    private static final double WEIGHT_CAP = 0.45;

    /** One reference voice and its five numbers. */
    static final class Voice {
        final String id;
        final String name;
        final boolean female;
        final String age;
        final double f0, spread, centroid, flux, rate;

        Voice(String id, String name, boolean female, String age, double f0, double spread, double centroid, double flux, double rate) {
            this.id = id;
            this.name = name;
            this.female = female;
            this.age = age;
            this.f0 = f0;
            this.spread = spread;
            this.centroid = centroid;
            this.flux = flux;
            this.rate = rate;
        }

        double[] vector() {
            return new double[]{f0, spread, centroid, flux, rate};
        }
    }

    private static List<Voice> library;
    private static double[] mean, sd;
    private static double[][] axes;
    private static double[] mu;
    private static double[][] w;
    private static double[] ymean;

    private AuraVoiceBuilder() {
    }

    static synchronized List<Voice> library(Context context) {
        if (library != null) {
            return library;
        }
        List<Voice> out = new ArrayList<>();
        try {
            String csv = read(context, "aura_data/library.csv");
            String[] lines = csv.split("\n");
            for (int i = 1; i < lines.length; i++) {
                String line = lines[i].trim();
                if (line.isEmpty()) {
                    continue;
                }
                String[] c = line.split(",");
                if (c.length < 9) {
                    continue;
                }
                try {
                    out.add(new Voice(c[0], c[1], "female".equalsIgnoreCase(c[2]), c[3],
                            Double.parseDouble(c[4]), Double.parseDouble(c[5]), Double.parseDouble(c[6]),
                            Double.parseDouble(c[7]), Double.parseDouble(c[8])));
                } catch (NumberFormatException ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
        if (out.isEmpty()) {
            return out;
        }
        // the spread of every number, so the five can be compared in one distance
        mean = new double[5];
        sd = new double[5];
        for (Voice v : out) {
            double[] x = v.vector();
            for (int i = 0; i < 5; i++) {
                mean[i] += x[i];
            }
        }
        for (int i = 0; i < 5; i++) {
            mean[i] /= out.size();
        }
        for (Voice v : out) {
            double[] x = v.vector();
            for (int i = 0; i < 5; i++) {
                sd[i] += (x[i] - mean[i]) * (x[i] - mean[i]);
            }
        }
        for (int i = 0; i < 5; i++) {
            sd[i] = Math.sqrt(sd[i] / out.size());
            if (sd[i] < 1e-6) {
                sd[i] = 1;
            }
        }
        library = out;
        return library;
    }

    private static synchronized void loadAxes(Context context) {
        if (axes != null) {
            return;
        }
        try {
            JSONObject o = new JSONObject(read(context, "aura_data/axes.json"));
            JSONObject a = o.getJSONObject("axes_512");
            axes = new double[][]{numbers(a.getJSONArray("f0")), numbers(a.getJSONArray("centroid")), numbers(a.getJSONArray("flux"))};
            JSONObject p = o.getJSONObject("predictor");
            mu = numbers(p.getJSONArray("mu"));
            ymean = numbers(p.getJSONArray("ymean"));
            JSONArray rows = p.getJSONArray("W");
            w = new double[rows.length()][];
            for (int i = 0; i < rows.length(); i++) {
                w[i] = numbers(rows.getJSONArray(i));
            }
        } catch (Throwable t) {
            axes = null;
        }
    }

    private static double[] numbers(JSONArray array) throws Exception {
        double[] out = new double[array.length()];
        for (int i = 0; i < out.length; i++) {
            out[i] = array.getDouble(i);
        }
        return out;
    }

    private static String read(Context context, String path) throws Exception {
        try (InputStream in = context.getAssets().open(path)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] block = new byte[1 << 14];
            for (int n; (n = in.read(block)) > 0; ) {
                out.write(block, 0, n);
            }
            return out.toString("UTF-8");
        }
    }

    /** Builds the voice: the numbers wanted in, a file's numbers out. */
    static float[] build(Context context, double targetF0, double targetCentroid, double targetFlux, boolean female) {
        List<Voice> refs = library(context);
        if (refs.isEmpty()) {
            return null;
        }
        loadAxes(context);

        List<Voice> same = new ArrayList<>();
        for (Voice v : refs) {
            if (v.female == female) {
                same.add(v);
            }
        }
        if (same.isEmpty()) {
            same = refs;
        }
        double[] want = new double[]{targetF0, 0.2, targetCentroid, targetFlux, 4.4};
        List<double[]> scored = new ArrayList<>();
        for (int i = 0; i < same.size(); i++) {
            double[] x = same.get(i).vector();
            double d = 0;
            for (int k = 0; k < 5; k++) {
                double z = (x[k] - mean[k]) / sd[k];
                double t = (want[k] - mean[k]) / sd[k];
                d += (z - t) * (z - t);
            }
            scored.add(new double[]{Math.sqrt(d), i});
        }
        scored.sort((a, b) -> Double.compare(a[0], b[0]));
        int k = Math.min(K, scored.size());
        double[] weights = new double[k];
        double sum = 0;
        for (int i = 0; i < k; i++) {
            weights[i] = Math.exp(-scored.get(i)[0] / TEMPERATURE);
            sum += weights[i];
        }
        for (int i = 0; i < k; i++) {
            weights[i] = Math.min(WEIGHT_CAP, weights[i] / sum);
        }
        sum = 0;
        for (double x : weights) {
            sum += x;
        }
        float[] mix = new float[WIDTH * STEPS];
        for (int i = 0; i < k; i++) {
            float[] frames = AuraVoiceLibrary.frames(context, same.get((int) scored.get(i)[1]).id);
            if (frames == null) {
                continue;
            }
            double weight = weights[i] / sum;
            for (int j = 0; j < mix.length; j++) {
                mix[j] += frames[j] * weight;
            }
        }

        if (axes != null) {
            // pitch first, then measure again, then brightness, then measure again, then change
            double[] now = measure(mix);
            double alphaF0 = (now[0] <= 0 || targetF0 <= 0) ? 0 : Math.log(targetF0 / now[0]) / Math.log(2) / PER_F0_OCTAVE;
            alphaF0 = Math.max(-CAP_F0, Math.min(CAP_F0, alphaF0));
            double octave = Math.abs(alphaF0 * PER_F0_OCTAVE);
            if (octave > SAFE_F0_OCTAVE) {
                alphaF0 = Math.signum(alphaF0) * SAFE_F0_OCTAVE / PER_F0_OCTAVE;
            }
            mix = apply(mix, axes[0], alphaF0);

            now = measure(mix);
            double alphaC = (targetCentroid - now[1]) / PER_CENTROID_HZ;
            alphaC = Math.max(-CAP_CENTROID, Math.min(CAP_CENTROID, alphaC));
            if (Math.abs(alphaC * PER_CENTROID_HZ) > SAFE_CENTROID_HZ) {
                alphaC = Math.signum(alphaC) * SAFE_CENTROID_HZ / PER_CENTROID_HZ;
            }
            mix = apply(mix, axes[1], alphaC);

            now = measure(mix);
            double alphaFlux = (targetFlux - now[2]) / PER_FLUX;
            alphaFlux = Math.max(-CAP_FLUX, Math.min(CAP_FLUX, alphaFlux));
            if (Math.abs(alphaFlux * PER_FLUX) > SAFE_FLUX) {
                alphaFlux = Math.signum(alphaFlux) * SAFE_FLUX / PER_FLUX;
            }
            mix = apply(mix, axes[2], alphaFlux);
        }
        return mix;
    }

    private static float[] apply(float[] frames, double[] axis, double alpha) {
        if (alpha == 0 || axis == null) {
            return frames;
        }
        float[] out = new float[frames.length];
        for (int s = 0; s < STEPS; s++) {
            for (int c = 0; c < WIDTH; c++) {
                out[s * WIDTH + c] = (float) (frames[s * WIDTH + c] + alpha * axis[c]);
            }
        }
        return out;
    }

    /** What a file's numbers are: pitch in Hz, brightness in Hz, change 0..1. */
    static double[] measure(float[] frames) {
        double[] out = new double[]{0, 1600, 0.45};
        if (w == null || mu == null || ymean == null) {
            return out;
        }
        double[] x = new double[WIDTH];
        for (int s = 0; s < STEPS; s++) {
            for (int c = 0; c < WIDTH; c++) {
                x[c] += frames[s * WIDTH + c] / STEPS;
            }
        }
        double[] feat = new double[3];
        for (int c = 0; c < WIDTH && c < w.length; c++) {
            double d = x[c] - mu[c];
            for (int j = 0; j < 3 && j < w[c].length; j++) {
                feat[j] += d * w[c][j];
            }
        }
        for (int j = 0; j < 3; j++) {
            feat[j] += ymean[j];
        }
        out[0] = Math.pow(2, feat[0]);
        out[1] = feat[1];
        out[2] = feat[2];
        return out;
    }
}

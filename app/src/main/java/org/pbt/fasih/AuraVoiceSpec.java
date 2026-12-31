package org.pbt.fasih;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * The numbers a new voice is built from, and how they are turned into one.
 * Ranges, base points and word adjustments follow the measured catalogue.
 */
final class AuraVoiceSpec {

    /** f0 (Hz), centroid (Hz), flux (0..1), rate (syllables/s). */
    static final int F0 = 0, CENTROID = 1, FLUX = 2, RATE = 3;

    private static final double MALE_F0 = 123, MALE_CENTROID = 1536, MALE_FLUX = 0.45, MALE_RATE = 4.4;
    private static final double FEMALE_F0 = 189, FEMALE_CENTROID = 1779, FEMALE_FLUX = 0.45, FEMALE_RATE = 4.4;

    private static final double F0_LOW = 98, F0_HIGH = 246;
    private static final double CENTROID_LOW = 1270, CENTROID_HIGH = 2101;
    private static final double FLUX_LOW = 0.26, FLUX_HIGH = 0.47;
    private static final double RATE_LOW = 3.2, RATE_HIGH = 5.6;

    /** How far a mix may be pushed from its own numbers before it stops being clear speech. */
    private static final double SAFE_F0_OCTAVES = 0.25;
    private static final double SAFE_CENTROID_HZ = 450;
    private static final double SAFE_FLUX = 0.08;

    /** The factors that turn a wanted difference into one unit of the voice's own numbers. */
    static final double PER_F0_OCTAVE = 0.117;
    static final double PER_CENTROID_HZ = 420;

    /** One row of the word table: the words, and what they add to the four numbers. */
    private static final Object[][] WORDS = {
            {new String[]{"طفل", "طفلة", "عيل", "بتاع صغير"}, new double[]{0.30, 250, 0.04, 0.3}, "f0*"},
            {new String[]{"شاب", "شابة", "صغير في السن"}, new double[]{0.04, 80, 0.03, 0.4}, "f0*"},
            {new String[]{"خمسيني", "خمسينية"}, new double[]{-0.04, -60, -0.02, -0.3}, "f0*"},
            {new String[]{"ستيني", "ستينية", "عجوز", "عجوزة", "كبير في السن", "مسن", "مسنة"}, new double[]{-0.12, -120, -0.03, -0.7}, "f0*"},
            {new String[]{"خشن", "أجش", "مبحوح"}, new double[]{0, 220, 0.06, 0}, "add"},
            {new String[]{"خشن شوية"}, new double[]{0, 110, 0.03, 0}, "add"},
            {new String[]{"ناعم", "ناعمة", "هادي", "هادية"}, new double[]{0, -150, -0.04, 0}, "add"},
            {new String[]{"هادي", "هادية", "ساكن"}, new double[]{0, -120, -0.05, -0.6}, "add"},
            {new String[]{"متحمس", "حيوي", "نشيط"}, new double[]{0.05, 150, 0.07, 0.8}, "f0*"},
            {new String[]{"سريع", "سريعة"}, new double[]{0, 0, 0.05, 1.0}, "add"},
            {new String[]{"بطيء", "بطيئة"}, new double[]{0, 0, -0.04, -0.9}, "add"},
            {new String[]{"عميق", "غليظ", "ثقيل"}, new double[]{-0.08, -180, 0, 0}, "f0*"},
            {new String[]{"رفيع", "حاد الصوت"}, new double[]{0.12, 150, 0, 0}, "f0*"},
            {new String[]{"دافي", "دافئ"}, new double[]{0, -100, -0.02, 0}, "add"},
            {new String[]{"حاد", "مزعج"}, new double[]{0, 300, 0.03, 0}, "add"},
            {new String[]{"حزين", "حزينة"}, new double[]{-0.05, -80, -0.03, -0.5}, "f0*"},
            {new String[]{"واثق", "واثقة"}, new double[]{-0.02, -40, -0.02, 0.2}, "f0*"},
            {new String[]{"خجول", "خجولة"}, new double[]{0, -60, 0, -0.3}, "add"},
    };

    private AuraVoiceSpec() {
    }

    /** The four numbers a description asks for. */
    static double[] fromDescription(String description, boolean female) {
        double[] v = new double[]{female ? FEMALE_F0 : MALE_F0, female ? FEMALE_CENTROID : MALE_CENTROID,
                female ? FEMALE_FLUX : MALE_FLUX, female ? FEMALE_RATE : MALE_RATE};
        String text = description == null ? "" : description.toLowerCase(Locale.ROOT);
        if (!text.isEmpty()) {
            for (Object[] row : WORDS) {
                String[] words = (String[]) row[0];
                boolean found = false;
                for (String word : words) {
                    if (text.contains(word)) {
                        found = true;
                        break;
                    }
                }
                if (!found) {
                    continue;
                }
                double[] delta = (double[]) row[1];
                boolean relative = "f0*".equals(row[2]);
                v[F0] = relative ? v[F0] * (1 + delta[0]) : v[F0] + delta[0];
                v[CENTROID] += delta[1];
                v[FLUX] += delta[2];
                v[RATE] += delta[3];
            }
        }
        return clip(v);
    }

    /** The four numbers a measured recording has. */
    static double[] fromMeasurement(AuraAudio.Features f) {
        if (f == null || f.f0 <= 0) {
            return null;
        }
        return clip(new double[]{f.f0, f.brightness, 0.45, 4.4});
    }

    private static double[] clip(double[] v) {
        v[F0] = Math.max(F0_LOW, Math.min(F0_HIGH, v[F0]));
        v[CENTROID] = Math.max(CENTROID_LOW, Math.min(CENTROID_HIGH, v[CENTROID]));
        v[FLUX] = Math.max(FLUX_LOW, Math.min(FLUX_HIGH, v[FLUX]));
        v[RATE] = Math.max(RATE_LOW, Math.min(RATE_HIGH, v[RATE]));
        return v;
    }

    /** The voices to mix, with weights: the four nearest of the same sex, the closest weighing most. */
    static List<double[]> choose(List<AuraVoiceLibrary.Ref> refs, double[] target, boolean female) {
        List<double[]> scored = new ArrayList<>();
        for (int i = 0; i < refs.size(); i++) {
            AuraVoiceLibrary.Ref r = refs.get(i);
            if (r.female != female) {
                continue;                       // never mix the two
            }
            double distance = Math.abs(r.f0 - target[F0]) / 40.0;
            scored.add(new double[]{distance, i});
        }
        if (scored.isEmpty()) {
            for (int i = 0; i < refs.size(); i++) {
                scored.add(new double[]{Math.abs(refs.get(i).f0 - target[F0]) / 40.0, i});
            }
        }
        scored.sort((a, b) -> Double.compare(a[0], b[0]));
        int k = Math.min(4, scored.size());
        double[] weights = new double[k];
        double sum = 0;
        for (int i = 0; i < k; i++) {
            weights[i] = Math.exp(-scored.get(i)[0] / 0.5);
            sum += weights[i];
        }
        for (int i = 0; i < k; i++) {
            weights[i] /= sum;
            weights[i] = Math.min(weights[i], 0.45);
        }
        sum = 0;
        for (double w : weights) {
            sum += w;
        }
        List<double[]> out = new ArrayList<>();
        for (int i = 0; i < k; i++) {
            out.add(new double[]{scored.get(i)[1], weights[i] / sum});
        }
        return out;
    }

    /** Mixes the chosen voices into one, at exactly 125 frames. */
    static float[] mix(android.content.Context context, List<AuraVoiceLibrary.Ref> refs, List<double[]> chosen) {
        float[] out = new float[512 * 125];
        double total = 0;
        for (double[] pick : chosen) {
            AuraVoiceLibrary.Ref r = refs.get((int) pick[0]);
            float[] frames = AuraVoiceLibrary.frames(context, r.id);
            if (frames == null) {
                continue;
            }
            double w = pick[1];
            total += w;
            for (int i = 0; i < out.length; i++) {
                out[i] += frames[i] * w;
            }
        }
        if (total <= 0) {
            return null;
        }
        if (total != 1) {
            for (int i = 0; i < out.length; i++) {
                out[i] /= total;
            }
        }
        return out;
    }

    /** How far the target is from the mix's own numbers, inside what keeps speech clear. */
    static double[] safeGap(double[] target, double blendF0) {
        double octaves = blendF0 <= 0 ? 0 : Math.log(target[F0] / blendF0) / Math.log(2);
        octaves = Math.max(-SAFE_F0_OCTAVES, Math.min(SAFE_F0_OCTAVES, octaves));
        double centroid = Math.max(-SAFE_CENTROID_HZ, Math.min(SAFE_CENTROID_HZ, target[CENTROID] - 1600));
        double flux = Math.max(-SAFE_FLUX, Math.min(SAFE_FLUX, target[FLUX] - 0.45));
        return new double[]{octaves, centroid, flux};
    }

    static String describe(double[] v) {
        return String.format(Locale.ROOT, "f0=%.0f centroid=%.0f flux=%.2f rate=%.1f", v[F0], v[CENTROID], v[FLUX], v[RATE]);
    }
}

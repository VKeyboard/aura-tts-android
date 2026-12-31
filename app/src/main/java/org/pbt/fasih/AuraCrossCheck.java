package org.pbt.fasih;

/**
 * A second, independent reading of the pitch, from TarsosDSP's YIN detector (GPL-3.0), used only to check
 * our own measurement. When the two disagree by more than five per cent the screen says so.
 */
final class AuraCrossCheck {

    private static final int WINDOW = 1024;

    private AuraCrossCheck() {
    }

    /** The pitch TarsosDSP reads, or 0 when it is not sure. */
    static double pitch(float[] samples) {
        try {
            be.tarsos.dsp.pitch.Yin yin = new be.tarsos.dsp.pitch.Yin(AuraAudio.RATE, WINDOW, 0.15f);
            java.util.List<Double> found = new java.util.ArrayList<>();
            for (int start = 0; start + WINDOW <= samples.length; start += WINDOW / 2) {
                float[] frame = new float[WINDOW];
                System.arraycopy(samples, start, frame, 0, WINDOW);
                be.tarsos.dsp.pitch.PitchDetectionResult r = yin.getPitch(frame);
                if (r != null && r.isPitched() && r.getProbability() > 0.5f) {
                    double p = r.getPitch();
                    if (p >= 60 && p <= 400) {
                        found.add(p);
                    }
                }
            }
            if (found.isEmpty()) {
                return 0;
            }
            java.util.Collections.sort(found);
            return found.get(found.size() / 2);
        } catch (Throwable t) {
            return 0;
        }
    }

    /** How far the two readings are apart, as a fraction of ours; 0 when there is nothing to compare. */
    static double difference(double ours, double theirs) {
        if (ours <= 0 || theirs <= 0) {
            return 0;
        }
        return Math.abs(ours - theirs) / ours;
    }
}

package org.pbt.fasih;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;

/** Reads a short recording and measures it: pitch, brightness, formants, cepstrum and rhythm. */
final class AuraAudio {

    static final int RATE = 16000;

    /** What was measured. */
    static final class Features {
        double f0;
        double f0Low;
        double f0High;
        double f0Spread;
        double[] f0Curve = new double[0];
        double jitter;
        double shimmer;
        double hnr;
        double brightness;
        double slope;
        double flux;
        double[] mfcc = new double[13];
        double[] mfccSd = new double[13];
        double[] formants = new double[4];
        double rhythm;
        double rate;
        double pauses;
        double seconds;
        double speechSeconds;
    }

    private AuraAudio() {
    }

    /** The recording as one channel of samples at {@link #RATE}, or null. */
    static float[] decode(Context context, Uri uri) {
        MediaExtractor extractor = null;
        MediaCodec codec = null;
        try {
            extractor = new MediaExtractor();
            extractor.setDataSource(context, uri, null);
            int track = -1;
            MediaFormat format = null;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat f = extractor.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) {
                    track = i;
                    format = f;
                    break;
                }
            }
            if (track < 0) {
                return null;
            }
            extractor.selectTrack(track);
            int sampleRate = format.containsKey(MediaFormat.KEY_SAMPLE_RATE) ? format.getInteger(MediaFormat.KEY_SAMPLE_RATE) : RATE;
            int channels = format.containsKey(MediaFormat.KEY_CHANNEL_COUNT) ? format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : 1;
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME));
            codec.configure(format, null, null, 0);
            codec.start();

            java.io.ByteArrayOutputStream pcm = new java.io.ByteArrayOutputStream();
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inputDone = false;
            boolean outputDone = false;
            while (!outputDone) {
                if (!inputDone) {
                    int in = codec.dequeueInputBuffer(10000);
                    if (in >= 0) {
                        ByteBuffer buffer = codec.getInputBuffer(in);
                        int size = extractor.readSampleData(buffer, 0);
                        if (size < 0) {
                            codec.queueInputBuffer(in, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            codec.queueInputBuffer(in, 0, size, extractor.getSampleTime(), 0);
                            extractor.advance();
                        }
                    }
                }
                int out = codec.dequeueOutputBuffer(info, 10000);
                if (out >= 0) {
                    ByteBuffer buffer = codec.getOutputBuffer(out);
                    if (buffer != null && info.size > 0) {
                        byte[] chunk = new byte[info.size];
                        buffer.position(info.offset);
                        buffer.get(chunk);
                        pcm.write(chunk);
                    }
                    codec.releaseOutputBuffer(out, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputDone = true;
                    }
                } else if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat f = codec.getOutputFormat();
                    if (f.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        sampleRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    }
                    if (f.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                    }
                }
            }
            byte[] raw = pcm.toByteArray();
            if (raw.length < 4) {
                return null;
            }
            ShortBuffer shorts = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
            int frames = shorts.capacity() / Math.max(1, channels);
            float[] mono = new float[frames];
            for (int i = 0; i < frames; i++) {
                double sum = 0;
                for (int c = 0; c < channels; c++) {
                    sum += shorts.get(i * channels + c) / 32768.0;
                }
                mono[i] = (float) (sum / channels);
            }
            return sampleRate == RATE ? mono : resample(mono, sampleRate);
        } catch (Throwable t) {
            return null;
        } finally {
            try {
                if (codec != null) {
                    codec.stop();
                    codec.release();
                }
            } catch (Throwable ignored) {
            }
            try {
                if (extractor != null) {
                    extractor.release();
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private static float[] resample(float[] in, int from) {
        int outLength = (int) ((long) in.length * RATE / Math.max(1, from));
        float[] out = new float[outLength];
        for (int i = 0; i < outLength; i++) {
            double at = (double) i * from / RATE;
            int a = (int) Math.floor(at);
            int b = Math.min(in.length - 1, a + 1);
            double t = at - a;
            out[i] = (float) ((1 - t) * in[Math.min(a, in.length - 1)] + t * in[b]);
        }
        return out;
    }

    /** Measures the recording; never null when there are samples. */
    static Features measure(float[] samples) {
        Features f = new Features();
        if (samples == null || samples.length < RATE / 4) {
            return f;
        }
        f.seconds = (double) samples.length / RATE;

        int window = 1024;
        int hop = 512;
        int frames = Math.max(1, (samples.length - window) / hop);

        java.util.List<Double> pitches = new java.util.ArrayList<>();
        java.util.List<double[]> mfccRows = new java.util.ArrayList<>();
        double[] centroidSum = new double[1];
        int voiced = 0;
        double[] energy = new double[frames];
        double[] mfccSum = new double[13];
        double[][] melFilters = melFilters(26, window);
        double[] windowFn = hann(window);

        for (int i = 0; i < frames; i++) {
            int start = i * hop;
            double[] frame = new double[window];
            double e = 0;
            for (int j = 0; j < window && start + j < samples.length; j++) {
                frame[j] = samples[start + j] * windowFn[j];
                e += frame[j] * frame[j];
            }
            energy[i] = e / window;
            double p = pitch(frame);
            if (p > 0) {
                pitches.add(p);
                centroidSum[0] += centroid(frame);
                voiced++;
                double[] m = mfcc(frame, melFilters);
                mfccRows.add(m);
                for (int k = 0; k < 13; k++) {
                    mfccSum[k] += m[k];
                }
            }
        }
        if (!pitches.isEmpty()) {
            java.util.Collections.sort(pitches);
            f.f0 = pitches.get(pitches.size() / 2);
            f.f0Low = pitches.get(Math.max(0, pitches.size() / 10));
            f.f0High = pitches.get(Math.min(pitches.size() - 1, pitches.size() * 9 / 10));
            f.brightness = centroidSum[0] / voiced;
            for (int k = 0; k < 13; k++) {
                f.mfcc[k] = mfccSum[k] / voiced;
            }
            double[] sd = new double[13];
            for (double[] row : mfccRows) {
                for (int k = 0; k < 13; k++) {
                    double d = row[k] - f.mfcc[k];
                    sd[k] += d * d;
                }
            }
            for (int k = 0; k < 13; k++) {
                f.mfccSd[k] = Math.sqrt(sd[k] / Math.max(1, mfccRows.size()));
            }
        }
        f.rhythm = rhythm(energy);
        f.formants = formants(samples);
        f.jitter = jitter(pitches);
        f.shimmer = shimmer(energy);
        f.hnr = hnr(samples);
        f.slope = slope(samples);
        f.flux = flux(samples, window, hop, windowFn);
        f.rate = rate(energy);
        f.pauses = pauses(energy);
        f.speechSeconds = speechSeconds(energy);
        if (!pitches.isEmpty()) {
            f.f0Spread = f.f0 <= 0 ? 0 : spread(pitches, f.f0);
            f.f0Curve = curve(pitches);
        }
        return f;
    }

    /** The fundamental of one window, 0 when it is not voiced; 60..400 Hz. */
    private static double pitch(double[] frame) {
        int minLag = RATE / 400;
        int maxLag = RATE / 60;
        double best = 0;
        int bestLag = 0;
        double norm = 0;
        for (int i = 0; i < frame.length; i++) {
            norm += frame[i] * frame[i];
        }
        if (norm <= 1e-9) {
            return 0;
        }
        for (int lag = minLag; lag <= maxLag && lag < frame.length; lag++) {
            double sum = 0;
            for (int i = 0; i + lag < frame.length; i++) {
                sum += frame[i] * frame[i + lag];
            }
            if (sum > best) {
                best = sum;
                bestLag = lag;
            }
        }
        if (bestLag == 0 || best / norm < 0.3) {
            return 0;
        }
        return (double) RATE / bestLag;
    }

    private static double centroid(double[] frame) {
        double[] mag = magnitude(frame);
        double num = 0;
        double den = 0;
        for (int i = 1; i < mag.length; i++) {
            num += mag[i] * (i * (double) RATE / (2.0 * mag.length));
            den += mag[i];
        }
        return den <= 0 ? 0 : num / den;
    }

    private static double[] magnitude(double[] frame) {
        int n = 1;
        while (n < frame.length) {
            n <<= 1;
        }
        double[] re = new double[n];
        double[] im = new double[n];
        System.arraycopy(frame, 0, re, 0, Math.min(frame.length, n));
        fft(re, im);
        double[] mag = new double[n / 2];
        for (int i = 0; i < mag.length; i++) {
            mag[i] = Math.sqrt(re[i] * re[i] + im[i] * im[i]);
        }
        return mag;
    }

    private static void fft(double[] re, double[] im) {
        int n = re.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) {
                j ^= bit;
            }
            j ^= bit;
            if (i < j) {
                double t = re[i]; re[i] = re[j]; re[j] = t;
                t = im[i]; im[i] = im[j]; im[j] = t;
            }
        }
        for (int len = 2; len <= n; len <<= 1) {
            double angle = -2 * Math.PI / len;
            double wRe = Math.cos(angle);
            double wIm = Math.sin(angle);
            for (int i = 0; i < n; i += len) {
                double curRe = 1;
                double curIm = 0;
                for (int k = 0; k < len / 2; k++) {
                    double uRe = re[i + k];
                    double uIm = im[i + k];
                    double vRe = re[i + k + len / 2] * curRe - im[i + k + len / 2] * curIm;
                    double vIm = re[i + k + len / 2] * curIm + im[i + k + len / 2] * curRe;
                    re[i + k] = uRe + vRe;
                    im[i + k] = uIm + vIm;
                    re[i + k + len / 2] = uRe - vRe;
                    im[i + k + len / 2] = uIm - vIm;
                    double nextRe = curRe * wRe - curIm * wIm;
                    curIm = curRe * wIm + curIm * wRe;
                    curRe = nextRe;
                }
            }
        }
    }

    private static double[] hann(int n) {
        double[] w = new double[n];
        for (int i = 0; i < n; i++) {
            w[i] = 0.5 - 0.5 * Math.cos(2 * Math.PI * i / (n - 1));
        }
        return w;
    }

    private static double hzToMel(double hz) {
        return 2595 * Math.log10(1 + hz / 700);
    }

    private static double melToHz(double mel) {
        return 700 * (Math.pow(10, mel / 2595) - 1);
    }

    private static double[][] melFilters(int count, int window) {
        int bins = window / 2;
        double[][] filters = new double[count][bins];
        double low = hzToMel(80);
        double high = hzToMel(7600);
        double[] points = new double[count + 2];
        for (int i = 0; i < points.length; i++) {
            points[i] = melToHz(low + (high - low) * i / (count + 1));
        }
        for (int m = 0; m < count; m++) {
            for (int k = 0; k < bins; k++) {
                double hz = k * (double) RATE / window;
                double a = points[m];
                double b = points[m + 1];
                double c = points[m + 2];
                double v = hz <= a || hz >= c ? 0 : hz <= b ? (hz - a) / (b - a) : (c - hz) / (c - b);
                filters[m][k] = v;
            }
        }
        return filters;
    }

    private static double[] mfcc(double[] frame, double[][] filters) {
        double[] mag = magnitude(frame);
        double[] log = new double[filters.length];
        for (int m = 0; m < filters.length; m++) {
            double sum = 0;
            for (int k = 0; k < mag.length && k < filters[m].length; k++) {
                sum += mag[k] * filters[m][k];
            }
            log[m] = Math.log(Math.max(sum, 1e-9));
        }
        double[] out = new double[13];
        for (int i = 0; i < 13; i++) {
            double sum = 0;
            for (int m = 0; m < log.length; m++) {
                sum += log[m] * Math.cos(Math.PI * i * (m + 0.5) / log.length);
            }
            out[i] = sum;
        }
        return out;
    }

    /** The three clearest peaks of the long-term spectrum, in Hz: a rough formant reading. */
    private static double[] formants(float[] samples) {
        int peaks = 4;
        int n = 4096;
        double[] frame = new double[n];
        int step = Math.max(1, samples.length / n);
        for (int i = 0; i < n && i * step < samples.length; i++) {
            frame[i] = samples[i * step];
        }
        double[] mag = magnitude(frame);
        double[] out = new double[peaks];
        for (int p = 0; p < peaks; p++) {
            int best = -1;
            for (int i = 2; i < mag.length - 2; i++) {
                if (mag[i] > mag[i - 1] && mag[i] >= mag[i + 1] && (best < 0 || mag[i] > mag[best])) {
                    best = i;
                }
            }
            if (best > 0) {
                out[p] = (double) best * RATE / n;
                for (int i = Math.max(0, best - 3); i <= Math.min(mag.length - 1, best + 3); i++) {
                    mag[i] = 0;
                }
            }
        }
        java.util.Arrays.sort(out);
        return out;
    }

    /** How regular the loudness moves: a rough measure of pace. */
    private static double rhythm(double[] energy) {
        double mean = 0;
        for (double e : energy) {
            mean += e;
        }
        mean /= Math.max(1, energy.length);
        double best = 0;
        int bestLag = 0;
        for (int lag = 2; lag < Math.min(energy.length / 2, 40); lag++) {
            double sum = 0;
            for (int i = 0; i + lag < energy.length; i++) {
                sum += (energy[i] - mean) * (energy[i + lag] - mean);
            }
            if (sum > best) {
                best = sum;
                bestLag = lag;
            }
        }
        return bestLag == 0 ? 0 : (double) bestLag * 512 / RATE;
    }

    /** How much the pitch wobbles from one cycle to the next, as a fraction. */
    private static double jitter(java.util.List<Double> pitches) {
        if (pitches.size() < 3) {
            return 0;
        }
        double sum = 0;
        int count = 0;
        for (int i = 1; i < pitches.size(); i++) {
            double a = pitches.get(i - 1);
            double b = pitches.get(i);
            if (a > 0 && b > 0) {
                sum += Math.abs(a - b) / ((a + b) / 2);
                count++;
            }
        }
        return count == 0 ? 0 : sum / count;
    }

    /** How much the loudness wobbles, as a fraction. */
    private static double shimmer(double[] energy) {
        double sum = 0;
        int count = 0;
        for (int i = 1; i < energy.length; i++) {
            double a = energy[i - 1];
            double b = energy[i];
            if (a > 1e-6 && b > 1e-6) {
                sum += Math.abs(a - b) / ((a + b) / 2);
                count++;
            }
        }
        return count == 0 ? 0 : sum / count;
    }

    /** How clear the voice is against its own noise, in dB. */
    private static double hnr(float[] samples) {
        int window = 1024;
        int frames = Math.max(1, (samples.length - window) / (window / 2));
        double sum = 0;
        int count = 0;
        for (int f = 0; f < frames; f++) {
            int start = f * window / 2;
            double[] frame = new double[window];
            double e = 0;
            for (int i = 0; i < window && start + i < samples.length; i++) {
                frame[i] = samples[start + i];
                e += frame[i] * frame[i];
            }
            if (e <= 1e-6) {
                continue;
            }
            double best = 0;
            double norm = 0;
            for (double v : frame) {
                norm += v * v;
            }
            for (int lag = RATE / 400; lag <= RATE / 60 && lag < window; lag++) {
                double sum2 = 0;
                for (int i = 0; i + lag < window; i++) {
                    sum2 += frame[i] * frame[i + lag];
                }
                best = Math.max(best, sum2 / norm);
            }
            sum += best;
            count++;
        }
        if (count == 0) {
            return 0;
        }
        double r = Math.min(0.999, sum / count);
        return 10 * Math.log10(Math.max(1e-6, r / Math.max(1e-6, 1 - r)));
    }

    /** How fast the spectrum falls with frequency, in dB per octave. */
    private static double slope(float[] samples) {
        int n = 4096;
        double[] frame = new double[n];
        int step = Math.max(1, samples.length / n);
        for (int i = 0; i < n && i * step < samples.length; i++) {
            frame[i] = samples[i * step];
        }
        double[] mag = magnitude(frame);
        double sumX = 0, sumY = 0, sumXY = 0, sumXX = 0;
        int count = 0;
        for (int i = 1; i < mag.length; i++) {
            double hz = i * (double) RATE / n;
            if (hz < 100 || hz > 7000 || mag[i] <= 0) {
                continue;
            }
            double x = Math.log(hz / 1000) / Math.log(2);
            double y = 20 * Math.log10(mag[i]);
            sumX += x; sumY += y; sumXY += x * y; sumXX += x * x; count++;
        }
        if (count < 2) {
            return 0;
        }
        double denom = count * sumXX - sumX * sumX;
        return denom == 0 ? 0 : (count * sumXY - sumX * sumY) / denom;
    }

    /** How fast the spectrum changes from one frame to the next, 0..1. */
    private static double flux(float[] samples, int window, int hop, double[] windowFn) {
        double[] previous = null;
        double sum = 0;
        int count = 0;
        int frames = Math.max(1, (samples.length - window) / hop);
        for (int f = 0; f < frames; f++) {
            int start = f * hop;
            double[] frame = new double[window];
            double e = 0;
            for (int i = 0; i < window && start + i < samples.length; i++) {
                frame[i] = samples[start + i] * windowFn[i];
                e += frame[i] * frame[i];
            }
            if (e / window < 0.000025) {
                continue;
            }
            double[] mag = magnitude(frame);
            if (previous != null) {
                double num = 0, a = 0, b = 0;
                int n = Math.min(previous.length, mag.length);
                for (int i = 0; i < n; i++) {
                    num += previous[i] * mag[i];
                    a += previous[i] * previous[i];
                    b += mag[i] * mag[i];
                }
                double corr = (a <= 0 || b <= 0) ? 0 : num / Math.sqrt(a * b);
                sum += 1 - corr;
                count++;
            }
            previous = mag;
        }
        return count == 0 ? 0 : sum / count;
    }

    /** Syllables per second: the peaks of the loudness envelope over the speech time. */
    private static double rate(double[] energy) {
        double speech = speechSeconds(energy);
        if (speech <= 0) {
            return 0;
        }
        int peaks = 0;
        int gap = Math.max(1, (int) (0.12 * RATE / 512.0));
        int last = -gap;
        double mean = 0;
        for (double e : energy) {
            mean += e;
        }
        mean /= Math.max(1, energy.length);
        for (int i = 1; i < energy.length - 1; i++) {
            if (energy[i] > mean && energy[i] >= energy[i - 1] && energy[i] >= energy[i + 1] && i - last >= gap) {
                peaks++;
                last = i;
            }
        }
        return peaks / speech;
    }

    /** How much of the recording is quiet, as a fraction. */
    private static double pauses(double[] energy) {
        if (energy.length == 0) {
            return 0;
        }
        int quiet = 0;
        for (double e : energy) {
            if (e < 0.000025) {
                quiet++;
            }
        }
        return (double) quiet / energy.length;
    }

    private static double speechSeconds(double[] energy) {
        int loud = 0;
        for (double e : energy) {
            if (e >= 0.000025) {
                loud++;
            }
        }
        return loud * 512.0 / RATE;
    }

    /** The pitch, spread around its middle, as a fraction of it. */
    private static double spread(java.util.List<Double> pitches, double median) {
        double sum = 0;
        for (double p : pitches) {
            double d = p - median;
            sum += d * d;
        }
        double sd = Math.sqrt(sum / pitches.size());
        return median <= 0 ? 0 : sd / median;
    }

    /** The pitch over time, in twelve points, so its shape can be read. */
    private static double[] curve(java.util.List<Double> pitches) {
        int points = 12;
        double[] out = new double[points];
        for (int i = 0; i < points; i++) {
            int from = i * pitches.size() / points;
            int to = Math.max(from + 1, (i + 1) * pitches.size() / points);
            double sum = 0;
            for (int j = from; j < to && j < pitches.size(); j++) {
                sum += pitches.get(j);
            }
            out[i] = sum / Math.max(1, to - from);
        }
        return out;
    }
}

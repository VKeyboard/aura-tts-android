package org.pbt.fasih;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * The reference voices "Create a voice" builds from. They are not shown anywhere: they are downloaded
 * once, kept on the phone, and used only to mix a new voice.
 */
final class AuraVoiceLibrary {

    private static final String BASE = "https://raw.githubusercontent.com/VKeyboard/aura-tts-api/main/";
    private static final String INDEX = "voices.json";
    private static final String DIR = "aura_library";
    private static final int WIDTH = 512;
    /** Every voice is mixed at this many steps, whatever its own length. */
    private static final int STEPS = 125;

    static final class Ref {
        final String id;
        final String name;
        final boolean female;
        final String age;
        final String character;
        final double f0;

        Ref(String id, String name, boolean female, String age, String character, double f0) {
            this.id = id;
            this.name = name;
            this.female = female;
            this.age = age;
            this.character = character;
            this.f0 = f0;
        }
    }

    interface Progress {
        /** 0..100, and what is being done now. */
        void onProgress(int percent, String stage);
    }

    private AuraVoiceLibrary() {
    }

    static File dir(Context context) {
        return new File(context.getFilesDir(), DIR);
    }

    static boolean ready(Context context) {
        File index = new File(dir(context), INDEX);
        return index.isFile() && index.length() > 10;
    }

    /** Downloads the index and every voice it names. Returns true when all of them are on the phone. */
    static boolean download(Context context, Progress progress) {
        File dir = dir(context);
        if (!dir.isDirectory() && !dir.mkdirs()) {
            return false;
        }
        try {
            progress.onProgress(0, "index");
            if (!fetch(BASE + INDEX, new File(dir, INDEX))) {
                return false;
            }
            List<Ref> refs = readIndex(new File(dir, INDEX));
            if (refs.isEmpty()) {
                return false;
            }
            for (int i = 0; i < refs.size(); i++) {
                Ref r = refs.get(i);
                File file = new File(dir, r.id + ".safetensors");
                if (!file.isFile() || file.length() < WIDTH * 4) {
                    if (!fetch(BASE + "voices/" + r.id + ".safetensors", file)) {
                        return false;
                    }
                }
                progress.onProgress((i + 1) * 100 / refs.size(), r.name);
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean fetch(String url, File to) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            c.setInstanceFollowRedirects(true);
            if (c.getResponseCode() != 200) {
                return false;
            }
            File tmp = new File(to.getPath() + ".tmp");
            try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(tmp)) {
                byte[] block = new byte[1 << 16];
                for (int n; (n = in.read(block)) > 0; ) {
                    out.write(block, 0, n);
                }
            }
            return tmp.renameTo(to) || (tmp.delete() && false);
        } catch (Throwable t) {
            return false;
        } finally {
            if (c != null) {
                c.disconnect();
            }
        }
    }

    static List<Ref> readIndex(File index) {
        List<Ref> out = new ArrayList<>();
        try {
            byte[] bytes = new byte[(int) Math.min(index.length(), 1 << 20)];
            try (FileInputStream in = new FileInputStream(index)) {
                int read = 0;
                for (int n; read < bytes.length && (n = in.read(bytes, read, bytes.length - read)) > 0; ) {
                    read += n;
                }
            }
            JSONArray array = new JSONArray(new String(bytes, "UTF-8"));
            for (int i = 0; i < array.length(); i++) {
                JSONObject o = array.optJSONObject(i);
                if (o == null) {
                    continue;
                }
                String id = o.optString("id", "");
                if (id.isEmpty()) {
                    continue;
                }
                out.add(new Ref(id, o.optString("name", id), "female".equals(o.optString("gender")),
                        o.optString("age", ""), o.optString("character", ""), o.optDouble("f0_hz", 0)));
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    /** One voice's numbers, resampled to the length every voice is mixed at. */
    static float[] frames(Context context, String id) {
        File file = new File(dir(context), id + ".safetensors");
        if (!file.isFile()) {
            return null;
        }
        try (InputStream in = new FileInputStream(file)) {
            float[] raw = AddedVoices.read(in);
            if (raw == null || raw.length < WIDTH) {
                return null;
            }
            return resample(raw);
        } catch (Throwable t) {
            return null;
        }
    }

    /** The frames of a file as [steps][WIDTH] to [STEPS][WIDTH], by linear interpolation along the time axis. */
    private static float[] resample(float[] raw) {
        int steps = raw.length / WIDTH;
        if (steps == STEPS) {
            return raw;
        }
        float[] out = new float[STEPS * WIDTH];
        for (int s = 0; s < STEPS; s++) {
            double at = steps <= 1 ? 0 : (double) s * (steps - 1) / (STEPS - 1);
            int a = (int) Math.floor(at);
            int b = Math.min(steps - 1, a + 1);
            double t = at - a;
            for (int c = 0; c < WIDTH; c++) {
                out[s * WIDTH + c] = (float) ((1 - t) * raw[a * WIDTH + c] + t * raw[b * WIDTH + c]);
            }
        }
        return out;
    }

    /** What the person asked for, in numbers. */
    static final class Target {
        Boolean female;
        String age;
        /** Wanted pitch in Hz, 0 when not asked. */
        double f0;
        /** Wanted brightness 0..1, -1 when not asked. */
        double brightness = -1;
    }

    /** The closest voices to what was asked, with their weights; the algorithm is one place so it can be replaced. */
    static List<double[]> nearest(List<Ref> refs, Target target, int howMany) {
        List<double[]> scored = new ArrayList<>();
        for (Ref r : refs) {
            double distance = 0;
            if (target.female != null) {
                distance += r.female == target.female ? 0 : 3.0;
            }
            if (target.f0 > 0 && r.f0 > 0) {
                distance += Math.abs(r.f0 - target.f0) / 25.0;
            }
            if (target.age != null && !target.age.isEmpty()) {
                distance += ageDistance(target.age, r.age);
            }
            scored.add(new double[]{distance, refs.indexOf(r)});
        }
        Collections.sort(scored, (a, b) -> Double.compare(a[0], b[0]));
        List<double[]> out = new ArrayList<>();
        int n = Math.min(howMany, scored.size());
        double sum = 0;
        for (int i = 0; i < n; i++) {
            double weight = 1.0 / (1.0 + scored.get(i)[0]);
            out.add(new double[]{scored.get(i)[1], weight});
            sum += weight;
        }
        for (double[] w : out) {
            w[1] = w[1] / sum;
        }
        return out;
    }

    private static double ageDistance(String a, String b) {
        int x = ageRank(a);
        int y = ageRank(b);
        if (x < 0 || y < 0) {
            return 0.4;
        }
        return Math.abs(x - y) * 0.35;
    }

    private static int ageRank(String age) {
        String s = age == null ? "" : age.trim();
        if (s.contains("طفل") || s.contains("طفول")) {
            return 0;
        }
        if (s.contains("شاب") || s.contains("مراهق")) {
            return 1;
        }
        if (s.contains("متوسط")) {
            return 2;
        }
        if (s.contains("مسن") || s.contains("عجوز") || s.contains("كبير")) {
            return 3;
        }
        return -1;
    }

    /** Mixes the chosen voices with their weights into one new voice. */
    static float[] blend(Context context, List<Ref> refs, List<double[]> chosen) {
        float[] out = new float[STEPS * WIDTH];
        for (double[] pick : chosen) {
            Ref r = refs.get((int) pick[0]);
            float[] frames = frames(context, r.id);
            if (frames == null) {
                continue;
            }
            float w = (float) pick[1];
            for (int i = 0; i < out.length; i++) {
                out[i] += frames[i] * w;
            }
        }
        return out;
    }

    /** Saves a built voice as one of the person's own voices. Returns its key, or null. */
    static String save(Context context, String name, boolean female, float[] frames) {
        try {
            String key = AddedVoices.keyOf(frames);
            File folder = AddedVoices.folder(context, key);
            if (!folder.isDirectory() && !folder.mkdirs()) {
                return null;
            }
            AddedVoices.write(new File(folder, "voice.safetensors"), frames);
            JSONObject o = new JSONObject();
            o.put("type", "fasih-phonon-voice");
            o.put("format", 1);
            o.put("id", key);
            o.put("engine", "Phonon");
            o.put("name", name);
            o.put("gender", female ? "female" : "male");
            o.put("languages", new JSONArray().put("ar"));
            o.put("levels", new JSONObject());
            o.put("formerNames", new JSONArray());
            try (FileOutputStream out = new FileOutputStream(new File(folder, "voice.json"))) {
                out.write(o.toString(1).getBytes("UTF-8"));
            }
            AddedVoices.settle(context);
            return key;
        } catch (Throwable t) {
            return null;
        }
    }

    static String clean(String name) {
        String s = name == null ? "" : name.trim();
        if (s.isEmpty()) {
            s = "صوت جديد";
        }
        return s.length() > 40 ? s.substring(0, 40) : s;
    }

    static String label(Ref r) {
        return String.format(Locale.ROOT, "%s (%s)", r.name, r.age);
    }
}

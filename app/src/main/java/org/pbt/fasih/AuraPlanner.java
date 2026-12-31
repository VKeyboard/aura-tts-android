package org.pbt.fasih;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Turns a description (or a measured recording) into the numbers a voice is built from.
 * The service is optional: without a key, or without a connection, the app keeps the numbers it worked out itself.
 */
final class AuraPlanner {

    private static final String PREFS = "aura_planner";
    private static final String KEY = "service_key";
    private static final String ENDPOINT =
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash:generateContent?key=";

    /** The numbers a voice is built from. */
    static final class Plan {
        Boolean female;
        double f0;
        double f0Low;
        double f0High;
        double brightness;
        double roughness;
        double speed;
        String age;
        String summary;
    }

    private AuraPlanner() {
    }

    static String key(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "");
    }

    static void setKey(Context context, String value) {
        SharedPreferences.Editor editor = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit();
        if (value == null || value.trim().isEmpty()) {
            editor.remove(KEY);
        } else {
            editor.putString(KEY, value.trim());
        }
        editor.apply();
    }

    /** The plan for a description, or for a measured recording; null when the service could not be used. */
    static Plan plan(Context context, String description, AuraAudio.Features features) {
        String key = key(context);
        if (key.isEmpty()) {
            return null;
        }
        try {
            String prompt = buildPrompt(description, features);
            String body = new JSONObject()
                    .put("contents", new JSONArray().put(new JSONObject()
                            .put("parts", new JSONArray().put(new JSONObject().put("text", prompt)))))
                    .put("generationConfig", new JSONObject()
                            .put("temperature", 0.2)
                            .put("responseMimeType", "application/json"))
                    .toString();
            String answer = post(ENDPOINT + key, body);
            if (answer == null) {
                return null;
            }
            return parse(answer);
        } catch (Throwable t) {
            return null;
        }
    }

    private static String buildPrompt(String description, AuraAudio.Features features) {
        StringBuilder sb = new StringBuilder();
        sb.append("You choose the numbers of a synthetic Arabic voice. Answer with JSON only, no text around it.\n");
        sb.append("Fields: female (true/false), f0 (target pitch in Hz, 80-260), f0_low and f0_high (Hz), ");
        sb.append("brightness (0..1), roughness (0..1), speed (0.8..1.3), age (one of: young, middle, old), summary (short Arabic sentence).\n");
        if (description != null && !description.trim().isEmpty()) {
            sb.append("The person described the voice like this: ").append(description.trim()).append("\n");
        }
        if (features != null && features.f0 > 0) {
            sb.append("A recording was measured: f0=").append(Math.round(features.f0))
              .append(", f0 range ").append(Math.round(features.f0Low)).append("-").append(Math.round(features.f0High))
              .append(", brightness=").append(Math.round(features.brightness))
              .append(", pace=").append(String.format(java.util.Locale.ROOT, "%.2f", features.rhythm))
              .append(" seconds between stresses. Use these numbers and refine them.\n");
        }
        return sb.toString();
    }

    private static String post(String url, String body) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setRequestMethod("POST");
            c.setConnectTimeout(8000);
            c.setReadTimeout(15000);
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            try (OutputStream out = c.getOutputStream()) {
                out.write(body.getBytes("UTF-8"));
            }
            if (c.getResponseCode() != 200) {
                return null;
            }
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] block = new byte[1 << 13];
                for (int n; (n = in.read(block)) > 0; ) {
                    out.write(block, 0, n);
                }
                return out.toString("UTF-8");
            }
        } catch (Throwable t) {
            return null;
        } finally {
            if (c != null) {
                c.disconnect();
            }
        }
    }

    private static Plan parse(String answer) {
        try {
            JSONObject root = new JSONObject(answer);
            JSONArray candidates = root.optJSONArray("candidates");
            if (candidates == null || candidates.length() == 0) {
                return null;
            }
            JSONObject content = candidates.getJSONObject(0).optJSONObject("content");
            JSONArray parts = content == null ? null : content.optJSONArray("parts");
            if (parts == null || parts.length() == 0) {
                return null;
            }
            String text = parts.getJSONObject(0).optString("text", "").trim();
            int from = text.indexOf('{');
            int to = text.lastIndexOf('}');
            if (from < 0 || to <= from) {
                return null;
            }
            JSONObject o = new JSONObject(text.substring(from, to + 1));
            Plan plan = new Plan();
            plan.female = o.has("female") ? o.optBoolean("female") : null;
            plan.f0 = o.optDouble("f0", 0);
            plan.f0Low = o.optDouble("f0_low", 0);
            plan.f0High = o.optDouble("f0_high", 0);
            plan.brightness = o.optDouble("brightness", -1);
            plan.roughness = o.optDouble("roughness", -1);
            plan.speed = o.optDouble("speed", 0);
            plan.age = o.optString("age", "");
            plan.summary = o.optString("summary", "");
            return plan;
        } catch (Throwable t) {
            return null;
        }
    }
}

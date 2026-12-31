package org.pbt.fasih;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Sends a voice the person built to the review queue, and remembers what happened to it.
 * Nothing is published by this class: a voice appears to others only after it is approved and added to the
 * public list the app reads.
 */
final class AuraPublish {

    static final String PENDING = "pending";
    static final String APPROVED = "approved";
    static final String REJECTED = "rejected";

    private static final String PREFS = "aura_publish";
    private static final String ENDPOINT = "https://api.telegram.org/bot";

    private AuraPublish() {
    }

    static boolean available() {
        return BuildConfig.REVIEW_BOT_TOKEN != null && !BuildConfig.REVIEW_BOT_TOKEN.isEmpty();
    }

    static String state(Context context, String key) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(key, "");
    }

    static void setState(Context context, String key, String state) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(key, state).apply();
    }

    /** Sends the voice and its details for review; true when the queue took it. */
    static boolean send(Context context, String key, String name, boolean female, String description) {
        if (!available() || key == null || key.isEmpty()) {
            return false;
        }
        File voice = new File(AddedVoices.folder(context, key), "voice.safetensors");
        if (!voice.isFile()) {
            return false;
        }
        String caption = "AURA-VOICE\n"
                + "id=" + key + "\n"
                + "name=" + oneLine(name) + "\n"
                + "language=ar\n"
                + "gender=" + (female ? "female" : "male") + "\n"
                + "description=" + oneLine(description);
        boolean sent = upload(voice, "voice-" + key + ".safetensors", caption);
        if (sent) {
            setState(context, key, PENDING);
        }
        return sent;
    }

    private static String oneLine(String value) {
        return value == null ? "" : value.replace('\n', ' ').replace('\r', ' ').trim();
    }

    private static boolean upload(File file, String filename, String caption) {
        HttpURLConnection c = null;
        try {
            String boundary = "aura" + System.currentTimeMillis();
            c = (HttpURLConnection) new URL(ENDPOINT + BuildConfig.REVIEW_BOT_TOKEN + "/sendDocument").openConnection();
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setConnectTimeout(10000);
            c.setReadTimeout(30000);
            c.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
            try (OutputStream out = c.getOutputStream(); DataOutputStream data = new DataOutputStream(out)) {
                write(data, "--" + boundary + "\r\nContent-Disposition: form-data; name=\"chat_id\"\r\n\r\n"
                        + BuildConfig.REVIEW_CHAT_ID + "\r\n");
                write(data, "--" + boundary + "\r\nContent-Disposition: form-data; name=\"caption\"\r\n\r\n" + caption + "\r\n");
                write(data, "--" + boundary + "\r\nContent-Disposition: form-data; name=\"document\"; filename=\""
                        + filename + "\"\r\nContent-Type: application/octet-stream\r\n\r\n");
                try (InputStream in = new FileInputStream(file)) {
                    byte[] block = new byte[1 << 14];
                    for (int n; (n = in.read(block)) > 0; ) {
                        data.write(block, 0, n);
                    }
                }
                write(data, "\r\n--" + boundary + "--\r\n");
            }
            return c.getResponseCode() == 200;
        } catch (Throwable t) {
            return false;
        } finally {
            if (c != null) {
                c.disconnect();
            }
        }
    }

    private static void write(DataOutputStream out, String text) throws java.io.IOException {
        out.write(text.getBytes("UTF-8"));
    }

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}

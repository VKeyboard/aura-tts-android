package org.pbt.fasih;

import android.content.Context;
import android.content.res.AssetManager;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Aura: the voices that come with the app. They are bundled as complete added-voice folders
 * (assets/aura_voices/<key>/voice.safetensors and voice.json) and put in place on first start,
 * so the person finds them in the voice list without importing anything.
 */
final class AuraVoices {

    private static final String ASSETS = "aura_voices";
    private static final String DIR = "added_voices";

    private AuraVoices() {
    }

    static void ensureInstalled(Context context) {
        try {
            AssetManager assets = context.getAssets();
            String[] keys = assets.list(ASSETS);
            if (keys == null || keys.length == 0) {
                return;
            }
            File dir = new File(context.getFilesDir(), DIR);
            if (!dir.isDirectory() && !dir.mkdirs()) {
                return;
            }
            for (String key : keys) {
                File folder = new File(dir, key);
                if (new File(folder, "voice.safetensors").isFile()) {
                    continue;                       // already there: never overwrite what the person may have changed
                }
                String[] names = assets.list(ASSETS + "/" + key);
                if (names == null || names.length == 0) {
                    continue;
                }
                File tmp = new File(dir, key + ".tmp");
                deleteTree(tmp);
                if (!tmp.mkdirs()) {
                    continue;
                }
                for (String name : names) {
                    copy(assets, ASSETS + "/" + key + "/" + name, new File(tmp, name));
                }
                deleteTree(folder);
                if (!tmp.renameTo(folder)) {
                    deleteTree(tmp);
                }
            }
        } catch (Throwable ignored) {
            // never stop the app or the speech service for this
        }
    }

    private static void copy(AssetManager assets, String path, File to) {
        try (InputStream in = assets.open(path); OutputStream out = new FileOutputStream(to)) {
            byte[] block = new byte[1 << 16];
            for (int n; (n = in.read(block)) > 0; ) {
                out.write(block, 0, n);
            }
        } catch (IOException ignored) {
        }
    }

    private static void deleteTree(File file) {
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) {
                deleteTree(child);
            }
        }
        file.delete();
    }
}

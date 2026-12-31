package org.pbt.fasih;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/**
 * The full feature set (eGeMAPS, 88 numbers) from openSMILE, in the personal build only.
 * Nothing here runs in a build that does not carry the library.
 */
final class AuraSmile {

    static boolean available() {
        return BuildConfig.WITH_SMILE;
    }

    private AuraSmile() {
    }

    /** The eGeMAPS numbers of a wav file, as text, or null. */
    static String extract(Context context, File wav) {
        if (!available()) {
            return null;
        }
        try {
            System.loadLibrary("aura_smile");
        } catch (Throwable t) {
            return null;
        }
        try {
            File dir = new File(context.getFilesDir(), "smile");
            if (!new File(dir, "egemaps/v02/eGeMAPSv02.conf").isFile()) {
                copy(context, "smile", dir);
            }
            File csv = new File(context.getCacheDir(), "smile-out.csv");
            int result = run(new File(dir, "egemaps/v02/eGeMAPSv02.conf").getAbsolutePath(),
                    wav.getAbsolutePath(), csv.getAbsolutePath());
            if (result != 0 || !csv.isFile() || csv.length() < 10) {
                return null;
            }
            byte[] bytes = new byte[(int) Math.min(csv.length(), 1 << 20)];
            try (InputStream in = new java.io.FileInputStream(csv)) {
                int read = 0;
                for (int n; read < bytes.length && (n = in.read(bytes, read, bytes.length - read)) > 0; ) {
                    read += n;
                }
            }
            return new String(bytes, "UTF-8");
        } catch (Throwable t) {
            return null;
        }
    }

    private static void copy(Context context, String asset, File to) {
        try {
            String[] names = context.getAssets().list(asset);
            if (names == null) {
                return;
            }
            if (!to.isDirectory() && !to.mkdirs()) {
                return;
            }
            for (String name : names) {
                String path = asset + "/" + name;
                String[] deeper = context.getAssets().list(path);
                if (deeper != null && deeper.length > 0) {
                    copy(context, path, new File(to, name));
                } else {
                    try (InputStream in = context.getAssets().open(path);
                         FileOutputStream out = new FileOutputStream(new File(to, name))) {
                        byte[] block = new byte[1 << 15];
                        for (int n; (n = in.read(block)) > 0; ) {
                            out.write(block, 0, n);
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static native int run(String configPath, String wavPath, String csvPath);
}

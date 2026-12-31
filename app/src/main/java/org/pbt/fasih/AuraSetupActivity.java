package org.pbt.fasih;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;

import java.util.concurrent.atomic.AtomicBoolean;

/** Aura: the one-time setup that downloads the Arabic neural engine the Aura voices speak with. */
public class AuraSetupActivity extends AppCompatActivity {

    static final String PREFS = "aura_setup";
    static final String KEY_DONE = "done";

    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private ProgressBar bar;
    private TextView status;
    private MaterialButton download;

    static boolean needed(Context context) {
        String pack = NeuralPackage.phononPack("ar");
        if (NeuralPackage.isInstalled(context, pack)) {
            return false;
        }
        SharedPreferences p = context.getSharedPreferences(PREFS, MODE_PRIVATE);
        return !p.getBoolean(KEY_DONE, false);
    }

    static void markDone(Context context) {
        context.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_DONE, true).apply();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_aura_setup);

        MaterialToolbar toolbar = findViewById(R.id.setup_toolbar);
        if (toolbar != null) {
            setSupportActionBar(toolbar);
            if (getSupportActionBar() != null) {
                getSupportActionBar().setDisplayShowTitleEnabled(false);
            }
        }

        bar = findViewById(R.id.setup_progress);
        status = findViewById(R.id.setup_status);
        download = findViewById(R.id.setup_download);
        TextView sizeText = findViewById(R.id.setup_size);

        final String pack = NeuralPackage.phononPack("ar");
        if (NeuralPackage.isInstalled(this, pack)) {
            markDone(this);
            finish();
            return;
        }

        long bytes = NeuralPackage.downloadSize(this, pack);
        if (bytes <= 0) {
            bytes = NeuralPackage.totalSize(this, pack);
        }
        if (sizeText != null && bytes > 0) {
            sizeText.setText(getString(R.string.aura_setup_size, (int) (bytes / (1024 * 1024))));
        }

        if (download != null) {
            download.setOnClickListener(v -> start(pack));
        }
    }

    private void start(final String pack) {
        if (download != null) {
            download.setEnabled(false);
        }
        if (bar != null) {
            bar.setVisibility(View.VISIBLE);
            bar.setProgress(0);
        }
        say(getString(R.string.aura_setup_downloading));

        new Thread(() -> {
            int failure = NeuralPackage.fetch(getApplicationContext(), pack, cancelled,
                    new VoiceManagerHelper.ProgressCallback() {
                        @Override
                        public void onProgress(int percent) {
                            runOnUiThread(() -> {
                                if (bar != null) {
                                    bar.setProgress(percent);
                                }
                                say(getString(R.string.aura_setup_progress, percent));
                            });
                        }

                        @Override
                        public void onInstalling() {
                            runOnUiThread(() -> say(getString(R.string.aura_setup_installing)));
                        }
                    });
            runOnUiThread(() -> {
                if (failure == 0) {
                    markDone(AuraSetupActivity.this);
                    say(getString(R.string.aura_setup_done));
                    if (bar != null) {
                        bar.setProgress(100);
                    }
                    finish();
                } else {
                    say(getString(R.string.aura_setup_failed));
                    if (download != null) {
                        download.setEnabled(true);
                    }
                }
            });
        }, "Aura-Setup").start();
    }

    private void say(String text) {
        if (status == null) {
            return;
        }
        status.setText(text);
        status.announceForAccessibility(text);
    }

    @Override
    protected void onDestroy() {
        cancelled.set(true);
        super.onDestroy();
    }
}

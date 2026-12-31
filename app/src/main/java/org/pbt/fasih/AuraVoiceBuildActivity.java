package org.pbt.fasih;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;

import java.util.List;

/** Builds the new voice and shows how far it has got: analysis, choosing, mixing, saving. */
public class AuraVoiceBuildActivity extends AppCompatActivity {

    static final String EXTRA_NAME = "name";
    static final String EXTRA_DESCRIPTION = "description";
    static final String EXTRA_FEMALE = "female";
    static final String EXTRA_AGE = "age";
    static final String EXTRA_SAMPLE = "sample";

    private final Handler main = new Handler(Looper.getMainLooper());
    private ProgressBar bar;
    private TextView status;
    private volatile boolean destroyed;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_aura_build);

        MaterialToolbar toolbar = findViewById(R.id.build_toolbar);
        if (toolbar != null) {
            setSupportActionBar(toolbar);
            if (getSupportActionBar() != null) {
                getSupportActionBar().setDisplayShowTitleEnabled(false);
            }
        }
        bar = findViewById(R.id.build_progress);
        status = findViewById(R.id.build_status);
        if (bar != null) {
            bar.setMax(100);
        }
        step(2, getString(R.string.aura_build_starting));

        new Thread(this::run, "Aura-Voice-Build").start();
    }

    private void run() {
        final String wantedName = getIntent().getStringExtra(EXTRA_NAME);
        final String description = getIntent().getStringExtra(EXTRA_DESCRIPTION);
        boolean female = getIntent().getBooleanExtra(EXTRA_FEMALE, false);
        final String age = getIntent().getStringExtra(EXTRA_AGE);
        final String sample = getIntent().getStringExtra(EXTRA_SAMPLE);

        if (!AuraVoiceLibrary.ready(this)) {
            step(5, getString(R.string.aura_build_library));
            boolean ok = AuraVoiceLibrary.download(this, (percent, stage) ->
                    step(5 + percent * 35 / 100, getString(R.string.aura_build_library_progress, percent)));
            if (!ok) {
                fail(getString(R.string.aura_build_library_failed));
                return;
            }
        }

        AuraAudio.Features measured = null;
        double crossPitch = 0;
        java.util.Map<String, Double> full = java.util.Collections.emptyMap();

        double[] target;
        if (sample != null) {
            step(45, getString(R.string.aura_build_analysing));
            float[] samples = AuraAudio.decode(this, Uri.parse(sample));
            if (samples == null || samples.length < AuraAudio.RATE / 2) {
                fail(getString(R.string.aura_build_sample_failed));
                return;
            }
            step(60, getString(R.string.aura_build_measuring));
            measured = AuraAudio.measure(samples);
            crossPitch = AuraCrossCheck.pitch(samples);
            if (AuraSmileFeatures.available()) {
                step(66, getString(R.string.aura_build_full_analysis));
                full = AuraSmileFeatures.measure(this, samples);
            }
            target = AuraVoiceSpec.fromMeasurement(measured);
            double fullPitch = AuraSmileFeatures.pitch(full);
            if (fullPitch > 0 && target != null) {
                crossPitch = fullPitch;
            }
            if (target == null) {
                target = AuraVoiceSpec.fromDescription(description, female);
            } else {
                female = target[AuraVoiceSpec.F0] > 165;
            }
        } else {
            target = AuraVoiceSpec.fromDescription(description, female);
        }

        // The service, when it is set up and reachable, refines the numbers; otherwise the local ones stand.
        try {
            step(70, getString(R.string.aura_build_planning));
            AuraPlanner.Plan plan = AuraPlanner.plan(this, description, measured);
            if (plan != null) {
                if (plan.f0 >= 80 && plan.f0 <= 300) {
                    target[AuraVoiceSpec.F0] = plan.f0;
                    female = plan.f0 > 165;
                }
                step(76, getString(R.string.aura_build_planned));
            } else if (sample == null) {
                step(76, getString(R.string.aura_build_local));
            }
        } catch (Throwable ignored) {
        }

        List<AuraVoiceLibrary.Ref> refs = AuraVoiceLibrary.readIndex(new java.io.File(AuraVoiceLibrary.dir(this), "voices.json"));
        if (refs.isEmpty()) {
            fail(getString(R.string.aura_build_library_failed));
            return;
        }
        double difference = AuraCrossCheck.difference(target[AuraVoiceSpec.F0], crossPitch);
        if (crossPitch > 0 && difference > 0.05) {
            step(80, getString(R.string.aura_build_cross_check,
                    Math.round(target[AuraVoiceSpec.F0]), Math.round(crossPitch)));
        }
        step(82, getString(R.string.aura_build_mixing));
        float[] frames = AuraVoiceBuilder.build(this, target[AuraVoiceSpec.F0], target[AuraVoiceSpec.CENTROID],
                target[AuraVoiceSpec.FLUX], female);
        if (frames == null || frames.length != 512 * 125) {
            fail(getString(R.string.aura_build_failed));
            return;
        }
        step(92, getString(R.string.aura_build_saving));
        String voiceName = AuraVoiceLibrary.clean(android.text.TextUtils.isEmpty(wantedName)
                ? nameFrom(description) : wantedName);
        String key = AuraVoiceLibrary.save(this, voiceName, female, frames);
        if (key == null) {
            fail(getString(R.string.aura_build_failed));
            return;
        }
        step(100, getString(R.string.aura_build_done, voiceName));
        final String madeKey = key;
        final String madeName = voiceName;
        final boolean madeFemale = female;
        final String madeDescription = description;
        main.postDelayed(() -> {
            if (destroyed) {
                return;
            }
            Toast.makeText(this, getString(R.string.aura_build_done, madeName), Toast.LENGTH_LONG).show();
            offerPublish(madeKey, madeName, madeFemale, madeDescription);
        }, 900);
    }

    /** A starting pitch for a description, in Hz. */
    private static double f0For(boolean female, String age) {
        boolean young = age != null && age.contains("شاب");
        boolean old = age != null && age.contains("مسن");
        if (female) {
            return old ? 170 : young ? 210 : 192;
        }
        return old ? 100 : young ? 132 : 118;
    }

    /** Offers to send the new voice for review, and says what happened. */
    private void offerPublish(String key, String voiceName, boolean female, String description) {
        if (!AuraPublish.available()) {
            finish();
            return;
        }
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(R.string.aura_publish_title)
                .setMessage(getString(R.string.aura_publish_question, voiceName))
                .setPositiveButton(R.string.aura_publish_button, (d, w) -> {
                    boolean sent = AuraPublish.send(this, key, voiceName, female, description);
                    Toast.makeText(this, sent ? R.string.aura_publish_sent : R.string.aura_publish_failed,
                            Toast.LENGTH_LONG).show();
                    finish();
                })
                .setNegativeButton(R.string.aura_publish_later, (d, w) -> finish())
                .setCancelable(false)
                .show();
    }

    private String nameFrom(String description) {
        if (description == null) {
            return "";
        }
        String s = description.trim();
        if (s.length() > 40) {
            s = s.substring(0, 40);
        }
        return s;
    }

    private void step(int percent, String text) {
        main.post(() -> {
            if (destroyed) {
                return;
            }
            if (bar != null) {
                bar.setProgress(Math.max(0, Math.min(100, percent)));
            }
            if (status != null) {
                status.setText(text);
                status.announceForAccessibility(text);
            }
        });
    }

    private void fail(String text) {
        main.post(() -> {
            if (destroyed) {
                return;
            }
            if (status != null) {
                status.setText(text);
                status.announceForAccessibility(text);
            }
            Toast.makeText(this, text, Toast.LENGTH_LONG).show();
        });
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        super.onDestroy();
    }
}

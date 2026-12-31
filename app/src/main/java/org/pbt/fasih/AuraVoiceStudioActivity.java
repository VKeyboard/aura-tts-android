package org.pbt.fasih;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.widget.EditText;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;

/** "Create a voice": from a description the person writes, or from a short recording they choose. */
public class AuraVoiceStudioActivity extends AppCompatActivity {

    private static final int PICK_AUDIO = 4711;

    private EditText name;
    private EditText description;
    private MaterialButtonToggleGroup gender;
    private MaterialButtonToggleGroup age;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_aura_studio);

        MaterialToolbar toolbar = findViewById(R.id.studio_toolbar);
        if (toolbar != null) {
            setSupportActionBar(toolbar);
            if (getSupportActionBar() != null) {
                getSupportActionBar().setDisplayHomeAsUpEnabled(true);
                getSupportActionBar().setDisplayShowTitleEnabled(false);
            }
            toolbar.setNavigationOnClickListener(v -> finish());
        }

        name = findViewById(R.id.studio_name);
        description = findViewById(R.id.studio_description);
        gender = findViewById(R.id.studio_gender);
        age = findViewById(R.id.studio_age);

        MaterialButton fromText = findViewById(R.id.studio_from_text);
        if (fromText != null) {
            fromText.setOnClickListener(v -> build(null));
        }

        MaterialButton fromSample = findViewById(R.id.studio_from_sample);
        if (fromSample != null) {
            fromSample.setOnClickListener(v -> {
                try {
                    Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    intent.addCategory(Intent.CATEGORY_OPENABLE);
                    intent.setType("audio/*");
                    startActivityForResult(intent, PICK_AUDIO);
                } catch (Throwable ignored) {
                }
            });
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == PICK_AUDIO && resultCode == RESULT_OK && data != null && data.getData() != null) {
            build(data.getData());
        }
    }

    private void build(Uri sample) {
        Intent intent = new Intent(this, AuraVoiceBuildActivity.class);
        String wanted = name == null ? "" : name.getText().toString();
        intent.putExtra(AuraVoiceBuildActivity.EXTRA_NAME, wanted);
        intent.putExtra(AuraVoiceBuildActivity.EXTRA_DESCRIPTION,
                description == null ? "" : description.getText().toString());
        boolean female = gender != null && gender.getCheckedButtonId() == R.id.studio_gender_female;
        intent.putExtra(AuraVoiceBuildActivity.EXTRA_FEMALE, female);
        int ageId = age == null ? -1 : age.getCheckedButtonId();
        String ageWord = ageId == R.id.studio_age_young ? "شاب" : ageId == R.id.studio_age_old ? "مسن" : "متوسط";
        intent.putExtra(AuraVoiceBuildActivity.EXTRA_AGE, ageWord);
        if (sample != null) {
            intent.putExtra(AuraVoiceBuildActivity.EXTRA_SAMPLE, sample.toString());
        }
        if (TextUtils.isEmpty(wanted) && sample != null) {
            intent.putExtra(AuraVoiceBuildActivity.EXTRA_NAME, "");
        }
        startActivity(intent);
    }
}

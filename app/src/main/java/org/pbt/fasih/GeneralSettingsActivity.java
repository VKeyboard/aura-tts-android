package org.pbt.fasih;

import android.os.Bundle;
import android.view.View;
import com.google.android.material.appbar.MaterialToolbar;
import androidx.appcompat.app.AppCompatActivity;

public class GeneralSettingsActivity extends AppCompatActivity {
    @Override
    public void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        setContentView(R.layout.activity_general_settings);
        MaterialToolbar materialToolbar = (MaterialToolbar) findViewById(R.id.settings_toolbar);
        if (materialToolbar != null) {
            setSupportActionBar(materialToolbar);
            materialToolbar.setNavigationOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    GeneralSettingsActivity.this.finish();
                }
            });
        }
        GeneralSettingsHelper.setup(this);
        open(R.id.card_import_data, DataImportActivity.class);
        open(R.id.card_dictionary, DictionaryActivity.class);
        open(R.id.card_diacritize, DiacritizeActivity.class);
        open(R.id.card_convert_audio, ConvertAudioActivity.class);
    }

    private void open(int id, final Class<?> activity) {
        View row = findViewById(id);
        if (row != null) {
            row.setOnClickListener(v -> startActivity(new android.content.Intent(this, activity)));
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        AssetExtractor.whenReady(this, () -> {
            GeneralSettingsHelper.updateToolbar(this);
            SettingsActivityHelper.updateSecondaryVisibility(this);
            GeneralSettingsHelper.updatePerVoiceVisibility(this);
        });
        GeneralSettingsHelper.updateToolbar(this);
    }
}

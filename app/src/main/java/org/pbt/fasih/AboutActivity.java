package org.pbt.fasih;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;

public class AboutActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_about);

        MaterialToolbar toolbar = findViewById(R.id.about_toolbar);
        if (toolbar != null) {
            setSupportActionBar(toolbar);
            if (getSupportActionBar() != null) {
                getSupportActionBar().setDisplayHomeAsUpEnabled(true);
                getSupportActionBar().setDisplayShowTitleEnabled(false);
            }
            toolbar.setNavigationOnClickListener(v -> finish());
        }

        TextView version = findViewById(R.id.tv_version);
        if (version != null) {
            version.setText(getString(R.string.aura_about_version, BuildConfig.VERSION_NAME));
        }

        MaterialButton contact = findViewById(R.id.btn_contact);
        if (contact != null) {
            contact.setOnClickListener(v -> showContact());
        }

    }

    private void showContact() {
        try {
            new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.aura_menu_contact)
                    .setMessage(getString(R.string.aura_contact_body,
                            ErrorReportHelper.SUPPORT_EMAIL, ErrorReportHelper.SUPPORT_TELEGRAM))
                    .setPositiveButton(R.string.aura_contact_email, (d, w) -> {
                        try {
                            startActivity(new Intent(Intent.ACTION_SENDTO,
                                    Uri.parse("mailto:" + ErrorReportHelper.SUPPORT_EMAIL)));
                        } catch (Throwable ignored) {
                        }
                    })
                    .setNegativeButton(R.string.aura_contact_telegram, (d, w) -> openWeb(ErrorReportHelper.SUPPORT_TELEGRAM))
                    .setNeutralButton(android.R.string.cancel, null)
                    .show();
        } catch (Throwable ignored) {
        }
    }

    private void openWeb(String url) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (Throwable ignored) {
        }
    }
}

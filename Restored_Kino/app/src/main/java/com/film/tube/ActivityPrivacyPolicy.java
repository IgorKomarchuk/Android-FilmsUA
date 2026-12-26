package com.film.tube;

import android.os.Bundle;
import android.view.View;
import android.widget.Toast;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import com.google.android.ump.ConsentInformation;
import com.google.android.ump.UserMessagingPlatform;

public class ActivityPrivacyPolicy extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_privacy_policy);

        FilmUi.applyInsets(this, findViewById(android.R.id.content));
        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setTitle(R.string.film_privacy);
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        }

        findViewById(R.id.ads_diagnostics).setOnClickListener(v -> AdDiagnostics.show(this));
        View choices = findViewById(R.id.privacy_choices);
        choices.setOnClickListener(button -> {
            button.setEnabled(false);
            UserMessagingPlatform.showPrivacyOptionsForm(this, error -> {
                if (isFinishing() || isDestroyed()) return;
                button.setEnabled(true);
                ConsentInformation consent = UserMessagingPlatform.getConsentInformation(this);
                Yodo1Ads.initialize(this, consent.canRequestAds());
                refreshPrivacyOptions();
                if (error != null) Toast.makeText(this, R.string.film_privacy_retry, Toast.LENGTH_LONG).show();
            });
        });

        String html = getIntent().getStringExtra("html_content");
        WebView webView = findViewById(R.id.web_view);
        webView.setWebViewClient(new WebViewClient());
        if ((html == null || html.trim().isEmpty()) && !FirebaseStartup.preview(this)) {
            // A signed public ad policy deliberately excludes the private settings document.
            FirestoreReads.get(this).document("config", FirebaseStartup.firestore(this)
                    .collection("settings").document("config"), 6 * ReadPolicy.HOUR)
                    .addOnSuccessListener(this, doc -> {
                        Object value = doc.get("privacy_policy");
                        if (value instanceof String && !((String) value).trim().isEmpty())
                            webView.loadDataWithBaseURL(null, (String) value, "text/html", "utf-8", null);
                    });
        }
        webView.loadDataWithBaseURL(null, html != null && !html.trim().isEmpty() ? html :
                "<html><body style='background:#0C0D12;color:#fafafc;padding:20px;font-family:sans-serif'>"
                        + getString(R.string.film_privacy_missing) + "</body></html>", "text/html", "utf-8", null);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshPrivacyOptions();
    }

    private void refreshPrivacyOptions() {
        ConsentInformation consent = UserMessagingPlatform.getConsentInformation(this);
        findViewById(R.id.privacy_choices).setVisibility(consent.getPrivacyOptionsRequirementStatus()
                == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED ? View.VISIBLE : View.GONE);
    }

    @Override
    public boolean onSupportNavigateUp() {
        onBackPressed();
        return true;
    }
}

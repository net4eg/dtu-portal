package com.ziad.dtuportal;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

public class MainActivity extends Activity {

    public static final String EXTRA_SITE = "com.ziad.dtuportal.SITE";

    private static final String KEY_SITE1 = "site1";
    private static final String KEY_SITE2 = "site2";

    private TextView langEn;
    private TextView langAr;

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleManager.wrap(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        langEn = (TextView) findViewById(R.id.lang_en);
        langAr = (TextView) findViewById(R.id.lang_ar);

        findViewById(R.id.card_site1).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openSite(getString(R.string.site1_title), getString(R.string.site1_url), KEY_SITE1);
            }
        });
        findViewById(R.id.card_site2).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openSite(getString(R.string.site2_title), getString(R.string.site2_url), KEY_SITE2);
            }
        });
        findViewById(R.id.chip_dashboard).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openSite(getString(R.string.ql_dashboard), getString(R.string.url_dashboard), KEY_SITE1);
            }
        });
        findViewById(R.id.chip_registered).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openSite(getString(R.string.ql_registered), getString(R.string.url_registered), KEY_SITE1);
            }
        });
        findViewById(R.id.chip_courses).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openSite(getString(R.string.ql_courses), getString(R.string.url_courses), KEY_SITE1);
            }
        });
        findViewById(R.id.card_about).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, AboutActivity.class));
            }
        });

        langEn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                switchLanguage(LocaleManager.EN);
            }
        });
        langAr.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                switchLanguage(LocaleManager.AR);
            }
        });
        ((TextView) findViewById(R.id.footer)).setText(
                getString(R.string.footer_note, versionName()));

        findViewById(R.id.card_settings).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, SettingsActivity.class));
            }
        });

        paintLanguageSwitch();

        if (savedInstanceState == null) {
            String site = getIntent().getStringExtra(EXTRA_SITE);
            if ("1".equals(site)) {
                openSite(getString(R.string.site1_title), getString(R.string.site1_url), KEY_SITE1);
            } else if ("2".equals(site)) {
                openSite(getString(R.string.site2_title), getString(R.string.site2_url), KEY_SITE2);
            }
        }

        // Best effort only: a failed check changes nothing about how the app works.
        UpdateChecker.checkOnLaunch(this);
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (AppLock.needsUnlock(this)) {
            startActivity(new Intent(this, LockActivity.class));
            finish();
        }
    }

    private String versionName() {
        try {
            android.content.pm.PackageInfo info =
                    getPackageManager().getPackageInfo(getPackageName(), 0);
            return info.versionName == null ? "" : info.versionName;
        } catch (Exception e) {
            return "";
        }
    }

    private void openSite(String title, String url, String key) {
        Intent intent = new Intent(this, WebActivity.class);
        intent.putExtra(WebActivity.EXTRA_TITLE, title);
        intent.putExtra(WebActivity.EXTRA_URL, url);
        intent.putExtra(WebActivity.EXTRA_KEY, key);
        startActivity(intent);
    }

    private void switchLanguage(String language) {
        if (language.equals(LocaleManager.getLanguage(this))) {
            return;
        }
        LocaleManager.setLanguage(this, language);
        recreate();
    }

    private void switchAppearance(String appearance) {
        if (appearance.equals(LocaleManager.getAppearance(this))) {
            return;
        }
        LocaleManager.setAppearance(this, appearance);
        recreate();
    }

    private void paintLanguageSwitch() {
        boolean arabic = LocaleManager.AR.equals(LocaleManager.getLanguage(this));
        TextView selected = arabic ? langAr : langEn;
        TextView other = arabic ? langEn : langAr;
        selected.setBackgroundResource(R.drawable.bg_pill_active);
        selected.setTextColor(getResources().getColor(R.color.on_brand, getTheme()));
        other.setBackgroundResource(android.R.color.transparent);
        other.setTextColor(getResources().getColor(R.color.text_secondary, getTheme()));
    }
}

package com.ziad.dtuportal;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.os.Bundle;
import android.view.View;
import android.widget.CompoundButton;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

public class SettingsActivity extends Activity {

    private TextView langEn;
    private TextView langAr;
    private TextView appSystem;
    private TextView appLight;
    private TextView appDark;
    private TextView appLockDesc;
    private TextView updateStatus;
    private View updateNow;
    private String pendingVersion = "";
    private String pendingUrl = "";
    private Switch appLockSwitch;
    private boolean bindingLockSwitch;

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleManager.wrap(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);

        langEn = (TextView) findViewById(R.id.lang_en);
        langAr = (TextView) findViewById(R.id.lang_ar);
        appSystem = (TextView) findViewById(R.id.app_system);
        appLight = (TextView) findViewById(R.id.app_light);
        appDark = (TextView) findViewById(R.id.app_dark);
        appLockDesc = (TextView) findViewById(R.id.app_lock_desc);
        appLockSwitch = (Switch) findViewById(R.id.app_lock_switch);
        updateStatus = (TextView) findViewById(R.id.update_status);
        updateNow = findViewById(R.id.btn_update_now);
        updateNow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                UpdateChecker.downloadAndInstall(SettingsActivity.this, pendingVersion, pendingUrl);
            }
        });

        findViewById(R.id.btn_back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        TextView versionView = (TextView) findViewById(R.id.current_version);
        versionView.setText(getString(R.string.current_version, versionName()));

        findViewById(R.id.btn_check_updates).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                updateStatus.setText(R.string.update_status_checking);
                updateNow.setVisibility(View.GONE);
                UpdateChecker.checkNow(SettingsActivity.this, new UpdateChecker.Listener() {
                    @Override
                    public void onResult(int status, String latestVersion, String downloadUrl) {
                        showUpdateStatus(status, latestVersion, downloadUrl);
                    }
                });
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
        appSystem.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                switchAppearance(LocaleManager.SYSTEM);
            }
        });
        appLight.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                switchAppearance(LocaleManager.LIGHT);
            }
        });
        appDark.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                switchAppearance(LocaleManager.DARK);
            }
        });

        appLockDesc.setText(AppLock.describeMethods(this));
        bindingLockSwitch = true;
        appLockSwitch.setChecked(AppLock.isEnabled(this));
        bindingLockSwitch = false;
        appLockSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (bindingLockSwitch) {
                    return;
                }
                if (isChecked) {
                    if (!AppLock.isDeviceSecure(SettingsActivity.this)) {
                        bindingLockSwitch = true;
                        appLockSwitch.setChecked(false);
                        bindingLockSwitch = false;
                        Toast.makeText(SettingsActivity.this, R.string.app_lock_needs_pin,
                                Toast.LENGTH_LONG).show();
                        return;
                    }
                    AppLock.setEnabled(SettingsActivity.this, true);
                } else {
                    AppLock.setEnabled(SettingsActivity.this, false);
                }
                appLockDesc.setText(AppLock.describeMethods(SettingsActivity.this));
            }
        });

        paintLanguageSwitch();
        paintAppearanceSwitch();
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (AppLock.needsUnlock(this)) {
            startActivity(new Intent(this, LockActivity.class));
            finish();
        }
    }

    private void showUpdateStatus(int status, String latestVersion, String downloadUrl) {
        if (updateStatus == null) {
            return;
        }
        switch (status) {
            case UpdateChecker.STATUS_AVAILABLE:
                updateStatus.setText(getString(R.string.update_status_available, latestVersion));
                pendingVersion = latestVersion;
                pendingUrl = downloadUrl;
                updateNow.setVisibility(downloadUrl.length() > 0 ? View.VISIBLE : View.GONE);
                break;
            case UpdateChecker.STATUS_UP_TO_DATE:
                updateStatus.setText(R.string.update_status_uptodate);
                break;
            case UpdateChecker.STATUS_DISABLED:
                updateStatus.setText(R.string.update_status_disabled);
                break;
            default:
                updateStatus.setText(R.string.update_status_failed);
                break;
        }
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

    private void paintAppearanceSwitch() {
        String current = LocaleManager.getAppearance(this);
        paintSegment(appSystem, LocaleManager.SYSTEM.equals(current));
        paintSegment(appLight, LocaleManager.LIGHT.equals(current));
        paintSegment(appDark, LocaleManager.DARK.equals(current));
    }

    private void paintSegment(TextView view, boolean selected) {
        if (selected) {
            view.setBackgroundResource(R.drawable.bg_pill_active);
            view.setTextColor(getResources().getColor(R.color.on_brand, getTheme()));
        } else {
            view.setBackgroundResource(android.R.color.transparent);
            view.setTextColor(getResources().getColor(R.color.text_secondary, getTheme()));
        }
    }

    private String versionName() {
        try {
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            return info.versionName == null ? "" : info.versionName;
        } catch (Exception e) {
            return "";
        }
    }
}

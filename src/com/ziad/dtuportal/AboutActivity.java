package com.ziad.dtuportal;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

public class AboutActivity extends Activity {

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleManager.wrap(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_about);
        Glass.apply(this);
        Motion.apply(this);

        TextView versionView = (TextView) findViewById(R.id.version);
        versionView.setText(UpdateChecker.displayVersion(this));

        TextView footer = (TextView) findViewById(R.id.about_footer);
        String installedVersion = versionName();
        if (installedVersion.isEmpty()) {
            footer.setVisibility(View.GONE);
        } else {
            footer.setText(getString(R.string.footer_note, installedVersion));
        }

        findViewById(R.id.btn_back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        View.OnClickListener mail = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent intent = new Intent(Intent.ACTION_SENDTO,
                        android.net.Uri.parse("mailto:" + getString(R.string.dev_email)));
                intent.putExtra(Intent.EXTRA_SUBJECT, getString(R.string.app_name));
                try {
                    startActivity(intent);
                } catch (ActivityNotFoundException ignored) {
                    // No mail app installed; the address is still on screen.
                }
            }
        };
        findViewById(R.id.notice_link).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                FirstRunNotice.show(AboutActivity.this, false);
            }
        });
        findViewById(R.id.dev_email).setOnClickListener(mail);
        findViewById(R.id.about_website).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // The page opens in the phone's own browser, never inside the app.
                Intent intent = new Intent(Intent.ACTION_VIEW,
                        android.net.Uri.parse(getString(R.string.website_url)));
                try {
                    startActivity(intent);
                } catch (ActivityNotFoundException ignored) {
                    Toast.makeText(AboutActivity.this, R.string.link_blocked,
                            Toast.LENGTH_LONG).show();
                }
            }
        });
        findViewById(R.id.btn_contact).setOnClickListener(mail);
    }

    private String versionName() {
        try {
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            return info.versionName == null ? "" : info.versionName;
        } catch (Exception e) {
            return "";
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (Lock.require(this)) {
            return;
        }
        UpdateGate.enforce(this);
    }
}

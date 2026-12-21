package com.ziad.dtuportal;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

public class SplashActivity extends Activity {

    private static final long SPLASH_MS = 600L;

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleManager.wrap(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_splash);
        // No package from an earlier update attempt stays on the phone.
        UpdateChecker.settleDownloads(this);
        // The announcement channel exists and this install is on the all-users topic.
        PushService.start(this);

        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override
            public void run() {
                if (UpdateChecker.forcedUpdateRequired(SplashActivity.this)) {
                    ForceUpdateActivity.show(SplashActivity.this);
                    finish();
                    return;
                }
                boolean locked = AppLock.needsUnlock(SplashActivity.this);
                Intent next = new Intent(SplashActivity.this,
                        locked ? LockActivity.class : MainActivity.class);
                String site = getIntent().getStringExtra(MainActivity.EXTRA_SITE);
                if (site != null) {
                    next.putExtra(MainActivity.EXTRA_SITE, site);
                }
                // A notification tap keeps its destination through the splash and the lock.
                String route = getIntent().getStringExtra(MainActivity.EXTRA_ROUTE);
                if (route != null) {
                    next.putExtra(MainActivity.EXTRA_ROUTE, route);
                }
                startActivity(next);
                overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
                finish();
            }
        }, SPLASH_MS);
    }
}

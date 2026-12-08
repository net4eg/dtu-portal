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

        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override
            public void run() {
                boolean locked = AppLock.needsUnlock(SplashActivity.this);
                Intent next = new Intent(SplashActivity.this,
                        locked ? LockActivity.class : MainActivity.class);
                String site = getIntent().getStringExtra(MainActivity.EXTRA_SITE);
                if (site != null) {
                    next.putExtra(MainActivity.EXTRA_SITE, site);
                }
                startActivity(next);
                overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
                finish();
            }
        }, SPLASH_MS);
    }
}

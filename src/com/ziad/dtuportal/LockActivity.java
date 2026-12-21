package com.ziad.dtuportal;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.hardware.biometrics.BiometricPrompt;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.view.View;
import android.widget.TextView;

/**
 * Blocks the app behind the platform's own biometric prompt, with the device PIN
 * as the only fallback. Every path out of this screen that is not a successful
 * authentication closes the app.
 */
public class LockActivity extends Activity {

    private static final int REQ_DEVICE_CREDENTIAL = 501;

    private CancellationSignal cancellationSignal;
    private TextView message;
    private boolean credentialRequested;

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleManager.wrap(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_lock);

        message = (TextView) findViewById(R.id.lock_message);
        findViewById(R.id.btn_unlock).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                authenticate();
            }
        });

        if (savedInstanceState == null) {
            authenticate();
        }
    }

    private void authenticate() {
        if (Build.VERSION.SDK_INT >= 28 && AppLock.hasEnrolledBiometric(this)) {
            promptBiometric();
        } else {
            deviceCredential();
        }
    }

    private void promptBiometric() {
        cancellationSignal = new CancellationSignal();
        BiometricPrompt prompt = new BiometricPrompt.Builder(this)
                .setTitle(getString(R.string.lock_title))
                .setSubtitle(getString(R.string.lock_subtitle))
                .setNegativeButton(getString(R.string.use_pin), getMainExecutor(),
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                deviceCredential();
                            }
                        })
                .build();

        prompt.authenticate(cancellationSignal, getMainExecutor(),
                new BiometricPrompt.AuthenticationCallback() {
                    @Override
                    public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                        unlocked();
                    }

                    @Override
                    public void onAuthenticationError(int errorCode, CharSequence errString) {
                        // Fail closed: never continue without a verified identity.
                        if (!credentialRequested) {
                            deviceCredential();
                        }
                    }

                    @Override
                    public void onAuthenticationFailed() {
                        message.setText(R.string.auth_failed);
                    }
                });
    }

    private void deviceCredential() {
        if (credentialRequested) {
            return;
        }
        credentialRequested = true;
        KeyguardManager keyguard = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
        Intent intent = keyguard == null ? null
                : keyguard.createConfirmDeviceCredentialIntent(
                        getString(R.string.lock_title), getString(R.string.lock_subtitle));
        if (intent == null) {
            credentialRequested = false;
            message.setText(R.string.app_lock_needs_pin);
            return;
        }
        startActivityForResult(intent, REQ_DEVICE_CREDENTIAL);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_DEVICE_CREDENTIAL) {
            if (resultCode == RESULT_OK) {
                unlocked();
            } else {
                credentialRequested = false;
                message.setText(R.string.auth_failed);
            }
        }
    }

    private void unlocked() {
        AppLock.markUnlocked();
        Intent next = new Intent(this, MainActivity.class);
        String route = getIntent().getStringExtra(MainActivity.EXTRA_ROUTE);
        if (route != null) {
            next.putExtra(MainActivity.EXTRA_ROUTE, route);
        }
        String site = getIntent().getStringExtra(MainActivity.EXTRA_SITE);
        if (site != null) {
            next.putExtra(MainActivity.EXTRA_SITE, site);
        }
        startActivity(next);
        finish();
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (cancellationSignal != null) {
            cancellationSignal.cancel();
            cancellationSignal = null;
        }
    }

    @Override
    public void onBackPressed() {
        // Leaving the lock screen without authenticating closes the app.
        finishAffinity();
    }
}

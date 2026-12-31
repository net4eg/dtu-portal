package com.ziad.dtuportal;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;

/**
 * Sends a suggestion or a problem report to the developer's Google Form, which appends a row to a
 * Google Sheet. There is no server of ours in the middle: the form's public response endpoint is
 * the only thing the app talks to, so there is nothing to keep running and nothing to pay for.
 *
 * <p>Two modes share the same endpoint. The type, the app version, the device model and the
 * Android version are sent as their own form fields when the form has them (the ENTRY_* constants
 * below). Until those questions exist in the form, the same values ride at the top and bottom of
 * the message text, so a report is still readable and sortable in the sheet.
 *
 * <p>Failure is always visible: no network, a timeout or a non-2xx answer keeps the text on
 * screen and offers another try. Success is only shown after the endpoint answered 2xx.
 */
public class SuggestionsActivity extends Activity {

    /** Published form id of "DTU Portal Suggestions". */
    private static final String FORM_ID = "1FAIpQLScbiqzx1sY6qDsKmfeYLQc8Xye8eBCjNiiYE6CIDc-FhO64MQ";
    /** Field ids inside that form: the name field and the message field. */
    private static final String ENTRY_NAME = "entry.676150752";
    private static final String ENTRY_TEXT = "entry.1982901851";
    /**
     * Field ids for the questions the form does not have yet. Leave a value empty and that piece
     * of information is written into the message text instead; fill it in once the question
     * exists and the next build sends it as a proper column.
     */
    private static final String ENTRY_TYPE = "";
    private static final String ENTRY_APP = "";
    private static final String ENTRY_DEVICE = "";
    private static final String ENTRY_ANDROID = "";

    /** Where the WhatsApp button goes: his own number, in the form wa.me wants. */
    private static final String WHATSAPP_URL = "https://wa.me/201026615825";

    private static final String ENDPOINT =
            "https://docs.google.com/forms/d/e/" + FORM_ID + "/formResponse";

    private static final int TIMEOUT_MS = 12000;
    private static final int DRAIN_LIMIT = 8192;

    /** A push can ask for the problem tab: "problem" in this extra. */
    public static final String EXTRA_MODE = "com.ziad.dtuportal.SUGGEST_MODE";
    public static final String MODE_PROBLEM_KEY = "problem";

    private static final int MODE_SUGGESTION = 0;
    private static final int MODE_PROBLEM = 1;

    /** The line that hands over the last crash with one tap, shown only when there is one. */
    private TextView crashLine;
    private EditText inputName;
    private EditText inputText;
    private Button sendButton;
    private Button modeSuggestion;
    private Button modeProblem;
    private TextView introView;
    private TextView textLabel;
    private TextView errorView;
    private TextView footerLine;
    private View contactBlock;
    private TextView successTitle;
    private TextView successBody;
    private Button againButton;
    private View formContainer;
    private View successContainer;

    private int mode = MODE_SUGGESTION;
    private boolean sending;

    @Override
    protected void onResume() {
        super.onResume();
        if (Lock.require(this)) {
            return;
        }
        UpdateGate.enforce(this);
    }

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleManager.wrap(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_suggestions);
        Glass.apply(this);
        Motion.apply(this);

        inputName = (EditText) findViewById(R.id.input_name);
        inputText = (EditText) findViewById(R.id.input_text);
        sendButton = (Button) findViewById(R.id.btn_send);
        modeSuggestion = (Button) findViewById(R.id.btn_mode_suggestion);
        modeProblem = (Button) findViewById(R.id.btn_mode_problem);
        introView = (TextView) findViewById(R.id.suggest_intro);
        textLabel = (TextView) findViewById(R.id.suggest_text_label);
        errorView = (TextView) findViewById(R.id.send_error);
        footerLine = (TextView) findViewById(R.id.text_footer);
        contactBlock = findViewById(R.id.contact_block);
        successTitle = (TextView) findViewById(R.id.success_title);
        successBody = (TextView) findViewById(R.id.success_body);
        againButton = (Button) findViewById(R.id.btn_again);
        crashLine = (TextView) findViewById(R.id.crash_line);
        formContainer = findViewById(R.id.form_container);
        successContainer = findViewById(R.id.success_container);

        findViewById(R.id.btn_back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        if (MODE_PROBLEM_KEY.equals(getIntent().getStringExtra(EXTRA_MODE))) {
            selectMode(MODE_PROBLEM);
        }

        modeSuggestion.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                selectMode(MODE_SUGGESTION);
            }
        });
        modeProblem.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                selectMode(MODE_PROBLEM);
            }
        });

        findViewById(R.id.btn_whatsapp).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openWhatsApp();
            }
        });

        sendButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                submit();
            }
        });

        inputText.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (errorView.getVisibility() == View.VISIBLE
                        && s.toString().trim().length() > 0) {
                    errorView.setVisibility(View.GONE);
                }
            }
        });

        findViewById(R.id.btn_again).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                inputName.setText("");
                inputText.setText("");
                errorView.setVisibility(View.GONE);
                successContainer.setVisibility(View.GONE);
                formContainer.setVisibility(View.VISIBLE);
                inputText.requestFocus();
            }
        });

        if (BuildConfig.TEST_BUILD && crashLine != null && CrashLog.hasLast(this)) {
            // He cannot reach the app's private folder without a computer: one tap here puts the
            // last crash into the message he is about to send.
            crashLine.setVisibility(View.VISIBLE);
            crashLine.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    selectMode(MODE_PROBLEM);
                    String trace = CrashLog.lastText(SuggestionsActivity.this);
                    if (trace.length() > 1200) {
                        trace = trace.substring(0, 1200) + "…";
                    }
                    String current = inputText.getText().toString().trim();
                    inputText.setText((current.length() == 0 ? "" : current + "\n\n") + trace);
                    inputText.setSelection(inputText.getText().length());
                    crashLine.setVisibility(View.GONE);
                    inputText.requestFocus();
                }
            });
        }

        paintMode();
    }

    /**
     * Switching modes always lands on a clean form for the new mode: the other mode's success
     * screen, its error and its draft belong to that mode and are dropped here.
     */
    private void selectMode(int next) {
        if (mode == next || sending) {
            return;
        }
        mode = next;
        inputText.setText("");
        errorView.setVisibility(View.GONE);
        successContainer.setVisibility(View.GONE);
        formContainer.setVisibility(View.VISIBLE);
        paintMode();
        inputText.requestFocus();
    }

    /** One place that says what the screen is asking for, so the two modes never drift apart. */
    private void paintMode() {
        boolean problem = mode == MODE_PROBLEM;
        modeSuggestion.setBackgroundResource(problem ? R.drawable.bg_pill : R.drawable.bg_pill_active);
        modeSuggestion.setTextColor(color(problem ? R.color.text_primary : R.color.on_brand));
        modeProblem.setBackgroundResource(problem ? R.drawable.bg_pill_active : R.drawable.bg_pill);
        modeProblem.setTextColor(color(problem ? R.color.on_brand : R.color.text_primary));
        introView.setText(problem ? R.string.suggest_intro_problem : R.string.suggest_intro);
        textLabel.setText(problem ? R.string.suggest_text_label_problem : R.string.suggest_text_label);
        inputText.setHint(problem ? R.string.suggest_text_hint_problem : R.string.suggest_text_hint);
        sendButton.setText(problem ? R.string.suggest_send_problem : R.string.suggest_send);
        successTitle.setText(problem
                ? R.string.suggest_success_title_problem : R.string.suggest_success_title);
        successBody.setText(problem
                ? R.string.suggest_success_body_problem : R.string.suggest_success_body);
        againButton.setText(problem ? R.string.suggest_again_problem : R.string.suggest_again);
        // The joke line belongs to the suggestion tab; the problem tab offers a faster route.
        footerLine.setVisibility(problem ? View.GONE : View.VISIBLE);
        contactBlock.setVisibility(problem ? View.VISIBLE : View.GONE);
    }

    /**
     * Opens a WhatsApp chat with him. A phone without WhatsApp, or one where nothing can answer
     * the link, gets a plain sentence instead of a dead button or a crash.
     */
    private void openWhatsApp() {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(WHATSAPP_URL));
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, R.string.contact_whatsapp_missing, Toast.LENGTH_LONG).show();
        } catch (Throwable t) {
            Toast.makeText(this, R.string.contact_whatsapp_missing, Toast.LENGTH_LONG).show();
        }
    }

    private int color(int id) {
        return Build.VERSION.SDK_INT >= 23
                ? getResources().getColor(id, getTheme())
                : getResources().getColor(id);
    }

    private void submit() {
        if (sending) {
            return;
        }
        final String name = inputName.getText().toString().trim();
        final String text = inputText.getText().toString().trim();
        if (text.length() == 0) {
            showError(mode == MODE_PROBLEM ? R.string.suggest_empty_problem : R.string.suggest_empty);
            inputText.requestFocus();
            return;
        }
        final int submittedMode = mode;
        postingMode = submittedMode;
        setSending(true);
        new Thread(new Runnable() {
            @Override
            public void run() {
                final boolean ok = post(name, text);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || isDestroyed()) {
                            return;
                        }
                        setSending(false);
                        if (mode != submittedMode) {
                            // The screen moved on to the other mode while this was in flight:
                            // its result must not paint itself over that mode's form.
                            return;
                        }
                        if (ok) {
                            showSuccess();
                        } else {
                            showError(R.string.suggest_failed);
                        }
                    }
                });
            }
        }).start();
    }

    /** The mode the message being posted was written in, so a switch mid-post cannot change it. */
    private int postingMode;

    /** Blocking POST, always called off the UI thread. */
    private boolean post(String name, String text) {
        HttpURLConnection connection = null;
        try {
            String type = getString(postingMode == MODE_PROBLEM
                    ? R.string.suggest_type_problem : R.string.suggest_type_suggestion);
            String app = appLabel();
            String device = deviceLabel();
            String android = androidLabel();

            StringBuilder body = new StringBuilder();
            appendField(body, ENTRY_NAME, name);
            appendField(body, ENTRY_TEXT, messageText(text, type, app, device, android));
            appendField(body, ENTRY_TYPE, type);
            appendField(body, ENTRY_APP, app);
            appendField(body, ENTRY_DEVICE, device);
            appendField(body, ENTRY_ANDROID, android);

            byte[] bytes = body.toString().getBytes("UTF-8");
            connection = (HttpURLConnection) new URL(ENDPOINT).openConnection();
            connection.setConnectTimeout(TIMEOUT_MS);
            connection.setReadTimeout(TIMEOUT_MS);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setFixedLengthStreamingMode(bytes.length);
            connection.setRequestProperty("Content-Type",
                    "application/x-www-form-urlencoded; charset=UTF-8");
            connection.setRequestProperty("User-Agent", "DTU-Portal-Android");
            OutputStream out = connection.getOutputStream();
            out.write(bytes);
            out.flush();
            out.close();
            int code = connection.getResponseCode();
            drain(connection, code);
            return code >= 200 && code < 300;
        } catch (Throwable t) {
            return false;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static void appendField(StringBuilder body, String entry, String value) {
        if (entry == null || entry.length() == 0 || value == null) {
            return;
        }
        if (body.length() > 0) {
            body.append('&');
        }
        try {
            body.append(entry).append('=').append(URLEncoder.encode(value, "UTF-8"));
        } catch (Throwable ignored) {
            // An unencodable value is dropped rather than sent wrong.
        }
    }

    /**
     * The message as the sheet receives it: the type in front while the form has no type column,
     * and the app, device and Android version after it while those columns are missing too.
     */
    private String messageText(String text, String type, String app, String device, String android) {
        StringBuilder message = new StringBuilder();
        if (ENTRY_TYPE.length() == 0) {
            message.append('[').append(type).append("] ");
        }
        message.append(text);
        if (ENTRY_APP.length() == 0 || ENTRY_DEVICE.length() == 0 || ENTRY_ANDROID.length() == 0) {
            message.append("\n\n").append(app).append(" · ").append(device).append(" · ").append(android);
        }
        return message.toString();
    }

    /** "1.5.6 (40)": what the phone is running, straight from the package manager. */
    private String appLabel() {
        try {
            android.content.pm.PackageInfo info = getPackageManager()
                    .getPackageInfo(getPackageName(), 0);
            String name = info.versionName == null ? "" : info.versionName;
            int code = Build.VERSION.SDK_INT >= 28 ? (int) info.getLongVersionCode() : info.versionCode;
            return name + " (" + code + ")";
        } catch (PackageManager.NameNotFoundException e) {
            return "?";
        }
    }

    /** "HONOR X7b" and similar: manufacturer then model, as Android reports them. */
    private static String deviceLabel() {
        String maker = Build.MANUFACTURER == null ? "" : Build.MANUFACTURER.trim();
        String model = Build.MODEL == null ? "" : Build.MODEL.trim();
        if (maker.length() > 0) {
            maker = Character.toUpperCase(maker.charAt(0)) + maker.substring(1);
        }
        if (model.toLowerCase(java.util.Locale.US).startsWith(maker.toLowerCase(java.util.Locale.US))) {
            return model;
        }
        return (maker + " " + model).trim();
    }

    private static String androidLabel() {
        String release = Build.VERSION.RELEASE == null ? "" : Build.VERSION.RELEASE;
        return "Android " + release;
    }

    private void drain(HttpURLConnection connection, int code) {
        InputStream in = null;
        try {
            in = code >= 400 ? connection.getErrorStream() : connection.getInputStream();
            if (in == null) {
                return;
            }
            byte[] buffer = new byte[2048];
            int total = 0;
            int read;
            while (total < DRAIN_LIMIT && (read = in.read(buffer)) > 0) {
                total += read;
            }
        } catch (IOException ignored) {
            // The status code already told us what happened.
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    private void setSending(boolean busy) {
        sending = busy;
        if (sendButton == null) {
            return;
        }
        if (modeSuggestion != null) {
            modeSuggestion.setEnabled(!busy);
        }
        if (modeProblem != null) {
            modeProblem.setEnabled(!busy);
        }
        sendButton.setEnabled(!busy);
        sendButton.setText(busy ? R.string.suggest_sending
                : (mode == MODE_PROBLEM ? R.string.suggest_send_problem : R.string.suggest_send));
        sendButton.setAlpha(busy ? 0.6f : 1f);
    }

    private void showError(int messageRes) {
        errorView.setText(messageRes);
        errorView.setVisibility(View.VISIBLE);
    }

    private void showSuccess() {
        formContainer.setVisibility(View.GONE);
        successContainer.setVisibility(View.VISIBLE);
    }
}

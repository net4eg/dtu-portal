package com.ziad.dtuportal;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;

/**
 * Sends a suggestion to the developer's Google Form, which appends a row to a Google Sheet.
 * There is no server of ours in the middle: the form's public response endpoint is the only
 * thing the app talks to, so there is nothing to keep running and nothing to pay for.
 *
 * Failure is always visible: no network, a timeout or a non-2xx answer keeps the text on
 * screen and offers another try. Success is only shown after the endpoint answered 2xx.
 */
public class SuggestionsActivity extends Activity {

    /** Published form id of "DTU Portal Suggestions". */
    private static final String FORM_ID = "1FAIpQLScbiqzx1sY6qDsKmfeYLQc8Xye8eBCjNiiYE6CIDc-FhO64MQ";
    /** Field ids inside that form: the name field and the suggestion field. */
    private static final String ENTRY_NAME = "entry.676150752";
    private static final String ENTRY_TEXT = "entry.1982901851";
    private static final String ENDPOINT =
            "https://docs.google.com/forms/d/e/" + FORM_ID + "/formResponse";

    private static final int TIMEOUT_MS = 12000;
    private static final int DRAIN_LIMIT = 8192;

    private EditText inputName;
    private EditText inputText;
    private Button sendButton;
    private TextView errorView;
    private View formContainer;
    private View successContainer;

    private boolean sending;

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleManager.wrap(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_suggestions);
        Glass.apply(this);

        inputName = (EditText) findViewById(R.id.input_name);
        inputText = (EditText) findViewById(R.id.input_text);
        sendButton = (Button) findViewById(R.id.btn_send);
        errorView = (TextView) findViewById(R.id.send_error);
        formContainer = findViewById(R.id.form_container);
        successContainer = findViewById(R.id.success_container);

        findViewById(R.id.btn_back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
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
    }

    private void submit() {
        if (sending) {
            return;
        }
        final String name = inputName.getText().toString().trim();
        final String text = inputText.getText().toString().trim();
        if (text.length() == 0) {
            showError(R.string.suggest_empty);
            inputText.requestFocus();
            return;
        }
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

    /** Blocking POST, always called off the UI thread. */
    private boolean post(String name, String text) {
        HttpURLConnection connection = null;
        try {
            String body = ENTRY_NAME + "=" + URLEncoder.encode(name, "UTF-8")
                    + "&" + ENTRY_TEXT + "=" + URLEncoder.encode(text, "UTF-8");
            byte[] bytes = body.getBytes("UTF-8");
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

    private void setSending(boolean value) {
        sending = value;
        sendButton.setEnabled(!value);
        sendButton.setText(value ? R.string.suggest_sending : R.string.suggest_send);
        inputName.setEnabled(!value);
        inputText.setEnabled(!value);
    }

    private void showError(int messageRes) {
        errorView.setText(messageRes);
        errorView.setVisibility(View.VISIBLE);
    }

    private void showSuccess() {
        inputName.setText("");
        inputText.setText("");
        errorView.setVisibility(View.GONE);
        formContainer.setVisibility(View.GONE);
        successContainer.setVisibility(View.VISIBLE);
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

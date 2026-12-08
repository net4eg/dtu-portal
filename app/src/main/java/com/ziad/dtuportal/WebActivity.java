package com.ziad.dtuportal;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.webkit.ClientCertRequest;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.SslErrorHandler;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Shows one site in its own hardened WebView. JavaScript and cookies are on because
 * the portal needs them for its login session; nothing about the login is read,
 * logged or stored by the app, and certificate errors always stop the connection.
 */
public class WebActivity extends Activity {

    public static final String EXTRA_URL = "extra_url";
    public static final String EXTRA_TITLE = "extra_title";
    public static final String EXTRA_KEY = "extra_key";

    private static final String PREFS = "dtu_portal_prefs";
    /**
     * The one host allowed to ask for a certificate exception, and only after the user
     * says yes in a dialog. The university portal is never eligible: it fails closed.
     */
    private static final String UNVERIFIED_HOST = "193.227.50.84";
    private static final int[] ZOOM_LEVELS = {100, 115, 130, 145};
    private static final String FIT_SCRIPT =
            "(function(){var id='dtu-fit';var s=document.getElementById(id);"
                    + "if(!s){s=document.createElement('style');s.id=id;"
                    + "(document.head||document.documentElement).appendChild(s);}"
                    + "s.textContent="
                    + "'html,body{min-width:0!important;max-width:100%!important;overflow-x:hidden!important}'+"
                    + "'.container,.container-fluid{width:auto!important;max-width:100%!important;"
                    + "padding-left:12px!important;padding-right:12px!important}'+"
                    + "'.row{margin-left:0!important;margin-right:0!important}'+"
                    + "'img,table,iframe,video,pre{max-width:100%!important;height:auto!important}'+"
                    + "'.form-check,.form-group,label{max-width:100%!important;white-space:normal!important}'+"
                    + "'[class*=\"offset-\"]{margin-left:0!important;margin-right:0!important}'+"
                    + "'.checkbox{display:flex!important;align-items:center!important;"
                    + "padding-left:0!important;margin:0!important}'+"
                    + "'.checkbox input[type=checkbox]{margin:0 0 0 8px!important;"
                    + "float:none!important;position:static!important}';"
                    + "})();";

    private static final String DESKTOP_USER_AGENT =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) "
                    + "Chrome/124.0.0.0 Safari/537.36";

    private WebView webView;
    private ProgressBar progress;
    private View errorView;
    private TextView errorTitle;
    private TextView errorBody;
    private TextView modeMobile;
    private TextView modeDesktop;

    private View sslBanner;
    private final java.util.Set<String> sessionApproved = new java.util.HashSet<String>();
    private boolean sslPromptOpen;

    private String startUrl;
    private String siteKey = "site1";
    private int zoomIndex;
    private boolean desktopMode;

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleManager.wrap(newBase));
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_web);

        startUrl = getIntent().getStringExtra(EXTRA_URL);
        String title = getIntent().getStringExtra(EXTRA_TITLE);
        String key = getIntent().getStringExtra(EXTRA_KEY);
        if (key != null) {
            siteKey = key;
        }

        SharedPreferences prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        zoomIndex = prefs.getInt("zoom_" + siteKey, 0);
        if (zoomIndex < 0 || zoomIndex >= ZOOM_LEVELS.length) {
            zoomIndex = 0;
        }
        desktopMode = prefs.getBoolean("desktop_" + siteKey, false);

        TextView titleView = (TextView) findViewById(R.id.title);
        titleView.setText(title == null ? "" : title);

        progress = (ProgressBar) findViewById(R.id.progress);
        errorView = findViewById(R.id.error_view);
        errorTitle = (TextView) findViewById(R.id.error_title);
        errorBody = (TextView) findViewById(R.id.error_body);
        modeMobile = (TextView) findViewById(R.id.mode_mobile);
        modeDesktop = (TextView) findViewById(R.id.mode_desktop);
        sslBanner = findViewById(R.id.ssl_banner);

        findViewById(R.id.btn_back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        webView = (WebView) findViewById(R.id.webview);
        configureWebView();

        findViewById(R.id.btn_text).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                zoomIndex = (zoomIndex + 1) % ZOOM_LEVELS.length;
                applyZoom();
                getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                        .putInt("zoom_" + siteKey, zoomIndex).apply();
                Toast.makeText(WebActivity.this,
                        getString(R.string.text_size_toast, ZOOM_LEVELS[zoomIndex]),
                        Toast.LENGTH_SHORT).show();
            }
        });

        modeMobile.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (desktopMode) {
                    setDesktopMode(false);
                }
            }
        });
        modeDesktop.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!desktopMode) {
                    setDesktopMode(true);
                }
            }
        });

        findViewById(R.id.btn_reload).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideError();
                webView.reload();
            }
        });
        findViewById(R.id.btn_retry).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideError();
                webView.loadUrl(startUrl);
            }
        });

        applyZoom();
        applyDesktopMode(false);

        if (savedInstanceState == null) {
            webView.loadUrl(startUrl);
        } else {
            webView.restoreState(savedInstanceState);
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void configureWebView() {
        WebSettings settings = webView.getSettings();
        // JavaScript is required by both sites; everything below narrows what it can do.
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setAllowFileAccessFromFileURLs(false);
        settings.setAllowUniversalAccessFromFileURLs(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setSupportMultipleWindows(false);
        settings.setSaveFormData(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setGeolocationEnabled(false);
        settings.setMediaPlaybackRequiresUserGesture(true);
        settings.setSupportZoom(true);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            settings.setSafeBrowsingEnabled(true);
            // Let his password manager fill the site's login form.
            webView.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_YES);
        }

        // Session cookies: accepted, including third-party ones the login needs, and
        // flushed by the platform so they survive the app being killed. No JS bridge
        // and no native interface are ever added to the WebView.
        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(webView, true);

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return handleExternal(request.getUrl());
            }

            @Override
            @SuppressWarnings("deprecation")
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return handleExternal(Uri.parse(url));
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                progress.setVisibility(View.VISIBLE);
                updateSslBanner(url);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                progress.setVisibility(View.GONE);
                updateSslBanner(url);
                injectMobileFit();
            }

            @Override
            public void onReceivedSslError(WebView view, final SslErrorHandler handler, final SslError error) {
                final String host = hostOf(error.getUrl());
                // Anything that is not the one known bare-IP site fails closed, the portal above all.
                if (!UNVERIFIED_HOST.equals(host)) {
                    handler.cancel();
                    showError(R.string.ssl_title, R.string.ssl_body);
                    return;
                }
                // The user already said yes in this session; the warning bar stays on screen.
                if (sessionApproved.contains(host)) {
                    handler.proceed();
                    return;
                }
                if (sslPromptOpen) {
                    handler.cancel();
                    return;
                }
                sslPromptOpen = true;
                new AlertDialog.Builder(WebActivity.this)
                        .setTitle(R.string.ssl_warn_title)
                        .setMessage(getString(R.string.ssl_warn_body, host,
                                sslReason(error.getPrimaryError())))
                        .setCancelable(false)
                        .setPositiveButton(R.string.ssl_warn_continue,
                                new DialogInterface.OnClickListener() {
                                    @Override
                                    public void onClick(DialogInterface dialog, int which) {
                                        sslPromptOpen = false;
                                        sessionApproved.add(host);
                                        updateSslBanner(webView.getUrl());
                                        handler.proceed();
                                    }
                                })
                        .setNegativeButton(R.string.ssl_warn_back,
                                new DialogInterface.OnClickListener() {
                                    @Override
                                    public void onClick(DialogInterface dialog, int which) {
                                        sslPromptOpen = false;
                                        handler.cancel();
                                        showError(R.string.ssl_title, R.string.ssl_body);
                                    }
                                })
                        .show();
            }

            @Override
            public void onReceivedClientCertRequest(WebView view, ClientCertRequest request) {
                request.cancel();
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame()) {
                    showError(R.string.error_title, R.string.error_body);
                }
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                progress.setProgress(newProgress);
                progress.setVisibility(newProgress >= 100 ? View.GONE : View.VISIBLE);
            }
        });

        // Files are not handled by this app. Say so plainly instead of leaving a blank page.
        webView.setDownloadListener(new DownloadListener() {
            @Override
            public void onDownloadStart(String url, String userAgent, String contentDisposition,
                                        String mimeType, long contentLength) {
                showFileDialog();
            }
        });
    }

    private void showFileDialog() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.file_unsupported)
                .setMessage(R.string.file_unsupported_body)
                .setPositiveButton(android.R.string.ok, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        dialog.dismiss();
                    }
                })
                .show();
    }

    private void applyZoom() {
        if (webView != null) {
            webView.getSettings().setTextZoom(ZOOM_LEVELS[zoomIndex]);
        }
    }

    private void setDesktopMode(boolean desktop) {
        desktopMode = desktop;
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean("desktop_" + siteKey, desktopMode).apply();
        applyDesktopMode(true);
    }

    private void applyDesktopMode(boolean reload) {
        if (webView == null) {
            return;
        }
        WebSettings settings = webView.getSettings();
        settings.setUserAgentString(desktopMode ? DESKTOP_USER_AGENT : null);
        settings.setUseWideViewPort(true);
        // Mobile: lay the page out at the device width so it reflows instead of
        // shrinking a desktop layout. Desktop: fit the wide layout to the screen.
        settings.setLoadWithOverviewMode(desktopMode);
        paintModeSwitch();
        if (reload) {
            webView.reload();
        }
    }

    private void paintModeSwitch() {
        TextView on = desktopMode ? modeDesktop : modeMobile;
        TextView off = desktopMode ? modeMobile : modeDesktop;
        on.setBackgroundResource(R.drawable.bg_pill_active);
        on.setTextColor(getResources().getColor(R.color.on_brand, getTheme()));
        off.setBackgroundResource(android.R.color.transparent);
        off.setTextColor(getResources().getColor(R.color.text_secondary, getTheme()));
    }

    /** Constrains a fixed-width page to the phone's width. Presentation only. */
    private void injectMobileFit() {
        if (desktopMode || webView == null) {
            return;
        }
        webView.evaluateJavascript(FIT_SCRIPT, null);
    }

    /** Keeps http(s) inside the app; only mailto: and tel: leave it, by explicit tap. */
    private boolean handleExternal(Uri uri) {
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
        if (scheme.equals("http") || scheme.equals("https")) {
            return false;
        }
        if (scheme.equals("mailto") || scheme.equals("tel")) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, uri));
            } catch (ActivityNotFoundException ignored) {
                Toast.makeText(this, R.string.link_blocked, Toast.LENGTH_SHORT).show();
            }
            return true;
        }
        Toast.makeText(this, R.string.link_blocked, Toast.LENGTH_SHORT).show();
        return true;
    }

    private static String hostOf(String url) {
        if (url == null) {
            return "";
        }
        String host = Uri.parse(url).getHost();
        return host == null ? "" : host.toLowerCase(java.util.Locale.US);
    }

    private void updateSslBanner(String url) {
        if (sslBanner == null) {
            return;
        }
        boolean unverified = UNVERIFIED_HOST.equals(hostOf(url)) && sessionApproved.contains(UNVERIFIED_HOST);
        sslBanner.setVisibility(unverified ? View.VISIBLE : View.GONE);
    }

    /** Plain words for the certificate problem, so the dialog says what actually failed. */
    private String sslReason(int primary) {
        switch (primary) {
            case SslError.SSL_IDMISMATCH:
                return getString(R.string.ssl_reason_mismatch);
            case SslError.SSL_UNTRUSTED:
                return getString(R.string.ssl_reason_untrusted);
            case SslError.SSL_EXPIRED:
                return getString(R.string.ssl_reason_expired);
            case SslError.SSL_NOTYETVALID:
                return getString(R.string.ssl_reason_notyet);
            case SslError.SSL_DATE_INVALID:
                return getString(R.string.ssl_reason_date);
            default:
                return getString(R.string.ssl_reason_invalid);
        }
    }

    private void showError(int titleRes, int bodyRes) {
        errorTitle.setText(titleRes);
        errorBody.setText(bodyRes);
        errorView.setVisibility(View.VISIBLE);
        webView.setVisibility(View.GONE);
        progress.setVisibility(View.GONE);
    }

    private void hideError() {
        errorView.setVisibility(View.GONE);
        webView.setVisibility(View.VISIBLE);
    }

    @Override
    public void onBackPressed() {
        if (errorView.getVisibility() == View.VISIBLE) {
            hideError();
            return;
        }
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onPause() {
        super.onPause();
        CookieManager.getInstance().flush();
    }

    @Override
    protected void onStop() {
        super.onStop();
        CookieManager.getInstance().flush();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (webView != null) {
            webView.saveState(outState);
        }
    }
}

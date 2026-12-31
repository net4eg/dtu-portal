package com.ziad.dtuportal;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.view.MenuItem;
import android.view.View;
import android.webkit.ClientCertRequest;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.SslErrorHandler;
import android.webkit.URLUtil;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceResponse;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.ValueCallback;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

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
    /**
     * Only the university's own hosts load inside the app. Everything else opens in the
     * browser, so a link can never quietly turn this chrome-less view into someone else's
     * login page. Matched by suffix so subdomains are covered.
     */
    private static final String[] UNIVERSITY_HOSTS = {"deltateach.com", "mans.edu.eg"};
    private static final int[] ZOOM_LEVELS = {100, 115, 130, 145};
    /** Items of the bar's overflow menu. */
    private static final int MENU_GROUP_BAR = 7;
    private static final int MENU_TEXT = 1;
    private static final int MENU_MOBILE = 2;
    private static final int MENU_DESKTOP = 3;
    /** The phone's file picker, opened for a page's <input type="file">. */
    private static final int REQUEST_FILE_CHOOSER = 601;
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

    /**
     * Remembers what he tapped. The portal names a file "file.pdf" whatever the lecture is called,
     * so the words on the page are the only real name available. This only reads the page and
     * stores it in a page variable: no bridge, no native interface, nothing sent anywhere.
     */
    private static final String HINT_SCRIPT = "(function(){\n  if(window.__dtuHintReady){return;}\n  window.__dtuHintReady=1;\n\n  function tx(e){if(!e){return '';}var s=e.innerText||e.textContent||'';return String(s).replace(/\\s+/g,' ').trim();}\n\n  // A cell that says what kind of file it is, when it starts, how big it is, or what state it is\n  // in is not the file's name.\n  var WEAK=/^(\\d{1,4}([\\/.\\-]\\d{1,2}){0,2}|\\d+(\\.\\d+)?\\s*(kb|mb|gb|b)|\\d{1,2}:\\d{2}(:\\d{2})?|pdf|docx?|pptx?|xlsx?|zip|rar|txt|mp4|png|jpe?g|gif|صورة|فيديو|ملف|مستند|نشط|منتهي|لم يبدأ|تم|جديد|مغلق|مفتوح|مقرر|الفصل الأول|الفصل الثاني)$/i;\n  var DATE=/(\\d{1,2}[\\/\\-.]\\d{1,2}[\\/\\-.]\\d{2,4})|(\\d{4}[\\/\\-.]\\d{1,2}[\\/\\-.]\\d{1,2})/;\n  var CONTROL=/^(تنزيل الملف|تحميل الملف|تنزيل|تحميل|download|عرض|فتح|معاينة|حذف|تعديل|اضغط هنا)$/i;\n\n  function weak(t){\n    if(!t){return true;}\n    var s=String(t).trim();\n    if(s.length<3){return true;}\n    if(WEAK.test(s)){return true;}\n    if(DATE.test(s)&&s.length<20){return true;}\n    if(CONTROL.test(norm(s))){return true;}\n    return false;\n  }\n\n  function same(a,b){return !!(a&&b&&(a===b||a.indexOf(b)===0||b.indexOf(a)===0));}\n\n  // \"■تنزيل الملف\" and \"⤓ Download\" are the same words with an icon glued on: strip symbols before\n  // asking whether the text is only the control's own label.\n  function norm(t){return String(t||'').replace(/[^0-9A-Za-z\\u0600-\\u06FF ]+/g,' ').replace(/\\s+/g,' ').trim();}\n\n  // The name of the file in the row he pressed: the longest cell that is not a type, a date, a\n  // number, a status or the download control's own words.\n  function rowName(el,skip){\n    try{\n      var tr=el&&el.closest?el.closest('tr'):null;\n      if(!tr){return '';}\n      var cells=tr.querySelectorAll('td,th');\n      var best='';\n      for(var i=0;i<cells.length;i++){\n        var t=tx(cells[i]);\n        if(!t||weak(t)){continue;}\n        if(same(t,skip)||CONTROL.test(norm(t))){continue;}\n        if(t.length>best.length){best=t;}\n      }\n      if(best.length>140){best=best.substring(0,140);}\n      return best;\n    }catch(e){return '';}\n  }\n\n  // A block around the control (a card, a panel, a list item) may label itself.\n  function blockName(el,skip){\n    try{\n      var n=el;\n      for(var i=0;i<8&&n;i++){\n        n=n.parentElement;if(!n){break;}\n        var a=n.getAttribute?(n.getAttribute('aria-label')||n.getAttribute('data-title')||n.getAttribute('data-name')):'';\n        if(a&&!same(a,skip)&&!weak(a)){return String(a).trim();}\n        var c=(n.getAttribute&&n.getAttribute('class'))||'';\n        if(/card|panel|item|row|file|material/i.test(c)){\n          var h=n.querySelector?n.querySelector('h1,h2,h3,h4,h5,h6,.title,.name'):null;\n          var v=h?tx(h):'';\n          if(v&&!same(v,skip)&&!weak(v)){return v;}\n        }\n      }\n    }catch(e){}\n    return '';\n  }\n\n  document.addEventListener('click',function(ev){\n    try{\n      var el=ev.target;if(!el){return;}\n      var a=el.closest?el.closest('a,[role=\"button\"],button,input[type=\"submit\"],input[type=\"button\"],label'):null;\n      var src=a||el;\n      var link=tx(src);\n      if(!link&&a&&a!==el){link=tx(el);}\n      if(!link&&src.getAttribute){link=src.getAttribute('aria-label')||'';}\n      if(!link&&src.querySelector){var im=src.querySelector('img[alt]');if(im){link=im.getAttribute('alt')||'';}}\n      if(CONTROL.test(norm(link))){link='';}\n      var ti=src.getAttribute?(src.getAttribute('title')||''):'';\n      var dl=src.getAttribute?(src.getAttribute('download')||''):'';\n      var href=src.getAttribute?(src.getAttribute('href')||''):'';\n      var card=rowName(src,link);\n      if(!card){card=blockName(src,link);}\n      window.__dtuHint={link:link,title:ti,download:dl,href:href,card:card,block:'',at:Date.now()};\n    }catch(e){}\n  },true);\n})();";

    /**
     * Asked when a download starts: the tap he just made, else the link that points at this file,
     * and the title the page gives the material. __DTU_TARGET__ is replaced with the download URL.
     */
    private static final String HINT_QUERY =
            "(function(){function tx(e){if(!e){return '';}var s=e.innerText||e.textContent||'';"
                    + "return String(s).replace(/\\s+/g,' ').trim();}"
                    + "var out={link:'',title:'',download:'',card:'',block:'',page:''};"
                    + "try{var t=__DTU_TARGET__;var h=window.__dtuHint;"
                    + "if(h&&(Date.now()-(h.at||0))<30000){"
                    + "out.link=h.link||'';out.title=h.title||'';out.download=h.download||'';"
                    + "out.card=h.card||'';out.block=h.block||'';}"
                    + "if(!out.link&&!out.title&&!out.download){"
                    + "var as=document.querySelectorAll('a[href]');"
                    + "for(var i=0;i<as.length;i++){var a=as[i];var hr=a.href||'';"
                    + "if(hr&&hr.length>12&&(hr===t||t.indexOf(hr)===0)){"
                    + "out.link=tx(a);out.title=a.getAttribute('title')||'';"
                    + "out.download=a.getAttribute('download')||'';break;}}}"
                    + "var hd=document.querySelector('h1,h2,h3');var hv=hd?tx(hd):'';"
                    + "out.page=hv||(document.title||'');"
                    + "}catch(e){}"
                    + "return JSON.stringify(out);})();";


    /**
     * Answers two questions about the page in front of him: is this the sign-in form, and is
     * there a "remember me" box to tick. __DTU_REMEMBER__ becomes true or false before it runs.
     * It only touches the page: nothing is read out of the fields and nothing is sent anywhere.
     */
    private static final String SESSION_PROBE =
            "(function(){var out={login:0,remember:0};"
                    + "try{var p=document.querySelector('input[type=password]');out.login=p?1:0;}catch(e){}"
                    + "if(out.login&&__DTU_REMEMBER__){try{"
                    + "var b=document.getElementById('RememberMe')"
                    + "||document.querySelector('input[name=\"RememberMe\"]');"
                    + "if(b&&b.type==='checkbox'){if(!b.checked){b.checked=true;"
                    + "var e=document.createEvent('HTMLEvents');e.initEvent('change',true,false);"
                    + "b.dispatchEvent(e);}out.remember=1;}}catch(e){}}"
                    + "return JSON.stringify(out);})();";

    /**
     * Marks the site's sign-in boxes for Android's autofill, so the password manager already on the
     * phone (Google Password Manager and the like) knows which box is the username and which is the
     * password: it can then offer to fill them, and offer to save them after a sign-in. The hints go
     * on the page only; the app stores no password of its own.
     */
    private static final String AUTOFILL_SCRIPT =
            "(function(){try{"
                    + "var p=document.querySelector('input[type=password]');if(!p){return;}"
                    + "function set(el,v){if(!el){return;}"
                    + "var a=(el.getAttribute('autocomplete')||'').toLowerCase();"
                    + "if(a===''||a==='on'||a==='off'){el.setAttribute('autocomplete',v);}}"
                    + "set(p,'current-password');"
                    + "if(!p.getAttribute('name')&&!p.getAttribute('id')){p.setAttribute('name','password');}"
                    + "var scope=p.form||document;"
                    + "var u=scope.querySelector('input[autocomplete=\"username\"],input[type=email],"
                    + "input[name*=\"user\" i],input[id*=\"user\" i],input[name*=\"email\" i],"
                    + "input[id*=\"email\" i],input[name*=\"login\" i],input[id*=\"login\" i],"
                    + "input[name*=\"account\" i],input[id*=\"account\" i]');"
                    + "if(!u){var all=scope.querySelectorAll('input');"
                    + "for(var i=0;i<all.length;i++){var el=all[i];var t=(el.type||'text').toLowerCase();"
                    + "if(t==='text'&&el!==p){u=el;break;}}}"
                    + "if(u&&u!==p){set(u,'username');}"
                    + "}catch(e){}})();";

    private static final String DESKTOP_USER_AGENT =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) "
                    + "Chrome/124.0.0.0 Safari/537.36";

    private WebView webView;
    private ProgressBar progress;
    private View errorView;
    private TextView errorTitle;
    private TextView errorBody;

    private View dateBanner;
    private TextView dateBannerText;
    /** The last dates read off the page, as JSON, so the review screen can take them. */
    private String lastCandidates = "";

    /** Pages already read in this session, so a reload does not repeat the work. */
    private final java.util.Set<String> scannedUrls = new java.util.HashSet<String>();
    /** What the last automatic pass added, for the undo button. */
    private final java.util.List<Long> autoIds = new java.util.ArrayList<Long>();
    private boolean autoBar;
    private BroadcastReceiver downloadReceiver;
    /** The page's pending "choose a file" request, answered exactly once. */
    private ValueCallback<Uri[]> fileChooser;

    private String startUrl;
    /** The page that failed to load, so retry goes back to it and not to the portal root. */
    private String failedUrl;
    private String siteKey = "site1";
    /** The host whose saved session was put back before the page loaded, and whether it still is. */
    private String restoredHost;
    private boolean sessionRestored;
    /** The last cookie written to the vault, so an unchanged one is not encrypted again. */
    private String lastSavedCookie;
    private String lastSavedHost;
    private int zoomIndex;
    private boolean desktopMode;

    /** Where the very first load goes: the entry page, or the page he was on last time. */
    private String openTarget;
    /** The page whose scroll is put back, once, when that page finishes loading. */
    private String restoreUrl;
    private int restoreScroll;
    private boolean restorePending;
    /** The first load may come from the cache when he was on the page moments ago. */
    private boolean cacheFirst;

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleManager.wrap(newBase));
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_web);
        Motion.apply(this);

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
        // Use desktop on first open, but keep any explicit choice for this site.
        desktopMode = prefs.getBoolean("desktop_" + siteKey, true);

        TextView titleView = (TextView) findViewById(R.id.title);
        titleView.setText(title == null ? "" : title);


        progress = (ProgressBar) findViewById(R.id.progress);
        errorView = findViewById(R.id.error_view);
        errorTitle = (TextView) findViewById(R.id.error_title);
        errorBody = (TextView) findViewById(R.id.error_body);

        findViewById(R.id.btn_back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        dateBanner = findViewById(R.id.date_banner);
        dateBannerText = (TextView) findViewById(R.id.date_banner_text);
        findViewById(R.id.btn_session_hide).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                findViewById(R.id.session_banner).setVisibility(View.GONE);
            }
        });
        findViewById(R.id.btn_undo).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                undoAuto();
            }
        });
        findViewById(R.id.btn_date_review).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (autoBar) {
                    // Straight to the Dates section; the page stays underneath, so back returns here.
                    startActivity(new Intent(WebActivity.this, MainActivity.class)
                            .putExtra(MainActivity.EXTRA_TAB, Nav.TAB_DATES));
                    dateBanner.setVisibility(View.GONE);
                } else {
                    openReview();
                }
            }
        });
        findViewById(R.id.btn_scan).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                scanPage(true);
            }
        });

        webView = (WebView) findViewById(R.id.webview);
        configureWebView();
        paintDatesFeature();

        findViewById(R.id.btn_more).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showOverflow(v);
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
                retryPage();
            }
        });

        applyZoom();
        applyDesktopMode(false);

        if (savedInstanceState == null) {
            openWithSession();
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
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                progress.setVisibility(View.GONE);
                // The page he left is back: put the scroll where it was, once, and only there.
                restoreScrollOnce(url);
                endCacheFirst();
                injectMobileFit();
                injectDownloadHint();
                paintDatesFeature();
                trackSession(url);
                // Course pages: does this one hold files, and is a batch waiting on it?
                CourseFiles.pageReady(WebActivity.this, view);
                // Pages that usually carry dates are read and filed automatically, once each.
                if (looksLikeDatesPage(url)) {
                    autoAdd(url);
                }
            }

            @Override
            public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
                // Fail closed, always. The app never continues past a certificate it cannot verify.
                handler.cancel();
                showError(R.string.ssl_title, R.string.ssl_body);
            }

            @Override
            public void onReceivedClientCertRequest(WebView view, ClientCertRequest request) {
                request.cancel();
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame()) {
                    failedUrl = request.getUrl() == null ? null : request.getUrl().toString();
                    endCacheFirst();
                    showError(R.string.error_title, R.string.error_body);
                    explainFailure(failedUrl);
                }
            }

            @Override
            public void onReceivedHttpError(WebView view, WebResourceRequest request,
                                            WebResourceResponse response) {
                // The page answered, and the answer was "you are not signed in any more".
                if (request.isForMainFrame() && response != null
                        && (response.getStatusCode() == 401 || response.getStatusCode() == 403)) {
                    failedUrl = request.getUrl() == null ? null : request.getUrl().toString();
                    showError(R.string.err_session_title, R.string.err_session_body);
                }
            }

            @Override
            public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                // The page's process died, usually for memory. Android would take the whole app
                // down with it; instead throw the dead view away, build a fresh one, and let him
                // retry from the screen the app already has for a page that did not load.
                rebuildWebView(view);
                showError(R.string.error_title, R.string.error_body);
                return true;
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                progress.setProgress(newProgress);
                progress.setVisibility(newProgress >= 100 ? View.GONE : View.VISIBLE);
            }

            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback,
                                             FileChooserParams params) {
                // «اختر ملف» on the platform is an <input type="file">. Without this the tap
                // opens nothing at all, so the phone's own picker answers the page here, with the
                // file types it asked for and several files when it asked for several.
                if (fileChooser != null) {
                    try {
                        fileChooser.onReceiveValue(null);
                    } catch (Throwable ignored) {
                    }
                    fileChooser = null;
                }
                fileChooser = callback;
                try {
                    Intent intent = params == null ? null : params.createIntent();
                    if (intent == null) {
                        intent = new Intent(Intent.ACTION_GET_CONTENT);
                        intent.addCategory(Intent.CATEGORY_OPENABLE);
                        intent.setType("*/*");
                    }
                    startActivityForResult(intent, REQUEST_FILE_CHOOSER);
                    return true;
                } catch (Throwable t) {
                    // No picker on this phone: tell the page the request is over, and say so.
                    fileChooser = null;
                    try {
                        callback.onReceiveValue(null);
                    } catch (Throwable ignored) {
                    }
                    Toast.makeText(WebActivity.this, R.string.file_pick_failed,
                            Toast.LENGTH_LONG).show();
                    return true;
                }
            }
        });

        // Files are not handled by this app. Say so plainly instead of leaving a blank page.
        webView.setDownloadListener(new DownloadListener() {
            @Override
            public void onDownloadStart(String url, String userAgent, String contentDisposition,
                                        String mimeType, long contentLength) {
                // A batch presses one row at a time and waits for exactly this call.
                CourseFiles.pressWorked();
                startDownload(url, userAgent, contentDisposition, mimeType);
            }
        });

        // The strip that offers «نزّل ملفات المادة» on a course page.
        View bulk = findViewById(R.id.btn_bulk);
        if (bulk != null) {
            bulk.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    CourseFiles.confirm(WebActivity.this, webView);
                }
            });
        }
    }

    /**
     * Hands the file to Android's DownloadManager, which keeps the download going after he leaves
     * the screen, retries on its own when the connection drops, and carries on from where it stopped
     * when the server allows it. The page supplies the words he tapped and DownloadSaver turns them
     * into a name, so a lecture keeps its own name and extension instead of arriving as file.pdf.
     */
    private void startDownload(final String url, final String userAgent,
                               final String contentDisposition, final String mimeType) {
        if (url == null || !(url.startsWith("http://") || url.startsWith("https://"))) {
            showFileDialog();
            return;
        }
        final String referer = webView == null ? null : webView.getUrl();
        final WebView view = webView;
        if (view == null) {
            WebDownload.start(this, url, userAgent, contentDisposition, mimeType, referer,
                    DownloadSaver.NameHint.EMPTY, downloadRefused, CourseFiles.folder(),
                    CourseFiles.wifiOnly());
            return;
        }
        // The hint is read from the page in one quick pass. If the page does not answer in time the
        // download still starts, just with the names the server and the URL provide.
        final boolean[] started = new boolean[]{false};
        final Runnable fallback = new Runnable() {
            @Override
            public void run() {
                if (started[0]) {
                    return;
                }
                started[0] = true;
                WebDownload.start(WebActivity.this, url, userAgent, contentDisposition, mimeType,
                        referer, DownloadSaver.NameHint.EMPTY, downloadRefused,
                        CourseFiles.folder(), CourseFiles.wifiOnly());
            }
        };
        try {
            String script = HINT_QUERY.replace("__DTU_TARGET__", org.json.JSONObject.quote(url));
            view.evaluateJavascript(script, new ValueCallback<String>() {
                @Override
                public void onReceiveValue(String value) {
                    try {
                        if (started[0]) {
                            return;
                        }
                        started[0] = true;
                        WebDownload.start(WebActivity.this, url, userAgent, contentDisposition,
                                mimeType, referer, hintFrom(value), downloadRefused,
                                CourseFiles.folder(), CourseFiles.wifiOnly());
                    } catch (Throwable t) {
                        // The page's answer must never be the reason the app closes: start the
                        // download the plain way instead.
                        CrashLog.note("download hint", t);
                        try {
                            fallback.run();
                        } catch (Throwable ignored) {
                        }
                    }
                }
            });
            view.postDelayed(fallback, 1500);
        } catch (Throwable t) {
            fallback.run();
        }
    }

    /** Nothing could be started at all: say so instead of leaving the tap with no answer. */
    private final WebDownload.Listener downloadRefused = new WebDownload.Listener() {
        @Override
        public void onFailed() {
            showFileDialog();
        }

        @Override
        public void onSessionNeeded(boolean hadSession) {
            // The file lives behind the portal login. Nothing was queued, so say which of the two
            // it is: this copy was never signed in, or the session the server knew has ended.
            AppDialog.show(WebActivity.this,
                    getString(R.string.download_session_title),
                    getString(hadSession ? R.string.download_session_body
                            : R.string.download_no_session_body),
                    getString(android.R.string.ok), null, null, null);
        }
    };

    /**
     * Puts a fresh WebView where a dead one was: same place in the layout, same settings, same
     * zoom and page mode, so the retry button loads into a working view instead of a corpse.
     */
    private void rebuildWebView(WebView dead) {
        if (dead == null) {
            return;
        }
        try {
            android.view.ViewParent parentView = dead.getParent();
            if (!(parentView instanceof android.view.ViewGroup)) {
                return;
            }
            android.view.ViewGroup parent = (android.view.ViewGroup) parentView;
            int index = parent.indexOfChild(dead);
            android.view.ViewGroup.LayoutParams params = dead.getLayoutParams();
            int visibility = dead.getVisibility();
            parent.removeView(dead);
            dead.destroy();
            WebView fresh = new WebView(this);
            fresh.setId(R.id.webview);
            fresh.setLayoutParams(params);
            fresh.setVisibility(visibility);
            parent.addView(fresh, index < 0 ? 0 : index);
            webView = fresh;
            configureWebView();
            applyDesktopMode(false);
            applyZoom();
        } catch (Throwable ignored) {
            // If even the replacement fails, the error screen is still in front of him.
        }
    }

    /** Keeps the words the page shows for the last thing he tapped, so a download can be named. */
    private void injectDownloadHint() {
        if (webView == null) {
            return;
        }
        try {
            webView.evaluateJavascript(HINT_SCRIPT, null);
        } catch (Throwable ignored) {
        }
    }

    /** Turns what the page answered into the three names worth trying, best first. */
    private static DownloadSaver.NameHint hintFrom(String value) {
        try {
            String json = unquote(value);
            if (json == null || json.length() == 0) {
                return DownloadSaver.NameHint.EMPTY;
            }
            org.json.JSONObject o = new org.json.JSONObject(json);
            String link = o.optString("download", "");
            if (link.length() == 0) {
                link = o.optString("title", "");
            }
            if (link.length() == 0) {
                link = o.optString("link", "");
            }
            return new DownloadSaver.NameHint(link, o.optString("card", ""),
                    o.optString("block", ""), o.optString("page", ""));
        } catch (Throwable t) {
            return DownloadSaver.NameHint.EMPTY;
        }
    }

    /** evaluateJavascript hands back a JSON-encoded string; this is the string itself. */
    private static String unquote(String value) {
        if (value == null) {
            return "";
        }
        String v = value.trim();
        if (v.length() > 1 && v.startsWith("\"") && v.endsWith("\"")) {
            try {
                Object parsed = new org.json.JSONTokener(v).nextValue();
                return parsed == null ? "" : String.valueOf(parsed);
            } catch (Throwable t) {
                return v;
            }
        }
        return v;
    }

    /** If the download is refused (a file behind a session, for example), say so plainly. */
    private void watchDownloads() {
        if (downloadReceiver != null) {
            return;
        }
        downloadReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                try {
                    long id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L);
                    if (id < 0) {
                        return;
                    }
                    DownloadManager manager = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
                    if (manager == null) {
                        return;
                    }
                    android.database.Cursor cursor =
                            manager.query(new DownloadManager.Query().setFilterById(id));
                    if (cursor == null) {
                        return;
                    }
                    boolean failed = false;
                    try {
                        if (cursor.moveToFirst()) {
                            int column = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS);
                            failed = column >= 0
                                    && cursor.getInt(column) == DownloadManager.STATUS_FAILED;
                        }
                    } finally {
                        cursor.close();
                    }
                    if (failed) {
                        showFileDialog();
                    } else {
                        DownloadReceiver.announce(getApplicationContext(), manager, id);
                    }
                } catch (Throwable ignored) {
                    // A watcher must never crash the screen.
                }
            }
        };
        IntentFilter filter = new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE);
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                // The completion comes from Android's downloader, a different app: a receiver
                // that only listens to its own app never hears it.
                registerReceiver(downloadReceiver, filter, Context.RECEIVER_EXPORTED);
            } else {
                registerReceiver(downloadReceiver, filter);
            }
        } catch (Throwable t) {
            downloadReceiver = null;
        }
    }

    private void unwatchDownloads() {
        if (downloadReceiver == null) {
            return;
        }
        try {
            unregisterReceiver(downloadReceiver);
        } catch (Throwable ignored) {
        }
        downloadReceiver = null;
    }

    private void showFileDialog() {
        AppDialog.show(this,
                getString(R.string.file_unsupported),
                getString(R.string.file_unsupported_body),
                getString(android.R.string.ok), null,
                null, null);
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
        if (reload) {
            webView.reload();
        }
    }

    /**
     * The controls that used to sit on the bar all the time. On a small phone with a large
     * system font the bar had no room left for the page's own title, so the text size and the
     * page mode live here now and the bar keeps only what he presses while reading.
     */
    private void showOverflow(View anchor) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add(MENU_GROUP_BAR, MENU_TEXT, 0, R.string.text_size);
        menu.getMenu().add(MENU_GROUP_BAR, MENU_MOBILE, 1, R.string.mode_mobile)
                .setCheckable(true).setChecked(!desktopMode);
        menu.getMenu().add(MENU_GROUP_BAR, MENU_DESKTOP, 2, R.string.mode_desktop)
                .setCheckable(true).setChecked(desktopMode);
        menu.getMenu().setGroupCheckable(MENU_GROUP_BAR, true, true);
        menu.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
            @Override
            public boolean onMenuItemClick(MenuItem item) {
                if (item.getItemId() == MENU_TEXT) {
                    cycleTextSize();
                    return true;
                }
                if (item.getItemId() == MENU_MOBILE) {
                    if (desktopMode) {
                        setDesktopMode(false);
                    }
                    return true;
                }
                if (item.getItemId() == MENU_DESKTOP) {
                    if (!desktopMode) {
                        setDesktopMode(true);
                    }
                    return true;
                }
                return false;
            }
        });
        menu.show();
    }

    /** One step through the sizes he already had, remembered per site. */
    private void cycleTextSize() {
        zoomIndex = (zoomIndex + 1) % ZOOM_LEVELS.length;
        applyZoom();
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putInt("zoom_" + siteKey, zoomIndex).apply();
        Toast.makeText(WebActivity.this,
                getString(R.string.text_size_toast, ZOOM_LEVELS[zoomIndex]),
                Toast.LENGTH_SHORT).show();
    }

    /** Loads the page that failed, or the one the screen opened with when none did. */
    private void retryPage() {
        String target = failedUrl != null && failedUrl.length() > 0 ? failedUrl : startUrl;
        failedUrl = null;
        hideError();
        if (webView != null && target != null && target.length() > 0) {
            webView.loadUrl(target);
        }
    }

    /** Constrains a fixed-width page to the phone's width. Presentation only. */
    private void injectMobileFit() {
        if (desktopMode || webView == null) {
            return;
        }
        webView.evaluateJavascript(FIT_SCRIPT, null);
    }

    static boolean isUniversityHost(String host) {
        if (host == null || host.length() == 0) {
            return false;
        }
        for (int i = 0; i < UNIVERSITY_HOSTS.length; i++) {
            if (host.equals(UNIVERSITY_HOSTS[i]) || host.endsWith("." + UNIVERSITY_HOSTS[i])) {
                return true;
            }
        }
        return false;
    }

    /**
     * University hosts stay inside the app. Any other web link opens in the browser, with a
     * toast so the switch is never a mystery; mailto: and tel: leave the app by tap.
     */
    private boolean handleExternal(Uri uri) {
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
        if (scheme.equals("http") || scheme.equals("https")) {
            if (isUniversityHost(hostOf(uri.toString()))) {
                return false;
            }
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, uri));
                Toast.makeText(this, R.string.link_opened_external, Toast.LENGTH_SHORT).show();
            } catch (ActivityNotFoundException ignored) {
                Toast.makeText(this, R.string.link_blocked, Toast.LENGTH_SHORT).show();
            }
            return true;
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

    private void showError(int titleRes, int bodyRes) {
        errorTitle.setText(titleRes);
        errorBody.setText(bodyRes);
        errorView.setVisibility(View.VISIBLE);
        webView.setVisibility(View.GONE);
        progress.setVisibility(View.GONE);
    }

    /**
     * Says which of the three things failed, instead of blaming his connection every time: no
     * connection at all, a connection that is fine while the portal is not answering, or a portal
     * that answers but no longer knows him. The check runs off the UI thread; the sentence is
     * replaced when the answer arrives, and only if the error screen is still the one showing.
     */
    private void explainFailure(final String url) {
        final String target = url != null && url.length() > 0 ? url : startUrl;
        if (target == null || !(target.startsWith("http://") || target.startsWith("https://"))) {
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                final boolean online = NetProbe.online(WebActivity.this);
                final boolean reachable = online && NetProbe.reachable(target);
                final String host = NetProbe.hostOf(target);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (errorView == null || errorView.getVisibility() != View.VISIBLE) {
                            return;
                        }
                        if (!online) {
                            errorTitle.setText(R.string.err_no_internet_title);
                            errorBody.setText(R.string.err_no_internet_body);
                        } else if (!reachable) {
                            errorTitle.setText(R.string.err_portal_down_title);
                            errorBody.setText(host.length() > 0
                                    ? getString(R.string.err_portal_down_body, host)
                                    : getString(R.string.err_portal_down_body,
                                            getString(R.string.app_name)));
                        } else {
                            errorTitle.setText(R.string.err_session_title);
                            errorBody.setText(R.string.err_session_body);
                        }
                    }
                });
            }
        }).start();
    }

    private void hideError() {
        errorView.setVisibility(View.GONE);
        webView.setVisibility(View.VISIBLE);
    }

    /**
     * The phone's picker came back. The page is waiting for exactly one answer: the files he
     * chose, several of them when it asked for several, or nothing when he backed out, so the
     * input is never left waiting and the form can be used again.
     */
    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQUEST_FILE_CHOOSER) {
            super.onActivityResult(requestCode, resultCode, data);
            return;
        }
        ValueCallback<Uri[]> callback = fileChooser;
        fileChooser = null;
        if (callback == null) {
            return;
        }
        Uri[] picked = null;
        try {
            if (resultCode == RESULT_OK && data != null) {
                android.content.ClipData clip = data.getClipData();
                if (clip != null && clip.getItemCount() > 0) {
                    picked = new Uri[clip.getItemCount()];
                    for (int i = 0; i < clip.getItemCount(); i++) {
                        picked[i] = clip.getItemAt(i).getUri();
                    }
                } else if (data.getData() != null) {
                    picked = new Uri[]{data.getData()};
                }
            }
        } catch (Throwable ignored) {
            picked = null;
        }
        try {
            callback.onReceiveValue(picked);
        } catch (Throwable ignored) {
            // The view that asked is gone; nothing is left waiting either way.
        }
    }

    @Override
    public void onBackPressed() {
        if (errorView.getVisibility() == View.VISIBLE) {
            // He is on the "page did not load" screen. Back belongs to the page he came from;
            // with nothing behind this one, the page that failed is loaded again instead of
            // leaving him on a blank white view.
            hideError();
            if (webView != null && webView.canGoBack()) {
                webView.goBack();
            } else {
                retryPage();
            }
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
        // Where he was, so the portal opens there next time instead of at the top.
        rememberPage();
        // A running batch needs this screen: it stops here and keeps the rest for one more tap.
        CourseFiles.detach();
        unwatchDownloads();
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

    /** The calendar button only exists while the dates feature is on, and only where dates exist. */
    private void paintDatesFeature() {
        View scan = findViewById(R.id.btn_scan);
        if (scan != null) {
            scan.setVisibility(Dates.enabled(this) && siteHasDates() ? View.VISIBLE : View.GONE);
        }
        if (!Dates.enabled(this) && dateBanner != null) {
            dateBanner.setVisibility(View.GONE);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (Lock.require(this)) {
            return;
        }
        UpdateGate.enforce(this);
        paintDatesFeature();
        watchDownloads();
    }

    /**
     * Ibn al-Haytham has no quiz or assignment dates, so nothing on its pages is worth reading for
     * them, and the calendar button has no business being there. The platform keeps it.
     */
    private boolean siteHasDates() {
        String url = webView != null && webView.getUrl() != null ? webView.getUrl() : startUrl;
        String host = hostOf(url);
        if (host == null) {
            return true;
        }
        String lower = host.toLowerCase(java.util.Locale.US);
        String haytham = SessionVault.HOST_HAYTHAM.toLowerCase(java.util.Locale.US);
        return !(lower.equals(haytham) || lower.endsWith("." + haytham));
    }


    /**
     * Opens the site. With a saved session the page the portal wanted to reach is loaded
     * straight away, so a signed-in visit never stops at the sign-in screen on the way.
     */
    private void openWithSession() {
        final String host = hostOf(startUrl);
        openTarget = entryUrl(host);
        carryOnFromLastPage(host);
        String saved = isUniversityHost(host) ? SessionVault.load(this, host) : null;
        if (saved == null || saved.length() == 0) {
            webView.loadUrl(openTarget);
            return;
        }
        restoredHost = host;
        sessionRestored = true;
        restoreCookies(host, saved);
    }

    /**
     * Carries on from the page he was on, but only when the app is opening the portal itself - not
     * when he picked a page from quick access, where his tap is the destination. PageMemory decides
     * the rest: the page must sit on the portal's own host, must not be a sign-in or sign-out page,
     * and must be less than a day old.
     */
    private void carryOnFromLastPage(String host) {
        if (!opensPortalItself()) {
            return;
        }
        PageMemory.Entry entry = PageMemory.load(this, siteKey, host);
        if (entry == null) {
            return;
        }
        openTarget = entry.url;
        restoreUrl = entry.url;
        restoreScroll = entry.scroll;
        restorePending = entry.scroll > 0;
        if (System.currentTimeMillis() - entry.at <= PageMemory.CACHE_WINDOW_MS) {
            // He was on this page moments ago: the copy already on the phone opens it instantly,
            // and the next navigation is a normal network load again.
            cacheFirst = true;
            webView.getSettings().setCacheMode(WebSettings.LOAD_CACHE_ELSE_NETWORK);
        }
    }

    /** True when this screen was opened by tapping the portal itself, not one page inside it. */
    private boolean opensPortalItself() {
        if (startUrl == null) {
            return false;
        }
        int entry = "site2".equals(siteKey) ? R.string.site2_url : R.string.site1_url;
        return startUrl.trim().equals(getString(entry));
    }

    /** Puts the scroll back once, on the page it belongs to, and never on any other page. */
    private void restoreScrollOnce(String url) {
        if (!restorePending) {
            return;
        }
        if (!samePage(url, restoreUrl)) {
            // A different page arrived, a redirect to the sign-in page for instance: nothing to put back.
            restorePending = false;
            return;
        }
        restorePending = false;
        final int y = restoreScroll;
        webView.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (webView != null) {
                    webView.scrollTo(0, y);
                }
            }
        }, 300);
    }

    /** Back to the normal network-first load, whatever the first page did. */
    private void endCacheFirst() {
        if (!cacheFirst) {
            return;
        }
        cacheFirst = false;
        if (webView != null) {
            webView.getSettings().setCacheMode(WebSettings.LOAD_DEFAULT);
        }
    }

    /** True when two URLs name the same page: same host, path and query, whatever the #. */
    private static boolean samePage(String url, String other) {
        if (url == null || other == null) {
            return false;
        }
        Uri a = Uri.parse(url);
        Uri b = Uri.parse(other);
        String hostA = a.getHost();
        String hostB = b.getHost();
        if (hostA == null || hostB == null || !hostA.equalsIgnoreCase(hostB)) {
            return false;
        }
        String pathA = trimSlash(a.getPath());
        String pathB = trimSlash(b.getPath());
        if (!pathA.equals(pathB)) {
            return false;
        }
        String queryA = a.getQuery() == null ? "" : a.getQuery();
        String queryB = b.getQuery() == null ? "" : b.getQuery();
        return queryA.equals(queryB);
    }

    private static String trimSlash(String path) {
        String value = path == null ? "" : path;
        while (value.length() > 1 && value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        return value;
    }

    /** Remembers the page he is leaving, if it is one worth coming back to. */
    private void rememberPage() {
        if (webView == null || startUrl == null) {
            return;
        }
        String url = webView.getUrl();
        if (url == null || url.length() == 0) {
            return;
        }
        // A page that did not load is not a place to come back to.
        if (errorView != null && errorView.getVisibility() == View.VISIBLE) {
            return;
        }
        if (!PageMemory.onHost(url, hostOf(startUrl)) || PageMemory.isAuthPage(url)) {
            return;
        }
        PageMemory.save(this, siteKey, url, webView.getScrollY());
    }

    /** The URL the portal itself asked for, when it sent him to the sign-in page first. */
    private String entryUrl(String host) {
        try {
            String wanted = Uri.parse(startUrl).getQueryParameter("ReturnUrl");
            if (wanted != null && wanted.startsWith("/") && wanted.length() > 1) {
                return "https://" + host + wanted;
            }
        } catch (Throwable ignored) {
        }
        return startUrl;
    }

    /**
     * Puts the saved cookies back before the first request leaves, so the server sees the
     * session on the very first load instead of answering with the sign-in page.
     */
    private void restoreCookies(final String host, String saved) {
        final CookieManager manager = CookieManager.getInstance();
        manager.setAcceptCookie(true);
        String[] pairs = saved.split(";");
        int last = -1;
        for (int i = 0; i < pairs.length; i++) {
            if (pairs[i].trim().indexOf('=') > 0) {
                last = i;
            }
        }
        if (last < 0) {
            webView.loadUrl(openTarget);
            return;
        }
        final boolean[] loaded = new boolean[]{false};
        final Runnable load = new Runnable() {
            @Override
            public void run() {
                if (loaded[0]) {
                    return;
                }
                loaded[0] = true;
                manager.flush();
                if (webView != null) {
                    webView.loadUrl(openTarget);
                }
            }
        };
        for (int i = 0; i < pairs.length; i++) {
            String pair = pairs[i].trim();
            if (pair.indexOf('=') <= 0) {
                continue;
            }
            ValueCallback<Boolean> done = i == last ? new ValueCallback<Boolean>() {
                @Override
                public void onReceiveValue(Boolean value) {
                    load.run();
                }
            } : null;
            // HttpOnly and Secure are kept exactly as the server set them.
            manager.setCookie("https://" + host + "/", pair + "; path=/; Secure; HttpOnly", done);
        }
        webView.postDelayed(load, 1500);
    }

    /**
     * Follows the sign-in state while he uses the site: keeps the vault in step with the
     * cookies the server hands out, notices a session that ended, and ticks "remember me"
     * so the portal's own cookie is a lasting one.
     */
    private void trackSession(final String url) {
        final String host = hostOf(url);
        if (webView == null || !isUniversityHost(host)) {
            return;
        }
        String lower = url == null ? "" : url.toLowerCase(java.util.Locale.US);
        if (lower.contains("logout") || lower.contains("signout")) {
            SessionVault.clear(this, host);
            if (host.equals(restoredHost)) {
                sessionRestored = false;
            }
            lastSavedCookie = null;
            return;
        }
        try {
            String script = SESSION_PROBE.replace("__DTU_REMEMBER__",
                    SessionVault.rememberEnabled(this) ? "true" : "false");
            webView.evaluateJavascript(script, new ValueCallback<String>() {
                @Override
                public void onReceiveValue(String value) {
                    boolean signInForm = value != null && value.contains("\"login\":1");
                    if (signInForm) {
                        markAutofillFields();
                        onSignInForm(url, host);
                    } else {
                        rememberCookie(url, host);
                    }
                }
            });
        } catch (Throwable t) {
            rememberCookie(url, host);
        }
    }

    /** Names the sign-in boxes for the phone's password manager. Runs on the page, never in a store. */
    private void markAutofillFields() {
        if (webView == null) {
            return;
        }
        try {
            webView.evaluateJavascript(AUTOFILL_SCRIPT, null);
        } catch (Throwable ignored) {
            // A hint that cannot be set must not stop the sign-in page from working.
        }
    }

    /**
     * The portal is asking him to sign in again. If a saved session was just put back, it is
     * no longer good on the server: drop it and say so plainly instead of leaving him puzzled.
     */
    private void onSignInForm(String url, String host) {
        if (!isLoginUrl(url)) {
            // A password box on a signed-in page (change password) is not a lost session.
            return;
        }
        if (sessionRestored && host.equals(restoredHost)) {
            sessionRestored = false;
            lastSavedCookie = null;
            SessionVault.clear(this, host);
            View banner = findViewById(R.id.session_banner);
            if (banner != null) {
                banner.setVisibility(View.VISIBLE);
            }
        }
    }

    private static boolean isLoginUrl(String url) {
        if (url == null) {
            return false;
        }
        String lower = url.toLowerCase(java.util.Locale.US);
        return lower.contains("/account/login") || lower.contains("/login")
                || lower.contains("signin") || lower.contains("sign-in");
    }

    /** Keeps what the server just issued, so the next visit opens straight into the portal. */
    private void rememberCookie(String url, String host) {
        try {
            String cookie = CookieManager.getInstance().getCookie(url);
            if (cookie == null || cookie.length() == 0) {
                return;
            }
            if (cookie.equals(lastSavedCookie) && host.equals(lastSavedHost)) {
                return;
            }
            SessionVault.save(this, host, cookie);
            lastSavedCookie = cookie;
            lastSavedHost = host;
            // From here on a session is in play, so a sign-in page later means it ended.
            restoredHost = host;
            sessionRestored = true;
        } catch (Throwable ignored) {
        }
    }

    /** Pages that tend to carry quiz or assignment dates. Nothing else is scanned on load. */
    private boolean looksLikeDatesPage(String url) {
        if (url == null) {
            return false;
        }
        String lower = url.toLowerCase();
        return lower.contains("quiz") || lower.contains("exam") || lower.contains("task")
                || lower.contains("assign") || lower.contains("deadline")
                || lower.contains("schedule");
    }

    /**
     * The automatic pass: adds the dates a page shows, then says what it added and offers undo.
     * Silence when it read nothing, or when everything on the page is already listed.
     */
    private void autoAdd(final String url) {
        if (webView == null || url == null || !Dates.enabled(this) || !scannedUrls.add(url)) {
            return;
        }
        try {
            webView.evaluateJavascript(DateScan.SCRIPT, new ValueCallback<String>() {
                @Override
                public void onReceiveValue(String value) {
                    List<DateScan.Candidate> found = DateScan.parse(value);
                    if (found.isEmpty()) {
                        return;
                    }
                    List<Long> added = Dates.addFromScan(WebActivity.this, found);
                    if (added.isEmpty()) {
                        return;
                    }
                    autoIds.clear();
                    autoIds.addAll(added);
                    autoBar = true;
                    dateBannerText.setText(getResources().getQuantityString(
                            R.plurals.auto_added, added.size(), added.size()));
                    ((TextView) findViewById(R.id.btn_date_review))
                            .setText(R.string.auto_view);
                    dateBanner.setVisibility(View.VISIBLE);
                }
            });
        } catch (Throwable ignored) {
        }
    }

    /** Takes back exactly what the last automatic pass added. */
    private void undoAuto() {
        if (autoIds.isEmpty()) {
            dateBanner.setVisibility(View.GONE);
            return;
        }
        Dates.removeAll(this, autoIds);
        autoIds.clear();
        autoBar = false;
        dateBanner.setVisibility(View.GONE);
        Toast.makeText(this, R.string.auto_undo_done, Toast.LENGTH_LONG).show();
    }

    /**
     * Reads dates off the page in front of the user. Manual means he tapped the calendar
     * button: then he gets an answer either way, including "nothing found".
     */
    private void scanPage(final boolean manual) {
        if (webView == null || !Dates.enabled(this)) {
            return;
        }
        try {
            webView.evaluateJavascript(DateScan.SCRIPT, new ValueCallback<String>() {
                @Override
                public void onReceiveValue(String value) {
                    List<DateScan.Candidate> found = DateScan.parse(value);
                    lastCandidates = toJson(found);
                    if (found.isEmpty()) {
                        if (manual) {
                            Toast.makeText(WebActivity.this, R.string.scan_none,
                                    Toast.LENGTH_SHORT).show();
                        }
                        dateBanner.setVisibility(View.GONE);
                        return;
                    }
                    if (manual) {
                        openReview();
                    } else {
                        dateBannerText.setText(getResources().getQuantityString(
                                R.plurals.scan_banner, found.size(), found.size()));
                        dateBanner.setVisibility(View.VISIBLE);
                    }
                }
            });
        } catch (Throwable ignored) {
        }
    }

    private String toJson(List<DateScan.Candidate> found) {
        org.json.JSONArray array = new org.json.JSONArray();
        for (DateScan.Candidate candidate : found) {
            try {
                org.json.JSONObject o = new org.json.JSONObject();
                o.put("title", candidate.title);
                o.put("at", candidate.at);
                array.put(o);
            } catch (Exception ignored) {
            }
        }
        return array.toString();
    }

    private void openReview() {
        if (lastCandidates == null || lastCandidates.length() <= 2) {
            Toast.makeText(this, R.string.scan_none, Toast.LENGTH_SHORT).show();
            return;
        }
        Intent intent = new Intent(this, DatesReviewActivity.class);
        intent.putExtra(DatesReviewActivity.EXTRA_CANDIDATES, lastCandidates);
        startActivity(intent);
        dateBanner.setVisibility(View.GONE);
    }
}

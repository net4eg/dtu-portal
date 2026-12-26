package com.ziad.dtuportal;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.os.Build;
import android.os.Bundle;
import android.view.ViewOutlineProvider;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {

    public static final String EXTRA_SITE = "com.ziad.dtuportal.SITE";
    /** Set by the update notification: open straight into the update prompt. */
    public static final String EXTRA_UPDATE = "com.ziad.dtuportal.UPDATE_PROMPT";
    /** Which section of the bar to open, when another screen asks for one. */
    public static final String EXTRA_TAB = "com.ziad.dtuportal.TAB";
    /** Where a tapped notification wants the app to land: "update" or "notices". */
    public static final String EXTRA_ROUTE = "com.ziad.dtuportal.ROUTE";
    /** A saved date to highlight on Dates, set from a reminder or the notices list. */
    public static final String EXTRA_FOCUS_DATE = "com.ziad.dtuportal.FOCUS_DATE";

    private static final String KEY_SITE1 = "site1";
    private static final String KEY_SITE2 = "site2";
    /** The quick tiles keep their own zoom, mode and analytics, apart from the platform itself. */
    private static final String KEY_FILES = "files";
    private static final String KEY_EXAMS = "exams";
    private static final String KEY_HOMEWORK = "homework";

    private static final String PREFS = "dtu_portal_prefs";
    private static final String STATE_TAB = "open_tab";

    private TextView langEn;
    private TextView langAr;
    private View drawerPanel;
    private View drawerScrim;
    private View navHolder;
    private boolean drawerOpen;
    private FrameLayout tabContent;
    private View homeTab;
    private View datesTab;
    private View settingsTab;
    private int currentTab = Nav.TAB_HOME;

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleManager.wrap(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        Motion.apply(this);
        Glass.apply(this);
        FirstRunNotice.showIfNeeded(this);

        langEn = (TextView) findViewById(R.id.lang_en);
        langAr = (TextView) findViewById(R.id.lang_ar);
        drawerPanel = findViewById(R.id.drawer_panel);
        // A drawer, not a second screen: at most 300dp, and always enough of the app left beside it
        // that it reads as a panel over the app. A large system font still has room for the longest
        // label without wrapping under the icon.
        if (drawerPanel != null) {
            float density = getResources().getDisplayMetrics().density;
            int screen = getResources().getDisplayMetrics().widthPixels;
            int wanted = Math.min(screen - Math.round(88 * density), Math.round(300 * density));
            ViewGroup.LayoutParams lp = drawerPanel.getLayoutParams();
            lp.width = wanted;
            drawerPanel.setLayoutParams(lp);
        }
        drawerScrim = findViewById(R.id.drawer_scrim);
        navHolder = findViewById(R.id.nav_holder);
        tabContent = (FrameLayout) findViewById(R.id.tab_content);
        homeTab = findViewById(R.id.home_scroll);
        if (savedInstanceState != null) {
            currentTab = savedInstanceState.getInt(STATE_TAB, Nav.TAB_HOME);
        }

        // The bar carries the app's own sections; the portal lives in quick access. It sits
        // outside the content area, so changing section never moves it.
        Nav.bind(this, currentTab);

        findViewById(R.id.btn_menu).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setDrawer(!drawerOpen);
            }
        });
        drawerScrim.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setDrawer(false);
            }
        });
        findViewById(R.id.btn_bell).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openNotices();
            }
        });

        // 1. Services: the two portals, then the app's own files section.
        card(R.id.row_platform, new Runnable() {
            @Override
            public void run() {
                openSite(getString(R.string.site1_title), getString(R.string.site1_url), KEY_SITE1);
            }
        });
        card(R.id.row_haytham, new Runnable() {
            @Override
            public void run() {
                openSite(getString(R.string.site2_title), getString(R.string.site2_url), KEY_SITE2);
            }
        });

        // 2. Quick access: the portal pages that are not the two portals above.
        portalTile(R.id.qa_files, R.string.qa_files, R.string.url_files, KEY_FILES);
        portalTile(R.id.qa_exams, R.string.qa_exams, R.string.url_exams, KEY_EXAMS);
        portalTile(R.id.qa_homework, R.string.qa_homework, R.string.url_homework, KEY_HOMEWORK);

        findViewById(R.id.row_files).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, FilesActivity.class));
            }
        });

        // 3. The app's own shortcuts.
        card(R.id.row_dates, new Runnable() {
            @Override
            public void run() {
                showTab(Nav.TAB_DATES);
            }
        });
        card(R.id.row_suggestions, new Runnable() {
            @Override
            public void run() {
                startActivity(new Intent(MainActivity.this, SuggestionsActivity.class));
            }
        });

        drawerRow(R.id.drawer_site1, new Runnable() {
            @Override
            public void run() {
                openSite(getString(R.string.site1_title), getString(R.string.site1_url), KEY_SITE1);
            }
        });
        drawerRow(R.id.drawer_site2, new Runnable() {
            @Override
            public void run() {
                openSite(getString(R.string.site2_title), getString(R.string.site2_url), KEY_SITE2);
            }
        });
        drawerRow(R.id.drawer_notices, new Runnable() {
            @Override
            public void run() {
                openNotices();
            }
        });
        drawerRow(R.id.drawer_dates, new Runnable() {
            @Override
            public void run() {
                showTab(Nav.TAB_DATES);
            }
        });
        drawerRow(R.id.drawer_suggestions, new Runnable() {
            @Override
            public void run() {
                startActivity(new Intent(MainActivity.this, SuggestionsActivity.class));
            }
        });
        drawerRow(R.id.drawer_settings, new Runnable() {
            @Override
            public void run() {
                showTab(Nav.TAB_SETTINGS);
            }
        });
        drawerRow(R.id.drawer_about, new Runnable() {
            @Override
            public void run() {
                startActivity(new Intent(MainActivity.this, AboutActivity.class));
            }
        });
        drawerRow(R.id.drawer_website, new Runnable() {
            @Override
            public void run() {
                openWebsite();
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

        String version = getString(R.string.footer_note, UpdateChecker.displayVersion(this));
        ((TextView) findViewById(R.id.footer)).setText(version);
        ((TextView) findViewById(R.id.drawer_version)).setText(
                getString(R.string.drawer_version, UpdateChecker.displayVersion(this)));
        ((TextView) findViewById(R.id.drawer_footer)).setText(version);

        paintLanguageSwitch();
        parkDrawer();
        bindDrawerSwipe();

        if (savedInstanceState == null) {
            String site = getIntent().getStringExtra(EXTRA_SITE);
            if ("1".equals(site)) {
                openSite(getString(R.string.site1_title), getString(R.string.site1_url), KEY_SITE1);
            } else if ("2".equals(site)) {
                openSite(getString(R.string.site2_title), getString(R.string.site2_url), KEY_SITE2);
            }
            long focus = getIntent().getLongExtra(EXTRA_FOCUS_DATE, 0L);
            if (focus != 0L) {
                DatesScreen.setFocus(focus);
            }
            int wanted = getIntent().getIntExtra(EXTRA_TAB, Nav.TAB_HOME);
            if (wanted != currentTab) {
                showTab(wanted, false);
            }
            routeFrom(getIntent());
        } else if (currentTab != Nav.TAB_HOME) {
            // Coming back from a relaunch (language or appearance change): reopen the same
            // section instead of dropping him on Home.
            showTab(currentTab, false);
        }


        // Best effort only: a failed check changes nothing about how the app works.
        UpdateChecker.checkOnLaunch(this);
        // Android decides when this runs; the app never holds a wake lock for it.
        UpdateJobService.schedule(this);
        // Alarms are cheap to re-arm and this also repairs anything lost to a reboot.
        SeedDates.apply(this);
        Dates.scheduleAll(this);
        askForPermissions();
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (AppLock.needsUnlock(this)) {
            startActivity(new Intent(this, LockActivity.class));
            finish();
            return;
        }
        if (UpdateGate.enforce(this)) {
            // The forced-update screen is in front; nothing else belongs on this one.
            return;
        }
        if (getIntent().getBooleanExtra(EXTRA_UPDATE, false)) {
            // He tapped the update notification: open the update flow, not the Home page.
            getIntent().removeExtra(EXTRA_UPDATE);
            UpdateChecker.showUpdateFlow(this);
            return;
        }
        if (UpdateChecker.hasPending(this)) {
            UpdateChecker.promptPending(this);
        } else if (UpdateChecker.backgroundCheckDue(this)) {
            // Same 20-minute rule as the background job, so opening the app is enough.
            UpdateChecker.checkOnLaunch(this);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        UpdateGate.enforce(this);
        // Inside a mandatory update's 24 hours: say how long is left, once per run.
        UpdateChecker.warnMandatory(this);
        // Picks up a translucency change made in Settings without a relaunch.
        Glass.apply(this, viewFor(currentTab));
        Nav.settle(this, currentTab);
        refreshTab(currentTab);
        paintBell();
        // Cheap and gated: at most one Drive listing per six hours, on a worker.
        NewFiles.check(this);
    }

    @Override
    public void onBackPressed() {
        if (drawerOpen) {
            setDrawer(false);
            return;
        }
        if (currentTab != Nav.TAB_HOME) {
            showTab(Nav.TAB_HOME);
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        // The widget's two shortcut taps arrive here when the app is already in recents.
        String site = intent.getStringExtra(EXTRA_SITE);
        if ("1".equals(site)) {
            intent.removeExtra(EXTRA_SITE);
            openSite(getString(R.string.site1_title), getString(R.string.site1_url), KEY_SITE1);
            return;
        } else if ("2".equals(site)) {
            intent.removeExtra(EXTRA_SITE);
            openSite(getString(R.string.site2_title), getString(R.string.site2_url), KEY_SITE2);
            return;
        }
        long focus = intent.getLongExtra(EXTRA_FOCUS_DATE, 0L);
        if (focus != 0L) {
            DatesScreen.setFocus(focus);
        }
        int wanted = intent.getIntExtra(EXTRA_TAB, -1);
        if (wanted >= 0) {
            showTab(wanted);
        } else if (focus != 0L) {
            showTab(Nav.TAB_DATES);
        }
        routeFrom(intent);
        if (intent.getBooleanExtra(EXTRA_UPDATE, false)) {
            // The app was already running when the notification was tapped.
            intent.removeExtra(EXTRA_UPDATE);
            if (!UpdateGate.enforce(this)) {
                UpdateChecker.showUpdateFlow(this);
            }
        }
    }

    /**
     * A tapped notification says what it was about, and the app opens that. A message with no
     * marker, or one this build does not know, simply leaves the app on Home - a tap can never
     * land on a blank screen.
     */
    private void routeFrom(Intent intent) {
        if (intent == null) {
            return;
        }
        String route = intent.getStringExtra(EXTRA_ROUTE);
        if (route == null) {
            return;
        }
        intent.removeExtra(EXTRA_ROUTE);
        // Its own sections are switched in place; anything else is opened as its own screen.
        if (Routes.PLATFORM.equals(route)) {
            openSite(getString(R.string.site1_title), getString(R.string.site1_url), KEY_SITE1);
        } else if (Routes.HAITHAM.equals(route)) {
            openSite(getString(R.string.site2_title), getString(R.string.site2_url), KEY_SITE2);
        } else if (Routes.DATES.equals(route)) {
            showTab(Nav.TAB_DATES);
        } else if (Routes.SETTINGS.equals(route)) {
            showTab(Nav.TAB_SETTINGS);
        } else if (Routes.HOME.equals(route)) {
            showTab(Nav.TAB_HOME);
        } else {
            Routes.open(this, route);
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_TAB, currentTab);
    }

    /**
     * Opens a section in place. The bar lives outside the content area, so it stays exactly
     * where it is; only the page behind it fades out and the new one fades in, with a short
     * slide in the reading direction.
     */
    void showTab(int tab) {
        showTab(tab, true);
    }

    private void showTab(int tab, boolean animate) {
        final View incoming = viewFor(tab);
        if (incoming == null || tabContent == null) {
            return;
        }
        if (tab == currentTab && incoming.getParent() == tabContent) {
            refreshTab(tab);
            return;
        }
        int direction = tab > currentTab ? 1 : -1;
        currentTab = tab;
        Nav.paint(this, tab);
        Analytics.screen(this, tabName(tab));

        float density = getResources().getDisplayMetrics().density;
        boolean rtl = getResources().getConfiguration().getLayoutDirection()
                == View.LAYOUT_DIRECTION_RTL;
        // The new page follows the reading direction, a few dp only: the change should read as
        // the content behind the bar moving, not as the screen sliding.
        float distance = (rtl ? -direction : direction) * 14f * density;

        final View[] leaving = new View[tabContent.getChildCount()];
        int count = 0;
        for (int i = 0; i < tabContent.getChildCount(); i++) {
            View child = tabContent.getChildAt(i);
            if (child != incoming) {
                leaving[count++] = child;
            }
        }
        if (incoming.getParent() == null) {
            tabContent.addView(incoming, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        incoming.animate().cancel();
        if (animate) {
            incoming.setAlpha(0f);
            incoming.setTranslationX(distance);
            incoming.animate().alpha(1f).translationX(0f).setDuration(190)
                    .withLayer()
                    .setInterpolator(new DecelerateInterpolator(1.4f)).start();
        } else {
            incoming.setAlpha(1f);
            incoming.setTranslationX(0f);
        }
        for (int i = 0; i < count; i++) {
            final View child = leaving[i];
            child.animate().cancel();
            child.setAlpha(1f);
            child.setTranslationX(0f);
            if (!animate) {
                tabContent.removeView(child);
                continue;
            }
            child.animate().alpha(0f).translationX(-distance * 0.6f).setDuration(130)
                    .withLayer()
                    .setInterpolator(new AccelerateInterpolator())
                    .withEndAction(new Runnable() {
                        @Override
                        public void run() {
                            tabContent.removeView(child);
                            child.setAlpha(1f);
                            child.setTranslationX(0f);
                        }
                    }).start();
        }
        refreshTab(tab);
        // Repaint the glass of the page that just arrived and aim the bar's blur at it.
        Glass.apply(this, incoming);
    }

    /** The name a screen reports under, in English, so the counts stay comparable. */
    private static String tabName(int tab) {
        if (tab == Nav.TAB_DATES) {
            return "dates";
        }
        if (tab == Nav.TAB_SETTINGS) {
            return "settings";
        }
        return "home";
    }

    /** The page for a section, built the first time it is opened and kept afterwards. */
    private View viewFor(int tab) {
        if (tab == Nav.TAB_DATES) {
            if (datesTab == null) {
                datesTab = DatesScreen.create(this);
            }
            return datesTab;
        }
        if (tab == Nav.TAB_SETTINGS) {
            if (settingsTab == null) {
                settingsTab = SettingsScreen.create(this);
            }
            return settingsTab;
        }
        return homeTab;
    }

    /** Redraws the section that is on screen from what is saved now. */
    private void refreshTab(int tab) {
        if (tab == Nav.TAB_DATES) {
            DatesScreen.refresh(this, datesTab);
        } else if (tab == Nav.TAB_SETTINGS) {
            SettingsScreen.refresh(this, settingsTab);
        }
    }

    private void portalTile(int id, final int titleRes, final int urlRes, final String key) {
        View tile = findViewById(id);
        if (tile == null) {
            return;
        }
        tile.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openSite(getString(titleRes), getString(urlRes), key);
            }
        });
    }

    private void card(int id, final Runnable action) {
        View view = findViewById(id);
        if (view == null) {
            return;
        }
        view.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                action.run();
            }
        });
    }


    private void drawerRow(int id, final Runnable action) {
        View row = findViewById(id);
        if (row == null) {
            return;
        }
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setDrawer(false);
                v.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        action.run();
                    }
                }, 140);
            }
        });
    }

    private void openNotices() {
        startActivity(new Intent(this, NotificationsActivity.class));
    }

    /** How far off-screen the panel rests: it lives on the edge the language reads from. */
    private float drawerHidden() {
        float width = drawerPanel.getWidth() > 0
                ? drawerPanel.getWidth() : 296f * getResources().getDisplayMetrics().density;
        boolean rtl = LocaleManager.AR.equals(LocaleManager.getLanguage(this));
        return rtl ? width : -width;
    }

    /** Slides the panel in from whichever edge the language reads from. */
    private void setDrawer(boolean open) {
        drawerOpen = open;
        drawerPanel.animate().cancel();
        drawerPanel.animate().translationX(open ? 0f : drawerHidden()).setDuration(180)
                .withLayer().start();
        if (open) {
            drawerScrim.setAlpha(1f);
            drawerScrim.setVisibility(View.VISIBLE);
        } else {
            drawerScrim.setVisibility(View.GONE);
            drawerScrim.setAlpha(1f);
        }
        // The drawer owns the screen: the bar must not peek out beside it or wash out under the scrim.
        if (navHolder != null) {
            navHolder.setVisibility(open ? View.GONE : View.VISIBLE);
        }
        if (!open) {
            // The bar was hidden while the drawer was out, so put the lens back where it belongs.
            Nav.settle(this, currentTab);
        }
    }

    /**
     * Rests the panel off-screen. It waits for the panel's real width: parking it before the first
     * layout used a guessed width, which could leave a sliver of the drawer showing on the edge.
     */
    private void parkDrawer() {
        drawerPanel.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                if (drawerPanel.getWidth() <= 0) {
                    return;
                }
                drawerPanel.removeOnLayoutChangeListener(this);
                if (!drawerOpen) {
                    drawerPanel.setTranslationX(drawerHidden());
                }
            }
        });
    }

    /**
     * A sideways drag from the drawer's own edge opens it, and the same drag back closes it.
     * The edge follows the language, because the panel does: Arabic keeps it on the right, where
     * the reading starts, and English on the left.
     */
    private void bindDrawerSwipe() {
        View root = findViewById(R.id.main_root);
        if (!(root instanceof SwipeRoot)) {
            return;
        }
        ((SwipeRoot) root).setCallback(new SwipeRoot.Callback() {
            @Override
            public boolean canPull(float x, float y) {
                if (drawerPanel == null) {
                    return false;
                }
                if (drawerOpen) {
                    return true;
                }
                float edge = Math.max(32f * getResources().getDisplayMetrics().density, 32f);
                int screen = getResources().getDisplayMetrics().widthPixels;
                return drawerSideIsRight() ? x >= screen - edge : x <= edge;
            }

            @Override
            public boolean pullsDrawer(float dx) {
                boolean inwards = drawerSideIsRight() ? dx < 0f : dx > 0f;
                return drawerOpen ? !inwards : inwards;
            }

            @Override
            public void onDragStart() {
                drawerPanel.animate().cancel();
                drawerScrim.setAlpha(drawerOpen ? 1f : 0f);
                drawerScrim.setVisibility(View.VISIBLE);
                if (navHolder != null) {
                    navHolder.setVisibility(View.GONE);
                }
            }

            @Override
            public void onDrag(float dx) {
                float hidden = drawerHidden();
                float base = drawerOpen ? 0f : hidden;
                float low = Math.min(0f, hidden);
                float high = Math.max(0f, hidden);
                float x = Math.max(low, Math.min(high, base + dx));
                drawerPanel.setTranslationX(x);
                drawerScrim.setAlpha(hidden == 0f ? 1f
                        : Math.max(0f, Math.min(1f, 1f - Math.abs(x) / Math.abs(hidden))));
            }

            @Override
            public void onDragEnd(float velocityX) {
                float hidden = drawerHidden();
                float progress = hidden == 0f ? 1f
                        : 1f - Math.abs(drawerPanel.getTranslationX()) / Math.abs(hidden);
                boolean inwards = drawerSideIsRight() ? velocityX < -900f : velocityX > 900f;
                boolean fling = drawerOpen ? !inwards : inwards;
                setDrawer(fling || progress > 0.45f);
            }
        });
    }

    /** True when the drawer lives on the right, which is where Arabic starts reading. */
    private boolean drawerSideIsRight() {
        return LocaleManager.AR.equals(LocaleManager.getLanguage(this));
    }

    /** Opens the app's page in the phone's own browser, never inside the app. */
    private void openWebsite() {
        Intent intent = new Intent(Intent.ACTION_VIEW,
                android.net.Uri.parse(getString(R.string.website_url)));
        try {
            startActivity(intent);
        } catch (android.content.ActivityNotFoundException ignored) {
            Toast.makeText(this, R.string.link_blocked, Toast.LENGTH_LONG).show();
        }
    }

    /** How many notices he has not opened, on the bell. */
    private void paintBell() {
        TextView count = (TextView) findViewById(R.id.bell_count);
        if (count == null) {
            return;
        }
        int unread = NoticeLog.unreadCount(this);
        if (unread <= 0) {
            count.setVisibility(View.GONE);
        } else {
            count.setVisibility(View.VISIBLE);
            count.setText(getString(R.string.notices_unread, unread > 99 ? 99 : unread));
        }
    }

    /**
     * The first open of this version asks for the two permissions the app leans on, each
     * behind a sentence that says what it is for. Asked once, never repeated.
     */
    private void askForPermissions() {
        Permissions.firstRun(this);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                          int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == Permissions.REQUEST_NOTIFICATIONS) {
            Permissions.afterNotificationRequest(this);
        }
    }

    private void openSite(String title, String url, String key) {
        Analytics.portal(this, key);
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

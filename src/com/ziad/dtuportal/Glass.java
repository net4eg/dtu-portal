package com.ziad.dtuportal;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.view.View;
import android.view.ViewGroup;

/**
 * The one glass setting behind every surface in the app.
 *
 * Three levels. SOLID is a flat fill. LIGHT and FULL are real glass: a translucent surface with a
 * border and a top gloss, drawn over a live blurred backdrop wherever something can pass behind it
 * (the bar, the drawer). The backdrop is re-drawn from the content every frame by BlurBackdrop, so
 * it cannot drift and it follows a scroll.
 *
 * One rule decides whether a phone gets glass at all, and it lives here: it needs Android 12, which
 * is the first version that can blur a live view, and at least 4 GB of RAM, because the backdrop is
 * redrawn every frame. When either fails the whole app uses the solid surface and Settings says the
 * phone does not support glass, rather than offering a setting that cannot take effect.
 */
final class Glass {

    static final int SOLID = 0;
    static final int LIGHT = 1;
    static final int FULL = 2;

    private static final String PREFS = "dtu_portal_prefs";
    private static final String KEY_LEVEL = "glass_level";

    /** Below this much RAM the per-frame backdrop costs more than the look is worth. */
    private static final long MIN_RAM_BYTES = 4L * 1024L * 1024L * 1024L;

    private static final int[] CARD_FILL = {
            R.color.glass_card_solid, R.color.glass_card_light, R.color.glass_card_full};
    private static final int[] NAV_FILL = {
            R.color.glass_nav_solid, R.color.glass_nav_light, R.color.glass_nav_full};
    private static final int[] DRAWER_FILL = {
            R.color.drawer_fill_solid, R.color.drawer_fill_light, R.color.drawer_fill_full};
    private static final int[] STROKE = {
            R.color.glass_stroke_solid, R.color.glass_stroke_light, R.color.glass_stroke_full};
    private static final int[] GLOSS_TOP = {
            0, R.color.glass_gloss_light_top, R.color.glass_gloss_full_top};
    private static final int[] GLOSS_MID = {
            0, R.color.glass_gloss_light_mid, R.color.glass_gloss_full_mid};
    private static final float[] BLUR_DP = {0f, 22f, 36f};

    private Glass() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static int level(Context context) {
        int value = prefs(context).getInt(KEY_LEVEL, FULL);
        if (value < SOLID || value > FULL) {
            value = FULL;
        }
        // A phone that cannot draw glass keeps the plain surface, whatever the stored choice says.
        if (!deviceSupports(context)) {
            return SOLID;
        }
        return value;
    }

    /**
     * The one test for glass on this phone: Android 12 or newer, and at least 4 GB of RAM. A phone
     * whose memory cannot be read keeps the glass it would otherwise have had.
     */
    static boolean deviceSupports(Context context) {
        if (context == null || !BlurBackdrop.supported()) {
            return false;
        }
        try {
            ActivityManager manager =
                    (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (manager == null) {
                return true;
            }
            ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
            manager.getMemoryInfo(info);
            return info.totalMem >= MIN_RAM_BYTES;
        } catch (Throwable ignored) {
            return true;
        }
    }

    static void set(Context context, int level) {
        if (!deviceSupports(context)) {
            return;
        }
        prefs(context).edit().putInt(KEY_LEVEL, level).apply();
    }

    /** True when this phone can blur live content, so the surfaces are real glass. */
    static boolean isBlurAvailable() {
        return BlurBackdrop.supported();
    }

    /** Repaints every glass surface in this screen. Safe to call more than once. */
    static void apply(Activity activity) {
        if (activity == null) {
            return;
        }
        apply(activity, contentOf(activity.getWindow().getDecorView()));
    }

    /**
     * Repaints every glass surface and points the bar's backdrop at this content. A screen that
     * holds more than one section passes the one it is showing, so the bar blurs what is behind
     * it right now.
     */
    static void apply(Activity activity, View contentRoot) {
        if (activity == null) {
            return;
        }
        int level = level(activity);
        Resources res = activity.getResources();
        paint(activity.getWindow().getDecorView(), level,
                res.getDisplayMetrics().density, res, activity.getTheme());
        View content = contentOf(contentRoot);
        if (content == null) {
            content = contentRoot;
        }
        bind(activity, R.id.nav_backdrop, content, 26, level);
        bind(activity, R.id.drawer_backdrop, content, 0, level);
    }


    /**
     * Paints the glass surfaces inside a tree that is not an activity's content, such as a
     * dialog's layout, using the same level the rest of the app is set to.
     */
    static void paint(View root) {
        if (root == null || root.getContext() == null) {
            return;
        }
        android.content.Context context = root.getContext();
        paint(root, level(context), context.getResources().getDisplayMetrics().density,
                context.getResources(), context.getTheme());
    }

    /** Blurs whatever sits behind a dialog window, so a dialog reads as glass too. */
    static void glassDialog(android.app.Dialog dialog) {
        if (dialog == null || !isBlurAvailable()) {
            return;
        }
        android.view.Window window = dialog.getWindow();
        if (window == null) {
            return;
        }
        float density = dialog.getContext().getResources().getDisplayMetrics().density;
        window.setBackgroundBlurRadius(Math.round(24 * density));
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
    }

    private static View contentOf(View root) {
        if (root == null) {
            return null;
        }
        int[] ids = {R.id.home_scroll, R.id.dates_scroll, R.id.settings_scroll};
        for (int id : ids) {
            View view = root.findViewById(id);
            if (view != null) {
                return view;
            }
        }
        return null;
    }

    /** The compact badge uses the same glass fill, lip and blur as other surfaces. */
    static Drawable badgeSurface(Context context, int level) {
        Resources res = context.getResources();
        return surface(res, context.getTheme(), NAV_FILL[level], STROKE[level],
                100, level, res.getDisplayMetrics().density);
    }

    static Drawable badgeOutline(Context context, int level, int outline) {
        Resources res = context.getResources();
        GradientDrawable shape = new GradientDrawable();
        float density = res.getDisplayMetrics().density;
        shape.setColor(res.getColor(NAV_FILL[level], context.getTheme()));
        shape.setCornerRadius(100 * density);
        shape.setStroke(Math.max(1, Math.round(density)), outline);
        return shape;
    }

    static void bindBadgeBackdrop(BlurBackdrop backdrop, View source, int level) {
        bindBackdrop(backdrop, source, 100, level);
    }

    private static void bind(Activity activity, int id, View source, int cornerDp, int level) {
        View view = activity.findViewById(id);
        if (!(view instanceof BlurBackdrop)) {
            return;
        }
        bindBackdrop((BlurBackdrop) view, source, cornerDp, level);
    }

    private static void bindBackdrop(BlurBackdrop backdrop, View source, int cornerDp, int level) {
        if (!BlurBackdrop.supported() || level == SOLID || source == null) {
            backdrop.setVisibility(View.GONE);
            return;
        }
        backdrop.setVisibility(View.VISIBLE);
        backdrop.setShape(cornerDp, BLUR_DP[level]);
        backdrop.setSource(source);
        backdrop.invalidate();
    }

    private static void paint(View view, int level, float density, Resources res,
                              Resources.Theme theme) {
        Object tag = view.getTag();
        if (tag instanceof String) {
            String name = (String) tag;
            if ("glass_card".equals(name)) {
                view.setBackground(surface(res, theme, CARD_FILL[level], STROKE[level],
                        20, level, density));
            } else if ("glass_card_lg".equals(name)) {
                // The settings cards: same glass, a slightly softer corner than the rest.
                view.setBackground(surface(res, theme, CARD_FILL[level], STROKE[level],
                        24, level, density));
            } else if ("glass_top".equals(name)) {
                view.setBackground(surface(res, theme, NAV_FILL[level], STROKE[level],
                        24, level, density));
            } else if ("glass_nav".equals(name)) {
                view.setBackground(navSurface(res, theme, level, density));
            } else if ("glass_drawer".equals(name)) {
                // The drawer: the level's own fill, flat and full height, over the blurred page
                // behind it. Heavy enough that the labels never fight the content underneath.
                view.setBackground(panel(res, theme, DRAWER_FILL[level]));
            } else if ("glass_panel".equals(name)) {
                // A full-height panel: the level's fill, flat, with no rounding and no border.
                view.setBackground(panel(res, theme, NAV_FILL[level]));
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                paint(group.getChildAt(i), level, density, res, theme);
            }
        }
    }

    /**
     * The floating bar's surface: the liquid-glass look, which is the level's fill with a specular
     * rim, a sheen and an inner shadow drawn over it. SOLID stays a flat fill, so a phone without
     * glass support gets exactly what it had.
     */
    private static Drawable navSurface(Resources res, Resources.Theme theme, int level,
                                       float density) {
        int fill = res.getColor(NAV_FILL[level], theme);
        if (level == SOLID) {
            GradientDrawable base = new GradientDrawable();
            base.setShape(GradientDrawable.RECTANGLE);
            base.setColor(fill);
            base.setCornerRadius(26 * density);
            base.setStroke(Math.max(1, Math.round(density)),
                    res.getColor(STROKE[level], theme));
            return base;
        }
        int bottom = android.graphics.Color.argb(
                Math.round(android.graphics.Color.alpha(fill) * 0.82f),
                android.graphics.Color.red(fill),
                android.graphics.Color.green(fill),
                android.graphics.Color.blue(fill));
        return new LiquidGlass(26, density, LiquidGlass.top(fill), bottom,
                res.getColor(R.color.nav_spec_top, theme),
                res.getColor(R.color.nav_spec_bottom, theme),
                res.getColor(R.color.nav_shadow, theme));
    }

    /** The plain fill a full-height panel uses: only the colour for the level, nothing drawn on top. */
    private static Drawable panel(Resources res, Resources.Theme theme, int fillId) {
        GradientDrawable fill = new GradientDrawable();
        fill.setShape(GradientDrawable.RECTANGLE);
        fill.setColor(res.getColor(fillId, theme));
        return fill;
    }

    private static Drawable surface(Resources res, Resources.Theme theme, int fillId, int strokeId,
                                    int radiusDp, int level, float density) {
        float radius = radiusDp * density;
        GradientDrawable base = new GradientDrawable();
        base.setShape(GradientDrawable.RECTANGLE);
        base.setColor(res.getColor(fillId, theme));
        base.setCornerRadius(radius);
        base.setStroke(Math.max(1, Math.round(density)), res.getColor(strokeId, theme));
        if (level == SOLID) {
            return base;
        }
        int[] gloss = {
                res.getColor(GLOSS_TOP[level], theme),
                res.getColor(GLOSS_MID[level], theme),
                0x00FFFFFF};
        GradientDrawable shine = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, gloss);
        shine.setShape(GradientDrawable.RECTANGLE);
        shine.setCornerRadius(radius);
        return new LayerDrawable(new Drawable[]{base, shine});
    }
}

package com.ziad.dtuportal;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Intent;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The app's own sections in the bottom bar. Portal pages live in quick access instead.
 *
 * <p>The bar is one floating glass pill. The open section sits in a sky-blue capsule, the lens,
 * which is a single view: a tap starts one animation that slides and resizes the lens and resizes
 * the three items around it together, so the selection travels instead of jumping or fading.
 * The bar keeps the app's one glass setting, Solid, Light or Full, and the lens rides on top of
 * whichever surface that setting draws.
 */
final class Nav {

    static final int TAB_HOME = 0;
    static final int TAB_DATES = 1;
    static final int TAB_SETTINGS = 2;

    private static final int[] ITEMS = {R.id.nav_home, R.id.nav_dates, R.id.nav_settings};
    private static final int[] ICONS = {R.id.nav_home_icon, R.id.nav_dates_icon,
            R.id.nav_settings_icon};
    private static final int[] LABELS = {R.id.nav_home_label, R.id.nav_dates_label,
            R.id.nav_settings_label};
    /** The icon-and-name block inside each tab: the lens wraps this, not the whole third. */
    private static final int[] INNER = {R.id.nav_home_inner, R.id.nav_dates_inner,
            R.id.nav_settings_inner};

    private static final long MORPH_MS = 280L;
    /** Room a tab name may take before it is shrunk, so the bar stays a bar on any phone. */
    private static final float LABEL_ROOM_DP = 96f;
    private static final PathInterpolator EASE = new PathInterpolator(0.2f, 0f, 0f, 1f);
    /** Only one lens animation may run; a second tap replaces the first instead of fighting it. */
    private static ValueAnimator running;

    private Nav() {
    }

    /** Wires the three bar items on any screen that shows the bar, then marks the open one. */
    static void bind(Activity activity, int selected) {
        final Activity host = activity;
        for (int i = 0; i < ITEMS.length; i++) {
            final int tab = i;
            View item = activity.findViewById(ITEMS[i]);
            if (item == null) {
                continue;
            }
            item.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    open(host, tab);
                }
            });
            // Holding a tab lifts the bar instead of opening it; a short tap still opens it.
            // The whole holder moves, so the blurred backdrop travels with the pill.
            View bar = activity.findViewById(R.id.nav_holder);
            if (bar != null) {
                final Activity screen = activity;
                final int index = tab;
                item.setOnTouchListener(new Elastic(activity, bar, item, new Runnable() {
                    @Override
                    public void run() {
                        open(screen, index);
                    }
                }));
            }
        }
        apply(activity, selected, false);
    }

    /** Marks the open section, moving the lens there. */
    static void paint(Activity activity, int selected) {
        apply(activity, selected, true);
    }

    /** Puts the lens where it belongs without animating, for a screen that is being redrawn. */
    static void settle(Activity activity, int selected) {
        apply(activity, selected, false);
    }

    private static void apply(final Activity activity, final int selected, final boolean animate) {
        final ViewGroup bar = (ViewGroup) activity.findViewById(R.id.nav_bar);
        final View lens = activity.findViewById(R.id.nav_lens);
        final View shell = activity.findViewById(R.id.nav_shell);
        if (bar == null || lens == null || shell == null) {
            return;
        }
        final View[] blocks = new View[INNER.length];
        final int[] before = new int[INNER.length];
        for (int i = 0; i < INNER.length; i++) {
            blocks[i] = activity.findViewById(INNER[i]);
            before[i] = blocks[i] == null ? 0 : blocks[i].getWidth();
            boolean on = i == selected;
            if (blocks[i] != null) {
                // Back to the natural width, so the layout pass gives the true new sizes.
                ViewGroup.LayoutParams lp = blocks[i].getLayoutParams();
                if (lp != null) {
                    lp.width = ViewGroup.LayoutParams.WRAP_CONTENT;
                    blocks[i].setLayoutParams(lp);
                }
            }
            int color = activity.getResources().getColor(
                    on ? R.color.sky_on : R.color.nav_icon_idle, activity.getTheme());
            TextView label = (TextView) activity.findViewById(LABELS[i]);
            if (label != null) {
                label.setVisibility(on ? View.VISIBLE : View.GONE);
                label.setTextColor(color);
            }
            ImageView icon = (ImageView) activity.findViewById(ICONS[i]);
            if (icon != null) {
                icon.setColorFilter(color, PorterDuff.Mode.SRC_IN);
            }
        }
        fitLabel(activity, selected, bar);

        final Rect lensBefore = new Rect(lens.getLeft(), lens.getTop(),
                lens.getRight(), lens.getBottom());
        if (!animate && bar.isLaidOut()) {
            // Nothing changed shape, so the geometry is already right: place the lens on the next
            // loop instead of waiting for a layout that may never come.
            bar.post(new Runnable() {
                @Override
                public void run() {
                    if (blocks[selected] != null && blocks[selected].getWidth() > 0) {
                        place(lens, boundsIn(blocks[selected], shell));
                    }
                }
            });
            return;
        }
        bar.getViewTreeObserver().addOnGlobalLayoutListener(
                new ViewTreeObserver.OnGlobalLayoutListener() {
                    @Override
                    public void onGlobalLayout() {
                        bar.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                        if (blocks[selected] == null || blocks[selected].getWidth() == 0) {
                            return;
                        }
                        final int[] after = new int[INNER.length];
                        for (int i = 0; i < INNER.length; i++) {
                            after[i] = blocks[i] == null ? 0 : blocks[i].getWidth();
                        }
                        final Rect lensAfter = boundsIn(blocks[selected], shell);
                        if (!animate || before[selected] == 0 || lensBefore.width() == 0) {
                            place(lens, lensAfter);
                            return;
                        }
                        // Hold the old widths for the first frame so nothing jumps, then one
                        // animation drives the lens and the three blocks to the new layout.
                        for (int i = 0; i < INNER.length; i++) {
                            setWidth(blocks[i], before[i]);
                        }
                        if (running != null) {
                            running.cancel();
                        }
                        ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
                        running = animator;
                        animator.setDuration(MORPH_MS);
                        animator.setInterpolator(EASE);
                        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                            @Override
                            public void onAnimationUpdate(ValueAnimator animation) {
                                float t = (Float) animation.getAnimatedValue();
                                for (int i = 0; i < INNER.length; i++) {
                                    setWidth(blocks[i], Math.round(
                                            before[i] + (after[i] - before[i]) * t));
                                }
                                place(lens, lerp(lensBefore, lensAfter, t));
                            }
                        });
                        animator.start();
                    }
                });
    }

    /** Where a block sits inside the bar, so the lens lines up with it in either language. */
    private static Rect boundsIn(View view, View root) {
        int[] here = new int[2];
        int[] there = new int[2];
        view.getLocationInWindow(here);
        root.getLocationInWindow(there);
        int left = here[0] - there[0];
        int top = here[1] - there[1];
        return new Rect(left, top, left + view.getWidth(), top + view.getHeight());
    }

    private static void setWidth(View view, int width) {
        if (view == null) {
            return;
        }
        ViewGroup.LayoutParams lp = view.getLayoutParams();
        if (lp == null || lp.width == width) {
            return;
        }
        lp.width = width;
        view.setLayoutParams(lp);
    }

    private static Rect lerp(Rect from, Rect to, float t) {
        return new Rect(
                Math.round(from.left + (to.left - from.left) * t),
                Math.round(from.top + (to.top - from.top) * t),
                Math.round(from.right + (to.right - from.right) * t),
                Math.round(from.bottom + (to.bottom - from.bottom) * t));
    }

    /**
     * A name that does not fit is a broken name, and a name wider than its third of the bar would
     * push into the next tab. Shrink it to the room the third really has: the bar's width when it
     * is laid out, and the screen's width before that, so the first frame is right too.
     */
    private static void fitLabel(Activity activity, int selected, View bar) {
        TextView label = (TextView) activity.findViewById(LABELS[selected]);
        if (label == null) {
            return;
        }
        label.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13f);
        CharSequence text = label.getText();
        if (text == null || text.length() == 0) {
            return;
        }
        float density = activity.getResources().getDisplayMetrics().density;
        float barWidth = bar != null && bar.getWidth() > 0
                ? bar.getWidth()
                : activity.getResources().getDisplayMetrics().widthPixels - 32f * density;
        // 6dp of bar padding on each side, then a third of what is left, minus the icon, the gap
        // and the block's own padding.
        float third = Math.max(0f, barWidth - 12f * density) / 3f;
        float room = Math.max(24f * density, third - 58f * density);
        float width = label.getPaint().measureText(text.toString());
        if (width > room && width > 0f) {
            label.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,
                    Math.max(9f, 13f * room / width));
        }
    }

    /** Absolute placement: the lens must not mirror with the language, it follows the items. */
    private static void place(View lens, Rect rect) {
        ViewGroup.LayoutParams params = lens.getLayoutParams();
        if (!(params instanceof FrameLayout.LayoutParams)) {
            return;
        }
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) params;
        lp.gravity = Gravity.TOP | Gravity.LEFT;
        lp.leftMargin = rect.left;
        lp.topMargin = rect.top;
        lp.width = Math.max(0, rect.width());
        lp.height = Math.max(0, rect.height());
        lens.setLayoutParams(lp);
    }

    /**
     * Opens a section. The three sections live in one screen, so a tap only swaps what is
     * inside the content area; the bar never moves.
     */
    static void open(Activity activity, int tab) {
        if (activity instanceof MainActivity) {
            ((MainActivity) activity).showTab(tab);
            return;
        }
        Intent intent = new Intent(activity, MainActivity.class);
        intent.putExtra(MainActivity.EXTRA_TAB, tab);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        activity.startActivity(intent);
        activity.finish();
    }
}

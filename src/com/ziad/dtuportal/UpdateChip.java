package com.ziad.dtuportal;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The small counter that sits at the top of every screen while a mandatory update's 24 hours
 * are running out: "12 hours left", in green, then yellow, then red.
 *
 * <p>It reads the same gate record the blocking screen reads, and nothing of its own: the
 * remaining time is {@link UpdateChecker#mandatoryRemainingMs}, and the chip is only on screen
 * while {@link UpdateChecker#mandatoryWindowActive} says the app still works and the deadline
 * has not passed. When the deadline does pass, the chip asks the gate for the blocking screen,
 * which is the screen that would have appeared on the next resume anyway.
 *
 * <p>The chip is put above the screen's own content instead of over it: the screen's layout is
 * moved into a column with the chip on top, so nothing the screen draws is covered. While no
 * mandatory update is pending the chip is GONE and the column takes no space, so the app looks
 * exactly as it did before.
 */
final class UpdateChip {

    /** Green while more than this is left. */
    private static final long GREEN_MS = 15L * 60L * 60L * 1000L;
    /** Red from here down; yellow in between. */
    private static final long RED_MS = 5L * 60L * 60L * 1000L;

    private static final long TICK_SHOWN_MS = 1000L;
    /** While the chip is hidden it only watches for the window starting, so it can wait. */
    private static final long TICK_HIDDEN_MS = 5000L;

    private UpdateChip() {
    }

    /** Called from the gate on every screen's resume: shows, updates or hides the chip. */
    static void sync(Activity activity) {
        if (activity == null || activity.isFinishing()) {
            return;
        }
        try {
            LinearLayout column = column(activity);
            if (column == null) {
                return;
            }
            Chip chip = (Chip) column.findViewById(R.id.update_chip);
            if (chip == null) {
                return;
            }
            chip.refresh();
        } catch (Throwable ignored) {
            // A counter must never be the reason a screen fails to open.
        }
    }

    /** Takes the chip off a screen that is handing over to the blocking update screen. */
    static void hide(Activity activity) {
        if (activity == null) {
            return;
        }
        try {
            View chip = activity.findViewById(R.id.update_chip);
            if (chip != null) {
                ((Chip) chip).showBadge(false);
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * The column that holds the chip and, under it, the screen's own layout. Built once per
     * content view; a screen that sets its content again simply gets a new column.
     */
    private static LinearLayout column(Activity activity) {
        ViewGroup content = (ViewGroup) activity.findViewById(android.R.id.content);
        if (content == null || content.getChildCount() == 0) {
            return null;
        }
        View first = content.getChildAt(0);
        if (first instanceof LinearLayout && first.getId() == R.id.update_chip_column) {
            return (LinearLayout) first;
        }
        // Only one layout belongs to the screen; anything else on top of it stays untouched.
        if (content.getChildCount() != 1) {
            return null;
        }
        content.removeAllViews();

        LinearLayout column = new LinearLayout(activity);
        column.setId(R.id.update_chip_column);
        column.setOrientation(LinearLayout.VERTICAL);

        FrameLayout row = new BadgeRow(activity);
        row.setLayoutDirection("ar".equals(LocaleManager.getLanguage(activity))
                ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        row.setVisibility(View.GONE);
        View backdropSource = new View(activity);
        backdropSource.setBackgroundResource(R.drawable.bg_update_badge_backdrop);
        row.addView(backdropSource, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        FrameLayout badge = new GlassLayer(activity);
        FrameLayout.LayoutParams badgeParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.END);
        badgeParams.setMarginStart(dp(activity, 16));
        badgeParams.setMarginEnd(dp(activity, 16));
        badgeParams.topMargin = dp(activity, BadgeRow.TOP_GAP_DP);
        badgeParams.bottomMargin = dp(activity, 4);
        row.addView(badge, badgeParams);

        BlurBackdrop backdrop = new BlurBackdrop(activity);
        backdrop.setVisibility(View.GONE);
        badge.addView(backdrop, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        Chip chip = new Chip(activity, row, backdrop, backdropSource);
        chip.setId(R.id.update_chip);
        badge.addView(chip, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        column.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        column.addView(first, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        content.addView(column, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return column;
    }

    /** The first child fills the layer but never contributes to its measured size. */
    private static class GlassLayer extends FrameLayout {
        GlassLayer(Context context) {
            super(context);
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            View face = getChildAt(1);
            measureChildWithMargins(face, widthSpec, 0, heightSpec, 0);
            MarginLayoutParams margins = (MarginLayoutParams) face.getLayoutParams();
            int width = resolveSize(face.getMeasuredWidth() + margins.leftMargin
                    + margins.rightMargin, widthSpec);
            int height = resolveSize(face.getMeasuredHeight() + margins.topMargin
                    + margins.bottomMargin, heightSpec);
            setMeasuredDimension(width, height);
            getChildAt(0).measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
        }
    }

    /** Keeps the badge below the real status bar, without adding the OS inset twice. */
    private static final class BadgeRow extends GlassLayer {
        static final int TOP_GAP_DP = 16;
        private final int[] inWindow = new int[2];

        BadgeRow(Context context) {
            super(context);
        }

        @Override
        public WindowInsets onApplyWindowInsets(WindowInsets insets) {
            if (isLaidOut()) {
                alignToStatusBar();
            }
            return super.onApplyWindowInsets(insets);
        }

        @Override
        protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            super.onLayout(changed, left, top, right, bottom);
            alignToStatusBar();
        }

        private void alignToStatusBar() {
            int safeTop = 0;
            WindowInsets insets = getRootWindowInsets();
            if (insets != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    safeTop = insets.getInsets(WindowInsets.Type.statusBars()
                            | WindowInsets.Type.displayCutout()).top;
                } else {
                    safeTop = insets.getSystemWindowInsetTop();
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                            && insets.getDisplayCutout() != null) {
                        safeTop = Math.max(safeTop, insets.getDisplayCutout().getSafeInsetTop());
                    }
                }
            }
            getLocationInWindow(inWindow);
            int gap = badgeTopMargin(dp(getContext(), TOP_GAP_DP), safeTop, inWindow[1]);
            View badge = getChildAt(1);
            LayoutParams params = (LayoutParams) badge.getLayoutParams();
            if (params.topMargin != gap) {
                params.topMargin = gap;
                badge.setLayoutParams(params);
            }
        }
    }

    // Content that already starts below the system bar only needs the badge's design gap.
    static int badgeTopMargin(int gapPx, int safeTopPx, int rowTopPx) {
        return gapPx + Math.max(0, safeTopPx - rowTopPx);
    }

    private static int dp(Context context, float value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                context.getResources().getDisplayMetrics()));
    }

    private static int color(Context context, int id) {
        return context.getResources().getColor(id, context.getTheme());
    }

    /** The pill itself: one TextView, three colour states, a live countdown while it is up. */
    static final class Chip extends TextView {

        private final Handler handler = new Handler(Looper.getMainLooper());
        private final Activity activity;
        private final View row;
        private final BlurBackdrop backdrop;
        private final View backdropSource;
        private int painted = -1;
        private int glassLevel = -1;
        private boolean ticking;

        private final Runnable tick = new Runnable() {
            @Override
            public void run() {
                refresh();
                if (ticking && getWindowVisibility() == View.VISIBLE) {
                    handler.postDelayed(this,
                            getVisibility() == View.VISIBLE ? TICK_SHOWN_MS : TICK_HIDDEN_MS);
                }
            }
        };

        Chip(Activity activity, View row, BlurBackdrop backdrop, View backdropSource) {
            super(activity);
            this.activity = activity;
            this.row = row;
            this.backdrop = backdrop;
            this.backdropSource = backdropSource;
            setGravity(Gravity.CENTER);
            setMaxLines(1);
            setEllipsize(android.text.TextUtils.TruncateAt.END);
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            setPadding(dp(activity, 13), dp(activity, 5), dp(activity, 13), dp(activity, 5));
            setCompoundDrawablePadding(dp(activity, 6));
            setClickable(true);
            setFocusable(true);
            setVisibility(GONE);
            setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    // The gate's own update flow: the same one its blocking screen runs.
                    if (PreviewCountdown.INCLUDED && !hasRealWindow()
                            && PreviewCountdown.remainingMs(activity) > 0L) {
                        PreviewCountdown.onTap(activity);
                        return;
                    }
                    UpdateChecker.openMandatoryUpdate(activity);
                }
            });
        }

        private boolean hasRealWindow() {
            return UpdateChecker.mandatoryWindowActive(activity)
                    && !UpdateChecker.forcedUrl(activity).isEmpty();
        }

        /** Reads the gate and draws whatever the gate says right now. */
        void refresh() {
            try {
                if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
                    stop();
                    return;
                }
                boolean realWindow = hasRealWindow();
                long left = realWindow ? UpdateChecker.mandatoryRemainingMs(activity) : 0L;
                if (!realWindow && UpdateChecker.forcedUpdateRequired(activity)) {
                    // Expired real updates still go through exactly the existing gate.
                    showBadge(false);
                    stop();
                    UpdateGate.enforce(activity);
                    return;
                }
                if (PreviewCountdown.INCLUDED && !realWindow) {
                    left = PreviewCountdown.remainingMs(activity);
                }
                if (left <= 0L) {
                    showBadge(false);
                    return;
                }
                showBadge(true);
                CharSequence text = getContext().getString(R.string.update_chip,
                        UpdateChecker.remainingText(getContext(), left));
                if (!text.equals(getText())) {
                    setText(text);
                }
                paint(left);
            } catch (Throwable ignored) {
                // Never let the counter break the screen it sits on.
            }
        }

        void showBadge(boolean show) {
            int visibility = show ? View.VISIBLE : View.GONE;
            setVisibility(visibility);
            row.setVisibility(visibility);
        }

        /** Green above 15 hours, yellow above 5 through 15, red at 5 or less. */
        private void paint(long left) {
            int state = left > GREEN_MS ? 0 : (left > RED_MS ? 1 : 2);
            int level = Glass.level(activity);
            if (state == painted && level == glassLevel) {
                return;
            }
            int inkId = state == 0 ? R.color.chip_green_text :
                    (state == 1 ? R.color.chip_amber_text : R.color.chip_red_text);
            int ink = color(activity, inkId);
            Drawable surface = Glass.badgeSurface(activity, level);
            StateListDrawable background = new StateListDrawable();
            background.addState(new int[]{android.R.attr.state_pressed},
                    Glass.badgeOutline(activity, level, ink));
            background.addState(new int[]{android.R.attr.state_focused},
                    Glass.badgeOutline(activity, level, ink));
            background.addState(new int[0], surface);
            setBackground(background);
            setTextColor(ink);

            GradientDrawable dot = new GradientDrawable();
            dot.setShape(GradientDrawable.OVAL);
            dot.setColor(ink);
            int diameter = dp(activity, 6);
            dot.setBounds(0, 0, diameter, diameter);
            setCompoundDrawablesRelative(dot, null, null, null);
            Glass.bindBadgeBackdrop(backdrop, backdropSource, level);
            painted = state;
            glassLevel = level;
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (getWindowVisibility() == View.VISIBLE) {
                start();
            }
        }

        @Override
        protected void onWindowVisibilityChanged(int visibility) {
            super.onWindowVisibilityChanged(visibility);
            if (visibility == View.VISIBLE) {
                start();
            } else {
                stop();
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            stop();
            super.onDetachedFromWindow();
        }

        private void start() {
            ticking = true;
            handler.removeCallbacks(tick);
            handler.post(tick);
        }

        private void stop() {
            ticking = false;
            handler.removeCallbacks(tick);
        }
    }
}

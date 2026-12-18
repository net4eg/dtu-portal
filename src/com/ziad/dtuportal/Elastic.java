package com.ziad.dtuportal;

import android.app.Activity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.OvershootInterpolator;

/**
 * The bar's elastic long press.
 *
 * <p>A quick tap opens the tab, exactly as before. Holding a tab for 300ms lifts the bar: it stays
 * anchored where it belongs and stretches toward the finger with a rubber-band resistance, then
 * springs back when the finger lifts. Holding never switches a tab, and a tap never starts the
 * elastic, because this listener owns the whole gesture and only calls the tab on a short release.
 */
final class Elastic implements View.OnTouchListener {

    private static final long HOLD_MS = 300L;
    private static final long LIFT_MS = 120L;
    private static final long SPRING_MS = 420L;
    private static final float MAX_X_DP = 48f;
    private static final float MAX_Y_DP = 28f;
    private static final float LIFT_SCALE = 1.03f;

    private final Activity activity;
    private final View bar;
    private final View item;
    private final Runnable tap;

    private final float maxX;
    private final float maxY;
    private final int slop;

    private boolean down;
    private boolean lifted;
    private boolean moved;
    private float downX;
    private float downY;

    private final Runnable lift = new Runnable() {
        @Override
        public void run() {
            if (!down || moved) {
                return;
            }
            lifted = true;
            item.setPressed(false);
            bar.animate().scaleX(LIFT_SCALE).scaleY(LIFT_SCALE).setDuration(LIFT_MS).start();
        }
    };

    Elastic(Activity activity, View bar, View item, Runnable tap) {
        this.activity = activity;
        this.bar = bar;
        this.item = item;
        this.tap = tap;
        float density = activity.getResources().getDisplayMetrics().density;
        maxX = MAX_X_DP * density;
        maxY = MAX_Y_DP * density;
        slop = ViewConfiguration.get(activity).getScaledTouchSlop();
    }

    @Override
    public boolean onTouch(View view, MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                down = true;
                lifted = false;
                moved = false;
                downX = event.getX();
                downY = event.getY();
                item.setPressed(true);
                item.postDelayed(lift, HOLD_MS);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!down) {
                    return true;
                }
                float dx = event.getX() - downX;
                float dy = event.getY() - downY;
                if (!lifted) {
                    if (Math.abs(dx) > slop || Math.abs(dy) > slop) {
                        // It is a drag, not a tap and not a hold.
                        moved = true;
                        item.removeCallbacks(lift);
                        item.setPressed(false);
                    }
                    return true;
                }
                bar.setTranslationX(resist(dx, maxX));
                bar.setTranslationY(resist(dy, maxY));
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                item.removeCallbacks(lift);
                item.setPressed(false);
                boolean wasLifted = lifted;
                boolean wasMoved = moved;
                down = false;
                lifted = false;
                moved = false;
                if (wasLifted) {
                    springBack();
                } else if (!wasMoved && event.getActionMasked() == MotionEvent.ACTION_UP) {
                    tap.run();
                }
                return true;
            default:
                return true;
        }
    }

    /** Rubber band: the further it is pulled the less it gives, and it never reaches the limit. */
    private static float resist(float distance, float limit) {
        return limit * (float) Math.tanh(distance / limit);
    }

    /** One damped overshoot and then still, back at its anchor. */
    private void springBack() {
        bar.animate().cancel();
        bar.animate().translationX(0f).translationY(0f)
                .scaleX(1f).scaleY(1f)
                .setDuration(SPRING_MS)
                .setInterpolator(new OvershootInterpolator(0.9f))
                .start();
    }
}

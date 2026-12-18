package com.ziad.dtuportal;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;

/**
 * The screen root, and the only place the side drawer's swipe is recognised.
 *
 * <p>It watches touches as they pass through and takes one over only when it is a sideways drag
 * that the host agrees belongs to the drawer. A drag that starts anywhere else, or that is mostly
 * vertical, is never touched, so scrolling and every button keep working exactly as before.
 */
public final class SwipeRoot extends FrameLayout {

    /** What the host screen decides about a drag: whether it may start, and where it goes. */
    public interface Callback {
        /** True when a drag beginning at this point belongs to the drawer. */
        boolean canPull(float x, float y);

        /** True when a sideways move of this much would open (or close) the drawer. */
        boolean pullsDrawer(float dx);

        void onDragStart();

        void onDrag(float dx);

        void onDragEnd(float velocityX);
    }

    private Callback callback;
    private VelocityTracker tracker;
    private float downX;
    private float downY;
    private boolean armed;
    private boolean dragging;
    private final int slop;

    public SwipeRoot(Context context) {
        this(context, null);
    }

    public SwipeRoot(Context context, AttributeSet attrs) {
        super(context, attrs);
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
    }

    void setCallback(Callback callback) {
        this.callback = callback;
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        if (callback == null) {
            return false;
        }
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = ev.getX();
                downY = ev.getY();
                armed = callback.canPull(downX, downY);
                dragging = false;
                if (tracker != null) {
                    tracker.recycle();
                }
                tracker = armed ? VelocityTracker.obtain() : null;
                if (tracker != null) {
                    tracker.addMovement(ev);
                }
                return false;
            case MotionEvent.ACTION_MOVE:
                if (!armed || dragging) {
                    return dragging;
                }
                float dx = ev.getX() - downX;
                float dy = ev.getY() - downY;
                if (Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy) * 1.2f
                        && callback.pullsDrawer(dx)) {
                    dragging = true;
                    callback.onDragStart();
                    callback.onDrag(dx);
                    if (tracker != null) {
                        tracker.addMovement(ev);
                    }
                    return true;
                }
                return false;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                armed = false;
                dragging = false;
                releaseTracker();
                return false;
            default:
                return false;
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (!dragging || callback == null) {
            return super.onTouchEvent(ev);
        }
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_MOVE:
                if (tracker != null) {
                    tracker.addMovement(ev);
                }
                callback.onDrag(ev.getX() - downX);
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                float velocity = 0f;
                if (tracker != null) {
                    tracker.addMovement(ev);
                    tracker.computeCurrentVelocity(1000);
                    velocity = tracker.getXVelocity();
                }
                dragging = false;
                armed = false;
                releaseTracker();
                callback.onDragEnd(velocity);
                return true;
            }
            default:
                return true;
        }
    }

    private void releaseTracker() {
        if (tracker != null) {
            tracker.recycle();
            tracker = null;
        }
    }
}

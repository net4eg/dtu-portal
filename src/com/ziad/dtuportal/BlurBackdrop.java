package com.ziad.dtuportal;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.RecordingCanvas;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.Shader;
import android.os.Build;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewOutlineProvider;

/**
 * The blurred backdrop behind a glass surface.
 *
 * It draws the live content behind the surface again, offset by where the surface sits right now,
 * and blurs that drawing. Nothing is cached, so the blur cannot drift out of line with the content
 * and it follows a scroll: every frame records the content as it is at that moment.
 *
 * Below Android 12 the platform cannot blur a view at all, so this draws nothing and the surface
 * keeps its frosted fill instead. Glass.isBlurAvailable() reports which one a phone gets.
 */
public final class BlurBackdrop extends View {

    private final RenderNode node;
    private View source;
    /** True when the bar asks the backdrop to refract what it shows, not only blur it. */
    private boolean refract;
    private float radiusPx;
    private int cornerDp;

    public BlurBackdrop(Context context) {
        this(context, null);
    }

    public BlurBackdrop(Context context, AttributeSet attrs) {
        super(context, attrs);
        node = supported() ? new RenderNode("glass-backdrop") : null;
        radiusPx = 20f * getResources().getDisplayMetrics().density;
        setWillNotDraw(false);
        if (node == null) {
            setVisibility(GONE);
            return;
        }
        setClipToOutline(true);
        setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(),
                        cornerDp * getResources().getDisplayMetrics().density);
            }
        });
    }

    static boolean supported() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.S;
    }

    void setSource(View view) {
        source = view;
        invalidate();
    }

    void setRefraction(boolean on) {
        if (refract != on) {
            refract = on;
            invalidate();
        }
    }

    void setShape(int cornerDp, float radiusDp) {
        this.cornerDp = cornerDp;
        this.radiusPx = radiusDp * getResources().getDisplayMetrics().density;
        invalidateOutline();
        invalidate();
    }

    private int lastScroll = Integer.MIN_VALUE;
    private final int[] lastLocation = new int[2];
    private android.view.ViewTreeObserver.OnPreDrawListener follower;

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        follower = new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                if (source == null || getVisibility() != VISIBLE) {
                    return true;
                }
                getLocationInWindow(lastLocation);
                int scroll = source.getScrollY();
                if (scroll != lastScroll || lastLocation[0] != lastX || lastLocation[1] != lastY) {
                    lastScroll = scroll;
                    lastX = lastLocation[0];
                    lastY = lastLocation[1];
                    invalidate();
                }
                return true;
            }
        };
        getViewTreeObserver().addOnPreDrawListener(follower);
    }

    private int lastX = Integer.MIN_VALUE;
    private int lastY = Integer.MIN_VALUE;

    @Override
    protected void onDetachedFromWindow() {
        if (follower != null) {
            getViewTreeObserver().removeOnPreDrawListener(follower);
            follower = null;
        }
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (node == null || !canvas.isHardwareAccelerated() || source == null
                || getWidth() == 0 || getHeight() == 0) {
            return;
        }
        if (source.getWidth() == 0 || source.getHeight() == 0) {
            return;
        }
        int[] here = new int[2];
        int[] there = new int[2];
        getLocationInWindow(here);
        source.getLocationInWindow(there);
        node.setPosition(0, 0, getWidth(), getHeight());
        RecordingCanvas recording = node.beginRecording();
        recording.translate(there[0] - here[0], there[1] - here[1]);
        source.draw(recording);
        node.endRecording();
        // The refraction reads better with less frost, so it blurs lightly and bends the rest.
        float blur = refract ? Math.min(radiusPx, 10f * getResources().getDisplayMetrics().density)
                : radiusPx;
        RenderEffect effect = RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP);
        if (refract) {
            effect = LiquidShader.wrap(effect, getWidth(), getHeight(), radiusPx);
        }
        node.setRenderEffect(effect);
        canvas.drawRenderNode(node);
    }
}

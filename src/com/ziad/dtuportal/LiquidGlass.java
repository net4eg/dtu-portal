package com.ziad.dtuportal;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * The floating bar's surface, drawn the way the liquid-glass reference draws its navbar.
 *
 * <p>The reference builds a displacement map from the rounded-rect edge, warps whatever sits behind
 * the bar through it, and lays a specular map on top that is brightest along the rim. Android does
 * not let a view read what is behind it, so the warping is replaced by the blurred backdrop the app
 * already puts under the bar, and the rest of the reference is drawn here for real: a soft body
 * that is slightly denser at the top, a sheen falling from the top edge, a specular rim that is
 * bright along the top and dies at the bottom, and an inner shadow along the bottom edge that gives
 * the glass its thickness.
 */
final class LiquidGlass extends Drawable {

    private final Paint body = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path shape = new Path();
    private final Path inner = new Path();
    private final RectF box = new RectF();
    private final RectF box2 = new RectF();

    private final float density;
    private final float radiusDp;
    private final int fillTop;
    private final int fillBottom;
    private final int rimTop;
    private final int rimBottom;
    private final int shadowColor;

    LiquidGlass(float radiusDp, float density, int fillTop, int fillBottom,
                int rimTop, int rimBottom, int shadowColor) {
        this.radiusDp = radiusDp;
        this.density = density;
        this.fillTop = fillTop;
        this.fillBottom = fillBottom;
        this.rimTop = rimTop;
        this.rimBottom = rimBottom;
        this.shadowColor = shadowColor;
        rim.setStyle(Paint.Style.STROKE);
        shadow.setStyle(Paint.Style.STROKE);
    }

    /** A body colour a touch lighter at the top, as if the surface were catching the light. */
    static int top(int fill) {
        return Color.argb(Math.min(255, Math.round(Color.alpha(fill) * 1.04f)),
                Color.red(fill), Color.green(fill), Color.blue(fill));
    }

    @Override
    public void draw(Canvas canvas) {
        Rect bounds = getBounds();
        if (bounds.width() <= 0 || bounds.height() <= 0) {
            return;
        }
        float inset = density * 0.75f;
        float radius = radiusDp * density;
        box.set(bounds.left + inset, bounds.top + inset,
                bounds.right - inset, bounds.bottom - inset);
        shape.reset();
        shape.addRoundRect(box, radius, radius, Path.Direction.CW);

        // The body: the level's own fill, a shade denser at the top than the bottom.
        body.setShader(new LinearGradient(0, box.top, 0, box.bottom,
                fillTop, fillBottom, Shader.TileMode.CLAMP));
        canvas.drawPath(shape, body);

        // The sheen: light caught on the upper half, gone by the middle.
        Paint sheen = body;
        sheen.setShader(new LinearGradient(0, box.top, 0, box.top + box.height() * 0.55f,
                Color.argb(0x2E, 255, 255, 255), Color.argb(0x00, 255, 255, 255),
                Shader.TileMode.CLAMP));
        canvas.drawPath(shape, sheen);

        // The specular rim: bright along the top, fading to almost nothing at the bottom.
        rim.setStrokeWidth(Math.max(1f, density * 1.15f));
        rim.setShader(new LinearGradient(0, box.top, 0, box.bottom,
                rimTop, rimBottom, Shader.TileMode.CLAMP));
        canvas.drawPath(shape, rim);

        // The inner shadow: a band just inside the bottom edge, fading upward.
        float band = Math.min(box.height() * 0.6f, density * 16f);
        box2.set(box);
        box2.inset(density, density);
        inner.reset();
        inner.addRoundRect(box2, radius - density, radius - density, Path.Direction.CW);
        shadow.setStrokeWidth(Math.max(1f, density * 2.2f));
        shadow.setShader(new LinearGradient(0, box.bottom - band, 0, box.bottom,
                Color.argb(0x00, 0, 0, 0), shadowColor, Shader.TileMode.CLAMP));
        canvas.drawPath(inner, shadow);
    }

    @Override
    public void setAlpha(int alpha) {
        body.setAlpha(alpha);
        rim.setAlpha(alpha);
        shadow.setAlpha(alpha);
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        body.setColorFilter(colorFilter);
        rim.setColorFilter(colorFilter);
        shadow.setColorFilter(colorFilter);
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}

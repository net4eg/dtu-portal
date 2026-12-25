package com.ziad.dtuportal;

import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.os.Build;

/**
 * The refraction pass for the floating bar: what sits behind the bar is displaced toward the rim,
 * the way the liquid-glass reference displaces it with its displacement map.
 *
 * <p>The reference builds a per-pixel map from the distance to the rounded edge and feeds it to
 * feDisplacementMap. Android 13 can do the same arithmetic in a shader over the content the app
 * already records behind the bar: for each pixel the signed distance to the rounded rectangle gives
 * the distance from the edge, and the direction to the nearest edge gives the way to push the
 * sample. The push is strongest at the rim and gone by the middle, which is the lens shape the
 * reference draws.
 *
 * <p>Everything is inside a guard: a phone below Android 13, or any failure building or running the
 * shader, leaves the bar exactly as it is with the painted glass, never a black or empty bar.
 */
final class LiquidShader {

    private static final String AGSL =
            "uniform shader content;\n"
            + "uniform float2 uSize;\n"
            + "uniform float uRadius;\n"
            + "uniform float uStrength;\n"
            + "float2 edgeDir(float2 p, float2 b) {\n"
            + "    float2 q = p - clamp(p, -b, b);\n"
            + "    float len = length(q);\n"
            + "    return len > 0.001 ? q / len : float2(0.0, 0.0);\n"
            + "}\n"
            + "half4 main(float2 coord) {\n"
            + "    float2 halfSize = uSize * 0.5;\n"
            + "    float2 p = coord - halfSize;\n"
            + "    float2 b = max(halfSize - float2(uRadius, uRadius), float2(0.0, 0.0));\n"
            + "    float2 q = abs(p) - b;\n"
            + "    float sd = length(max(q, float2(0.0, 0.0))) + min(max(q.x, q.y), 0.0) - uRadius;\n"
            + "    float band = max(uRadius * 0.85, 6.0);\n"
            + "    float t = clamp(-sd / band, 0.0, 1.0);\n"
            + "    float k = (1.0 - t) * (1.0 - t);\n"
            + "    float2 dir = edgeDir(p, b);\n"
            + "    return content.eval(coord - dir * k * uStrength);\n"
            + "}\n";

    /** Once a phone has refused the shader, it is not asked again. */
    private static boolean unusable;
    private static RuntimeShader shader;

    private LiquidShader() {
    }

    static boolean supported() {
        return Build.VERSION.SDK_INT >= 33 && !unusable;
    }

    /**
     * Wraps the backdrop's own effect in the refraction pass. Returns the effect untouched when the
     * shader cannot be used, so the caller's blur keeps working exactly as before.
     */
    static RenderEffect wrap(RenderEffect inner, float width, float height, float radiusPx) {
        if (inner == null || !supported() || width <= 0f || height <= 0f) {
            return inner;
        }
        try {
            if (shader == null) {
                shader = new RuntimeShader(AGSL);
            }
            shader.setFloatUniform("uSize", width, height);
            shader.setFloatUniform("uRadius", Math.max(2f, Math.min(radiusPx,
                    Math.min(width, height) * 0.5f)));
            // Strongest at the rim, and never more than a sixth of the bar's height.
            shader.setFloatUniform("uStrength", Math.min(radiusPx * 0.55f, height * 0.16f));
            RenderEffect refraction = RenderEffect.createRuntimeShaderEffect(shader, "content");
            return RenderEffect.createChainEffect(refraction, inner);
        } catch (Throwable t) {
            unusable = true;
            return inner;
        }
    }
}

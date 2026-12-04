package home.quiet.tv;

import android.annotation.TargetApi;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.RuntimeShader;

/** Rounded-rectangle refraction adapted from QWEA0/Liquid-Glass-Android v2.0.11 (MIT).
 * Draw just the bevel over the shared diffuse body. Children and focus draw afterwards. */
@TargetApi(33)
final class QuickGlassOptics {
    private final RuntimeShader lens = new RuntimeShader(
            "uniform shader desktop; uniform float4 box; uniform float radius; uniform float bevel; uniform float bendDistance;" +
            "float sdf(float2 p){float2 q=abs(p-box.xy)-box.zw+radius;" +
            "return length(max(q,0.))+min(max(q.x,q.y),0.)-radius;}" +
            "half4 main(float2 p){float d=sdf(p);float edge=clamp(1.+d/bevel,0.,1.);" +
            "if(edge<=0. || d>0.75) return half4(0.);" +
            "float2 n=float2(sdf(p+float2(1,0))-sdf(p-float2(1,0))," +
            "sdf(p+float2(0,1))-sdf(p-float2(0,1)));n/=max(length(n),0.001);" +
            "float2 bend=n*(bendDistance*edge*edge);" +
            "float3 rgb=float3(desktop.eval(p-1.014*bend).r,desktop.eval(p-bend).g,desktop.eval(p-0.986*bend).b);" +
            // A soft inner reflection takes its hue from the existing refracted sample.
            // The shared material draws the thin outer edge on every Android version.
            "float vertical=abs(n.y);" +
            "float glow=vertical*vertical*sqrt(vertical)*max(0.,1.-abs(d+1.5)/2.5);" +
            "float peak=max(0.16,max(rgb.r,max(rgb.g,rgb.b)));" +
            "float3 light=mix(float3(1.),rgb/peak,0.32);" +
            "rgb=mix(rgb,light,glow*(n.y < 0.0 ? 0.22 : 0.20));" +
            "float a=clamp(0.5-d/1.5,0.,1.)*smoothstep(0.,0.85,edge)*0.83;" +
            "return half4(half3(clamp(rgb,0.,1.)*a),half(a));}");
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    static void filter(BitmapShader shader) {
        // RuntimeShader inputs otherwise use nearest-neighbour sampling on Android 13.
        shader.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
    }

    void draw(Canvas canvas, RectF bounds, float radius, float unit, BitmapShader desktop,
              LiquidGlassLens.Surface surface) {
        float r = Math.min(radius, Math.min(bounds.width(), bounds.height()) / 2);
        lens.setInputShader("desktop", desktop);
        lens.setFloatUniform("box", bounds.centerX(), bounds.centerY(), bounds.width()/2, bounds.height()/2);
        lens.setFloatUniform("radius", r);
        float band = Math.min(12 * unit, Math.min(bounds.width(), bounds.height()) * .20f);
        lens.setFloatUniform("bevel", surface.transmissionWidth(band));
        lens.setFloatUniform("bendDistance", band * 1.6f);
        paint.setShader(lens);
        SurfaceCorners.draw(canvas, bounds, r, r, paint);
    }
}

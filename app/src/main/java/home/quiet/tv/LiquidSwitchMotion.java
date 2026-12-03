package home.quiet.tv;

import android.animation.ValueAnimator;
import android.view.animation.LinearInterpolator;

/** The lens swells independently of its travel, including while OK is held down. */
final class LiquidSwitchMotion {
    private static final class Spring {
        float position, velocity;

        // Exact damped step. Reversals keep both position and velocity.
        void advance(float target, float dt, double decay, double frequency) {
            double offset = position - target, b = (velocity + decay * offset) / frequency;
            double envelope = Math.exp(-decay * dt);
            double cos = envelope * Math.cos(frequency * dt), sin = envelope * Math.sin(frequency * dt);
            double next = offset * cos + b * sin;
            velocity = (float) (frequency * (b * cos - offset * sin) - decay * next);
            position = target + (float) next;
        }

        void settle(float target) {
            position = target;
            velocity = 0;
        }
    }

    private final Spring slide = new Spring(), swell = new Spring();
    private final Runnable redraw;
    private ValueAnimator travel;
    private boolean on, pressed;
    private float elapsed, hold;

    LiquidSwitchMotion(boolean on, Runnable redraw) {
        this.redraw = redraw;
        this.on = on;
        slide.settle(on ? 1 : 0);
    }

    float position() { return slide.position; }
    float size() { return swell.position; }

    void finish(boolean on) {
        if (travel != null) travel.cancel();
        this.on = on;
        pressed = false;
        hold = 0;
        slide.settle(on ? 1 : 0);
        swell.settle(0);
        redraw.run();
    }

    // A remote click can deliver down and up in one frame. Let its lens rise before releasing.
    void sliderPressed(boolean down) {
        if (pressed == down) return;
        if (down) hold = .16f;
        pressed(down);
    }

    void pressed(boolean down) {
        pressed = down;
        animate();
    }

    void move(boolean on) {
        this.on = on;
        hold = .34f;
        animate();
    }

    private void animate() {
        if (travel != null) travel.cancel();
        elapsed = 0;
        // Keep the bubble raised during travel even for a single short remote click.
        int duration = Math.round(hold * 1000) + 260;
        travel = ValueAnimator.ofFloat(0, duration / 1000f);
        travel.setDuration(duration);
        travel.setInterpolator(new LinearInterpolator());
        travel.addUpdateListener(a -> {
            float now = (float) a.getAnimatedValue(), dt = now - elapsed;
            elapsed = now;
            slide.advance(on ? 1 : 0, dt, 10, 12.65);
            // Split a frame crossing the release time so slow displays get the same bounce.
            float raised = pressed ? dt : Math.min(dt, hold);
            hold = Math.max(0, hold - dt);
            swell.advance(1, raised, 22, 30);
            swell.advance(0, dt - raised, 24, 12);
            if (a.getAnimatedFraction() >= 1) {
                slide.settle(on ? 1 : 0);
                swell.settle(pressed ? 1 : 0);
            }
            redraw.run();
        });
        travel.start();
    }
}

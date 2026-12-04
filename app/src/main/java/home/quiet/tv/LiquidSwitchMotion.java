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
    private final ValueAnimator clock = ValueAnimator.ofFloat(0, 1);
    private boolean on, pressed, slider;
    private static final int RISE_MS = 145, DURATION_MS = 380;
    private int elapsed, liftTime = DURATION_MS, moveTime = DURATION_MS;
    private float hold;
    private float lift, stretch, settle, initialLift, initialStretch, initialSettle;

    LiquidSwitchMotion(boolean on, Runnable redraw) {
        this.redraw = redraw;
        this.on = on;
        slide.settle(on ? 1 : 0);
        clock.setInterpolator(new LinearInterpolator());
        clock.addUpdateListener(a -> {
            int now = Math.round(a.getAnimatedFraction() * a.getDuration());
            int dt = Math.max(0, now - elapsed);
            elapsed = now;
            if (slider) advanceSlider(dt / 1000f);
            else advanceSwitch(dt);
            redraw.run();
        });
    }

    float position() {
        float target = on ? 1 : 0;
        return slide.position + (target - slide.position) * smooth((moveTime - 270) / 110f);
    }
    float size() { return slider ? swell.position : lift; }
    float widthScale() { return 1 + .24f * lift + .19f * stretch - .015f * settle; }
    float heightScale() { return 1 + .33f * lift - .02f * stretch + .018f * settle; }

    void finish(boolean on) {
        clock.cancel();
        this.on = on;
        pressed = false;
        hold = lift = stretch = settle = 0;
        liftTime = moveTime = DURATION_MS;
        slide.settle(on ? 1 : 0);
        swell.settle(0);
        redraw.run();
    }

    // Sliders keep their original press spring and minimum visible tap.
    void sliderPressed(boolean down) {
        if (pressed == down) return;
        slider = true;
        pressed = down;
        if (down) hold = .16f;
        animate(Math.round(hold * 1000) + 260);
    }

    private void advanceSlider(float dt) {
        float raised = pressed ? dt : Math.min(dt, hold);
        hold = Math.max(0, hold - dt);
        swell.advance(1, raised, 22, 30);
        swell.advance(0, dt - raised, 24, 12);
        if (clock.getAnimatedFraction() >= 1) swell.settle(pressed ? 1 : 0);
    }

    void pressed(boolean down) {
        if (pressed == down) return;
        pressed = down;
        if (down) beginLift();
        animate(DURATION_MS);
    }

    private void beginLift() {
        initialLift = lift;
        liftTime = 0;
    }

    void move(boolean on) {
        this.on = on;
        // A click can arrive without a pressed frame, including accessibility clicks.
        if (liftTime >= DURATION_MS) beginLift();
        initialStretch = stretch;
        initialSettle = settle;
        moveTime = 0;
        animate(DURATION_MS);
    }

    private static float smooth(float t) {
        t = Math.max(0, Math.min(1, t));
        return t * t * (3 - 2 * t);
    }

    private void advanceSwitch(int dt) {
        // Hold only while OK is physically down. A short tap still completes the rise.
        liftTime = Math.min(pressed ? RISE_MS : DURATION_MS, liftTime + dt);
        lift = liftTime < RISE_MS
                ? initialLift + (1 - initialLift) * smooth((float) liftTime / RISE_MS)
                : 1 - smooth((float) (liftTime - RISE_MS) / (DURATION_MS - RISE_MS));

        moveTime = Math.min(DURATION_MS, moveTime + dt);
        slide.advance(on ? 1 : 0, dt / 1000f, 14, 13);
        if (moveTime >= DURATION_MS) slide.settle(on ? 1 : 0);
        // Stretch along the track, then compress slightly on landing. Blend from the
        // visible shape on reversal so a second click never resets the lens geometry.
        float travel = smooth(moveTime / 110f);
        stretch = moveTime < 110 ? initialStretch + (1 - initialStretch) * travel
                : 1 - smooth((moveTime - 110) / 165f);
        settle = initialSettle * (1 - travel) + smooth((moveTime - 230) / 72f)
                - smooth((moveTime - 302) / 78f);
    }

    // Extend the same timeline across key down, release and the setting update.
    private void animate(int remainingMs) {
        if (clock.isStarted()) {
            clock.setDuration(elapsed + remainingMs);
        } else {
            elapsed = 0;
            clock.setDuration(remainingMs);
            clock.start();
        }
    }
}

package com.mapnote.app;

import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.StateListAnimator;
import android.animation.ValueAnimator;
import android.os.Build;
import android.view.View;
import android.view.animation.OvershootInterpolator;

/** Timing shared by the illustrated map, AMap and Baidu markers. */
final class MapPop {
    static final int DURATION_MS = 480;
    static final float PEAK = 1.42f;
    static final int ARRIVAL_MS = 340;
    static final float ARRIVAL_START = .54f;
    private static final float PAN_END = .65f;

    private MapPop() {}

    static boolean enabled() {
        return Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled();
    }

    private static float smooth(float t) {
        return t * t * (3 - 2 * t);
    }

    // SDKs interpolate from PEAK to 1. Start at rest, rise once, then settle with a small rebound.
    static float rebound(float t) {
        if (t < .4f) return 1 - smooth(t / .4f);
        if (t < .76f) return 1.1f * smooth((t - .4f) / .36f);
        return 1 + .1f * (1 - smooth((t - .76f) / .24f));
    }

    static float scale(float t) {
        return PEAK + (1 - PEAK) * rebound(t);
    }

    // A smaller single overshoot leaves a tap as the strongest motion on the map.
    static float arrival(float t, int delayMs) {
        float progress = Math.max(0, (t * (ARRIVAL_MS + delayMs) - delayMs) / ARRIVAL_MS);
        if (progress < .6f) return 1.23f * smooth(progress / .6f);
        return 1 + .23f * (1 - smooth((progress - .6f) / .4f));
    }

    static float pan(float t) {
        return smooth(Math.min(1, t / PAN_END));
    }

    static int ratingsAlpha(float t) {
        return Math.round(255 * smooth(Math.max(0, (t - PAN_END) / (1 - PAN_END))));
    }

    static void showCard(View view, int offset) {
        if (!enabled()) return;
        view.setTranslationY(offset);
        view.setScaleX(.94f);
        view.setScaleY(.94f);
        view.setAlpha(.25f);
        view.animate().translationY(0).scaleX(1).scaleY(1).alpha(1)
                .setInterpolator(new OvershootInterpolator(1.1f)).setDuration(280).start();
    }

    static void resetCard(View view) {
        view.animate().cancel();
        view.setTranslationY(0);
        view.setScaleX(1);
        view.setScaleY(1);
        view.setAlpha(1);
    }

    static void attachButton(View button) {
        StateListAnimator states = new StateListAnimator();
        states.addState(new int[]{android.R.attr.state_pressed}, resize(button, .88f, 75));
        ObjectAnimator release = resize(button, 1, 270);
        release.setInterpolator(new OvershootInterpolator(2.5f));
        states.addState(new int[]{}, release);
        button.setStateListAnimator(states);
    }

    private static ObjectAnimator resize(View button, float scale, int duration) {
        ObjectAnimator resize = ObjectAnimator.ofPropertyValuesHolder(button,
                PropertyValuesHolder.ofFloat(View.SCALE_X, scale),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, scale));
        resize.setDuration(duration);
        return resize;
    }
}

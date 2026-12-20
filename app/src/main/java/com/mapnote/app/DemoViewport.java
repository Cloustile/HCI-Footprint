package com.mapnote.app;

/** Geometry of the fixed Nanjing illustration, in degrees and screen pixels. */
final class DemoViewport {
    static final double LAT = 32.048;
    static final double LNG = 118.797;
    static final double SPAN = 0.104;
    static final double NORTH = LAT + SPAN / 2;
    static final double WEST = LNG - SPAN / 2;

    private DemoViewport() {}

    static boolean contains(double lat, double lng) {
        return lat >= LAT - SPAN / 2 && lat <= NORTH && lng >= WEST && lng <= LNG + SPAN / 2;
    }

    // Drawing, touch hit testing and rating placement must use exactly the same rectangle.
    static float labelX(float x, float gap, float labelWidth, float width, float margin) {
        float right = x + gap;
        if (right + labelWidth <= width - margin) return right;
        return Math.max(margin, x - gap - labelWidth);
    }

    static double fitSpan(double latRange, double lngRange, int width, int height,
                          int top, int bottom, int padding) {
        double horizontal = lngRange * width / Math.max(1, width - 2 * padding);
        double vertical = latRange * height / Math.max(1, height - top - bottom - 2 * padding);
        return Math.max(SPAN, Math.max(horizontal, vertical));
    }
}

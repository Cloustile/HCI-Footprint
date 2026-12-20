package com.mapnote.app;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Point;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static com.mapnote.app.JournalStore.Spot;

/** Screen-space placement shared by the offline map and the two SDK maps. */
final class MapRatings {
    private static final float RADIUS = 18;
    private final float density;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path star = new Path();
    private final List<RectF> occupied = new ArrayList<>();
    private final List<Badge> visible = new ArrayList<>();
    private final RectF viewport = new RectF();
    private float spacing;
    private int limit;

    private static final class Badge {
        final Spot spot;
        final float x, y;

        Badge(Spot spot, float x, float y) {
            this.spot = spot;
            this.x = x;
            this.y = y;
        }
    }

    MapRatings(float density) {
        this.density = density;
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(13 * density);
        MapIcon.starPath(star);
    }

    static boolean high(double score) {
        return score >= 4.5 && score <= 5;
    }

    static String format(double score) {
        return String.format(Locale.ROOT, "%.1f", score);
    }

    void clear() {
        visible.clear();
        occupied.clear();
    }

    void reset(int width, int height, float zoom, View[] controls) {
        clear();
        viewport.set(0, 0, width, height);
        limit = Math.max(1, Math.min(12, (int) Math.floor(Math.pow(2, (zoom - 11) * 0.8))));
        spacing = Math.max(64, 124 - (zoom - 13) * 16) * density;
        for (View view : controls) {
            if (view.getVisibility() == View.VISIBLE) {
                reserve(view.getLeft(), view.getTop(), view.getRight(), view.getBottom());
            }
        }
    }

    void reserve(float left, float top, float right, float bottom) {
        occupied.add(new RectF(left, top, right, bottom));
    }

    // Candidates arrive in descending rating order, so the highest score wins a crowded area.
    void offer(Spot spot, Point point, float lift) {
        if (visible.size() >= limit || point == null) return;
        float x = point.x, y = point.y - lift;
        float margin = (RADIUS + 6) * density;
        RectF bounds = new RectF(x - margin, y - margin, x + margin, y + margin);
        if (!viewport.contains(bounds)) return;
        for (RectF rect : occupied) if (RectF.intersects(rect, bounds)) return;
        for (Badge other : visible) if (Math.hypot(other.x - x, other.y - y) < spacing) return;
        visible.add(new Badge(spot, x, y));
    }

    Spot hit(float x, float y) {
        for (Badge badge : visible) {
            if (Math.hypot(badge.x - x, badge.y - y) <= 22 * density) return badge.spot;
        }
        return null;
    }

    void draw(Canvas canvas) {
        for (Badge badge : visible) {
            float x = badge.x, y = badge.y;
            paint.setColor(0x45392719);
            canvas.drawCircle(x, y + 2 * density, (RADIUS + 1) * density, paint);
            paint.setColor(Color.WHITE);
            canvas.drawCircle(x, y, RADIUS * density, paint);
            paint.setColor(0xff14655c);
            canvas.drawCircle(x, y, (RADIUS - 2) * density, paint);
            canvas.save();
            canvas.translate(x - 5 * density, y - 14 * density);
            canvas.scale(10 * density / 24, 10 * density / 24);
            paint.setColor(0xffffdb71);
            canvas.drawPath(star, paint);
            canvas.restore();
            paint.setColor(Color.WHITE);
            canvas.drawText(format(badge.spot.rating), x, y + 9 * density, paint);
        }
    }
}

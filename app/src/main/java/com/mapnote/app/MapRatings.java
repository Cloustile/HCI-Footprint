package com.mapnote.app;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Point;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.ToDoubleFunction;

import static com.mapnote.app.JournalStore.Spot;

/** Screen-space placement shared by the offline map and the two SDK maps. */
final class MapRatings {
    private static final float HALF_WIDTH = 17, HALF_HEIGHT = 11;
    // Overlap the top edge by 5 dp, leaving the subject of the photo visible.
    private static final float SELECTED_LIFT = PlaceMap.PHOTO_TOP + HALF_HEIGHT - 5;
    static final float SELECTED_TOP = SELECTED_LIFT + HALF_HEIGHT;
    private final float density;
    private final ToDoubleFunction<String> scaleFor;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final List<RectF> occupied = new ArrayList<>();
    private final List<Badge> visible = new ArrayList<>();
    private final RectF viewport = new RectF();
    private float spacing;
    private int limit;

    private static final class Badge {
        final Spot spot;
        final float x, y, anchorY;
        final Bitmap photo;

        Badge(Spot spot, float x, float y, float anchorY, Bitmap photo) {
            this.spot = spot;
            this.x = x;
            this.y = y;
            this.anchorY = anchorY;
            this.photo = photo;
        }
    }

    MapRatings(float density, ToDoubleFunction<String> scaleFor) {
        this.density = density;
        this.scaleFor = scaleFor;
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(13 * density);
    }

    static boolean high(double score) {
        return score >= 4.5 && score <= 5;
    }

    // Journal entries don't persist ratings. Recover the current score by exact map ID only.
    static Spot withRating(Spot spot, List<Spot> candidates) {
        if (spot.rating > 0) return spot;
        for (Spot candidate : candidates) {
            if (candidate.id.equals(spot.id) && high(candidate.rating)) {
                return new Spot(spot.id, spot.name, spot.address, spot.lat, spot.lng, candidate.rating);
            }
        }
        return spot;
    }

    static boolean hitSelected(float dx, float dy, float density) {
        return Math.abs(dx) <= (HALF_WIDTH + 2) * density
                && Math.abs(dy + SELECTED_LIFT * density) <= (HALF_HEIGHT + 2) * density;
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
    boolean offer(Spot spot, Point point, float lift, Bitmap photo) {
        if (visible.size() >= limit || point == null) return false;
        float x = point.x, y = point.y - lift;
        float halfWidth = (photo == null ? HALF_WIDTH + 4 : PlaceMap.PHOTO_HALF_WIDTH + 3) * density;
        float above = (photo == null ? HALF_HEIGHT + 1 : PlaceMap.PHOTO_TOP + 3) * density;
        RectF bounds = new RectF(x - halfWidth, y - above, x + halfWidth, y + (HALF_HEIGHT + 1) * density);
        if (!viewport.contains(bounds)) return false;
        for (RectF rect : occupied) if (RectF.intersects(rect, bounds)) return false;
        for (Badge other : visible) if (Math.hypot(other.x - x, other.y - y) < spacing) return false;
        visible.add(new Badge(spot, x, y, point.y + 10 * density, photo));
        occupied.add(bounds);
        return true;
    }

    Spot hit(float x, float y) {
        for (Badge badge : visible) {
            float scale = (float) scaleFor.applyAsDouble(badge.spot.id);
            float centerY = badge.anchorY + (badge.y - badge.anchorY) * scale;
            if (Math.hypot(badge.x - x, centerY - y) <= 22 * density) return badge.spot;
            if (badge.photo != null && PlaceMap.hitPhoto(x - badge.x, y - centerY,
                    density * Math.max(1, scale))) return badge.spot;
        }
        return null;
    }

    void drawSelected(Canvas canvas, double score, float x, float y) {
        drawBadge(canvas, score, x, y - SELECTED_LIFT * density);
    }

    private void drawBadge(Canvas canvas, double score, float x, float y) {
        float w = HALF_WIDTH * density, h = HALF_HEIGHT * density;
        paint.setColor(Color.WHITE);
        canvas.drawRoundRect(x - w, y - h, x + w, y + h, h, h, paint);
        paint.setColor(0xff14655c);
        canvas.drawRoundRect(x - w + density, y - h + density, x + w - density, y + h - density,
                h - density, h - density, paint);
        paint.setColor(Color.WHITE);
        canvas.drawText(format(score), x, y - (paint.ascent() + paint.descent()) / 2, paint);
    }

    void draw(Canvas canvas) {
        for (Badge badge : visible) {
            float x = badge.x, y = badge.y;
            float scale = (float) scaleFor.applyAsDouble(badge.spot.id);
            canvas.save();
            canvas.scale(scale, scale, x, badge.anchorY);
            if (badge.photo != null) PlaceMap.drawPhoto(canvas, paint, badge.photo, x, y, density);
            drawBadge(canvas, badge.spot.rating, x, y);
            canvas.restore();
        }
    }
}

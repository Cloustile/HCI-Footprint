package com.mapnote.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.widget.ImageButton;

final class MapIcon extends ImageButton {
    enum Symbol { SEARCH, USER, BOOKMARK, EXPLORE, CHAT, LOCATION, PHOTO, HEART, CHECK_IN, BACK, DOWN, CLOSE, PLUS, SEND, LINK }

    private final Symbol symbol;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path outline = new Path();
    private int color;
    private boolean dot;

    MapIcon(Context context, Symbol symbol, String description, int color) {
        super(context);
        this.symbol = symbol;
        this.color = color;
        setContentDescription(description);
    }

    void state(int color, boolean dot) {
        this.color = color;
        this.dot = dot;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float scale = 23 * getResources().getDisplayMetrics().density / 24f;
        canvas.save();
        canvas.translate(getWidth() / 2f - 12 * scale, getHeight() / 2f - 12 * scale);
        canvas.scale(scale, scale);
        paint.setColor(color);
        paint.setStrokeWidth(isSelected() ? 2.3f : 1.85f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStyle(Paint.Style.STROKE);
        switch (symbol) {
            case SEARCH:
                canvas.drawCircle(10, 10, 5.5f, paint);
                canvas.drawLine(14.2f, 14.2f, 20, 20, paint);
                break;
            case USER:
                canvas.drawCircle(12, 8, 3.4f, paint);
                canvas.drawArc(5, 13, 19, 24, 180, 180, false, paint);
                break;
            case BOOKMARK:
                bookmarkPath(outline);
                paint.setStrokeJoin(Paint.Join.ROUND);
                if (isSelected()) paint.setStyle(Paint.Style.FILL_AND_STROKE);
                canvas.drawPath(outline, paint);
                break;
            case HEART:
                outline.reset();
                outline.moveTo(12, 21);
                outline.cubicTo(10, 19, 3, 14.5f, 3, 9);
                outline.cubicTo(3, 4, 9, 2.5f, 12, 7);
                outline.cubicTo(15, 2.5f, 21, 4, 21, 9);
                outline.cubicTo(21, 14.5f, 14, 19, 12, 21);
                outline.close();
                canvas.drawPath(outline, paint);
                break;
            case CHECK_IN:
                checkInPath(outline);
                canvas.drawPath(outline, paint);
                if (isSelected()) path(canvas, 8.5f, 10.3f, 11, 12.7f, 15.5f, 8.2f);
                else canvas.drawCircle(12, 10, 2.4f, paint);
                break;
            case BACK:
                path(canvas, 11, 5, 4, 12, 11, 19);
                canvas.drawLine(4, 12, 20, 12, paint);
                break;
            case DOWN:
                path(canvas, 7, 10, 12, 15, 17, 10);
                break;
            case CLOSE:
                canvas.drawLine(6, 6, 18, 18, paint);
                canvas.drawLine(18, 6, 6, 18, paint);
                break;
            case PLUS:
                canvas.drawLine(12, 5, 12, 19, paint);
                canvas.drawLine(5, 12, 19, 12, paint);
                break;
            case SEND:
                path(canvas, 3, 5, 21, 12, 3, 19, 6, 12, 3, 5);
                canvas.drawLine(6, 12, 15, 12, paint);
                break;
            case LINK:
                canvas.save();
                canvas.rotate(-45, 12, 12);
                canvas.drawArc(3, 8, 13, 16, 60, 240, false, paint);
                canvas.drawArc(11, 8, 21, 16, 240, 240, false, paint);
                canvas.drawLine(9, 12, 15, 12, paint);
                canvas.restore();
                break;
            case EXPLORE:
                canvas.drawCircle(12, 12, 9, paint);
                path(canvas, 15.8f, 8.2f, 13.8f, 13.8f, 8.2f, 15.8f, 10.2f, 10.2f, 15.8f, 8.2f);
                break;
            case CHAT:
                canvas.drawRoundRect(3, 4, 21, 17, 4, 4, paint);
                path(canvas, 11, 17, 6, 21, 6, 17);
                canvas.drawLine(7, 9, 17, 9, paint);
                canvas.drawLine(7, 12, 14, 12, paint);
                break;
            case LOCATION:
                canvas.drawCircle(12, 12, 6.5f, paint);
                canvas.drawCircle(12, 12, 2, paint);
                canvas.drawLine(12, 2.5f, 12, 5, paint);
                canvas.drawLine(12, 19, 12, 21.5f, paint);
                canvas.drawLine(2.5f, 12, 5, 12, paint);
                canvas.drawLine(19, 12, 21.5f, 12, paint);
                break;
            case PHOTO:
                canvas.drawRoundRect(3, 4, 21, 20, 3, 3, paint);
                canvas.drawCircle(8.5f, 9.2f, 1.35f, paint);
                path(canvas, 4, 16, 9, 12, 13, 15, 17, 10, 21, 14);
                break;
        }
        if (dot) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(MainActivity.ACCENT);
            canvas.drawCircle(21, 3, 3, paint);
        }
        canvas.restore();
    }

    static void bookmarkPath(Path path) {
        path.reset();
        path.moveTo(5, 21);
        path.lineTo(5, 5);
        path.quadTo(5, 3, 7, 3);
        path.lineTo(17, 3);
        path.quadTo(19, 3, 19, 5);
        path.lineTo(19, 21);
        path.lineTo(12, 16.5f);
        path.close();
    }

    static void checkInPath(Path path) {
        path.reset();
        path.moveTo(12, 22);
        path.cubicTo(10, 19, 5, 15, 5, 10);
        path.cubicTo(5, 1, 19, 1, 19, 10);
        path.cubicTo(19, 15, 14, 19, 12, 22);
        path.close();
    }

    private void path(Canvas canvas, float... points) {
        outline.reset();
        outline.moveTo(points[0], points[1]);
        for (int i = 2; i < points.length; i += 2) outline.lineTo(points[i], points[i + 1]);
        canvas.drawPath(outline, paint);
    }
}

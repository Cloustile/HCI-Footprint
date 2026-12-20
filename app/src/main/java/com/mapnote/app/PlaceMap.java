package com.mapnote.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;

import com.amap.api.maps.AMap;
import com.amap.api.maps.CameraUpdateFactory;
import com.amap.api.maps.CoordinateConverter;
import com.amap.api.maps.MapsInitializer;
import com.amap.api.maps.TextureMapView;
import com.amap.api.maps.model.BitmapDescriptor;
import com.amap.api.maps.model.BitmapDescriptorFactory;
import com.amap.api.maps.model.LatLng;
import com.amap.api.maps.model.MarkerOptions;
import com.amap.api.services.core.LatLonPoint;
import com.amap.api.services.core.ServiceSettings;
import com.amap.api.services.help.Inputtips;
import com.amap.api.services.help.InputtipsQuery;
import com.amap.api.services.help.Tip;
import com.amap.api.services.poisearch.PoiSearch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Pattern;

import static com.mapnote.app.JournalStore.Spot;

final class PlaceMap extends FrameLayout {
    interface Listener {
        void onSelect(Spot spot);
        void onDrop(double lat, double lng);
    }

    interface Results {
        void complete(List<Spot> spots, String error);
    }

    interface Recommendations {
        void complete(List<Suggestion> suggestions, String error);
    }

    static final class Suggestion {
        final String name, address;
        final Spot spot;

        Suggestion(String name, String address, Spot spot) {
            this.name = name;
            this.address = address;
            this.spot = spot;
        }
    }

    private static final int OWN_PIN = 0xffffce3a;
    private static final int FRIEND_PIN = 0xff8552c5;
    private static final int NOTE_PIN = 0xff16786d;
    private static final int LOCATION = 0xff2377df;
    static final float MARKER_ANCHOR_Y = 2f / 3f;

    static final class Pin {
        final Spot spot;
        final boolean checkedIn;
        final String ownStatus, friendStatus;
        final Bitmap photo;

        Pin(Spot spot, Bitmap photo) {
            this(spot, false, null, null, photo);
        }

        Pin(Spot spot, boolean checkedIn, String ownStatus, String friendStatus, Bitmap photo) {
            this.spot = spot;
            this.checkedIn = checkedIn;
            this.ownStatus = ownStatus;
            this.friendStatus = friendStatus;
            this.photo = photo;
        }

        boolean hasStatus() { return ownStatus != null || friendStatus != null; }
        boolean shared() { return ownStatus != null && friendStatus != null; }
    }

    private static final Pattern QUERY_SEPARATORS = Pattern.compile("[\\s\\p{Z}\\p{P}]+");

    static final List<Spot> EXAMPLES = Arrays.asList(
            new Spot("demo-west", "颐和路", "南京 · 鼓楼区", 32.071, 118.763),
            new Spot("demo-east", "南京博物院", "南京 · 玄武区", 32.043, 118.828),
            new Spot("demo-lake", "玄武湖", "南京 · 玄武区", 32.083, 118.798),
            new Spot("demo-central", "先锋书店", "南京 · 五台山", 32.050, 118.778),
            new Spot("demo-south", "老门东", "南京 · 秦淮区", 32.014, 118.791));

    private final Listener listener;
    private final DemoMap demo;
    private TextureMapView mapView;
    private AMap amap;
    private BaiduMapLayer baidu;
    private Spot selected;
    private Spot location;
    private boolean examples = true;
    private final Map<String, Pin> pins = new LinkedHashMap<>();
    private final List<BitmapDescriptor> markerIcons = new ArrayList<>();

    PlaceMap(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        demo = new DemoMap(context);
        addView(demo, new LayoutParams(-1, -1));
    }

    boolean enableOnline(String key, Bundle state) {
        try {
            Context context = getContext().getApplicationContext();
            MapsInitializer.updatePrivacyShow(context, true, true);
            MapsInitializer.updatePrivacyAgree(context, true);
            ServiceSettings.updatePrivacyShow(context, true, true);
            ServiceSettings.updatePrivacyAgree(context, true);
            MapsInitializer.setApiKey(key);
            ServiceSettings.getInstance().setApiKey(key);

            mapView = new TextureMapView(getContext());
            mapView.onCreate(state);
            amap = mapView.getMap();
            if (amap == null) throw new IllegalStateException("Map failed to initialize");
            addView(mapView, new LayoutParams(-1, -1));
            demo.setVisibility(GONE);
            amap.getUiSettings().setZoomControlsEnabled(false);
            amap.getUiSettings().setRotateGesturesEnabled(false);
            amap.getUiSettings().setTiltGesturesEnabled(false);
            amap.setOnMapLongClickListener(point -> listener.onDrop(point.latitude, point.longitude));
            amap.setOnPOIClickListener(poi -> listener.onSelect(new Spot("amap:" + poi.getPoiId(),
                    poi.getName(), "", poi.getCoordinate().latitude, poi.getCoordinate().longitude)));
            amap.setOnMarkerClickListener(marker -> {
                Object value = marker.getObject();
                if (value instanceof Spot) listener.onSelect((Spot) value);
                return true;
            });
            if (state == null) amap.moveCamera(CameraUpdateFactory.newLatLngZoom(new LatLng(32.055, 118.794), 13));
            refreshMarkers();
            return true;
        } catch (RuntimeException | LinkageError error) {
            if (mapView != null) removeView(mapView);
            mapView = null;
            amap = null;
            demo.setVisibility(VISIBLE);
            return false;
        }
    }

    boolean enableBaidu(String key, Bundle state, Consumer<String> status, Consumer<String> failure) {
        try {
            baidu = new BaiduMapLayer(this, key, state, listener, () -> status.accept("百度地图"), message -> {
                if (baidu == null) return;
                removeView(baidu.view());
                baidu.destroy();
                baidu = null;
                demo.setVisibility(VISIBLE);
                demo.invalidate();
                failure.accept(message);
            });
            addView(baidu.view(), new LayoutParams(-1, -1));
            demo.setVisibility(GONE);
            return true;
        } catch (RuntimeException | LinkageError error) {
            android.util.Log.w("Footprint", "Baidu map could not initialize", error);
            return false;
        }
    }

    boolean online() { return amap != null || baidu != null; }

    void resume() {
        if (mapView != null) mapView.onResume();
        if (baidu != null) baidu.resume();
    }
    void pause() {
        if (mapView != null) mapView.onPause();
        if (baidu != null) baidu.pause();
    }
    void destroy() {
        if (mapView != null) mapView.onDestroy();
        if (baidu != null) baidu.destroy();
        for (BitmapDescriptor descriptor : markerIcons) descriptor.recycle();
        markerIcons.clear();
    }
    void save(Bundle state) {
        if (mapView != null) mapView.onSaveInstanceState(state);
        if (baidu != null) baidu.save(state);
    }

    void update(List<Pin> visiblePins, Spot selected, boolean move, boolean examples) {
        pins.clear();
        for (Pin pin : visiblePins) pins.put(pin.spot.id, pin);
        this.selected = selected;
        this.examples = examples;
        if (move && selected != null) demo.center(selected);
        demo.invalidate();
        if (baidu != null) {
            baidu.refreshMarkers(pins, selected, location);
            if (move && selected != null) baidu.center(selected);
        }
        if (amap == null) return;
        refreshMarkers();
        if (move && selected != null) {
            amap.animateCamera(CameraUpdateFactory.newLatLngZoom(new LatLng(selected.lat, selected.lng), 16));
        }
    }

    void locate(double latitude, double longitude) {
        LatLng point = new LatLng(latitude, longitude);
        if (online()) {
            LatLng converted = new CoordinateConverter(getContext()).from(CoordinateConverter.CoordType.GPS)
                    .coord(point).convert();
            if (converted != null) point = converted;
        }
        location = new Spot("current-location", "当前位置", "", point.latitude, point.longitude);
        demo.center(location);
        demo.invalidate();
        if (baidu != null) {
            baidu.refreshMarkers(pins, selected, location);
            baidu.center(location);
        }
        if (amap != null) {
            refreshMarkers();
            amap.animateCamera(CameraUpdateFactory.newLatLngZoom(point, 16));
        }
    }

    void fitPins() {
        if (pins.isEmpty()) return;
        double minLat = Double.POSITIVE_INFINITY, maxLat = Double.NEGATIVE_INFINITY;
        double minLng = Double.POSITIVE_INFINITY, maxLng = Double.NEGATIVE_INFINITY;
        com.amap.api.maps.model.LatLngBounds.Builder bounds = new com.amap.api.maps.model.LatLngBounds.Builder();
        for (Pin pin : pins.values()) {
            Spot spot = pin.spot;
            minLat = Math.min(minLat, spot.lat);
            maxLat = Math.max(maxLat, spot.lat);
            minLng = Math.min(minLng, spot.lng);
            maxLng = Math.max(maxLng, spot.lng);
            bounds.include(new LatLng(spot.lat, spot.lng));
        }
        demo.centerLat = (minLat + maxLat) / 2;
        demo.centerLng = (minLng + maxLng) / 2;
        demo.span = Math.max(0.104, 1.45 * Math.max(maxLat - minLat, maxLng - minLng));
        demo.invalidate();
        if (baidu != null) baidu.fit(pins.values());
        if (amap != null) post(() -> {
            if (amap != null && getWidth() > 0 && getHeight() > 0) {
                amap.moveCamera(CameraUpdateFactory.newLatLngBounds(bounds.build(), 80));
            }
        });
    }

    private void refreshMarkers() {
        amap.clear();
        for (BitmapDescriptor descriptor : markerIcons) descriptor.recycle();
        markerIcons.clear();
        for (Pin pin : pins.values()) {
            if (selected == null || !pin.spot.id.equals(selected.id)) addMarker(pin.spot, false);
        }
        if (selected != null) addMarker(selected, true);
        if (location != null) addMarker(location, false);
    }

    private void addMarker(Spot spot, boolean active) {
        MarkerOptions marker = new MarkerOptions().position(new LatLng(spot.lat, spot.lng))
                .title(spot.name).zIndex(active ? 2 : 1);
        Pin pin = pins.get(spot.id);
        if (pin != null || spot == location) {
            Bitmap bitmap = pinBitmap(pin, spot == location);
            BitmapDescriptor icon = BitmapDescriptorFactory.fromBitmap(bitmap);
            markerIcons.add(icon);
            marker.icon(icon).anchor(markerAnchorX(bitmap), MARKER_ANCHOR_Y);
        } else {
            marker.icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_RED));
        }
        if (spot == location) amap.addMarker(marker);
        else amap.addMarker(marker).setObject(spot);
    }

    Spot spotForMarker(String id) {
        if (selected != null && selected.id.equals(id)) return selected;
        Pin pin = pins.get(id);
        return pin == null ? null : pin.spot;
    }

    Bitmap pinBitmap(Pin pin, boolean currentLocation) {
        float density = getResources().getDisplayMetrics().density;
        TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        float right = pin != null && pin.hasStatus()
                ? labelLeft(pin, density) + labelWidth(paint, pin, density) + 2 * density : 30 * density;
        Bitmap marker = Bitmap.createBitmap(Math.round(30 * density) + (int) Math.ceil(right),
                Math.round(72 * density), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(marker);
        float x = marker.getWidth() * markerAnchorX(marker), y = marker.getHeight() * MARKER_ANCHOR_Y;
        if (currentLocation) drawDot(canvas, paint, x, y, 8 * density, LOCATION);
        else drawPin(canvas, paint, pin, x, y, density);
        return marker;
    }

    float markerAnchorX(Bitmap marker) {
        return Math.round(30 * getResources().getDisplayMetrics().density) / (float) marker.getWidth();
    }

    private static void drawPin(Canvas canvas, TextPaint paint, Pin pin, float x, float y, float density) {
        if (pin.photo != null) {
            float half = 21 * density;
            RectF frame = new RectF(x - half, y - 45 * density, x + half, y - 7 * density);
            paint.setColor(Color.WHITE);
            canvas.drawRoundRect(frame.left - density, frame.top - density, frame.right + density,
                    frame.bottom + density, 7 * density, 7 * density, paint);
            Path shape = new Path();
            shape.addRoundRect(frame, 6 * density, 6 * density, Path.Direction.CW);
            int crop = Math.min(pin.photo.getWidth(), pin.photo.getHeight());
            int left = (pin.photo.getWidth() - crop) / 2;
            int top = (pin.photo.getHeight() - crop) / 2;
            canvas.save();
            canvas.clipPath(shape);
            canvas.drawBitmap(pin.photo, new android.graphics.Rect(left, top, left + crop, top + crop), frame, paint);
            canvas.restore();
        }
        if (!pin.hasStatus()) {
            drawDot(canvas, paint, x, y, 7 * density, NOTE_PIN);
            return;
        }
        float offset = pin.shared() ? 10 * density : 0;
        if (pin.ownStatus != null) drawStatusIcon(canvas, paint, pin.checkedIn, x - offset, y, density, OWN_PIN);
        if (pin.friendStatus != null) drawStatusIcon(canvas, paint, true, x + offset, y, density, FRIEND_PIN);
        drawLabel(canvas, paint, pin, x + labelLeft(pin, density), y, density);
    }

    private static void drawDot(Canvas canvas, Paint paint, float x, float y, float radius, int color) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.WHITE);
        canvas.drawCircle(x, y, radius + 3, paint);
        paint.setColor(color);
        canvas.drawCircle(x, y, radius, paint);
    }

    private static void drawStatusIcon(Canvas canvas, Paint paint, boolean checkedIn,
                                       float x, float y, float density, int color) {
        Path icon = new Path();
        if (checkedIn) MapIcon.checkInPath(icon);
        else MapIcon.starPath(icon);
        canvas.save();
        canvas.translate(x - 12 * density, y - 12 * density);
        canvas.scale(density, density);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(3.5f);
        paint.setColor(Color.WHITE);
        canvas.drawPath(icon, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        canvas.drawPath(icon, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1);
        paint.setColor(color == OWN_PIN ? 0xff795a12 : 0xff572b90);
        canvas.drawPath(icon, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.WHITE);
        if (checkedIn) canvas.drawCircle(12, 10, 2.4f, paint);
        canvas.restore();
    }

    private static float labelLeft(Pin pin, float density) {
        return (pin.shared() ? 23 : 15) * density;
    }

    private static float labelHalfHeight(Pin pin, float density) {
        return (pin.shared() ? 23 : 17) * density;
    }

    private static float labelWidth(TextPaint paint, Pin pin, float density) {
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextSize(12 * density);
        float width = Math.min(paint.measureText(pin.spot.name), 152 * density);
        paint.setTypeface(Typeface.DEFAULT);
        paint.setTextSize(10 * density);
        if (pin.ownStatus != null) width = Math.max(width, paint.measureText(pin.ownStatus));
        if (pin.friendStatus != null) width = Math.max(width, paint.measureText(pin.friendStatus));
        return width + 12 * density;
    }

    private static void drawLabel(Canvas canvas, TextPaint paint, Pin pin, float left, float y, float density) {
        float width = labelWidth(paint, pin, density);
        float top = y - labelHalfHeight(pin, density);
        float bottom = 2 * y - top;
        paint.setColor(MainActivity.WHITE);
        canvas.drawRoundRect(left, top, left + width, bottom, 6 * density, 6 * density, paint);
        paint.setColor(MainActivity.BORDER);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(density);
        canvas.drawRoundRect(left, top, left + width, bottom, 6 * density, 6 * density, paint);
        paint.setStyle(Paint.Style.FILL);

        float x = left + 6 * density;
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextSize(12 * density);
        paint.setColor(MainActivity.INK);
        String name = TextUtils.ellipsize(pin.spot.name, paint, width - 12 * density, TextUtils.TruncateAt.END).toString();
        canvas.drawText(name, x, top + 13 * density, paint);
        paint.setTypeface(Typeface.DEFAULT);
        paint.setTextSize(10 * density);
        paint.setColor(MainActivity.MUTED);
        String firstStatus = pin.ownStatus != null ? pin.ownStatus : pin.friendStatus;
        canvas.drawText(firstStatus, x, top + 27 * density, paint);
        if (pin.shared()) canvas.drawText(pin.friendStatus, x, top + 39 * density, paint);
    }

    void recommend(String keyword, String city, Recommendations callback) {
        if (baidu != null) {
            try { baidu.recommend(keyword, city, callback); }
            catch (RuntimeException error) {
                callback.complete(new ArrayList<>(), "百度地图推荐暂不可用，可点击搜索重试。");
            }
            return;
        }
        if (!online()) {
            List<Suggestion> suggestions = new ArrayList<>();
            for (Spot spot : localMatches(keyword)) suggestions.add(new Suggestion(spot.name, spot.address, spot));
            callback.complete(suggestions, null);
            return;
        }
        try {
            InputtipsQuery query = new InputtipsQuery(keyword, city);
            query.setCityLimit(false);
            Inputtips tips = new Inputtips(getContext().getApplicationContext(), query);
            tips.setInputtipsListener((items, code) -> {
                if (code != 1000) {
                    callback.complete(new ArrayList<>(), "高德推荐暂不可用（" + code + "），可点击搜索重试。");
                    return;
                }
                Map<String, Suggestion> candidates = new LinkedHashMap<>();
                if (items != null) for (Tip item : items) {
                    String name = clean(item.getName());
                    String id = clean(item.getPoiID());
                    LatLonPoint point = item.getPoint();
                    if (name.isEmpty() || (!id.isEmpty() && point == null)) continue;
                    String district = clean(item.getDistrict());
                    String address = clean(item.getAddress());
                    String subtitle = district.isEmpty() || address.startsWith(district) ? address
                            : address.isEmpty() ? district : district + " · " + address;
                    Spot spot = id.isEmpty() || point == null ? null
                            : new Spot("amap:" + id, name, subtitle, point.getLatitude(), point.getLongitude());
                    candidates.putIfAbsent(spot == null ? "query:" + name : spot.id,
                            new Suggestion(name, subtitle, spot));
                }
                callback.complete(new ArrayList<>(candidates.values()), null);
            });
            tips.requestInputtipsAsyn();
        } catch (RuntimeException error) {
            callback.complete(new ArrayList<>(), "无法加载高德推荐，请检查网络和地图设置。");
        }
    }

    private static String clean(String value) { return value == null ? "" : value.trim(); }

    private List<Spot> localMatches(String keyword) {
        String terms = normalized(keyword);
        if (terms.isEmpty()) return new ArrayList<>();
        Map<String, Spot> candidates = new LinkedHashMap<>();
        for (Spot spot : EXAMPLES) candidates.put(spot.id, spot);
        for (Pin pin : pins.values()) candidates.put(pin.spot.id, pin.spot);
        List<Spot> found = new ArrayList<>(candidates.values());
        found.removeIf(spot -> localRank(spot, terms) == 0);
        found.sort(Comparator.comparingInt((Spot spot) -> localRank(spot, terms)).reversed());
        return found;
    }

    private static String normalized(String value) {
        return QUERY_SEPARATORS.matcher(value.toLowerCase(Locale.ROOT)).replaceAll("");
    }

    private static int localRank(Spot spot, String terms) {
        String name = normalized(spot.name);
        if (name.equals(terms)) return 4;
        if (name.startsWith(terms)) return 3;
        if (name.contains(terms) || normalized(spot.address).contains(terms)) return 2;
        if (terms.length() < 2) return 0;
        int position = -1;
        for (int i = 0; i < terms.length(); i++) {
            position = name.indexOf(terms.charAt(i), position + 1);
            if (position < 0) return 0;
        }
        return 1;
    }

    void search(String keyword, String city, Results callback) {
        if (baidu != null) {
            try { baidu.search(keyword, city, callback); }
            catch (RuntimeException error) {
                callback.complete(new ArrayList<>(), "无法启动百度地图搜索，请检查网络和地图设置。");
            }
            return;
        }
        if (!online()) {
            callback.complete(localMatches(keyword), null);
            return;
        }
        try {
            PoiSearch.Query query = new PoiSearch.Query(keyword, "", city);
            query.setCityLimit(false);
            query.setPageSize(12);
            query.setPageNum(1);
            PoiSearch search = new PoiSearch(getContext().getApplicationContext(), query);
            search.setOnPoiSearchListener(new PoiSearch.OnPoiSearchListener() {
                @Override public void onPoiItemSearched(com.amap.api.services.core.PoiItem item, int code) { }

                @Override public void onPoiSearched(com.amap.api.services.poisearch.PoiResult result, int code) {
                    List<Spot> found = new ArrayList<>();
                    if (code == 1000 && result != null && result.getPois() != null) {
                        for (com.amap.api.services.core.PoiItem item : result.getPois()) {
                            if (item.getLatLonPoint() == null) continue;
                            found.add(new Spot("amap:" + item.getPoiId(), item.getTitle(), item.getSnippet(),
                                    item.getLatLonPoint().getLatitude(), item.getLatLonPoint().getLongitude()));
                        }
                    }
                    callback.complete(found, code == 1000 ? null : "搜索失败（高德错误 " + code + "）。请检查网络和 Android Key。");
                }
            });
            search.searchPOIAsyn();
        } catch (Exception error) {
            callback.complete(new ArrayList<>(), "无法启动高德搜索，请检查地图设置。");
        }
    }

    private final class DemoMap extends View {
        private final TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final GestureDetector gestures;
        private final float density = getResources().getDisplayMetrics().density;
        private double centerLat = 32.048, centerLng = 118.797, span = 0.104;

        DemoMap(Context context) {
            super(context);
            setContentDescription("南京示意地图，点击地点或长按添加地点");
            gestures = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
                @Override public boolean onDown(MotionEvent event) { return true; }

                @Override public boolean onSingleTapUp(MotionEvent event) {
                    Spot nearest = null;
                    double distance = 16 * density;
                    for (Spot spot : spots().values()) {
                        Pin pin = pins.get(spot.id);
                        float dx = event.getX() - x(spot.lng);
                        float dy = event.getY() - y(spot.lat);
                        float offset = pin != null && pin.shared() ? 10 * density : 0;
                        double candidate = Math.hypot(Math.abs(dx) - offset, dy);
                        if (pin != null && pin.photo != null && Math.abs(dx) <= 22 * density
                                && dy >= -45 * density && dy <= -7 * density) {
                            candidate = Math.min(candidate, Math.abs(dx) / 2);
                        }
                        if (candidate < distance) { nearest = spot; distance = candidate; }
                    }
                    if (nearest == null) {
                        for (Pin pin : pins.values()) {
                            if (labelContains(pin, event.getX(), event.getY())) {
                                nearest = pin.spot;
                                if (selected != null && nearest.id.equals(selected.id)) break;
                            }
                        }
                    }
                    if (nearest != null) listener.onSelect(nearest);
                    performClick();
                    return true;
                }

                @Override public void onLongPress(MotionEvent event) {
                    listener.onDrop(centerLat + span * (0.5 - event.getY() / getHeight()),
                            centerLng + span * (event.getX() / getWidth() - 0.5));
                }

                @Override public boolean onScroll(MotionEvent first, MotionEvent last, float dx, float dy) {
                    centerLng += span * dx / getWidth();
                    centerLat -= span * dy / getHeight();
                    invalidate();
                    return true;
                }
            });
        }

        @Override public boolean onTouchEvent(MotionEvent event) { return gestures.onTouchEvent(event); }
        @Override public boolean performClick() { return super.performClick(); }

        void center(Spot spot) {
            centerLat = spot.lat;
            centerLng = spot.lng;
        }

        private float x(double lng) { return (float) (((lng - centerLng) / span + 0.5) * getWidth()); }
        private float y(double lat) { return (float) (((centerLat - lat) / span + 0.5) * getHeight()); }

        private boolean labelContains(Pin pin, float touchX, float touchY) {
            if (!pin.hasStatus() || Math.abs(touchY - y(pin.spot.lat)) > labelHalfHeight(pin, density)) return false;
            float left = x(pin.spot.lng) + labelLeft(pin, density);
            return touchX >= left && touchX <= left + labelWidth(paint, pin, density);
        }

        private Map<String, Spot> spots() {
            Map<String, Spot> markers = new LinkedHashMap<>();
            if (examples) for (Spot spot : EXAMPLES) markers.put(spot.id, spot);
            for (Pin pin : pins.values()) markers.put(pin.spot.id, pin.spot);
            if (selected != null) markers.put(selected.id, selected);
            return markers;
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            canvas.drawColor(0xffeee5d6);
            canvas.save();
            canvas.translate(x(118.745), y(32.100));
            canvas.scale(getWidth() * (float) (0.104 / span) / 400f, getHeight() * (float) (0.104 / span) / 380f);
            fill(canvas, 0xffdce1c8, 0,0, 135,0, 109,42, 26,94, 0,93);
            fill(canvas, 0xffe0e4ce, 248,0, 400,0, 400,125, 359,117, 327,81, 291,52);
            fill(canvas, 0xffdce1c8, 289,213, 400,182, 400,308, 359,289, 327,257);
            for (int i = -130; i < 500; i += 31) line(canvas, MainActivity.WHITE, 2.5f, i,0, i + 141,380);
            for (int i = -70; i < 430; i += 30) line(canvas, MainActivity.WHITE, 2.5f, 0,i, 400,i + 63);
            line(canvas, 0xffd9c5a8, 12, 0,134, 105,136, 172,169, 295,177, 410,209);
            line(canvas, 0xffffedcf, 8, 0,134, 105,136, 172,169, 295,177, 410,209);
            line(canvas, 0xffd9c5a8, 11, 120,0, 108,98, 145,177, 150,253, 224,388);
            line(canvas, 0xffffedcf, 7, 120,0, 108,98, 145,177, 150,253, 224,388);
            fill(canvas, 0xffc4d9d5, 187,10, 220,16, 249,43, 245,70, 222,97, 193,104, 167,80, 163,47);
            line(canvas, 0xffaecbc7, 16, 0,328, 90,287, 218,308, 311,344, 402,296);
            canvas.restore();
            Map<String, Spot> spots = spots();
            Spot active = spots.get(selected == null ? "" : selected.id);
            for (Spot spot : spots.values()) if (spot != active && !pins.containsKey(spot.id)) pin(canvas, spot, false);
            for (Pin pin : pins.values()) if (!pin.spot.id.equals(active == null ? "" : active.id)) pin(canvas, pin.spot, false);
            if (active != null) pin(canvas, active, true);
            if (location != null) drawDot(canvas, paint, x(location.lng), y(location.lat), 8 * density, LOCATION);
        }

        private void pin(Canvas canvas, Spot spot, boolean active) {
            float x = x(spot.lng), y = y(spot.lat), r = density * (active ? 9 : 6);
            if (x < 0 || x > getWidth() || y < 0 || y > getHeight()) return;
            Pin pin = pins.get(spot.id);
            if (pin != null) {
                drawPin(canvas, paint, pin, x, y, density);
                if (pin.hasStatus()) return;
            } else {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(active ? MainActivity.PALE : MainActivity.WHITE);
                canvas.drawCircle(x, y, r + 3 * density, paint);
                paint.setColor(active ? MainActivity.INK : MainActivity.ACCENT);
                canvas.drawCircle(x, y, r, paint);
            }
            paint.setTextSize(12 * density);
            float nameX = Math.max(6 * density, Math.min(x + 11 * density,
                    getWidth() - paint.measureText(spot.name) - 8 * density));
            paint.setColor(MainActivity.WHITE);
            canvas.drawRoundRect(nameX - 3 * density, y + 6 * density,
                    nameX + paint.measureText(spot.name) + 3 * density, y + 25 * density,
                    4 * density, 4 * density, paint);
            paint.setColor(MainActivity.INK);
            canvas.drawText(spot.name, nameX, y + 20 * density, paint);
        }

        private Path path(float[] xy) {
            Path path = new Path();
            path.moveTo(xy[0], xy[1]);
            for (int i = 2; i < xy.length; i += 2) path.lineTo(xy[i], xy[i + 1]);
            return path;
        }

        private void fill(Canvas canvas, int color, float... xy) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(color);
            Path path = path(xy);
            path.close();
            canvas.drawPath(path, paint);
        }

        private void line(Canvas canvas, int color, float width, float... xy) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeWidth(width);
            paint.setColor(color);
            canvas.drawPath(path(xy), paint);
            paint.setStyle(Paint.Style.FILL);
        }
    }
}

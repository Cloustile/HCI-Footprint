package com.mapnote.app;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Point;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;

import com.amap.api.maps.AMap;
import com.amap.api.maps.CameraUpdateFactory;
import com.amap.api.maps.CoordinateConverter;
import com.amap.api.maps.MapsInitializer;
import com.amap.api.maps.TextureMapView;
import com.amap.api.maps.model.BitmapDescriptor;
import com.amap.api.maps.model.BitmapDescriptorFactory;
import com.amap.api.maps.model.CameraPosition;
import com.amap.api.maps.model.LatLng;
import com.amap.api.maps.model.Marker;
import com.amap.api.maps.model.MarkerOptions;
import com.amap.api.maps.model.animation.ScaleAnimation;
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
        void onRatingAvailable(Spot spot);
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
    static final float PHOTO_HALF_WIDTH = 25;
    static final float PHOTO_TOP = 45;
    private static final float PHOTO_BOTTOM = 7;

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
            new Spot("demo-west", "颐和路", "南京 · 鼓楼区", 32.071, 118.763, 4.6),
            new Spot("demo-east", "南京博物院", "南京 · 玄武区", 32.043, 118.828, 4.9),
            new Spot("demo-lake", "玄武湖", "南京 · 玄武区", 32.083, 118.798, 4.8),
            new Spot("demo-central", "先锋书店", "南京 · 五台山", 32.050, 118.778, 4.7),
            new Spot("demo-south", "老门东", "南京 · 秦淮区", 32.014, 118.791, 4.6));

    // Keep the seed list stable: the social demo indexes EXAMPLES when creating accounts.
    private static final List<Spot> DEMO_RATINGS = new ArrayList<>(EXAMPLES);
    static {
        DEMO_RATINGS.add(new Spot("demo-palace", "总统府", "南京 · 玄武区", 32.045, 118.797, 4.8));
        DEMO_RATINGS.add(new Spot("demo-temple", "鸡鸣寺", "南京 · 玄武区", 32.063, 118.795, 4.7));
        DEMO_RATINGS.add(new Spot("demo-garden", "瞻园", "南京 · 秦淮区", 32.021, 118.783, 4.7));
        DEMO_RATINGS.add(new Spot("demo-park", "清凉山公园", "南京 · 鼓楼区", 32.052, 118.760, 4.5));
        DEMO_RATINGS.add(new Spot("demo-art", "江苏省美术馆", "南京 · 玄武区", 32.044, 118.792, 4.6));
        DEMO_RATINGS.add(new Spot("demo-library", "南京图书馆", "南京 · 玄武区", 32.042, 118.797, 4.6));
        DEMO_RATINGS.sort(Comparator.comparingDouble((Spot spot) -> spot.rating).reversed());
    }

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
    private final Map<String, Marker> amapMarkers = new LinkedHashMap<>();
    private final MapArrivals arrivals = new MapArrivals();
    private final Map<String, ValueAnimator> entering = new LinkedHashMap<>();
    private boolean providerReady, paused;
    private final float density = getResources().getDisplayMetrics().density;
    private final MapRatings ratings = new MapRatings(density, this::entryScale);
    private PlaceCovers visibleCovers;
    private final TextPaint measure = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private View[] controls = new View[0];
    private Spot pressedRating;
    private float downX, downY;
    private final int touchSlop;
    private final List<Spot> nearby = new ArrayList<>();
    private final Runnable loadNearby = this::loadNearby;
    private boolean moving, destroyed;
    private int requestId;
    private LatLng lastCenter;
    private int lastRadius;

    PlaceMap(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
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
            amap.setOnCameraChangeListener(new AMap.OnCameraChangeListener() {
                @Override public void onCameraChange(CameraPosition position) { cameraMoving(); }
                @Override public void onCameraChangeFinish(CameraPosition position) { cameraIdle(); }
            });
            amap.setOnMapLoadedListener(() -> {
                providerReady = true;
                cameraIdle();
            });
            if (state == null) amap.moveCamera(CameraUpdateFactory.newLatLngZoom(new LatLng(32.055, 118.794), 13));
            refreshMarkers(false);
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
            baidu = new BaiduMapLayer(this, key, state, listener, () -> {
                providerReady = true;
                status.accept("百度地图");
            }, message -> {
                if (baidu == null) return;
                removeView(baidu.view());
                baidu.destroy();
                baidu = null;
                moving = false;
                removeCallbacks(loadNearby);
                demo.setVisibility(VISIBLE);
                demo.redraw();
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

    void setSystemInsets(int top, int bottom) {
        demo.setPadding(0, top, 0, bottom);
    }

    void avoidControls(View... views) {
        controls = views;
        for (View view : views) {
            view.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> invalidate());
        }
    }

    void cameraMoving() {
        moving = true;
        removeCallbacks(loadNearby);
        invalidate();
    }

    void cameraIdle() {
        moving = false;
        invalidate();
        removeCallbacks(loadNearby);
        if (online() && examples && !destroyed) postDelayed(loadNearby, 550);
    }

    private void loadNearby() {
        if (destroyed || !examples || !online() || moving) return;
        LatLng center;
        float zoom;
        if (baidu != null) {
            com.baidu.mapapi.map.MapStatus status = baidu.camera();
            if (status == null || status.target == null) return;
            center = new LatLng(status.target.latitude, status.target.longitude);
            zoom = status.zoom;
        } else {
            CameraPosition camera = amap.getCameraPosition();
            if (camera == null || camera.target == null) return;
            center = camera.target;
            zoom = camera.zoom;
        }
        if (zoom < 11) return;
        int radius = Math.max(150, Math.min(10000, (int) Math.round(3500 * Math.pow(2, 13 - zoom))));
        if (lastCenter != null && radius >= lastRadius * 0.65 && radius <= lastRadius * 1.5) {
            double dx = (center.longitude - lastCenter.longitude) * Math.cos(Math.toRadians(center.latitude));
            double dy = center.latitude - lastCenter.latitude;
            if (Math.hypot(dx, dy) * 111320 < radius * 0.35) return;
        }
        lastCenter = center;
        lastRadius = radius;
        int request = ++requestId;
        Results result = (spots, error) -> {
            if (destroyed || request != requestId || !online()) return;
            if (error != null) {
                lastCenter = null;
                return;
            }
            nearby.clear();
            for (Spot spot : spots) if (MapRatings.high(spot.rating)) nearby.add(spot);
            nearby.sort(Comparator.comparingDouble((Spot spot) -> spot.rating).reversed());
            if (selected != null && examples) {
                Spot rated = withRating(selected);
                if (rated != selected) listener.onRatingAvailable(rated);
            }
            invalidate();
        };
        if (baidu != null) baidu.searchNearby(center.latitude, center.longitude, radius, result);
        else searchAmap("", "", center, radius, result);
    }

    Spot withRating(Spot spot) {
        return MapRatings.withRating(spot, online() ? nearby : DEMO_RATINGS);
    }

    private boolean hasSelectedBadge(Pin pin) {
        return examples && selected != null && pin != null && pin.photo != null
                && selected.id.equals(pin.spot.id) && MapRatings.high(selected.rating);
    }

    private Point project(Spot spot) {
        if (baidu != null) return baidu.project(spot);
        if (amap != null) return amap.getProjection().toScreenLocation(new LatLng(spot.lat, spot.lng));
        return new Point(Math.round(demo.x(spot.lng)), Math.round(demo.y(spot.lat)));
    }

    @Override protected void dispatchDraw(Canvas canvas) {
        // Lay out both layers first. A pin and its score share one animation about the map point.
        if (!destroyed && !paused && !moving && (!online() || providerReady)) {
            long now = SystemClock.uptimeMillis();
            arrivals.begin(now);
            layoutPlaces();
            arrivals.end(now);
        } else ratings.clear();
        super.dispatchDraw(canvas);
        if (demo.ratingsAlpha < 255) canvas.saveLayerAlpha(null, demo.ratingsAlpha);
        ratings.draw(canvas);
        if (demo.ratingsAlpha < 255) canvas.restore();
    }

    private void layoutPlaces() {
        float zoom = ratingZoom();
        boolean showScores = zoom >= 11 && demo.ratingsAlpha > 0;
        if (showScores) {
            ratings.reset(getWidth(), getHeight(), zoom, controls);
            ratings.reserve(0, 0, getWidth(), demo.getPaddingTop());
            ratings.reserve(0, getHeight() - demo.getPaddingBottom(), getWidth(), getHeight());
        } else ratings.clear();
        for (Pin pin : pins.values()) reservePin(pin.spot, pin, showScores);
        if (!online()) {
            for (Spot spot : EXAMPLES) if (!pins.containsKey(spot.id)) reservePin(spot, null, showScores);
        }
        if (selected != null && !pins.containsKey(selected.id)) reservePin(selected, null, showScores);
        if (!showScores) return;
        if (location != null) {
            Point p = project(location);
            float r = 11 * density;
            if (p != null) ratings.reserve(p.x - r, p.y - r, p.x + r, p.y + r);
        }
        for (Spot spot : online() ? nearby : DEMO_RATINGS) {
            if (selected != null && selected.id.equals(spot.id)) continue;
            Pin pin = pins.get(spot.id);
            float lift = 0;
            if (pin != null) lift = pin.photo != null ? PHOTO_TOP + 13 : 31;
            else if (!online() && EXAMPLES.contains(spot)) lift = 31;
            // Standalone high-rated POIs can use covers too. Existing pins draw their own photo.
            Bitmap cover = pin == null && visibleCovers != null ? visibleCovers.bitmap(spot) : null;
            Point p = project(spot);
            // A lifted score belongs to a pin already handled by reservePin.
            if (ratings.offer(spot, p, lift * density, cover) && lift == 0) visit(spot, p);
        }
    }

    private void visit(Spot spot, Point point) {
        // Pins stay usable during cold start. Save their entrance for when the photos are ready.
        if (!online() && visibleCovers != null && !visibleCovers.loaded() && selected == null) return;
        int delay = arrivals.visit(spot.id, (float) point.y / Math.max(1, getHeight()));
        // The selected marker owns the motion during a camera flight. Remember its neighbours
        // too, so that the end of a selection never launches a second wave of animations.
        if (delay < 0 || demo.pop.isRunning() || (selected != null && spot.id.equals(selected.id))
                || !MapPop.enabled()) return;

        if (baidu != null) baidu.animateArrival(spot.id, delay);
        Marker marker = amapMarkers.get(spot.id);
        if (marker != null) {
            ScaleAnimation animation = new ScaleAnimation(MapPop.ARRIVAL_START, 1, MapPop.ARRIVAL_START, 1);
            animation.setDuration(MapPop.ARRIVAL_MS + delay);
            animation.setInterpolator(t -> MapPop.arrival(t, delay));
            marker.setAnimation(animation);
            marker.startAnimation();
        }

        ValueAnimator previous = entering.get(spot.id);
        if (previous != null) previous.cancel();
        ValueAnimator entry = ValueAnimator.ofFloat(MapPop.ARRIVAL_START, 1);
        entry.setDuration(MapPop.ARRIVAL_MS + delay);
        entry.setInterpolator(t -> MapPop.arrival(t, delay));
        entry.addUpdateListener(value -> demo.redraw());
        entry.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                entering.remove(spot.id);
            }
        });
        entering.put(spot.id, entry);
        entry.start();
    }

    private float entryScale(String id) {
        ValueAnimator entry = entering.get(id);
        return entry == null ? 1 : (float) entry.getAnimatedValue();
    }

    private void stopArrivals() {
        for (ValueAnimator animator : new ArrayList<>(entering.values())) animator.cancel();
        demo.redraw();
    }

    @Override protected void onVisibilityChanged(View view, int visibility) {
        super.onVisibilityChanged(view, visibility);
        if (visibility != VISIBLE && arrivals != null) {
            stopArrivals();
            arrivals.reset();
        }
    }

    private float ratingZoom() {
        if (!examples || moving || destroyed || (online() && nearby.isEmpty())) return 0;
        if (baidu != null) {
            com.baidu.mapapi.map.MapStatus status = baidu.camera();
            return status == null ? 0 : status.zoom;
        }
        if (amap != null) {
            CameraPosition camera = amap.getCameraPosition();
            return camera == null ? 0 : camera.zoom;
        }
        return 13 + (float) (Math.log(DemoViewport.SPAN / demo.span) / Math.log(2));
    }

    private boolean exposed(Point p) {
        if (p.x < 0 || p.x > getWidth() || p.y < demo.getPaddingTop() + 12 * density
                || p.y > getHeight() - demo.getPaddingBottom()) return false;
        // Wait for the pin to clear the search bar or other panels before starting its animation.
        for (View view : controls) {
            if (view.getVisibility() == VISIBLE && p.x >= view.getLeft() && p.x < view.getRight()
                    && p.y >= view.getTop() && p.y < view.getBottom()) return false;
        }
        return true;
    }

    private void reservePin(Spot spot, Pin pin, boolean showScores) {
        Point p = project(spot);
        if (p == null) return;
        if (exposed(p)) visit(spot, p);
        if (!showScores) return;
        float top = pin != null && pin.photo != null ? 46 : 14;
        if (hasSelectedBadge(pin)) top = MapRatings.SELECTED_TOP + 2;
        if (pin == null && online()) top = 46;
        float halfWidth = (pin != null && pin.photo != null ? PHOTO_HALF_WIDTH + 1 : 22) * density;
        ratings.reserve(p.x - halfWidth, p.y - top * density, p.x + halfWidth, p.y + 14 * density);
        if (pin != null && pin.hasStatus()) {
            float left = online() ? p.x + labelLeft(pin, density) : demo.labelX(pin, p.x);
            float half = labelHalfHeight(pin, density);
            float center = online() ? p.y : demo.labelY(pin, p.y);
            ratings.reserve(left, center - half, left + labelWidth(measure, pin, density), center + half);
        } else if (!online()) {
            measure.setTextSize(12 * density);
            float width = measure.measureText(spot.name) + 6 * density;
            float left = Math.min(p.x + 8 * density, getWidth() - width - 5 * density);
            ratings.reserve(left, p.y + 6 * density, left + width, p.y + 25 * density);
        }
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            downX = event.getX();
            downY = event.getY();
            pressedRating = examples && !moving ? ratings.hit(downX, downY) : null;
        }
        if (event.getPointerCount() > 1 || action == MotionEvent.ACTION_CANCEL
                || Math.hypot(event.getX() - downX, event.getY() - downY) > touchSlop) {
            pressedRating = null;
        }
        if (action == MotionEvent.ACTION_UP && pressedRating != null
                && event.getEventTime() - event.getDownTime() < ViewConfiguration.getLongPressTimeout()) {
            MotionEvent cancel = MotionEvent.obtain(event);
            cancel.setAction(MotionEvent.ACTION_CANCEL);
            super.dispatchTouchEvent(cancel);
            cancel.recycle();
            listener.onSelect(pressedRating);
            pressedRating = null;
            return true;
        }
        return super.dispatchTouchEvent(event);
    }

    void resume() {
        paused = false;
        if (mapView != null) mapView.onResume();
        if (baidu != null) baidu.resume();
        cameraIdle();
    }
    void pause() {
        paused = true;
        stopArrivals();
        demo.stopPop();
        removeCallbacks(loadNearby);
        if (mapView != null) mapView.onPause();
        if (baidu != null) baidu.pause();
    }
    void destroy() {
        destroyed = true;
        stopArrivals();
        amapMarkers.clear();
        demo.stopPop();
        removeCallbacks(loadNearby);
        if (mapView != null) mapView.onDestroy();
        if (baidu != null) baidu.destroy();
        for (BitmapDescriptor descriptor : markerIcons) descriptor.recycle();
        markerIcons.clear();
    }
    void save(Bundle state) {
        if (mapView != null) mapView.onSaveInstanceState(state);
        if (baidu != null) baidu.save(state);
        if (!online()) {
            state.putDouble("demoLat", demo.centerLat);
            state.putDouble("demoLng", demo.centerLng);
            state.putDouble("demoSpan", demo.span);
        }
    }

    void restoreDemo(Bundle state) {
        demo.centerLat = state.getDouble("demoLat", DemoViewport.LAT);
        demo.centerLng = state.getDouble("demoLng", DemoViewport.LNG);
        demo.span = state.getDouble("demoSpan", DemoViewport.SPAN);
        demo.redraw();
    }

    private void addCoverPin(Spot spot, PlaceCovers covers) {
        if (pins.containsKey(spot.id)) return;
        Bitmap image = covers.bitmap(spot);
        if (image != null) pins.put(spot.id, new Pin(spot, image));
    }

    void update(List<Pin> visiblePins, Spot selected, boolean move, boolean examples, PlaceCovers covers) {
        visibleCovers = covers;
        pins.clear();
        for (Pin pin : visiblePins) {
            Bitmap cover = covers == null || pin.photo != null ? null : covers.bitmap(pin.spot);
            pins.put(pin.spot.id, cover == null ? pin
                    : new Pin(pin.spot, pin.checkedIn, pin.ownStatus, pin.friendStatus, cover));
        }
        if (covers != null && examples) {
            if (!online()) for (Spot spot : EXAMPLES) addCoverPin(spot, covers);
            if (selected != null) addCoverPin(selected, covers);
        }
        this.selected = selected;
        if (selected != null) {
            ValueAnimator entry = entering.get(selected.id);
            if (entry != null) entry.cancel();
        }
        if (this.examples != examples) {
            this.examples = examples;
            cameraIdle();
        }
        if (selected == null) demo.stopPop();
        if (move && selected != null && !online()) demo.focus(selected);
        demo.redraw();
        if (baidu != null) {
            baidu.refreshMarkers(pins, selected, location, move);
            if (move && selected != null) baidu.center(selected);
        }
        if (amap == null) return;
        refreshMarkers(move);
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
        demo.redraw();
        if (baidu != null) {
            baidu.refreshMarkers(pins, selected, location, false);
            baidu.center(location);
        }
        if (amap != null) {
            refreshMarkers(false);
            amap.animateCamera(CameraUpdateFactory.newLatLngZoom(point, 16));
        }
    }

    void resetDemo() {
        demo.stopPop();
        demo.centerLat = DemoViewport.LAT;
        demo.centerLng = DemoViewport.LNG;
        demo.span = DemoViewport.SPAN;
        location = null;
        demo.redraw();
    }

    void fitPins(int top, int bottom) {
        demo.stopPop();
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
        int height = Math.max(1, getHeight());
        demo.span = DemoViewport.fitSpan(maxLat - minLat, maxLng - minLng,
                getWidth(), height, top, bottom, Math.round(52 * density));
        // Center the extent in the area below the friend banner, leaving room for photos.
        demo.centerLat = (minLat + maxLat) / 2 + (top - bottom) * demo.span / (2 * height);
        demo.centerLng = (minLng + maxLng) / 2;
        demo.redraw();
        if (baidu != null) baidu.fit(pins.values());
        if (amap != null) post(() -> {
            if (amap != null && getWidth() > 0 && getHeight() > 0) {
                amap.moveCamera(CameraUpdateFactory.newLatLngBounds(bounds.build(), 80));
            }
        });
    }

    private void refreshMarkers(boolean pop) {
        amapMarkers.clear();
        amap.clear();
        for (BitmapDescriptor descriptor : markerIcons) descriptor.recycle();
        markerIcons.clear();
        for (Pin pin : pins.values()) {
            if (selected == null || !pin.spot.id.equals(selected.id)) addMarker(pin.spot, false);
        }
        if (selected != null) {
            Marker marker = addMarker(selected, true);
            if (pop && marker != null && MapPop.enabled()) {
                ScaleAnimation animation = new ScaleAnimation(MapPop.PEAK, 1, MapPop.PEAK, 1);
                animation.setDuration(MapPop.DURATION_MS);
                animation.setInterpolator(MapPop::rebound);
                marker.setAnimation(animation);
                marker.startAnimation();
            }
        }
        if (location != null) addMarker(location, false);
    }

    private Marker addMarker(Spot spot, boolean active) {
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
        Marker result = amap.addMarker(marker);
        if (result != null && spot != location) {
            result.setObject(spot);
            amapMarkers.put(spot.id, result);
        }
        return result;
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
        // SDK markers include the score in their bitmap so it scales with the photo.
        float height = hasSelectedBadge(pin) ? (MapRatings.SELECTED_TOP + 2) / MARKER_ANCHOR_Y : 72;
        Bitmap marker = Bitmap.createBitmap(Math.round(30 * density) + (int) Math.ceil(right),
                Math.round(height * density), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(marker);
        float x = marker.getWidth() * markerAnchorX(marker), y = marker.getHeight() * MARKER_ANCHOR_Y;
        if (currentLocation) drawDot(canvas, paint, x, y, 8 * density, LOCATION);
        else {
            drawPin(canvas, paint, pin, x, y, density);
            if (pin.hasStatus()) drawLabel(canvas, paint, pin, x + labelLeft(pin, density), y, density);
        }
        return marker;
    }

    float markerAnchorX(Bitmap marker) {
        return Math.round(30 * getResources().getDisplayMetrics().density) / (float) marker.getWidth();
    }

    static boolean hitPhoto(float dx, float dy, float density) {
        return Math.abs(dx) <= (PHOTO_HALF_WIDTH + 1) * density
                && dy >= -PHOTO_TOP * density && dy <= -PHOTO_BOTTOM * density;
    }

    static void drawPhoto(Canvas canvas, Paint paint, Bitmap photo, float x, float y, float density) {
        float half = PHOTO_HALF_WIDTH * density;
        RectF frame = new RectF(x - half, y - PHOTO_TOP * density, x + half, y - PHOTO_BOTTOM * density);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.WHITE);
        paint.setFilterBitmap(true);
        canvas.drawRoundRect(frame.left - density, frame.top - density, frame.right + density,
                frame.bottom + density, 8 * density, 8 * density, paint);
        Path shape = new Path();
        shape.addRoundRect(frame, 7 * density, 7 * density, Path.Direction.CW);
        float scale = Math.max(frame.width() / photo.getWidth(), frame.height() / photo.getHeight());
        float dx = photo.getWidth() * scale / 2, dy = photo.getHeight() * scale / 2;
        canvas.save();
        canvas.clipPath(shape);
        canvas.drawBitmap(photo, null, new RectF(x - dx, frame.centerY() - dy, x + dx, frame.centerY() + dy), paint);
        canvas.restore();
    }

    private void drawPin(Canvas canvas, TextPaint paint, Pin pin, float x, float y, float density) {
        if (pin.photo != null) drawPhoto(canvas, paint, pin.photo, x, y, density);
        if (hasSelectedBadge(pin)) ratings.drawSelected(canvas, selected.rating, x, y);
        if (!pin.hasStatus()) {
            drawDot(canvas, paint, x, y, 7 * density, NOTE_PIN);
            return;
        }
        float offset = pin.shared() ? 10 * density : 0;
        if (pin.ownStatus != null) drawStatusIcon(canvas, paint, pin.checkedIn, x - offset, y, density, OWN_PIN);
        if (pin.friendStatus != null) drawStatusIcon(canvas, paint, true, x + offset, y, density, FRIEND_PIN);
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
        else MapIcon.bookmarkPath(icon);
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
        return (pin.photo != null ? PHOTO_HALF_WIDTH + 3 : pin.shared() ? 23 : 15) * density;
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
        for (Spot spot : DEMO_RATINGS) candidates.put(spot.id, spot);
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
        searchAmap(keyword, city, null, 0, callback);
    }

    private void searchAmap(String keyword, String city, LatLng center, int radius, Results callback) {
        try {
            // Nearby dining and sightseeing POIs include ratings when the provider has reviews.
            PoiSearch.Query query = new PoiSearch.Query(keyword, center == null ? "" : "050000|110000", city);
            query.setCityLimit(false);
            query.setPageSize(center == null ? 12 : 25);
            query.setPageNum(1);
            if (center != null) query.setExtensions(PoiSearch.EXTENSIONS_ALL);
            PoiSearch search = new PoiSearch(getContext().getApplicationContext(), query);
            if (center != null) {
                search.setBound(new PoiSearch.SearchBound(new LatLonPoint(center.latitude, center.longitude),
                        radius, false));
            }
            search.setOnPoiSearchListener(new PoiSearch.OnPoiSearchListener() {
                @Override public void onPoiItemSearched(com.amap.api.services.core.PoiItem item, int code) { }

                @Override public void onPoiSearched(com.amap.api.services.poisearch.PoiResult result, int code) {
                    List<Spot> found = new ArrayList<>();
                    if (code == 1000 && result != null && result.getPois() != null) {
                        for (com.amap.api.services.core.PoiItem item : result.getPois()) {
                            if (item.getLatLonPoint() == null) continue;
                            double rating = 0;
                            if (item.getPoiExtension() != null) {
                                String value = clean(item.getPoiExtension().getmRating());
                                try { rating = Double.parseDouble(value); }
                                catch (NumberFormatException ignored) { /* Unrated place. */ }
                            }
                            found.add(new Spot("amap:" + item.getPoiId(), clean(item.getTitle()), clean(item.getSnippet()),
                                    item.getLatLonPoint().getLatitude(), item.getLatLonPoint().getLongitude(), rating));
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
        private final ScaleGestureDetector scale;
        private final ValueAnimator pop = ValueAnimator.ofFloat(0, 1);
        private float markerScale = 1;
        private int ratingsAlpha = 255;
        private double centerLat = DemoViewport.LAT, centerLng = DemoViewport.LNG, span = DemoViewport.SPAN;

        DemoMap(Context context) {
            super(context);
            setContentDescription("南京示意地图，双指缩放，点击地点或示例评分，长按添加地点");
            scale = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override public boolean onScale(ScaleGestureDetector detector) {
                    stopPop();
                    double before = span;
                    span = Math.max(0.004, Math.min(0.416, before / detector.getScaleFactor()));
                    centerLng += (before - span) * (detector.getFocusX() / getWidth() - 0.5);
                    centerLat += (before - span) * (0.5 - detector.getFocusY() / getHeight());
                    redraw();
                    return true;
                }
            });
            scale.setQuickScaleEnabled(false);
            gestures = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
                @Override public boolean onDown(MotionEvent event) { return true; }

                @Override public boolean onSingleTapUp(MotionEvent event) {
                    Spot nearest = null;
                    double distance = 16 * density;
                    for (Spot spot : spots().values()) {
                        Pin pin = pins.get(spot.id);
                        float dx = event.getX() - x(spot.lng);
                        float dy = event.getY() - y(spot.lat);
                        // Keep the final tap target during entry and include the overshoot.
                        float factor = selected != null && selected.id.equals(spot.id)
                                ? markerScale : Math.max(1, entryScale(spot.id));
                        dx /= factor;
                        dy = (dy - 10 * density) / factor + 10 * density;
                        if (hasSelectedBadge(pin) && MapRatings.hitSelected(dx, dy, density)) {
                            nearest = selected;
                            break;
                        }
                        float offset = pin != null && pin.shared() ? 10 * density : 0;
                        double candidate = Math.hypot(Math.abs(dx) - offset, dy);
                        if (pin != null && pin.photo != null && hitPhoto(dx, dy, density)) {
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
                    if (last.getPointerCount() > 1) return true;
                    stopPop();
                    centerLng += span * dx / getWidth();
                    centerLat -= span * dy / getHeight();
                    redraw();
                    return true;
                }
            });
        }

        private void redraw() {
            invalidate();
            PlaceMap.this.invalidate();
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            scale.onTouchEvent(event);
            return gestures.onTouchEvent(event);
        }
        @Override public boolean performClick() { return super.performClick(); }

        void center(Spot spot) {
            stopPop();
            centerLat = spot.lat;
            centerLng = spot.lng;
        }

        void focus(Spot spot) {
            if (!MapPop.enabled()) {
                center(spot);
                return;
            }
            // Search may return a distant place. Only pan across the current viewport.
            if (Math.abs(centerLat - spot.lat) > span / 2 || Math.abs(centerLng - spot.lng) > span / 2) {
                center(spot);
            } else stopPop();
            double fromLat = centerLat, fromLng = centerLng;
            boolean panning = fromLat != spot.lat || fromLng != spot.lng;
            pop.setDuration(MapPop.DURATION_MS);
            pop.setInterpolator(new LinearInterpolator());
            pop.addUpdateListener(animation -> {
                float t = animation.getAnimatedFraction();
                float travel = MapPop.pan(t);
                centerLat = fromLat + (spot.lat - fromLat) * travel;
                centerLng = fromLng + (spot.lng - fromLng) * travel;
                markerScale = MapPop.scale(t);
                // Computing a fresh ranking while moving makes intermediate photos flash on screen.
                ratingsAlpha = panning ? MapPop.ratingsAlpha(t) : 255;
                redraw();
            });
            pop.start();
        }

        void stopPop() {
            pop.cancel();
            pop.removeAllUpdateListeners();
            markerScale = 1;
            ratingsAlpha = 255;
            redraw();
        }

        private float x(double lng) { return (float) (((lng - centerLng) / span + 0.5) * getWidth()); }
        private float y(double lat) { return (float) (((centerLat - lat) / span + 0.5) * getHeight()); }

        private float labelX(Pin pin, float x) {
            float factor = selected != null && selected.id.equals(pin.spot.id) ? Math.max(1, markerScale) : 1;
            return DemoViewport.labelX(x, labelLeft(pin, density) * factor, labelWidth(measure, pin, density),
                    getWidth(), 5 * density);
        }

        private float labelY(Pin pin, float y) {
            float pad = labelHalfHeight(pin, density) + 2 * density;
            return Math.max(getPaddingTop() + pad, Math.min(y, getHeight() - getPaddingBottom() - pad));
        }

        private boolean labelContains(Pin pin, float touchX, float touchY) {
            float x = x(pin.spot.lng), y = y(pin.spot.lat);
            if (!pin.hasStatus() || x < 0 || x > getWidth() || y < 0 || y > getHeight()
                    || Math.abs(touchY - labelY(pin, y)) > labelHalfHeight(pin, density)) return false;
            float left = labelX(pin, x);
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
            canvas.translate(x(DemoViewport.WEST), y(DemoViewport.NORTH));
            canvas.scale(getWidth() * (float) (DemoViewport.SPAN / span) / 400f,
                    getHeight() * (float) (DemoViewport.SPAN / span) / 380f);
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
            canvas.save();
            canvas.clipRect(0, getPaddingTop(), getWidth(), getHeight() - getPaddingBottom());
            Map<String, Spot> spots = spots();
            Spot active = spots.get(selected == null ? "" : selected.id);
            for (Spot spot : spots.values()) if (spot != active && !pins.containsKey(spot.id)) pin(canvas, spot, false);
            for (Pin pin : pins.values()) if (!pin.spot.id.equals(active == null ? "" : active.id)) pin(canvas, pin.spot, false);
            if (active != null) pin(canvas, active, true);
            if (location != null) drawDot(canvas, paint, x(location.lng), y(location.lat), 8 * density, LOCATION);
            canvas.restore();
        }

        private void pin(Canvas canvas, Spot spot, boolean active) {
            float x = x(spot.lng), y = y(spot.lat), r = density * (active ? 9 : 6);
            if (x < 0 || x > getWidth() || y < 0 || y > getHeight()) return;
            Pin pin = pins.get(spot.id);
            canvas.save();
            float factor = active ? markerScale : entryScale(spot.id);
            canvas.scale(factor, factor, x, y + 10 * density);
            if (pin != null) {
                drawPin(canvas, paint, pin, x, y, density);
            } else {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(active ? MainActivity.PALE : MainActivity.WHITE);
                canvas.drawCircle(x, y, r + 3 * density, paint);
                paint.setColor(active ? MainActivity.INK : MainActivity.ACCENT);
                canvas.drawCircle(x, y, r, paint);
            }
            canvas.restore();
            if (pin != null && pin.hasStatus()) {
                drawLabel(canvas, paint, pin, labelX(pin, x), labelY(pin, y), density);
                return;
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

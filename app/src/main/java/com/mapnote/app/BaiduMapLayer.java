package com.mapnote.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Point;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import com.baidu.mapapi.CoordType;
import com.baidu.mapapi.RequestAuthResultListener;
import com.baidu.mapapi.SDKInitializer;
import com.baidu.mapapi.animation.ScaleAnimation;
import com.baidu.mapapi.map.BaiduMap;
import com.baidu.mapapi.map.BitmapDescriptor;
import com.baidu.mapapi.map.BitmapDescriptorFactory;
import com.baidu.mapapi.map.LogoPosition;
import com.baidu.mapapi.map.MapPoi;
import com.baidu.mapapi.map.MapStatus;
import com.baidu.mapapi.map.MapStatusUpdateFactory;
import com.baidu.mapapi.map.Marker;
import com.baidu.mapapi.map.MarkerOptions;
import com.baidu.mapapi.map.TextureMapView;
import com.baidu.mapapi.model.LatLng;
import com.baidu.mapapi.model.LatLngBounds;
import com.baidu.mapapi.search.core.PoiInfo;
import com.baidu.mapapi.search.core.SearchResult;
import com.baidu.mapapi.search.poi.OnGetPoiSearchResultListener;
import com.baidu.mapapi.search.poi.PoiCitySearchOption;
import com.baidu.mapapi.search.poi.PoiDetailResult;
import com.baidu.mapapi.search.poi.PoiDetailSearchResult;
import com.baidu.mapapi.search.poi.PoiIndoorResult;
import com.baidu.mapapi.search.poi.PoiNearbySearchOption;
import com.baidu.mapapi.search.poi.PoiResult;
import com.baidu.mapapi.search.poi.PoiSearch;
import com.baidu.mapapi.search.sug.SuggestionResult;
import com.baidu.mapapi.search.sug.SuggestionSearch;
import com.baidu.mapapi.search.sug.SuggestionSearchOption;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import static com.mapnote.app.JournalStore.Spot;

final class BaiduMapLayer {
    private static final long SEARCH_TIMEOUT_MS = 10_000;
    private static final String SEARCH_ERROR = "百度地图搜索暂不可用，请检查网络和地图设置后重试。";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<BitmapDescriptor> markerIcons = new ArrayList<>();
    private final Map<String, Marker> markers = new HashMap<>();
    private final Set<Runnable> cancelSearches = new LinkedHashSet<>();
    private final PlaceMap owner;
    private final RequestAuthResultListener authListener;
    private TextureMapView view;
    private BaiduMap map;
    private boolean loaded, closed;

    BaiduMapLayer(PlaceMap owner, String key, Bundle state, PlaceMap.Listener listener,
                  Runnable ready, Consumer<String> failed) {
        this.owner = owner;
        Context context = owner.getContext().getApplicationContext();
        authListener = (status, message) -> {
            if (status != 0 && status != RequestAuthResultListener.STATUS_AUTH_RESULT_NULL) {
                handler.post(() -> {
                    if (!closed) failed.accept("百度地图鉴权失败，请检查网络，或联系管理员核对 Android AK 和签名。");
                });
            }
        };
        try {
            SDKInitializer.setAgreePrivacy(context, true);
            SDKInitializer.setApiKey(key);
            SDKInitializer.addAuthResultListener(authListener);
            SDKInitializer.initialize(context);
            // Stored places from AMap and new Baidu results use the same coordinate system in China.
            SDKInitializer.setCoordType(CoordType.GCJ02);
            view = new TextureMapView(owner.getContext());
            map = view.getMap();
            view.showZoomControls(false);
            view.showScaleControl(false);
            view.setLogoPosition(LogoPosition.logoPostionRightBottom);
            map.getUiSettings().setRotateGesturesEnabled(false);
            map.getUiSettings().setOverlookingGesturesEnabled(false);
            map.setOnMapLongClickListener(point -> listener.onDrop(point.latitude, point.longitude));
            map.setOnMapClickListener(new BaiduMap.OnMapClickListener() {
                @Override public void onMapClick(LatLng point) { }
                @Override public void onMapPoiClick(MapPoi item) {
                    Spot spot = spot(item.getUid(), item.getName(), "", item.getPosition());
                    if (spot != null) listener.onSelect(spot);
                }
            });
            map.setOnMarkerClickListener(marker -> {
                Bundle info = marker.getExtraInfo();
                Spot spot = info == null ? null : owner.spotForMarker(info.getString("id"));
                if (spot != null) listener.onSelect(spot);
                return true;
            });
            LatLng target = state == null ? new LatLng(32.055, 118.794)
                    : new LatLng(state.getDouble("latitude", 32.055), state.getDouble("longitude", 118.794));
            map.setMapStatus(MapStatusUpdateFactory.newLatLngZoom(target, state == null ? 13 : state.getFloat("zoom", 13)));
            map.setOnMapStatusChangeListener(new BaiduMap.OnMapStatusChangeListener() {
                @Override public void onMapStatusChangeStart(MapStatus status) { owner.cameraMoving(); }
                @Override public void onMapStatusChangeStart(MapStatus status, int reason) { owner.cameraMoving(); }
                @Override public void onMapStatusChange(MapStatus status) { }
                @Override public void onMapStatusChangeFinish(MapStatus status) {
                    if (!closed) owner.cameraIdle();
                }
            });
            map.setOnMapLoadedCallback(() -> {
                loaded = true;
                if (!closed) {
                    ready.run();
                    owner.cameraIdle();
                }
            });
            handler.postDelayed(() -> {
                if (!loaded && !closed && view.isShown()) {
                    failed.accept("百度地图加载超时，请检查网络后重试。");
                }
            }, 12_000);
        } catch (RuntimeException | LinkageError failure) {
            destroy();
            throw failure;
        }
    }

    TextureMapView view() { return view; }
    MapStatus camera() { return loaded ? map.getMapStatus() : null; }
    Point project(Spot spot) { return map.getProjection().toScreenLocation(point(spot)); }
    void resume() { view.onResume(); }
    void pause() { view.onPause(); }

    void save(Bundle state) {
        MapStatus camera = map.getMapStatus();
        if (camera == null) return;
        state.putDouble("latitude", camera.target.latitude);
        state.putDouble("longitude", camera.target.longitude);
        state.putFloat("zoom", camera.zoom);
    }

    void destroy() {
        closed = true;
        handler.removeCallbacksAndMessages(null);
        SDKInitializer.removeAuthResultListener(authListener);
        for (Runnable cancel : new ArrayList<>(cancelSearches)) cancel.run();
        if (view != null) view.onDestroy();
        recycleIcons();
    }

    void refreshMarkers(Map<String, PlaceMap.Pin> pins, Spot selected, Spot location, boolean pop) {
        map.clear();
        recycleIcons();
        for (PlaceMap.Pin pin : pins.values()) {
            if (selected == null || !pin.spot.id.equals(selected.id)) addMarker(pin.spot, pin, false, false);
        }
        if (selected != null) {
            Marker marker = addMarker(selected, pins.get(selected.id), true, false);
            if (pop && marker != null && MapPop.enabled()) {
                ScaleAnimation animation = new ScaleAnimation(MapPop.PEAK, 1);
                animation.setDuration(MapPop.DURATION_MS);
                animation.setInterpolator(MapPop::rebound);
                marker.setAnimation(animation);
                marker.startAnimation();
            }
        }
        if (location != null) addMarker(location, null, false, true);
    }

    private Marker addMarker(Spot spot, PlaceMap.Pin pin, boolean active, boolean location) {
        PlaceMap.Pin style = pin == null && !location ? new PlaceMap.Pin(spot, null) : pin;
        Bitmap bitmap = owner.pinBitmap(style, location);
        BitmapDescriptor icon = BitmapDescriptorFactory.fromBitmap(bitmap);
        markerIcons.add(icon);
        Bundle info = new Bundle();
        info.putString("id", spot.id);
        Marker marker = (Marker) map.addOverlay(new MarkerOptions().position(point(spot)).extraInfo(info).icon(icon)
                .anchor(owner.markerAnchorX(bitmap), PlaceMap.MARKER_ANCHOR_Y)
                .zIndex(active ? 2 : 1).clickable(!location));
        if (!location && marker != null) markers.put(spot.id, marker);
        return marker;
    }

    void animateArrival(String id, int delay) {
        Marker marker = markers.get(id);
        if (marker == null) return;
        ScaleAnimation animation = new ScaleAnimation(MapPop.ARRIVAL_START, 1);
        animation.setDuration(MapPop.ARRIVAL_MS + delay);
        animation.setInterpolator(t -> MapPop.arrival(t, delay));
        marker.setAnimation(animation);
        marker.startAnimation();
    }

    private void recycleIcons() {
        markers.clear();
        for (BitmapDescriptor icon : markerIcons) icon.recycle();
        markerIcons.clear();
    }

    void center(Spot spot) {
        map.animateMapStatus(MapStatusUpdateFactory.newLatLngZoom(point(spot), 16));
    }

    void fit(Collection<PlaceMap.Pin> pins) {
        LatLngBounds.Builder bounds = new LatLngBounds.Builder();
        LatLng first = point(pins.iterator().next().spot);
        boolean different = false;
        for (PlaceMap.Pin pin : pins) {
            LatLng next = point(pin.spot);
            bounds.include(next);
            different |= first.latitude != next.latitude || first.longitude != next.longitude;
        }
        int padding = Math.round(40 * view.getResources().getDisplayMetrics().density);
        if (different) map.setMapStatus(MapStatusUpdateFactory.newLatLngBounds(bounds.build(), padding, padding, padding, padding));
        else map.setMapStatus(MapStatusUpdateFactory.newLatLngZoom(first, 16));
    }

    void search(String keyword, String city, PlaceMap.Results callback) {
        PoiNearbySearchOption nearby = city.isEmpty()
                ? new PoiNearbySearchOption().location(map.getMapStatus().target)
                        .radius(50_000).keyword(keyword).pageCapacity(12) : null;
        search(keyword, city, nearby, callback);
    }

    void searchNearby(double lat, double lng, int radius, PlaceMap.Results callback) {
        PoiNearbySearchOption nearby = new PoiNearbySearchOption().location(new LatLng(lat, lng))
                .radius(radius).keyword("美食$旅游景点").scope(2).pageCapacity(20);
        search("", "", nearby, callback);
    }

    private void search(String keyword, String city, PoiNearbySearchOption nearby, PlaceMap.Results callback) {
        PoiSearch search = PoiSearch.newInstance();
        Runnable cancel = search::destroy;
        Runnable timeout = trackSearch(cancel, () -> callback.complete(new ArrayList<>(), SEARCH_ERROR));
        try {
            search.setOnGetPoiSearchResultListener(new OnGetPoiSearchResultListener() {
                @Override public void onGetPoiResult(PoiResult result) {
                    if (!finishSearch(cancel, timeout)) return;
                    List<Spot> spots = new ArrayList<>();
                    if (result != null && result.getAllPoi() != null) for (PoiInfo item : result.getAllPoi()) {
                        double rating = item.poiDetailInfo == null ? 0 : item.poiDetailInfo.getOverallRating();
                        Spot spot = spot(item.uid, item.name, item.address, item.location, rating);
                        if (spot != null) spots.add(spot);
                    }
                    callback.complete(spots, searchError(result));
                }
                @Override public void onGetPoiDetailResult(PoiDetailResult result) { }
                @Override public void onGetPoiDetailResult(PoiDetailSearchResult result) { }
                @Override public void onGetPoiIndoorResult(PoiIndoorResult result) { }
            });
            boolean started = nearby != null
                    ? search.searchNearby(nearby)
                    : search.searchInCity(new PoiCitySearchOption().city(city)
                            .keyword(keyword).cityLimit(false).pageCapacity(12));
            if (!started && finishSearch(cancel, timeout)) callback.complete(new ArrayList<>(), SEARCH_ERROR);
        } catch (RuntimeException failure) {
            if (finishSearch(cancel, timeout)) callback.complete(new ArrayList<>(), SEARCH_ERROR);
        }
    }

    void recommend(String keyword, String city, PlaceMap.Recommendations callback) {
        SuggestionSearch search = SuggestionSearch.newInstance();
        Runnable cancel = search::destroy;
        Runnable timeout = trackSearch(cancel, () -> callback.complete(new ArrayList<>(), SEARCH_ERROR));
        try {
            search.setOnGetSuggestionResultListener(result -> {
                if (!finishSearch(cancel, timeout)) return;
                List<PlaceMap.Suggestion> suggestions = new ArrayList<>();
                if (result != null && result.getAllSuggestions() != null) {
                    for (SuggestionResult.SuggestionInfo item : result.getAllSuggestions()) {
                        String name = clean(item.key);
                        if (name.isEmpty()) continue;
                        String address = clean(item.address);
                        if (address.isEmpty()) address = (clean(item.city) + " " + clean(item.district)).trim();
                        suggestions.add(new PlaceMap.Suggestion(name, address, spot(item.uid, name, address, item.pt)));
                    }
                }
                callback.complete(suggestions, searchError(result));
            });
            boolean started = search.requestSuggestion(new SuggestionSearchOption().keyword(keyword)
                    .city(city.isEmpty() ? "全国" : city).citylimit(false).location(map.getMapStatus().target));
            if (!started && finishSearch(cancel, timeout)) callback.complete(new ArrayList<>(), SEARCH_ERROR);
        } catch (RuntimeException failure) {
            if (finishSearch(cancel, timeout)) callback.complete(new ArrayList<>(), SEARCH_ERROR);
        }
    }

    private Runnable trackSearch(Runnable cancel, Runnable onTimeout) {
        cancelSearches.add(cancel);
        Runnable timeout = () -> {
            if (cancelSearches.remove(cancel)) {
                cancel.run();
                onTimeout.run();
            }
        };
        handler.postDelayed(timeout, SEARCH_TIMEOUT_MS);
        return timeout;
    }

    private boolean finishSearch(Runnable cancel, Runnable timeout) {
        handler.removeCallbacks(timeout);
        if (closed || !cancelSearches.remove(cancel)) return false;
        cancel.run();
        return true;
    }

    private static String searchError(SearchResult result) {
        if (result == null) return SEARCH_ERROR;
        switch (result.error) {
            case NO_ERROR:
            case RESULT_NOT_FOUND:
                return null;
            case KEY_ERROR:
                return "百度地图密钥未通过验证，请联系管理员检查 Android AK。";
            case PERMISSION_UNFINISHED:
                return "百度地图正在验证密钥，请稍后重试。";
            default:
                return SEARCH_ERROR;
        }
    }

    private static LatLng point(Spot spot) { return new LatLng(spot.lat, spot.lng); }
    private static String clean(String text) { return text == null ? "" : text.trim(); }

    private static Spot spot(String id, String name, String address, LatLng point) {
        return spot(id, name, address, point, 0);
    }

    private static Spot spot(String id, String name, String address, LatLng point, double rating) {
        if (point == null || clean(id).isEmpty() || clean(name).isEmpty()) return null;
        return new Spot("baidu:" + id, name.trim(), clean(address), point.latitude, point.longitude, rating);
    }
}

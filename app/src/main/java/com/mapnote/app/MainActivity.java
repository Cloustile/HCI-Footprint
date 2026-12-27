package com.mapnote.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.Manifest;
import android.content.ClipData;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.DatePicker;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.MediaController;
import android.widget.ScrollView;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.Spinner;
import android.widget.ArrayAdapter;
import android.widget.TextView;
import android.widget.TimePicker;
import android.widget.Toast;
import android.widget.VideoView;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.text.DateFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.mapnote.app.JournalStore.Attachment;
import static com.mapnote.app.JournalStore.Note;
import static com.mapnote.app.JournalStore.Place;
import static com.mapnote.app.JournalStore.Spot;

public final class MainActivity extends Activity implements PlaceMap.Listener {
    static final int PAPER = 0xfffaf4ea;
    static final int WHITE = 0xfffffcf7;
    static final int INK = 0xff392719;
    static final int MUTED = 0xff6e5b49;
    static final int ACCENT = 0xff80552e;
    static final int PALE = 0xfff1e0c8;
    static final int BORDER = 0xffe5d5c0;
    static final int RED = 0xffa13f31;
    private static final int PICK_MEDIA = 46;
    private static final int PICK_AVATAR = 47;
    private static final int REQUEST_LOCATION = 48;
    private static final long RECOMMEND_DELAY_MS = 400;
    private static final int MAX_RECOMMENDATIONS = 8;
    private static final Pattern LINK = Pattern.compile("https://[A-Za-z0-9._~:/?#\\[\\]@!$&'()*+,;=%-]+", Pattern.CASE_INSENSITIVE);
    private static final String AMAP_PRIVACY = "https://lbs.amap.com/pages/privacy/";
    private static final String BAIDU_PRIVACY = "https://lbsyun.baidu.com/docs/pcsa?title=compliance%2Fopenprivacy";

    private final ExecutorService mediaWorker = Executors.newSingleThreadExecutor();
    private final Handler searchHandler = new Handler(Looper.getMainLooper());
    private JournalStore journal;
    private SocialStore social;
    private SocialPages socialPages;
    private PlaceCovers covers;
    private String viewer;
    private SharedPreferences settings;
    private FrameLayout root, home;
    private LinearLayout searchBar, controls, footprintBanner;
    private ScrollView preview;
    private PlaceMap map;
    private TextView mapMode;
    private String mapLabel = "示例地图 · 南京";
    private String activeMapProvider;
    private TextView noteSave, noteAttach;
    private MapIcon photoButton, messagesButton;
    private Runnable avatarRefresh;
    private View avatarOrigin;
    private Runnable detailBack;
    private Runnable editorBack;
    private String detailBackLabel;
    private VideoView previewVideo;
    private boolean importingAvatar;
    private Spinner visibilityField;
    private EditText searchField, titleField, bodyField;
    private ScrollView recommendationPanel;
    private LinearLayout recommendationList;
    private Runnable pendingRecommendation;
    private LinearLayout mediaList;
    private View page;
    private Runnable pageBack;
    private Bundle pageState = new Bundle();
    private Bundle mapOrigin, editorOrigin, placeOrigin;
    private ScrollView pageScroll;
    private String footprintPeer;
    private boolean compareFootprints, showPhotos;
    private int topInset, bottomInset, leftInset, rightInset, keyboardInset;
    private LocationListener locationListener;
    private Runnable locationTimeout;
    private final android.util.LruCache<String, Bitmap> thumbnails = new android.util.LruCache<>(40);
    private Spot selected;
    private String detailId;
    private String noteId;
    private List<Attachment> original = new ArrayList<>();
    private List<Attachment> draft = new ArrayList<>();
    private int searchGeneration;
    private boolean savingMedia;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        settings = getSharedPreferences("settings", MODE_PRIVATE);
        try {
            social = new SocialStore(this);
            viewer = social.active();
            journal = social.journal(viewer);
        } catch (IOException | JSONException error) {
            android.util.Log.e("Footprint", "Could not load accounts", error);
            new AlertDialog.Builder(this).setMessage("无法读取 Footprint 数据，请检查设备存储。")
                    .setPositiveButton("关闭", (dialog, choice) -> finish()).setCancelable(false).show();
            return;
        }
        socialPages = new SocialPages(this, social, viewer);
        covers = new PlaceCovers(getAssets());
        showPhotos = settings.getBoolean("showPhotos-" + viewer, true);

        getWindow().setStatusBarColor(android.graphics.Color.TRANSPARENT);
        getWindow().setNavigationBarColor(android.graphics.Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
        } else if (Build.VERSION.SDK_INT >= 26) {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                    | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }
        root = new FrameLayout(this);
        root.setBackgroundColor(PAPER);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                WindowInsetsController controller = view.getWindowInsetsController();
                if (controller != null) controller.setSystemBarsAppearance(
                        WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                        WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                android.graphics.Insets ime = insets.getInsets(WindowInsets.Type.ime());
                leftInset = bars.left;
                rightInset = bars.right;
                topInset = bars.top;
                bottomInset = bars.bottom;
                keyboardInset = ime.bottom;
                positionOverlays();
                applyPageInsets();
                return WindowInsets.CONSUMED;
            }
            return insets;
        });
        setContentView(root);
        Bundle accountState = state != null && viewer.equals(state.getString("viewer")) ? state : null;
        createHome(accountState);
        covers.load(this, mediaWorker, () -> updateMap(false));
        if (accountState != null) restorePage(accountState);
        if (SocialStore.ADMIN.equals(viewer) && page == null) socialPages.profile(viewer, this::showHome);
    }

    private void createHome(Bundle state) {
        home = new FrameLayout(this);
        home.setFocusableInTouchMode(true);
        root.addView(home, new FrameLayout.LayoutParams(-1, -1));
        map = new PlaceMap(this, this);
        home.addView(map, new FrameLayout.LayoutParams(-1, -1));

        searchBar = row();
        searchBar.setBackground(shape(WHITE, 29, BORDER));
        searchBar.setElevation(dp(6));
        pad(searchBar, 9, 0, 4, 0);
        searchField = input("搜索地点", "", true);
        searchField.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        searchField.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchField.setOnEditorActionListener((view, action, event) -> {
            if (action == EditorInfo.IME_ACTION_SEARCH) { search(); return true; }
            return false;
        });
        searchBar.addView(searchField, weighted());
        MapIcon searchButton = icon(MapIcon.Symbol.SEARCH, "搜索", PALE, ACCENT, this::search);
        MapPop.attachButton(searchButton);
        searchBar.addView(searchButton, new LinearLayout.LayoutParams(dp(46), dp(46)));
        home.addView(searchBar);

        mapMode = flatAction(mapLabel, ACCENT, () -> {
            if (footprintPeer == null) showSettings(this::showHome);
        });
        mapMode.setTextSize(12);
        mapMode.setMinHeight(dp(36));
        mapMode.setBackground(ripple(WHITE, 16));
        pad(mapMode, 10, 3, 10, 3);
        mapMode.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        home.addView(mapMode);
        setMapLabel(mapLabel);
        String provider = selectedProvider();
        activeMapProvider = provider;
        Bundle camera = state != null && provider.equals(state.getString("mapProvider", "amap"))
                ? state.getBundle("map") : null;
        if ("demo".equals(provider) && camera != null) map.restoreDemo(camera);
        if ("amap".equals(provider)) {
            if (map.enableOnline(settings.getString("amapKey", ""), camera)) setMapLabel("高德地图");
            else showOfflineMap("高德地图无法加载，请检查地图设置后重试。");
        } else if ("baidu".equals(provider)) {
            setMapLabel("正在加载百度地图…");
            if (!map.enableBaidu(settings.getString("baiduKey", ""), camera, this::setMapLabel, this::showOfflineMap)) {
                showOfflineMap("百度地图无法加载，请检查地图设置后重试。");
            }
        }

        preview = new ScrollView(this);
        preview.setElevation(dp(4));
        home.addView(preview);

        controls = column();
        controls.setClipChildren(false);
        controls.setClipToPadding(false);
        addControl(icon(MapIcon.Symbol.USER, "个人资料", WHITE, ACCENT,
                () -> socialPages.profile(viewer, this::showHome)));
        addControl(icon(MapIcon.Symbol.EXPLORE, "广场", WHITE, ACCENT, () -> socialPages.plaza(0, true)));
        messagesButton = icon(MapIcon.Symbol.CHAT, "消息", WHITE, ACCENT, socialPages::inbox);
        addControl(messagesButton);
        addControl(icon(MapIcon.Symbol.LOCATION, "回到当前位置", WHITE, ACCENT, this::requestLocation));
        photoButton = icon(MapIcon.Symbol.PHOTO, "地图缩略图", WHITE, ACCENT, this::togglePhotos);
        addControl(photoButton);
        home.addView(controls);

        footprintBanner = card();
        footprintBanner.setElevation(dp(6));
        footprintBanner.setVisibility(View.GONE);
        home.addView(footprintBanner);

        recommendationPanel = new ScrollView(this);
        recommendationPanel.setBackground(shape(WHITE, 18, BORDER));
        recommendationPanel.setClipToOutline(true);
        recommendationPanel.setElevation(dp(8));
        recommendationPanel.setVisibility(View.GONE);
        home.addView(recommendationPanel);
        map.avoidControls(searchBar, controls, preview, mapMode, recommendationPanel, footprintBanner);
        footprintBanner.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            if (footprintPeer != null && (b != oldB || r != oldR)) fitFootprints();
        });
        recommendationList = column();
        pad(recommendationList, 8, 6, 8, 6);
        recommendationPanel.addView(recommendationList, new ScrollView.LayoutParams(-1, -2));

        home.addOnLayoutChangeListener((view, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            if (b - t != oldB - oldT || r - l != oldR - oldL) home.post(() -> {
                positionOverlays();
                if (footprintPeer != null) fitFootprints();
            });
        });
        positionOverlays();
        home.requestFocus();
        searchField.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence value, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable value) { scheduleRecommendations(); }
        });
        searchField.setOnFocusChangeListener((view, focused) -> {
            if (focused) scheduleRecommendations();
            else dismissRecommendations();
        });
        renderPreview();
        updateMap(false);
    }

    private void positionOverlays() {
        if (searchBar == null || recommendationPanel == null) return;
        map.setSystemInsets(topInset, bottomInset);
        boolean compact = home.getHeight() > 0 && home.getHeight() - topInset - bottomInset < dp(460);
        controls.setOrientation(compact ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        int count = controls.getChildCount();
        int width = home.getWidth() - leftInset - rightInset - dp(24);
        int gap = compact ? Math.max(0, Math.min(dp(8), (width - count * dp(48)) / (count - 1))) : dp(8);
        for (int i = 1; i < count; i++) {
            View button = controls.getChildAt(i);
            LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) button.getLayoutParams();
            int left = compact ? gap : 0;
            int top = compact ? 0 : gap;
            if (params.leftMargin != left || params.topMargin != top) {
                params.setMargins(left, top, 0, 0);
                button.setLayoutParams(params);
            }
        }
        overlay(searchBar, -1, dp(55), Gravity.TOP, 16, 10, 16, 0);
        int menuBottom = Math.round(Math.max(0, keyboardInset - bottomInset) / getResources().getDisplayMetrics().density);
        overlay(recommendationPanel, -1, -2, Gravity.TOP, 16, 70, 16, menuBottom);
        overlay(controls, -2, -2, Gravity.TOP | Gravity.END, 12, 72, 12, 0);
        // A landscape selection is centered on the map. Keep the card to its right.
        boolean sideCard = home.getWidth() > home.getHeight() && width >= dp(440);
        if (sideCard) {
            int cardWidth = Math.min(dp(320), width / 2 - dp(36));
            overlay(preview, cardWidth, -2, Gravity.BOTTOM | Gravity.END, 0, 130, 14, 12);
        } else {
            overlay(preview, -1, -2, Gravity.BOTTOM, 14, 0, compact || footprintPeer != null ? 14 : 66, 48);
        }
        overlay(footprintBanner, -1, -2, Gravity.TOP, 14, 10, 14, 0);
        overlay(mapMode, -2, -2, Gravity.BOTTOM | Gravity.START, 14, 0, 14, 5);
    }

    private void overlay(View view, int width, int height, int gravity, int left, int top, int right, int bottom) {
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(width, height, gravity);
        params.setMargins(dp(left) + leftInset, dp(top) + topInset, dp(right) + rightInset, dp(bottom) + bottomInset);
        view.setLayoutParams(params);
    }

    MapIcon icon(MapIcon.Symbol symbol, String label, int background, int foreground, Runnable run) {
        MapIcon icon = new MapIcon(this, symbol, label, foreground);
        icon.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
        icon.setBackground(ripple(background, 24));
        if (Build.VERSION.SDK_INT >= 26) icon.setTooltipText(label);
        icon.setOnClickListener(view -> run.run());
        return icon;
    }

    private void addControl(MapIcon control) {
        MapPop.attachButton(control);
        control.setElevation(dp(5));
        controls.addView(control, new LinearLayout.LayoutParams(dp(48), dp(48)));
    }

    private void togglePhotos() {
        showPhotos = !showPhotos;
        settings.edit().putBoolean("showPhotos-" + viewer, showPhotos).apply();
        updateMap(false);
        photoButton.announceForAccessibility(showPhotos ? "已显示地图缩略图" : "已隐藏地图缩略图");
    }

    private void scheduleRecommendations() {
        int request = nextSearch();
        String query = searchField.getText().toString().trim();
        if (!searchField.hasFocus() || query.isEmpty() || page != null) {
            setRecommendationsVisible(false);
            return;
        }
        if (recommendationPanel.getVisibility() == View.VISIBLE) {
            showRecommendations(Collections.emptyList(), "正在查找推荐地点…");
        }
        pendingRecommendation = () -> {
            pendingRecommendation = null;
            showRecommendations(Collections.emptyList(), "正在查找推荐地点…");
            map.recommend(query, searchCity(), (items, error) -> runOnUiThread(() -> {
                if (request != searchGeneration || isDestroyed() || page != null || !searchField.hasFocus()) return;
                showRecommendations(items, error);
            }));
        };
        searchHandler.postDelayed(pendingRecommendation, RECOMMEND_DELAY_MS);
    }

    private int nextSearch() {
        if (pendingRecommendation != null) {
            searchHandler.removeCallbacks(pendingRecommendation);
            pendingRecommendation = null;
        }
        return ++searchGeneration;
    }

    private void setRecommendationsVisible(boolean visible) {
        recommendationPanel.setVisibility(visible ? View.VISIBLE : View.GONE);
        preview.setVisibility(visible || selected == null ? View.GONE : View.VISIBLE);
    }

    private void dismissRecommendations() {
        nextSearch();
        setRecommendationsVisible(false);
    }

    private void showRecommendations(List<PlaceMap.Suggestion> items, String error) {
        recommendationList.removeAllViews();
        if (error != null || items.isEmpty()) {
            TextView status = text(error != null ? error : "暂无推荐", 13, MUTED, false);
            pad(status, 10, 10, 10, 10);
            recommendationList.addView(status);
        } else {
            TextView heading = text("推荐地点", 12, MUTED, true);
            pad(heading, 10, 4, 10, 4);
            recommendationList.addView(heading);
            for (PlaceMap.Suggestion item : items.subList(0, Math.min(items.size(), MAX_RECOMMENDATIONS))) {
                String subtitle = item.spot == null ? "搜索此关键词" : item.address;
                recommendationList.addView(placeRow(item.spot, item.name, subtitle, true, () -> {
                    if (item.spot != null) onSelect(item.spot);
                    else search(item.name);
                }));
            }
        }
        recommendationPanel.scrollTo(0, 0);
        setRecommendationsVisible(true);
    }

    private void search() {
        String query = searchField.getText().toString().trim();
        if (query.isEmpty()) { searchField.setError("请输入地点名称"); return; }
        search(query);
    }

    private void search(String query) {
        LinearLayout results = openPage("搜索结果", "地图", this::showHome, null);
        remember("search", query);
        int request = searchGeneration;
        results.addView(text(query, 18, INK, true));
        LinearLayout loading = row();
        ProgressBar progress = new ProgressBar(this);
        loading.addView(progress, dp(24), dp(24));
        addGap(loading, 12);
        loading.addView(text("正在查找地点…", 15, MUTED, false));
        space(results, 12);
        results.addView(loading);
        Runnable timeout = () -> {
            if (request != searchGeneration || isDestroyed()) return;
            nextSearch();
            showResults(results, loading, query, Collections.emptyList(), "搜索超时，请检查网络后重试。");
        };
        searchHandler.postDelayed(timeout, 12_000);
        map.search(query, searchCity(), (spots, error) -> runOnUiThread(() -> {
            searchHandler.removeCallbacks(timeout);
            if (request != searchGeneration || isDestroyed()) return;
            nextSearch();
            showResults(results, loading, query, spots, error);
        }));
    }

    private void showResults(LinearLayout results, View loading, String query, List<Spot> spots, String error) {
        results.removeView(loading);
        if (error != null || spots.isEmpty()) {
            results.addView(text(error == null ? "没有找到地点。试试其他关键词，或长按地图标记地点。" : error,
                    15, MUTED, false));
            space(results, 8);
            results.addView(action(error == null ? "修改关键词" : "重试", ACCENT, WHITE, () -> {
                if (error != null) search(query);
                else {
                    showHome();
                    searchField.setText(query);
                    searchField.requestFocus();
                    searchField.selectAll();
                    getSystemService(InputMethodManager.class).showSoftInput(searchField, InputMethodManager.SHOW_IMPLICIT);
                }
            }));
            return;
        }
        for (Spot spot : spots) {
            results.addView(placeRow(spot, spot.name, spot.address, false, () -> selectOnMap(spot)));
            View divider = new View(this);
            divider.setBackgroundColor(BORDER);
            results.addView(divider, -1, dp(1));
        }
    }

    @Override public void onSelect(Spot spot) {
        hideKeyboard();
        home.requestFocus();
        dismissRecommendations();
        selected = map.withRating(spot);
        updateMap(true);
        renderPreview();
        MapPop.showCard(preview, dp(30));
    }

    @Override public void onRatingAvailable(Spot spot) {
        if (selected == null || !selected.id.equals(spot.id)) return;
        selected = spot;
        updateMap(false);
        if (preview.getVisibility() == View.VISIBLE) renderPreview();
    }

    @Override public void onDrop(double lat, double lng) {
        if (footprintPeer != null) return;
        hideKeyboard();
        home.requestFocus();
        dismissRecommendations();
        EditText name = input("地点名称", "", true);
        formPage("标记地点", "地图", this::showHome, name, "选中地点", () -> {
            String value = name.getText().toString().trim();
            if (value.isEmpty()) { name.setError("请输入地点名称"); return; }
            selectCustomSpot(Spot.custom(value, lat, lng));
        });
    }

    private void selectCustomSpot(Spot spot) {
        Place existing = journal.get(spot.id);
        if (existing != null) {
            selectOnMap(existing.spot);
            toast("已选中已有地点");
            return;
        }
        List<Spot> nearby = new ArrayList<>();
        float[] distance = new float[1];
        for (Place place : journal.places()) {
            Spot candidate = place.spot;
            if (!candidate.id.startsWith("pin:") || !spot.name.equals(candidate.name)) continue;
            Location.distanceBetween(spot.lat, spot.lng, candidate.lat, candidate.lng, distance);
            if (distance[0] <= 50) nearby.add(candidate);
        }
        if (nearby.isEmpty()) {
            selectOnMap(spot);
            return;
        }
        String[] options = new String[nearby.size() + 1];
        for (int i = 0; i < nearby.size(); i++) options[i] = "选择已有地点  " + nearby.get(i).address;
        options[nearby.size()] = "新建地点  " + spot.address;
        new AlertDialog.Builder(this).setTitle("附近已有同名地点")
                .setItems(options, (dialog, i) -> selectOnMap(i == nearby.size() ? spot : nearby.get(i)))
                .setNegativeButton("取消", null).show();
    }

    private void selectOnMap(Spot spot) {
        showHome();
        onSelect(spot);
    }

    void viewNoteOnMap(Spot spot) {
        mapOrigin = currentScreen();
        selectOnMap(spot);
    }

    private void closePreview() {
        selected = null;
        renderPreview();
        updateMap(false);
    }

    private void renderPreview() {
        MapPop.resetCard(preview);
        preview.removeAllViews();
        preview.scrollTo(0, 0);
        preview.setVisibility(selected == null ? View.GONE : View.VISIBLE);
        if (selected == null) return;
        Spot spot = selected;
        LinearLayout panel = card();
        LinearLayout headings = row();
        addPlaceCover(headings, spot, 78, 68);
        LinearLayout labels = column();
        TextView name = text(spot.name, 19, INK, true);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        labels.addView(name);
        if (footprintPeer == null && MapRatings.high(spot.rating)) {
            String source = spot.id.startsWith("demo-") ? "示例评分" : "地点评分";
            labels.addView(text(source + " " + MapRatings.format(spot.rating) + " / 5", 13, ACCENT, true));
        }
        if (!spot.address.isEmpty()) labels.addView(text(spot.address, 13, MUTED, false));
        headings.addView(labels, weighted());
        MapIcon close = icon(MapIcon.Symbol.CLOSE, "关闭地点介绍", PAPER, ACCENT, this::closePreview);
        headings.addView(close);
        panel.addView(headings);
        preview.addView(panel);
        if (footprintPeer != null) {
            boolean mine = social.locations(viewer, true).containsKey(spot.id);
            boolean friend = social.locations(footprintPeer, true).containsKey(spot.id);
            if (compareFootprints && mine && friend) panel.addView(text("双方都去过", 13, MUTED, false));
            else panel.addView(text(friend ? "好友去过" : "自己去过", 13, MUTED, false));
            return;
        }

        Place saved = journal.get(spot.id);
        Place place = saved == null ? Place.newPlace(spot) : saved;
        clickableCard(panel, () -> {
            if (journal.get(spot.id) != null || store(place)) showPlace(spot.id, "地图", this::showHome);
        });
        String status = placeStatus(place);
        if (!status.isEmpty()) {
            space(panel, 5);
            panel.addView(text(status, 13, MUTED, false));
        }
        space(panel, 7);
        panel.addView(placeActions(place));
    }

    private LinearLayout placeRow(Spot spot, String name, String subtitle, boolean compact, Runnable open) {
        LinearLayout item = row();
        pad(item, 8, 7, 8, 7);
        item.setMinimumHeight(dp(48));
        addPlaceCover(item, spot, compact ? 54 : 76, compact ? 44 : 58);
        LinearLayout labels = column();
        TextView title = text(name, compact ? 15 : 17, INK, true);
        title.setMaxLines(compact ? 1 : 2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        labels.addView(title);
        if (!subtitle.isEmpty()) {
            space(labels, 3);
            TextView address = text(subtitle, 13, MUTED, false);
            address.setMaxLines(compact ? 1 : 2);
            address.setEllipsize(TextUtils.TruncateAt.END);
            labels.addView(address);
        }
        item.addView(labels, weighted());
        clickableCard(item, open);
        return item;
    }

    boolean addPlaceCover(LinearLayout row, Spot spot, int width, int height) {
        PlaceCovers.Cover cover = covers.find(spot);
        if (cover == null) return false;
        ImageView image = new ImageView(this);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        image.setBackground(shape(PALE, 10, 0));
        image.setClipToOutline(true);
        image.setContentDescription(cover.name + "实景");
        covers.bind(image, cover);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(width), dp(height));
        params.setMarginEnd(dp(10));
        row.addView(image, params);
        return true;
    }

    private LinearLayout placeActions(Place place) {
        LinearLayout actions = row();
        actions.addView(favoriteButton(place.favorite,
                () -> setPlaceStatus(place.status(!place.favorite,
                        place.favorite ? 0 : System.currentTimeMillis(), place.visitedAt,
                        place.favorite ? 0 : place.plannedAt))), new LinearLayout.LayoutParams(dp(48), dp(48)));
        addGap(actions, 8);
        actions.addView(toggleIcon(MapIcon.Symbol.CHECK_IN, place.visited() ? "撤销打卡" : "打卡", place.visited(),
                () -> setPlaceStatus(place.status(place.favorite, place.favoriteAt,
                        place.visited() ? 0 : System.currentTimeMillis(), place.plannedAt))));
        return actions;
    }

    private void setPlaceStatus(Place place) {
        if (!store(place)) return;
        updateMap(false);
        if (detailId != null) showPlace(place.spot.id);
        else renderPreview();
    }

    private String placeStatus(Place place) {
        if (place.visited()) {
            return "打卡于 " + formatTime(place.visitedAt);
        }
        if (!place.favorite) return "";
        if (place.plannedAt != 0) return "想去时间 · " + formatTime(place.plannedAt);
        if (place.favoriteAt != 0) return "收藏于 · " + formatTime(place.favoriteAt);
        return "想去 · 收藏时间未记录";
    }

    String formatTime(long time) {
        return DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(new Date(time));
    }

    private void choosePlan(Place place) {
        Calendar initial = Calendar.getInstance();
        if (place.plannedAt != 0) initial.setTimeInMillis(place.plannedAt);
        else initial.add(Calendar.HOUR_OF_DAY, 1);
        Runnable back = () -> showPlace(place.spot.id);
        DatePicker date = new DatePicker(this);
        date.init(initial.get(Calendar.YEAR), initial.get(Calendar.MONTH), initial.get(Calendar.DAY_OF_MONTH), null);
        Calendar startOfToday = Calendar.getInstance();
        startOfToday.set(Calendar.HOUR_OF_DAY, 0);
        startOfToday.set(Calendar.MINUTE, 0);
        startOfToday.set(Calendar.SECOND, 0);
        startOfToday.set(Calendar.MILLISECOND, 0);
        date.setMinDate(startOfToday.getTimeInMillis());
        TimePicker time = new TimePicker(this);
        time.setIs24HourView(android.text.format.DateFormat.is24HourFormat(this));
        time.setHour(initial.get(Calendar.HOUR_OF_DAY));
        time.setMinute(initial.get(Calendar.MINUTE));
        LinearLayout form = column();
        TextView error = text("", 14, RED, false);
        error.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        form.addView(error);
        form.addView(date);
        form.addView(time);
        if (place.plannedAt != 0) form.addView(flatAction("清除想去时间", ACCENT, () ->
                setPlaceStatus(place.status(place.favorite, place.favoriteAt, place.visitedAt, 0))));
        formPage("想去时间", "地点", back, form, "保存", () -> {
            date.clearFocus();
            time.clearFocus();
            Calendar plan = Calendar.getInstance();
            plan.clear();
            plan.set(date.getYear(), date.getMonth(), date.getDayOfMonth(), time.getHour(), time.getMinute());
            if (plan.getTimeInMillis() <= System.currentTimeMillis()) {
                error.setText("请选择晚于现在的时间。");
                return;
            }
            setPlaceStatus(place.status(place.favorite, place.favoriteAt, place.visitedAt, plan.getTimeInMillis()));
        });
        remember("plan", place.spot.id).putBundle("parent", placeOrigin);
    }

    private void updateMap(boolean move) {
        Map<String, PlaceMap.Pin> pins = new LinkedHashMap<>();
        Map<String, Bitmap> photos = new LinkedHashMap<>();
        Map<String, Spot> photoSpots = new LinkedHashMap<>();
        DateFormat markerTime = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault());
        if (showPhotos) {
            for (SocialStore.Entry entry : social.entries(viewer, footprintPeer != null && !compareFootprints ? footprintPeer : null)) {
                if (footprintPeer != null && !entry.author.id.equals(footprintPeer) && !entry.author.id.equals(viewer)) continue;
                if (photos.containsKey(entry.spot.id)) {
                    continue;
                }
                for (Attachment item : entry.note.media) {
                    if (item.video) continue;
                    Bitmap bitmap = thumbnail(item);
                    if (bitmap != null) {
                        photos.put(entry.spot.id, bitmap);
                        photoSpots.put(entry.spot.id, entry.spot);
                        break;
                    }
                }
            }
        }
        if (footprintPeer == null) {
            for (Place place : journal.places()) {
                if (!place.favorite && !place.visited()) continue;
                String status = place.visited() ? "打卡 " + markerTime.format(new Date(place.visitedAt))
                        : place.favoriteAt == 0 ? "收藏时间未记录" : "收藏 " + markerTime.format(new Date(place.favoriteAt));
                pins.put(place.spot.id, new PlaceMap.Pin(place.spot, place.visited(), status, null,
                        photos.get(place.spot.id)));
            }
            for (Spot spot : photoSpots.values()) {
                pins.putIfAbsent(spot.id, new PlaceMap.Pin(spot, photos.get(spot.id)));
            }
        } else if (social.friends(viewer, footprintPeer)) {
            Map<String, Place> mine = compareFootprints ? social.locations(viewer, true) : Collections.emptyMap();
            Map<String, Place> theirs = social.locations(footprintPeer, true);
            for (Place place : mine.values()) {
                String id = place.spot.id;
                Place friend = theirs.get(id);
                String ownStatus = (friend == null ? "打卡 " : "自己打卡 ") + markerTime.format(new Date(place.visitedAt));
                String friendStatus = friend == null ? null : "好友打卡 " + markerTime.format(new Date(friend.visitedAt));
                pins.put(id, new PlaceMap.Pin(place.spot, true, ownStatus, friendStatus, photos.get(id)));
            }
            for (Place place : theirs.values()) {
                String id = place.spot.id;
                if (pins.containsKey(id)) continue;
                String status = "打卡 " + markerTime.format(new Date(place.visitedAt));
                pins.put(id, new PlaceMap.Pin(place.spot, true, null, status, photos.get(id)));
            }
        }
        map.update(new ArrayList<>(pins.values()), selected, move, footprintPeer == null, showPhotos ? covers : null);
        updateControlIcons();
    }

    Bitmap thumbnail(Attachment attachment) {
        Bitmap bitmap = thumbnails.get(attachment.id);
        if (bitmap != null) return bitmap;
        String path = journal.mediaFile(attachment).getAbsolutePath();
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, options);
        options.inJustDecodeBounds = false;
        options.inSampleSize = 1;
        while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > 180) options.inSampleSize *= 2;
        bitmap = BitmapFactory.decodeFile(path, options);
        if (bitmap != null) thumbnails.put(attachment.id, bitmap);
        return bitmap;
    }

    void addNoteCover(LinearLayout card, Note note, int height) {
        for (Attachment attachment : note.media) {
            if (attachment.video) continue;
            Bitmap bitmap = thumbnail(attachment);
            if (bitmap == null) continue;
            ImageView cover = new ImageView(this);
            cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
            cover.setBackground(shape(PALE, 10, 0));
            cover.setClipToOutline(true);
            cover.setImageBitmap(bitmap);
            card.addView(cover, -1, dp(height));
            space(card, 8);
            return;
        }
    }

    private void updateControlIcons() {
        boolean unread = social.unread(viewer);
        messagesButton.state(ACCENT, unread);
        messagesButton.setContentDescription(unread ? "消息，有未读消息" : "消息");
        photoButton.state(showPhotos ? ACCENT : MUTED, showPhotos);
        photoButton.setSelected(showPhotos);
        photoButton.setContentDescription(showPhotos ? "隐藏地图缩略图" : "显示地图缩略图");
    }

    private void showFavorites() { socialPages.collections(); }

    void collectionContent(LinearLayout list, int filter, Runnable reopen) {
        detailId = null;
        if (filter == 2) {
            socialPages.savedNotes(list, reopen);
            return;
        }
        List<Place> places = journal.places();
        places.removeIf(place -> filter == 0 ? !place.favorite || place.visited() : !place.visited());
        if (places.isEmpty()) {
            emptyState(list, filter == 0 ? "暂无想去地点" : "暂无去过地点");
        }
        for (int i = places.size() - 1; i >= 0; i--) {
            Place place = places.get(i);
            LinearLayout item = card();
            LinearLayout line = row();
            addPlaceCover(line, place.spot, 72, 56);
            LinearLayout labels = column();
            labels.addView(text(place.spot.name, 17, INK, true));
            labels.addView(text(placeStatus(place), 13, MUTED, false));
            line.addView(labels, weighted());
            item.addView(line);
            clickableCard(item, () -> showPlace(place.spot.id, "收藏", reopen));
            list.addView(item);
            space(list, 10);
        }
    }

    private void showPlace(String id, String backLabel, Runnable back) {
        placeOrigin = currentScreen();
        detailBack = back;
        detailBackLabel = backLabel;
        showPlace(id);
    }

    private void showPlace(String id) {
        Place place = journal.get(id);
        if (place == null) { showFavorites(); return; }
        detailId = id;
        LinearLayout content = openPage("地点笔记", detailBackLabel == null ? "收藏" : detailBackLabel,
                detailBack == null ? this::showFavorites : detailBack,
                icon(MapIcon.Symbol.PLUS, "新笔记", PAPER, ACCENT, () -> editNote(place, null, null)));
        remember("place", id).putBundle("parent", placeOrigin);
        LinearLayout header = card();
        LinearLayout heading = row();
        addPlaceCover(heading, place.spot, 98, 82);
        LinearLayout labels = column();
        labels.addView(text(place.spot.name, 23, INK, true));
        if (!place.spot.address.isEmpty()) labels.addView(text(place.spot.address, 14, MUTED, false));
        String status = placeStatus(place);
        if (!status.isEmpty()) labels.addView(text(status, 13, MUTED, false));
        heading.addView(labels, weighted());
        header.addView(heading);
        space(header, 9);
        header.addView(placeActions(place));
        if (place.favorite && !place.visited()) {
            header.addView(flatAction(place.plannedAt == 0 ? "设置想去时间" : "修改想去时间", ACCENT,
                    () -> choosePlan(place)));
        }
        space(header, 12);
        LinearLayout links = row();
        links.addView(icon(MapIcon.Symbol.LOCATION, "在地图上看", PAPER, ACCENT, () -> {
            selectOnMap(place.spot);
        }));
        addGap(links, 8);
        links.addView(icon(MapIcon.Symbol.LINK, place.rednote.isEmpty() ? "添加小红书链接" : "小红书链接", PAPER, ACCENT, () -> {
            if (place.rednote.isEmpty()) editLink(place);
            else openLink(place.rednote);
        }));
        header.addView(links);
        if (!place.rednote.isEmpty()) header.addView(flatAction("编辑小红书链接", ACCENT, () -> editLink(place)));
        for (String link : place.mergedLinks) {
            header.addView(flatAction("查看合并前的小红书链接  " + link, ACCENT, () -> openLink(link)));
        }
        content.addView(header);
        space(content, 15);
        content.addView(text("笔记  ·  " + place.notes.size(), 16, MUTED, true));
        space(content, 8);
        for (Note note : place.notes) {
            LinearLayout card = card();
            addNoteCover(card, note, 160);
            card.addView(text(note.title.isEmpty() ? "无标题笔记" : note.title, 19, INK, true));
            if (!note.body.isEmpty()) {
                TextView excerpt = text(note.body, 15, MUTED, false);
                excerpt.setMaxLines(3);
                excerpt.setEllipsize(TextUtils.TruncateAt.END);
                card.addView(excerpt);
            }
            String meta = DateFormat.getDateInstance().format(new Date(note.updatedAt)) + "  ·  "
                    + Note.LABELS[note.visibilityIndex()];
            if (!note.media.isEmpty()) meta += "  ·  " + note.media.size() + " 个附件";
            card.addView(text(meta, 12, MUTED, false));
            clickableCard(card, () -> editNote(place, note, null));
            content.addView(card);
            space(content, 8);
        }
    }

    private void editLink(Place place) {
        EditText field = input("粘贴小红书分享链接", place.rednote, true);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        formPage("小红书链接", "地点", () -> showPlace(place.spot.id), field, "保存", () -> {
            String value = field.getText().toString().trim();
            String link = "";
            if (!value.isEmpty()) {
                Matcher matcher = LINK.matcher(value);
                while (matcher.find()) {
                    String candidate = matcher.group();
                    String host = Uri.parse(candidate).getHost();
                    if (host != null && validRednoteHost(host.toLowerCase(Locale.ROOT))) {
                        link = candidate;
                        break;
                    }
                }
                if (link.isEmpty()) { field.setError("请粘贴有效的小红书 HTTPS 分享链接"); return; }
            }
            if (store(place.details(link, place.notes))) {
                showPlace(place.spot.id);
            }
        });
        remember("link", place.spot.id).putBundle("parent", placeOrigin);
    }

    private boolean validRednoteHost(String host) {
        return host.equals("xiaohongshu.com") || host.endsWith(".xiaohongshu.com")
                || host.equals("xhslink.com") || host.endsWith(".xhslink.com")
                || host.equals("xhslink.cn") || host.endsWith(".xhslink.cn")
                || host.equals("rednote.com") || host.endsWith(".rednote.com");
    }

    private void openLink(String link) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(link))); }
        catch (RuntimeException error) { toast("设备上没有能打开此链接的应用。"); }
    }

    void editOwnNote(SocialStore.Entry entry, Runnable back) {
        if (!viewer.equals(entry.author.id)) return;
        Place place = journal.get(entry.spot.id);
        if (place == null) return;
        for (Note note : place.notes) {
            if (note.id.equals(entry.note.id)) {
                editorBack = back;
                editorOrigin = currentScreen();
                editNote(place, note, null);
                return;
            }
        }
    }

    private void finishEditor() {
        noteId = null;
        hideKeyboard();
        if (editorBack == null) {
            showPlace(detailId);
            return;
        }
        Runnable back = editorBack;
        editorBack = null;
        editorOrigin = null;
        detailId = null;
        back.run();
    }

    private void editNote(Place place, Note note, Note restored) {
        detailId = place.spot.id;
        noteId = note != null ? note.id : restored != null ? restored.id : UUID.randomUUID().toString();
        original = note == null ? new ArrayList<>() : new ArrayList<>(note.media);
        Note initial = restored != null ? restored : note;
        draft = initial == null ? new ArrayList<>() : new ArrayList<>(initial.media);
        noteSave = action("保存", ACCENT, WHITE, this::saveNote);
        LinearLayout content = openPage(note == null ? "新笔记" : "编辑笔记",
                editorBack == null ? "地点" : "笔记详情", this::exitEditor, noteSave);
        LinearLayout card = card();
        card.setFocusableInTouchMode(true);
        card.addView(text(place.spot.name, 14, ACCENT, true));
        visibilityField = new Spinner(this);
        ArrayAdapter<String> permissions = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, Note.LABELS);
        permissions.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        visibilityField.setAdapter(permissions);
        visibilityField.setSelection(initial == null ? 0 : initial.visibilityIndex());
        visibilityField.setContentDescription("笔记可见权限");
        visibilityField.setMinimumHeight(dp(44));
        card.addView(visibilityField);
        space(card, 12);
        titleField = input("标题（可选）", initial == null ? "" : initial.title, true);
        card.addView(titleField);
        space(card, 10);
        bodyField = input("写下想记住的事…", initial == null ? "" : initial.body, false);
        bodyField.setMinHeight(dp(142));
        card.addView(bodyField);
        space(card, 12);
        noteAttach = action("＋ 添加照片或视频", PALE, ACCENT, this::pickMedia);
        card.addView(noteAttach);
        mediaList = column();
        card.addView(mediaList);
        content.addView(card);
        if (note != null) {
            space(content, 10);
            content.addView(action("删除笔记", PAPER, RED, () -> {
                if (savingMedia) { toast("正在导入附件"); return; }
                confirm("删除这条笔记？", "这条笔记及其附件会从 Footprint 中删除。", () -> deleteNote(place, note));
            }));
        }
        renderMedia();
        card.requestFocus();
    }

    private void pickMedia() {
        if (savingMedia) return;
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        picker.addCategory(Intent.CATEGORY_OPENABLE);
        picker.setType("*/*");
        picker.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/*", "video/*"});
        picker.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try { startActivityForResult(picker, PICK_MEDIA); }
        catch (RuntimeException error) { toast("无法打开系统文件选择器。"); }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == PICK_AVATAR) {
            if (result == RESULT_OK && data != null && data.getData() != null) saveAvatar(data.getData());
            else clearAvatarRequest();
            return;
        }
        if (request != PICK_MEDIA || result != RESULT_OK || data == null || noteId == null) return;
        List<Uri> items = new ArrayList<>();
        ClipData clips = data.getClipData();
        if (clips == null) {
            if (data.getData() != null) items.add(data.getData());
        } else {
            for (int i = 0; i < clips.getItemCount(); i++) items.add(clips.getItemAt(i).getUri());
        }
        if (items.isEmpty()) return;
        savingMedia = true;
        renderMedia();
        mediaWorker.execute(() -> {
            List<Attachment> imported = new ArrayList<>();
            for (Uri item : items) {
                try { imported.add(journal.importMedia(getContentResolver(), item)); }
                catch (IOException | RuntimeException error) { android.util.Log.w("MapNote", "Attachment import failed", error); }
            }
            runOnUiThread(() -> {
                if (isDestroyed()) { for (Attachment item : imported) journal.deleteMedia(item); return; }
                savingMedia = false;
                draft.addAll(imported);
                renderMedia();
                if (imported.size() != items.size()) toast("部分附件无法导入，请检查文件或可用存储空间。");
            });
        });
    }

    private void renderMedia() {
        mediaList.removeAllViews();
        noteSave.setEnabled(!savingMedia);
        noteSave.setAlpha(savingMedia ? 0.5f : 1f);
        noteAttach.setEnabled(!savingMedia);
        noteAttach.setAlpha(savingMedia ? 0.5f : 1f);
        if (savingMedia) {
            LinearLayout loading = row();
            loading.addView(new ProgressBar(this), dp(20), dp(20));
            addGap(loading, 8);
            loading.addView(text("正在导入附件…", 14, MUTED, false));
            mediaList.addView(loading);
            loading.announceForAccessibility("正在导入附件");
        }
        int index = 0;
        for (Attachment item : draft) {
            LinearLayout line = row();
            pad(line, 0, 6, 0, 0);
            line.addView(flatAction((item.video ? "▶ 视频 " : "照片 ") + (++index), ACCENT,
                    () -> previewMedia(item)), weighted());
            addGap(line, 6);
            line.addView(flatAction("移除", RED, () -> {
                if (contains(draft, item.id)) draft.remove(item);
                if (!contains(original, item.id)) journal.deleteMedia(item);
                renderMedia();
            }));
            mediaList.addView(line);
        }
    }

    void previewMedia(Attachment item) {
        java.io.File file = journal.mediaFile(item);
        if (!file.isFile()) { toast("找不到这个附件。"); return; }
        if (item.video) {
            VideoView video = new VideoView(this);
            video.setMinimumHeight(dp(240));
            FrameLayout frame = new FrameLayout(this);
            frame.setBackgroundColor(0xff141c1a);
            frame.addView(video, new FrameLayout.LayoutParams(-1, dp(280), Gravity.CENTER));
            openMediaPage("视频预览").addView(frame);
            previewVideo = video;
            video.setMediaController(new MediaController(this));
            video.setOnErrorListener((player, what, extra) -> { toast("设备无法播放此视频。"); return true; });
            video.setVideoPath(file.getAbsolutePath());
            video.start();
            return;
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), options);
        options.inJustDecodeBounds = false;
        options.inSampleSize = 1;
        while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > 1600) options.inSampleSize *= 2;
        Bitmap bitmap = BitmapFactory.decodeFile(file.getAbsolutePath(), options);
        if (bitmap == null) { toast("无法预览这张照片。"); return; }
        ImageView photo = new ImageView(this);
        photo.setAdjustViewBounds(true);
        photo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        photo.setMaxHeight(dp(440));
        photo.setImageBitmap(bitmap);
        openMediaPage("照片预览").addView(photo, -1, -2);
    }

    private LinearLayout openMediaPage(String title) {
        View previous = page;
        Runnable previousBack = pageBack;
        Bundle source = currentScreen();
        ScrollView previousScroll = pageScroll;
        LinearLayout content = openPage(title, "返回", () -> {
            stopPreviewVideo();
            root.removeView(page);
            page = previous;
            pageBack = previousBack;
            pageScroll = previousScroll;
            pageState = source;
            root.addView(page, new FrameLayout.LayoutParams(-1, -1));
            applyPageInsets();
        }, null);
        // Return to the permission-checked parent instead of reopening a stale media file.
        pageState = source;
        pageScroll = null;
        return content;
    }

    private void stopPreviewVideo() {
        if (previewVideo != null) {
            previewVideo.stopPlayback();
            previewVideo = null;
        }
    }

    private void saveNote() {
        if (savingMedia) { toast("请等待附件导入完成"); return; }
        Place place = journal.get(detailId);
        if (place == null) return;
        String title = titleField.getText().toString().trim();
        String body = bodyField.getText().toString().trim();
        if (title.isEmpty() && body.isEmpty() && draft.isEmpty()) {
            bodyField.setError("请添加文字、照片或视频");
            return;
        }
        List<Note> notes = new ArrayList<>(place.notes);
        notes.removeIf(note -> note.id.equals(noteId));
        notes.add(0, new Note(noteId, title, body, System.currentTimeMillis(), draft, selectedVisibility()));
        if (!store(place.details(place.rednote, notes))) return;
        for (Attachment item : original) if (!contains(draft, item.id)) journal.deleteMedia(item);
        finishEditor();
    }

    private boolean contains(List<Attachment> items, String id) {
        for (Attachment item : items) if (id.equals(item.id)) return true;
        return false;
    }

    private void deleteNote(Place place, Note note) {
        List<Note> notes = new ArrayList<>(place.notes);
        notes.removeIf(item -> item.id.equals(note.id));
        if (!store(place.details(place.rednote, notes))) return;
        for (Attachment item : note.media) journal.deleteMedia(item);
        discardNewMedia();
        finishEditor();
    }

    private void discardNewMedia() {
        for (Attachment item : draft) if (!contains(original, item.id)) journal.deleteMedia(item);
    }

    private void exitEditor() {
        if (savingMedia) { toast("请等待附件导入完成"); return; }
        hideKeyboard();
        String id = detailId;
        Note stored = null;
        Place place = journal.get(id);
        if (place != null) for (Note note : place.notes) if (note.id.equals(noteId)) stored = note;
        String beforeTitle = stored == null ? "" : stored.title;
        String beforeBody = stored == null ? "" : stored.body;
        boolean changed = !beforeTitle.equals(titleField.getText().toString().trim())
                || !beforeBody.equals(bodyField.getText().toString().trim()) || original.size() != draft.size()
                || !(stored == null ? "private" : stored.visibility).equals(selectedVisibility());
        for (Attachment item : draft) changed |= !contains(original, item.id);
        Runnable close = () -> { discardNewMedia(); finishEditor(); };
        if (changed) confirm("放弃这次编辑？", "还没有保存的修改会丢失。", close);
        else close.run();
    }

    private String selectedVisibility() {
        return Note.VISIBILITIES[Math.max(0, visibilityField.getSelectedItemPosition())];
    }

    private boolean store(Place place) {
        try { journal.put(place); return true; }
        catch (IOException | JSONException error) { toast("无法保存，请检查设备存储。"); return false; }
    }

    private boolean providerAvailable(String provider) {
        return !settings.getString(provider + "Key", "").isEmpty()
                && ("baidu".equals(provider) || settings.getBoolean("amapConsent", false));
    }

    private String selectedProvider() {
        String provider = settings.getString("provider-" + viewer, "amap");
        if ("amap".equals(provider) && providerAvailable(provider)) return provider;
        if ("baidu".equals(provider) && providerAvailable(provider)
                && settings.getBoolean("baiduConsent-" + viewer, false)) return provider;
        return "demo";
    }

    private void setMapLabel(String label) {
        mapLabel = label;
        mapMode.setContentDescription(label + "，打开地图设置");
        if (locationTimeout == null) mapMode.setText(label);
    }

    private void showOfflineMap(String message) {
        setMapLabel("示例地图 · 在线服务不可用");
        toast(message);
    }

    private String searchCity() {
        return settings.getString("city-" + viewer, settings.getString("city", "南京"));
    }

    void showSettings(Runnable back) {
        Bundle parent = currentScreen();
        if (SocialStore.ADMIN.equals(viewer)) {
            showMapManagement(back);
            remember("settings", viewer).putBundle("parent", parent);
            return;
        }
        LinearLayout form = column();
        form.addView(text("地图服务", 16, INK, true));
        RadioGroup services = new RadioGroup(this);
        List<RadioButton> options = new ArrayList<>();
        String[] keys = {"demo", "amap", "baidu"};
        String[] labels = {"南京示例地图", "高德地图", "百度地图"};
        String active = selectedProvider();
        for (int i = 0; i < keys.length; i++) {
            boolean available = i == 0 || providerAvailable(keys[i]);
            RadioButton option = new RadioButton(this);
            option.setId(View.generateViewId());
            option.setText(available ? labels[i] : getString(R.string.map_provider_unavailable, labels[i]));
            option.setTextColor(available ? INK : MUTED);
            option.setTextSize(15);
            option.setMinHeight(dp(48));
            option.setEnabled(available);
            services.addView(option);
            options.add(option);
            if (keys[i].equals(active)) services.check(option.getId());
        }
        form.addView(services);
        LinearLayout baiduDetails = column();
        baiduDetails.addView(text("百度地图会处理设备及网络信息，地点搜索词会发给百度。", 14, MUTED, false));
        baiduDetails.addView(flatAction("百度地图隐私政策", ACCENT, () -> openLink(BAIDU_PRIVACY)));
        android.widget.CheckBox consent = new android.widget.CheckBox(this);
        consent.setMinHeight(dp(48));
        consent.setText("同意使用百度地图服务");
        consent.setChecked(settings.getBoolean("baiduConsent-" + viewer, false));
        baiduDetails.addView(consent);
        form.addView(baiduDetails);
        int baiduId = options.get(2).getId();
        baiduDetails.setVisibility(services.getCheckedRadioButtonId() == baiduId ? View.VISIBLE : View.GONE);
        services.setOnCheckedChangeListener((group, checked) ->
                baiduDetails.setVisibility(checked == baiduId ? View.VISIBLE : View.GONE));
        space(form, 12);
        form.addView(text("优先搜索城市", 16, INK, true));
        EditText city = input("留空时按地图位置搜索", searchCity(), true);
        form.addView(city);
        formPage("地图设置", "返回", back, form, "保存", () -> {
            int checked = services.getCheckedRadioButtonId();
            if (checked == baiduId && !consent.isChecked()) {
                consent.setError("请先确认是否同意使用百度地图");
                consent.requestFocus();
                return;
            }
            String provider = checked == baiduId ? "baidu" : checked == options.get(1).getId() ? "amap" : "demo";
            settings.edit().putString("provider-" + viewer, provider)
                    .putString("city-" + viewer, city.getText().toString().trim())
                    .putBoolean("baiduConsent-" + viewer, checked == baiduId && consent.isChecked()).apply();
            showHome();
            recreate();
        });
        remember("settings", viewer).putBundle("parent", parent);
    }

    private void showMapManagement(Runnable back) {
        LinearLayout form = column();
        form.addView(text("填写 Android 应用密钥即可开放给本机账号。清空密钥可停用对应服务。", 14, MUTED, false));
        EditText amapKey = mapKeyField(form, "高德 Android Key", "amapKey");
        form.addView(text("使用高德地图时，SDK 会处理设备及网络信息，搜索词会发给高德。", 14, MUTED, false));
        form.addView(flatAction("高德隐私政策", ACCENT, () -> openLink(AMAP_PRIVACY)));
        android.widget.CheckBox amapConsent = new android.widget.CheckBox(this);
        amapConsent.setText("同意启用高德地图");
        amapConsent.setMinHeight(dp(48));
        amapConsent.setChecked(settings.getBoolean("amapConsent", false));
        form.addView(amapConsent);
        EditText baiduKey = mapKeyField(form, "百度 Android AK", "baiduKey");
        form.addView(text("申请时请使用包名 com.mapnote.app 和当前安装包签名的 SHA-1。", 14, MUTED, false));
        form.addView(flatAction("百度地图开放平台", ACCENT, () -> openLink("https://lbsyun.baidu.com/")));
        formPage("地图服务管理", "返回", back, form, "保存", () -> {
            String amap = amapKey.getText().toString().trim();
            String baidu = baiduKey.getText().toString().trim();
            if (!validMapKey(amapKey, amap) || !validMapKey(baiduKey, baidu)) return;
            if (!amap.isEmpty() && !amapConsent.isChecked()) {
                amapConsent.setError("请先确认是否同意启用高德地图");
                amapConsent.requestFocus();
                return;
            }
            settings.edit().putString("amapKey", amap).putBoolean("amapConsent", !amap.isEmpty())
                    .putString("baiduKey", baidu).apply();
            showHome();
            recreate();
        });
    }

    private EditText mapKeyField(LinearLayout form, String label, String preference) {
        space(form, 14);
        form.addView(text(label, 16, INK, true));
        EditText key = input("粘贴密钥", settings.getString(preference, ""), true);
        key.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        key.setContentDescription(label);
        form.addView(key);
        return key;
    }

    private boolean validMapKey(EditText field, String value) {
        if (value.isEmpty() || value.matches("[A-Za-z0-9_-]{1,128}")) return true;
        field.setError("请粘贴密钥本身，去掉网址和空格");
        field.requestFocus();
        return false;
    }

    void showHelp(Runnable back) {
        LinearLayout help = openPage("使用帮助", "资料", back, null);
        remember("help", viewer);
        helpSection(help, "收藏与打卡", "点书签收藏，点图钉打卡。在个人资料的「收藏」中查看。");
        helpSection(help, "地点缩略图", "地图默认显示地点图片，优先使用你能查看的笔记首图。点击照片按钮可以隐藏或显示地图缩略图。");
        help.addView(flatAction("景点照片来源与许可", ACCENT, () -> showCoverCredits(() -> showHelp(back))));
        helpSection(help, "地图与搜索", "用键盘搜索键直接查看结果。长按地图可标记地点。点地图左下角的名称可切换地图服务。");
        helpSection(help, "高分地点", "双指放大地图可查看更多评分，点缩略图或评分可查看地点。南京示例地图使用演示分数，在线地图显示地图服务提供的 4.5 分及以上地点。");
        helpSection(help, "地图加载失败", "检查网络后重试。若仍无法加载，请检查地图设置或联系管理员核对密钥、包名和签名。示例地图可离线使用。");
    }

    private void showCoverCredits(Runnable back) {
        LinearLayout body = openPage("景点照片来源与许可", "使用帮助", back, null);
        body.addView(text("照片来自 Wikimedia Commons。应用离线保存缩略图，显示时按画框居中裁切。点击作品名或许可名称可查看原页。", 14, MUTED, false));
        for (PlaceCovers.Cover cover : covers.all()) {
            space(body, 12);
            LinearLayout item = card();
            item.addView(text(cover.name + " · " + cover.author, 16, INK, true));
            item.addView(flatAction(cover.title, ACCENT, () -> openLink(cover.source)));
            item.addView(flatAction(cover.license, ACCENT, () -> openLink(cover.licenseUrl)));
            body.addView(item);
        }
    }

    private void helpSection(LinearLayout help, String title, String message) {
        help.addView(text(title, 16, INK, true));
        space(help, 4);
        help.addView(text(message, 15, MUTED, false));
        space(help, 16);
    }

    void switchAccount(String account) {
        if (account.equals(viewer)) { showHome(); return; }
        social.switchTo(account);
        recreate();
    }

    void pickAvatar(Runnable refresh) {
        if (importingAvatar || avatarRefresh != null) return;
        avatarRefresh = refresh;
        avatarOrigin = page;
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        picker.addCategory(Intent.CATEGORY_OPENABLE);
        picker.setType("image/*");
        try { startActivityForResult(picker, PICK_AVATAR); }
        catch (RuntimeException error) {
            clearAvatarRequest();
            toast("无法打开照片选择器，请重试。");
        }
    }

    private void saveAvatar(Uri uri) {
        importingAvatar = true;
        mediaWorker.execute(() -> {
            Attachment imported = null;
            try {
                imported = journal.importMedia(getContentResolver(), uri);
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(journal.mediaFile(imported).getAbsolutePath(), options);
                if (imported.video || options.outWidth <= 0 || options.outHeight <= 0) {
                    throw new IOException("Invalid avatar image");
                }
                Attachment avatar = imported;
                runOnUiThread(() -> {
                    if (isDestroyed()) { journal.deleteMedia(avatar); return; }
                    SocialStore.User previous = social.user(viewer);
                    social.updateProfile(viewer, previous.name, previous.bio, avatar.id, previous.matching);
                    if (!previous.avatar.isEmpty()) journal.deleteMedia(new Attachment(previous.avatar, false));
                    Runnable refresh = page == avatarOrigin ? avatarRefresh : null;
                    clearAvatarRequest();
                    if (refresh != null) refresh.run();
                });
            } catch (IOException | RuntimeException error) {
                if (imported != null) journal.deleteMedia(imported);
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    clearAvatarRequest();
                    toast("无法读取所选照片，请换一张重试。");
                });
            }
        });
    }

    private void clearAvatarRequest() {
        avatarRefresh = null;
        avatarOrigin = null;
        importingAvatar = false;
    }

    void showFootprint(String peer, boolean compare, Runnable back) {
        if (!social.friends(viewer, peer)) {
            toast("足迹仅好友可见");
            back.run();
            return;
        }
        Bundle parent = footprintPeer == null ? currentScreen() : pageState.getBundle("parent");
        showHome();
        footprintPeer = peer;
        remember("footprint", peer).putBoolean("compare", compare);
        pageState.putBundle("parent", parent);
        compareFootprints = compare;
        pageBack = back;
        selected = null;
        searchBar.setVisibility(View.GONE);
        controls.setVisibility(View.GONE);
        mapMode.setVisibility(View.GONE);
        footprintBanner.removeAllViews();
        LinearLayout actions = row();
        actions.addView(icon(MapIcon.Symbol.BACK, "返回", PAPER, ACCENT, this::closeFootprint));
        addGap(actions, 8);
        actions.addView(text(social.user(peer).name + "的足迹", 17, INK, true), weighted());
        actions.addView(action(compare ? "仅看好友" : "双方足迹", ACCENT, WHITE,
                () -> showFootprint(peer, !compare, back)));
        footprintBanner.addView(actions);
        Map<String, Place> theirs = social.locations(peer, true);
        if (compare) {
            int score = SocialStore.overlap(social.locations(viewer, true).keySet(), theirs.keySet());
            footprintBanner.addView(text(score < 0 ? "暂无足迹" : "亲密度 " + score + "%", 19, ACCENT, true));
        } else {
            footprintBanner.addView(text(theirs.isEmpty() ? "暂无打卡地点" : "已去过 " + theirs.size() + " 个地点",
                    14, MUTED, false));
        }
        footprintBanner.setVisibility(View.VISIBLE);
        renderPreview();
        positionOverlays();
        updateMap(false);
        footprintBanner.post(this::fitFootprints);
    }

    private void fitFootprints() {
        if (footprintPeer != null) map.fitPins(footprintBanner.getBottom(), bottomInset);
    }

    private void closeFootprint() {
        Runnable back = pageBack;
        showHome();
        if (back != null) back.run();
    }

    private void requestLocation() {
        boolean precise = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        boolean coarse = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        if (!precise && !coarse) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION},
                    REQUEST_LOCATION);
        } else {
            obtainLocation(precise);
        }
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request != REQUEST_LOCATION) return;
        boolean precise = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        if (precise || checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            obtainLocation(precise);
        } else toast("未授予定位权限，保留当前地图视角。");
    }

    @SuppressWarnings("MissingPermission")
    private void obtainLocation(boolean precise) {
        stopLocation();
        LocationManager manager = getSystemService(LocationManager.class);
        List<String> providers = new ArrayList<>(manager.getProviders(true));
        providers.removeIf(provider -> LocationManager.PASSIVE_PROVIDER.equals(provider)
                || (!precise && LocationManager.GPS_PROVIDER.equals(provider)));
        if (providers.isEmpty()) { toast("定位服务未开启。"); return; }
        Location fresh = null;
        long now = SystemClock.elapsedRealtimeNanos();
        for (String provider : providers) {
            try {
                Location previous = manager.getLastKnownLocation(provider);
                if (previous != null && now - previous.getElapsedRealtimeNanos() < 60_000_000_000L
                        && (fresh == null || previous.getAccuracy() < fresh.getAccuracy())) fresh = previous;
            } catch (IllegalArgumentException | SecurityException ignored) { }
        }
        if (fresh != null) { positionAt(fresh); return; }

        locationListener = new LocationListener() {
            @Override public void onLocationChanged(Location location) { positionAt(location); }
            @Override public void onStatusChanged(String provider, int status, Bundle extras) { }
            @Override public void onProviderEnabled(String provider) { }
            @Override public void onProviderDisabled(String provider) { }
        };
        boolean started = false;
        for (String provider : providers) {
            try {
                manager.requestLocationUpdates(provider, 0, 0, locationListener, Looper.getMainLooper());
                started = true;
            } catch (IllegalArgumentException | SecurityException ignored) { }
        }
        if (!started) { stopLocation(); toast("暂时无法获取当前位置。"); return; }
        mapMode.setText("正在定位…");
        locationTimeout = () -> { stopLocation(); toast("定位超时，请检查系统定位后重试。"); };
        searchHandler.postDelayed(locationTimeout, 12_000);
    }

    private void positionAt(Location location) {
        stopLocation();
        if (page != null || footprintPeer != null || isDestroyed()) return;
        if (!map.online() && !DemoViewport.contains(location.getLatitude(), location.getLongitude())) {
            new AlertDialog.Builder(this)
                    .setTitle("当前位置不在南京示例地图内")
                    .setMessage("已保留当前视角。你也可以回到南京查看示例地点。")
                    .setNegativeButton("保留视角", null)
                    .setPositiveButton("回到南京", (dialog, which) -> {
                        closePreview();
                        map.resetDemo();
                    }).show();
            return;
        }
        selected = null;
        renderPreview();
        updateMap(false);
        map.locate(location.getLatitude(), location.getLongitude());
    }

    private void stopLocation() {
        if (locationTimeout != null) {
            mapMode.setText(mapLabel);
            searchHandler.removeCallbacks(locationTimeout);
            locationTimeout = null;
        }
        if (locationListener != null) {
            getSystemService(LocationManager.class).removeUpdates(locationListener);
            locationListener = null;
        }
    }

    LinearLayout openPage(String title, String back, Runnable onBack, View right) {
        return openPage(title, back, onBack, right, null);
    }

    LinearLayout openPage(String title, String back, Runnable onBack, View right, View filters) {
        hideKeyboard();
        dismissRecommendations();
        if (page != null) root.removeView(page);
        home.setVisibility(View.GONE);
        pageBack = onBack;
        pageState = new Bundle();
        LinearLayout screen = column();
        screen.setBackgroundColor(PAPER);
        page = screen;
        root.addView(screen, new FrameLayout.LayoutParams(-1, -1));
        applyPageInsets();
        LinearLayout bar = row();
        bar.setBackgroundColor(WHITE);
        pad(bar, 8, 5, 14, 5);
        bar.addView(icon(MapIcon.Symbol.BACK, "返回" + ("返回".equals(back) ? "" : back), WHITE, ACCENT, onBack));
        addGap(bar, 8);
        TextView heading = text(title, 20, INK, true);
        bar.addView(heading, weighted());
        if (right != null) {
            addGap(bar, 8);
            bar.addView(right);
        }
        screen.addView(bar);
        if (filters != null) screen.addView(filters);
        divider(screen);
        ScrollView scroll = new ScrollView(this);
        pageScroll = scroll;
        scroll.setClipToPadding(false);
        screen.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout contents = column();
        pad(contents, 14, 12, 14, 22);
        scroll.addView(contents, new ScrollView.LayoutParams(-1, -2));
        return contents;
    }

    private void applyPageInsets() {
        if (page != null) page.setPadding(leftInset, topInset, rightInset, Math.max(bottomInset, keyboardInset));
    }

    void showHome() {
        if (page != null) root.removeView(page);
        page = null;
        pageScroll = null;
        pageState = new Bundle();
        pageBack = null;
        detailId = null;
        if (footprintPeer != null) selected = null;
        footprintPeer = null;
        footprintBanner.setVisibility(View.GONE);
        searchBar.setVisibility(View.VISIBLE);
        controls.setVisibility(View.VISIBLE);
        mapMode.setVisibility(View.VISIBLE);
        home.setVisibility(View.VISIBLE);
        home.requestFocus();
        dismissRecommendations();
        renderPreview();
        updateMap(false);
        positionOverlays();
    }

    @Override public void onBackPressed() {
        if (footprintPeer != null) {
            if (selected != null) closePreview();
            else closeFootprint();
        }
        else if (pageBack != null) pageBack.run();
        else if (searchField != null && (searchField.hasFocus() || recommendationPanel.getVisibility() == View.VISIBLE)) {
            hideKeyboard();
            home.requestFocus();
            dismissRecommendations();
        }
        else if (selected != null) closePreview();
        else if (mapOrigin != null) {
            Bundle source = mapOrigin;
            mapOrigin = null;
            restoreScreen(source);
        }
        else super.onBackPressed();
    }

    @Override protected void onResume() { super.onResume(); if (map != null) map.resume(); }
    @Override protected void onPause() {
        stopLocation();
        if (previewVideo != null) previewVideo.pause();
        if (map != null) map.pause();
        super.onPause();
    }
    @Override protected void onDestroy() {
        nextSearch();
        stopPreviewVideo();
        if (map != null) map.destroy();
        mediaWorker.shutdown();
        super.onDestroy();
    }

    // Store only navigation parameters, never callbacks, views, or copies of other users' notes.
    Bundle remember(String kind, String id) {
        pageState.putString("kind", kind);
        pageState.putString("id", id);
        return pageState;
    }

    Bundle currentScreen() {
        Bundle snapshot = new Bundle(pageState);
        if (pageScroll != null) snapshot.putInt("scrollY", pageScroll.getScrollY());
        return snapshot;
    }

    void restoreScreen(Bundle source) {
        if (source == null) { showHome(); return; }
        String kind = source.getString("kind", "home");
        String id = source.getString("id");
        Bundle parent = source.getBundle("parent");
        Runnable back = () -> restoreScreen(parent);
        switch (kind) {
            case "home": showHome(); return;
            case "search": search(id); break;
            case "place":
            case "plan":
            case "link":
                Place place = journal.get(id);
                if (place == null) { back.run(); return; }
                placeOrigin = parent;
                detailBack = back;
                detailBackLabel = isProfile(parent) ? "收藏" : "地图";
                detailId = id;
                if ("plan".equals(kind) && place.favorite && !place.visited()) choosePlan(place);
                else if ("link".equals(kind)) editLink(place);
                else showPlace(id);
                break;
            case "help": showHelp(() -> socialPages.profile(viewer, this::showHome)); break;
            case "settings": showSettings(back); break;
            case "footprint":
                if (social.friends(viewer, id)) showFootprint(id, source.getBoolean("compare"), back);
                else back.run();
                return;
            default:
                if (!socialPages.restore(source, back)) { back.run(); return; }
        }
        pageState.putBundle("parent", parent);
        if (pageScroll != null && source.containsKey("scrollY")) {
            ScrollView scroll = pageScroll;
            int y = source.getInt("scrollY");
            scroll.post(() -> {
                String anchor = source.getString("anchor");
                View row = anchor == null ? null : scroll.findViewWithTag(anchor);
                scroll.scrollTo(0, row == null ? y : row.getTop() + source.getInt("offset"));
            });
        }
    }

    private boolean isProfile(Bundle source) {
        return source != null && "profile".equals(source.getString("kind"));
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (map == null) return;
        state.putString("viewer", viewer);
        Bundle camera = new Bundle();
        map.save(camera);
        state.putBundle("map", camera);
        state.putString("mapProvider", activeMapProvider);
        state.putBundle("screen", currentScreen());
        state.putBundle("mapOrigin", mapOrigin);
        state.putBundle("editorOrigin", editorOrigin);
        if (noteId != null) state.putBundle("placeOrigin", placeOrigin);
        state.putString("detail", detailId);
        state.putString("query", searchField.getText().toString());
        try {
            if (selected != null && footprintPeer == null) state.putString("selection", selected.json().toString());
            if (noteId != null) {
                Note pending = new Note(noteId, titleField.getText().toString(), bodyField.getText().toString(), 0,
                        draft, selectedVisibility());
                state.putString("draft", pending.json().toString());
            }
        } catch (JSONException error) { android.util.Log.w("MapNote", "Could not save screen state", error); }
    }

    private void restorePage(Bundle state) {
        searchField.setText(state.getString("query", ""));
        try {
            mapOrigin = state.getBundle("mapOrigin");
            if (mapOrigin != null && !socialPages.canOpenNote(mapOrigin)) {
                Bundle parent = mapOrigin.getBundle("parent");
                mapOrigin = null;
                restoreScreen(parent);
                return;
            }
            String spot = state.getString("selection");
            if (spot != null) {
                selected = map.withRating(Spot.read(new JSONObject(spot)));
                renderPreview();
                updateMap(false);
            }
            String pending = state.getString("draft");
            if (pending == null) {
                restoreScreen(state.getBundle("screen"));
                return;
            }
            Place place = journal.get(state.getString("detail"));
            if (place == null) { showHome(); return; }
            Note restored = Note.read(new JSONObject(pending));
            Note stored = null;
            for (Note note : place.notes) if (note.id.equals(restored.id)) stored = note;
            Bundle origin = state.getBundle("editorOrigin");
            if (origin != null) {
                if (stored == null || !viewer.equals(origin.getString("id"))) {
                    restoreScreen(origin.getBundle("parent"));
                    return;
                }
                editorOrigin = origin;
                editorBack = () -> restoreScreen(origin);
            } else {
                placeOrigin = state.getBundle("placeOrigin");
                detailBack = () -> restoreScreen(placeOrigin);
                detailBackLabel = isProfile(placeOrigin) ? "收藏" : "地图";
            }
            editNote(place, stored, restored);
        } catch (JSONException error) { android.util.Log.w("MapNote", "Could not restore screen state", error); }
    }

    void formPage(String title, String back, Runnable onBack, View form, String save, Runnable onSave) {
        LinearLayout content = openPage(title, back, onBack, action(save, ACCENT, WHITE, onSave));
        content.addView(form, -1, -2);
    }

    private void confirm(String title, String message, Runnable action) {
        new AlertDialog.Builder(this).setTitle(title).setMessage(message).setNegativeButton("取消", null)
                .setPositiveButton("确认", (dialog, which) -> action.run()).show();
    }

    private void hideKeyboard() {
        View view = getCurrentFocus();
        if (view != null) getSystemService(InputMethodManager.class).hideSoftInputFromWindow(view.getWindowToken(), 0);
    }

    void toast(String message) { Toast.makeText(this, message, Toast.LENGTH_SHORT).show(); }
    int dp(float value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    void pad(View view, int left, int top, int right, int bottom) {
        view.setPadding(dp(left), dp(top), dp(right), dp(bottom));
    }

    LinearLayout column() {
        LinearLayout view = new LinearLayout(this);
        view.setOrientation(LinearLayout.VERTICAL);
        return view;
    }

    LinearLayout row() {
        LinearLayout view = new LinearLayout(this);
        view.setGravity(Gravity.CENTER_VERTICAL);
        return view;
    }

    LinearLayout.LayoutParams weighted() { return new LinearLayout.LayoutParams(0, -2, 1); }

    void addGap(LinearLayout row, int width) { row.addView(new View(this), dp(width), 1); }
    void space(LinearLayout column, int height) { column.addView(new View(this), 1, dp(height)); }

    GradientDrawable shape(int fill, int radius, int stroke) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(fill);
        background.setCornerRadius(dp(radius));
        if (stroke != 0) background.setStroke(dp(1), stroke);
        return background;
    }

    LinearLayout card() {
        LinearLayout view = column();
        view.setBackground(shape(WHITE, 18, BORDER));
        pad(view, 16, 13, 16, 13);
        return view;
    }

    void clickableCard(View view, Runnable open) {
        view.setForeground(ripple(android.graphics.Color.TRANSPARENT, 18));
        view.setFocusable(true);
        view.setOnClickListener(clicked -> open.run());
    }

    void divider(LinearLayout column) {
        View line = new View(this);
        line.setBackgroundColor(BORDER);
        column.addView(line, -1, dp(1));
    }

    void emptyState(LinearLayout body, String message) {
        LinearLayout panel = card();
        TextView label = text(message, 15, MUTED, false);
        label.setGravity(Gravity.CENTER);
        pad(label, 8, 13, 8, 13);
        panel.addView(label);
        body.addView(panel);
    }

    TextView text(String label, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(label);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return view;
    }

    TextView action(String label, int background, int foreground, Runnable function) {
        TextView view = text(label, 13, foreground, true);
        view.setGravity(Gravity.CENTER);
        view.setMinHeight(dp(46));
        pad(view, 12, 7, 12, 7);
        view.setBackground(ripple(background, 13));
        view.setOnClickListener(clicked -> function.run());
        view.setFocusable(true);
        view.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName("android.widget.Button");
            }
        });
        return view;
    }

    RippleDrawable ripple(int background, int radius) {
        return new RippleDrawable(ColorStateList.valueOf(0x2980552e), shape(background, radius, 0),
                shape(android.graphics.Color.WHITE, radius, 0));
    }

    TextView flatAction(String label, int color, Runnable function) {
        return action(label, android.graphics.Color.TRANSPARENT, color, function);
    }

    MapIcon favoriteButton(boolean favorite, Runnable toggle) {
        return toggleIcon(MapIcon.Symbol.BOOKMARK, favorite ? "取消收藏" : "收藏", favorite, toggle);
    }

    MapIcon toggleIcon(MapIcon.Symbol symbol, String label, boolean selected, Runnable toggle) {
        MapIcon button = icon(symbol, label, selected ? PALE : android.graphics.Color.TRANSPARENT,
                selected ? ACCENT : MUTED, toggle);
        button.setSelected(selected);
        return button;
    }

    LinearLayout tabs(String[] labels, int selected, java.util.function.IntConsumer change) {
        LinearLayout group = row();
        group.setBackgroundColor(WHITE);
        for (int i = 0; i < labels.length; i++) {
            int tab = i;
            LinearLayout cell = column();
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            TextView option = flatAction(labels[i], tab == selected ? ACCENT : MUTED, () -> change.accept(tab));
            option.setTextSize(15);
            pad(option, 6, 7, 6, 7);
            option.setSelected(tab == selected);
            cell.addView(option, -1, -2);
            if (tab == selected) {
                option.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
                View underline = new View(this);
                underline.setBackground(shape(ACCENT, 2, 0));
                cell.addView(underline, dp(26), dp(3));
            } else {
                space(cell, 3);
            }
            group.addView(cell, weighted());
        }
        return group;
    }

    EditText input(String hint, String value, boolean singleLine) {
        EditText editor = new EditText(this);
        editor.setTextColor(INK);
        editor.setHintTextColor(MUTED);
        editor.setTextSize(15);
        editor.setSingleLine(singleLine);
        editor.setHint(hint);
        editor.setText(value);
        editor.setGravity(singleLine ? Gravity.CENTER_VERTICAL : Gravity.TOP);
        editor.setBackground(shape(WHITE, 12, BORDER));
        editor.setMinHeight(dp(48));
        pad(editor, 12, 10, 12, 10);
        return editor;
    }
}

package com.mapnote.app;

import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Log;
import android.widget.ImageView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.Executor;

import static com.mapnote.app.JournalStore.Spot;

/** Public, bundled POI images. Personal attachments never enter this cache. */
final class PlaceCovers {
    private static final String DIRECTORY = "place-covers/";
    private final Map<String, Cover> byId = new LinkedHashMap<>();
    private final Map<String, Cover> byName = new LinkedHashMap<>();
    private final Map<ImageView, Cover> pending = new WeakHashMap<>();
    private boolean loaded;

    static final class Cover {
        final String id, name, file, title, author, source, license, licenseUrl;
        Bitmap bitmap;

        Cover(JSONObject data) throws JSONException {
            id = data.getString("id");
            name = data.getString("name");
            file = data.getString("file");
            title = data.getString("title");
            author = data.getString("author");
            source = data.getString("source");
            license = data.getString("license");
            licenseUrl = data.getString("licenseUrl");
        }
    }

    PlaceCovers(AssetManager assets) {
        try (BufferedReader input = new BufferedReader(new InputStreamReader(
                assets.open(DIRECTORY + "catalog.json"), StandardCharsets.UTF_8))) {
            StringBuilder json = new StringBuilder();
            String line;
            while ((line = input.readLine()) != null) json.append(line);
            JSONArray catalog = new JSONArray(json.toString());
            for (int i = 0; i < catalog.length(); i++) {
                JSONObject row = catalog.getJSONObject(i);
                Cover cover = new Cover(row);
                byId.put(cover.id, cover);
                byName.put(cover.name, cover);
                JSONArray aliases = row.optJSONArray("aliases");
                if (aliases != null) for (int j = 0; j < aliases.length(); j++) {
                    byName.put(aliases.getString(j), cover);
                }
            }
        } catch (IOException | JSONException error) {
            Log.w("Footprint", "Place cover catalog unavailable", error);
        }
    }

    void load(MainActivity app, Executor worker, Runnable refreshMap) {
        AssetManager assets = app.getAssets();
        worker.execute(() -> {
            Map<Cover, Bitmap> decoded = new LinkedHashMap<>();
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = 2;
            for (Cover cover : byId.values()) {
                try (InputStream input = assets.open(DIRECTORY + cover.file)) {
                    decoded.put(cover, BitmapFactory.decodeStream(input, null, options));
                } catch (IOException ex) {
                    Log.w("Footprint", "Missing place cover " + cover.id, ex);
                }
            }
            app.runOnUiThread(() -> {
                if (app.isDestroyed() || app.isFinishing()) return;
                loaded = true;
                decoded.forEach((cover, image) -> cover.bitmap = image);
                pending.forEach((view, cover) -> bind(view, cover));
                pending.clear();
                refreshMap.run();
            });
        });
    }

    boolean loaded() { return loaded; }

    Iterable<Cover> all() { return byId.values(); }

    Cover find(Spot spot) {
        if (spot == null) return null;
        Cover direct = byId.get(spot.id);
        if (direct != null) return direct;
        if (!canUseLocalName(spot)) return null;
        return byName.get(spot.name.trim().replace('（', '(').replace('）', ')'));
    }

    // Do not apply a Nanjing cover to a user-created pin or an identically named POI in another city.
    static boolean canUseLocalName(Spot spot) {
        return (spot.id.startsWith("amap:") || spot.id.startsWith("baidu:"))
                && DemoViewport.contains(spot.lat, spot.lng);
    }

    Bitmap bitmap(Spot spot) {
        Cover cover = find(spot);
        return cover == null ? null : cover.bitmap;
    }

    void bind(ImageView view, Cover cover) {
        if (!loaded) pending.put(view, cover);
        else if (cover.bitmap != null) view.setImageBitmap(cover.bitmap);
        else view.setVisibility(ImageView.GONE);
    }
}

package com.mapnote.app;

import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.util.AtomicFile;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class JournalStore {
    static final class Spot {
        final String id, name, address;
        final double lat, lng;
        // Provider ratings are a snapshot for the current map, not part of a saved journal.
        final double rating;

        Spot(String id, String name, String address, double lat, double lng) {
            this(id, name, address, lat, lng, 0);
        }

        Spot(String id, String name, String address, double lat, double lng, double rating) {
            this.id = id;
            this.name = name;
            this.address = address;
            this.lat = lat;
            this.lng = lng;
            this.rating = rating;
        }

        JSONObject json() throws JSONException {
            return new JSONObject().put("id", id).put("name", name).put("address", address)
                    .put("lat", lat).put("lng", lng);
        }

        static Spot read(JSONObject value) throws JSONException {
            return new Spot(value.getString("id"), value.getString("name"),
                    value.optString("address"), value.getDouble("lat"), value.getDouble("lng"));
        }
    }

    static final class Attachment {
        final String id;
        final boolean video;

        Attachment(String id, boolean video) {
            this.id = id;
            this.video = video;
        }

        JSONObject json() throws JSONException {
            return new JSONObject().put("id", id).put("video", video);
        }

        static Attachment read(JSONObject value) throws JSONException {
            return new Attachment(value.getString("id"), value.getBoolean("video"));
        }
    }

    static final class Note {
        static final String[] VISIBILITIES = {"private", "protected", "public"};
        static final String[] LABELS = {"仅自己", "好友可见", "公开"};
        final String id, title, body;
        final String visibility;
        final long updatedAt;
        final List<Attachment> media;

        Note(String id, String title, String body, long updatedAt, List<Attachment> media, String visibility) {
            this.id = id;
            this.title = title;
            this.body = body;
            this.updatedAt = updatedAt;
            this.media = new ArrayList<>(media);
            this.visibility = visibility;
        }

        int visibilityIndex() {
            for (int i = 0; i < VISIBILITIES.length; i++) if (VISIBILITIES[i].equals(visibility)) return i;
            return 0;
        }

        JSONObject json() throws JSONException {
            JSONArray attachments = new JSONArray();
            for (Attachment item : media) attachments.put(item.json());
            return new JSONObject().put("id", id).put("title", title).put("body", body)
                    .put("updatedAt", updatedAt).put("media", attachments).put("visibility", visibility);
        }

        static Note read(JSONObject value) throws JSONException {
            List<Attachment> media = new ArrayList<>();
            JSONArray array = value.getJSONArray("media");
            for (int i = 0; i < array.length(); i++) media.add(Attachment.read(array.getJSONObject(i)));
            return new Note(value.getString("id"), value.getString("title"), value.getString("body"),
                    value.getLong("updatedAt"), media, value.optString("visibility", "private"));
        }
    }

    static final class Place {
        final Spot spot;
        final String rednote;
        final List<Note> notes;
        final boolean favorite;
        final long favoriteAt, visitedAt, plannedAt;

        Place(Spot spot, String rednote, List<Note> notes, boolean favorite, long favoriteAt,
              long visitedAt, long plannedAt) {
            this.spot = spot;
            this.rednote = rednote;
            this.notes = new ArrayList<>(notes);
            this.favorite = favorite;
            this.favoriteAt = favoriteAt;
            this.visitedAt = visitedAt;
            this.plannedAt = plannedAt;
        }

        static Place newPlace(Spot spot) {
            return new Place(spot, "", new ArrayList<>(), false, 0, 0, 0);
        }

        Place details(String rednote, List<Note> notes) {
            return new Place(spot, rednote, notes, favorite, favoriteAt, visitedAt, plannedAt);
        }

        Place status(boolean favorite, long favoriteAt, long visitedAt, long plannedAt) {
            return new Place(spot, rednote, notes, favorite, favoriteAt, visitedAt, plannedAt);
        }

        boolean visited() {
            return visitedAt != 0;
        }

        JSONObject json() throws JSONException {
            JSONArray entries = new JSONArray();
            for (Note note : notes) entries.put(note.json());
            return new JSONObject().put("spot", spot.json()).put("rednote", rednote).put("notes", entries)
                    .put("favorite", favorite).put("favoriteAt", favoriteAt).put("visitedAt", visitedAt)
                    .put("plannedAt", plannedAt);
        }

        static Place read(JSONObject value) throws JSONException {
            List<Note> notes = new ArrayList<>();
            JSONArray entries = value.getJSONArray("notes");
            for (int i = 0; i < entries.length(); i++) notes.add(Note.read(entries.getJSONObject(i)));
            return new Place(Spot.read(value.getJSONObject("spot")), value.optString("rednote"), notes,
                    value.optBoolean("favorite", true), value.optLong("favoriteAt"),
                    value.optLong("visitedAt"), value.optLong("plannedAt"));
        }
    }

    private final AtomicFile file;
    private final File mediaDirectory;
    private Map<String, Place> places = new LinkedHashMap<>();
    private boolean readable = true;

    JournalStore(Context context, String account) {
        String name = account.equals(SocialStore.DEMO) ? "journal.json" : "journal-" + account + ".json";
        file = new AtomicFile(new File(context.getFilesDir(), name));
        mediaDirectory = new File(context.getFilesDir(), "media");
    }

    void load() throws IOException, JSONException {
        if (!file.getBaseFile().exists() && !new File(file.getBaseFile() + ".bak").exists()) return;
        try {
            JSONArray entries = new JSONArray(new String(file.readFully(), StandardCharsets.UTF_8));
            Map<String, Place> loaded = new LinkedHashMap<>();
            for (int i = 0; i < entries.length(); i++) {
                Place place = Place.read(entries.getJSONObject(i));
                loaded.put(place.spot.id, place);
            }
            places = loaded;
        } catch (IOException | JSONException error) {
            readable = false;
            throw error;
        }
    }

    List<Place> places() { return new ArrayList<>(places.values()); }

    Place get(String id) { return places.get(id); }

    void put(Place place) throws IOException, JSONException {
        Map<String, Place> updated = new LinkedHashMap<>(places);
        updated.put(place.spot.id, place);
        save(updated);
    }

    private void save(Map<String, Place> updated) throws IOException, JSONException {
        if (!readable) throw new IOException("Journal could not be loaded");
        JSONArray entries = new JSONArray();
        for (Place place : updated.values()) entries.put(place.json());
        byte[] contents = entries.toString().getBytes(StandardCharsets.UTF_8);
        if (Build.VERSION.SDK_INT >= 26) {
            replaceFile(contents);
        } else {
            saveWithAtomicFile(contents);
        }
        places = updated;
    }

    @android.annotation.TargetApi(26)
    private void replaceFile(byte[] contents) throws IOException {
        File destination = file.getBaseFile();
        File staged = new File(destination.getParentFile(), destination.getName() + ".staged");
        try {
            try (FileOutputStream stream = new FileOutputStream(staged)) {
                stream.write(contents);
                stream.getFD().sync();
            }
            Files.move(staged.toPath(), destination.toPath(),
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(staged.toPath());
        }
    }

    private void saveWithAtomicFile(byte[] contents) throws IOException {
        FileOutputStream stream = file.startWrite();
        try {
            stream.write(contents);
            file.finishWrite(stream);
        } catch (IOException error) {
            file.failWrite(stream);
            throw error;
        }
    }

    Attachment importMedia(ContentResolver resolver, Uri uri) throws IOException {
        String type = resolver.getType(uri);
        if (type == null || !(type.startsWith("image/") || type.startsWith("video/"))) {
            throw new IOException("Unsupported media type");
        }
        if (!mediaDirectory.isDirectory() && !mediaDirectory.mkdirs()) {
            throw new IOException("Could not create the media directory");
        }
        Attachment item = new Attachment(UUID.randomUUID().toString(), type.startsWith("video/"));
        File destination = mediaFile(item);
        try (InputStream input = resolver.openInputStream(uri);
             FileOutputStream output = new FileOutputStream(destination)) {
            if (input == null) throw new IOException("Could not open the selected media");
            byte[] buffer = new byte[65536];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
        } catch (IOException | RuntimeException error) {
            destination.delete();
            throw error;
        }
        return item;
    }

    File mediaFile(Attachment item) { return new File(mediaDirectory, item.id); }

    void deleteMedia(Attachment item) { mediaFile(item).delete(); }
}

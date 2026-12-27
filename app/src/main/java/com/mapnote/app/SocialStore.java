package com.mapnote.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

import static com.mapnote.app.JournalStore.Note;
import static com.mapnote.app.JournalStore.Place;
import static com.mapnote.app.JournalStore.Spot;

final class SocialStore {
    static final String DEMO = "demo";
    static final String ADMIN = "admin";
    private static final long DAY = 86_400_000L;
    private static final List<String> SAMPLE_IDS = Arrays.asList(
            DEMO, "lin", "qing", "yu", "sample-wutong", "sample-xiaoyu", "sample-beichen",
            "sample-shancha", "sample-yunshu", "sample-tangyuan");

    static final class User {
        final String id, handle, name, bio, avatar;
        final boolean matching;

        User(String id, JSONObject data) {
            this.id = id;
            handle = data.optString("handle");
            name = data.optString("name");
            bio = data.optString("bio");
            avatar = data.optString("avatar");
            matching = data.optBoolean("matching");
        }
    }

    static final class Entry {
        final User author;
        final Spot spot;
        final Note note;

        Entry(User author, Spot spot, Note note) {
            this.author = author;
            this.spot = spot;
            this.note = note;
        }
    }

    static final class Match {
        final User user;
        final int percent, shared;

        Match(User user, Set<String> first, Set<String> second) {
            this.user = user;
            shared = commonCount(first, second);
            percent = overlapPercent(shared, first.size() + second.size() - shared);
        }
    }

    static final class Message {
        final String sender, body;
        final long time;

        Message(JSONObject data) {
            sender = data.optString("sender");
            body = data.optString("body");
            time = data.optLong("time");
        }
    }

    private final Context context;
    private final SharedPreferences prefs;
    private final JSONObject state;
    private final Map<String, JournalStore> journals = new LinkedHashMap<>();

    SocialStore(Context context) throws JSONException, IOException {
        this.context = context.getApplicationContext();
        prefs = context.getSharedPreferences("footprint-social", Context.MODE_PRIVATE);
        state = new JSONObject(prefs.getString("state", "{}"));
        if (!state.optBoolean("seeded")) seed();
        if (!state.optBoolean("sampleNotesV2")) expandSamples();
    }

    JournalStore journal(String id) throws IOException, JSONException {
        JournalStore loaded = journals.get(id);
        if (loaded != null) return loaded;
        JournalStore journal = new JournalStore(context, id);
        journal.load();
        journals.put(id, journal);
        return journal;
    }

    String active() { return prefs.getString("active", DEMO); }

    void switchTo(String account) { prefs.edit().putString("active", account).apply(); }

    User user(String id) { return new User(id, group("users", id)); }

    boolean hasUser(String id) {
        return id != null && object(state, "users").has(id);
    }

    List<User> users() {
        List<User> result = new ArrayList<>();
        object(state, "users").keys().forEachRemaining(id -> {
            if (!ADMIN.equals(id)) result.add(user(id));
        });
        result.sort(Comparator.comparing(user -> user.name));
        return result;
    }

    List<User> sampleUsers() {
        List<User> result = new ArrayList<>();
        for (String id : SAMPLE_IDS) result.add(user(id));
        return result;
    }

    void updateProfile(String id, String name, String bio, String avatar, boolean matching) {
        JSONObject data = group("users", id);
        put(data, "name", name);
        put(data, "bio", bio);
        put(data, "avatar", avatar);
        put(data, "matching", matching);
        save();
    }

    String createAccount(String handle, String password) throws GeneralSecurityException {
        if (findAccount(handle) != null) return null;
        String id = UUID.randomUUID().toString();
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        byte[] hash = hashPassword(password, salt);
        addUser(id, handle, handle, "", false);
        JSONObject data = group("users", id);
        put(data, "salt", Base64.encodeToString(salt, Base64.NO_WRAP));
        put(data, "password", Base64.encodeToString(hash, Base64.NO_WRAP));
        save();
        return id;
    }

    String signIn(String handle, String password) throws GeneralSecurityException {
        User user = findAccount(handle);
        if (user == null) return null;
        JSONObject data = group("users", user.id);
        if (!data.has("password")) return null;
        byte[] salt = Base64.decode(data.optString("salt"), Base64.NO_WRAP);
        byte[] expected = Base64.decode(data.optString("password"), Base64.NO_WRAP);
        return MessageDigest.isEqual(expected, hashPassword(password, salt)) ? user.id : null;
    }

    private User findAccount(String handle) {
        for (User user : users()) if (user.handle.equalsIgnoreCase(handle)) return user;
        return null;
    }

    private byte[] hashPassword(String password, byte[] salt) throws GeneralSecurityException {
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, 120_000, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).getEncoded();
        } finally {
            spec.clearPassword();
        }
    }

    boolean follows(String from, String to) { return contains("follows", from, to); }

    List<User> following(String id) {
        List<User> result = users();
        result.removeIf(user -> !follows(id, user.id));
        return result;
    }

    List<User> followers(String id) {
        List<User> result = users();
        result.removeIf(user -> !follows(user.id, id));
        return result;
    }

    boolean friends(String first, String second) {
        return !first.equals(second) && follows(first, second) && follows(second, first);
    }

    void follow(String from, String to) {
        if (!from.equals(to)) toggle("follows", from, to);
    }

    boolean canRead(String viewer, Entry entry) {
        String author = entry.author.id;
        return viewer.equals(author) || "public".equals(entry.note.visibility)
                || ("protected".equals(entry.note.visibility) && friends(viewer, author));
    }

    List<Entry> entries(String viewer, String author) {
        List<Entry> result = new ArrayList<>();
        for (User person : users()) {
            if (author != null && !author.equals(person.id)) continue;
            for (Place place : places(person.id)) {
                for (Note note : place.notes) {
                    Entry entry = new Entry(person, place.spot, note);
                    if (canRead(viewer, entry)) result.add(entry);
                }
            }
        }
        result.sort(Comparator.comparingLong((Entry entry) -> entry.note.updatedAt).reversed());
        return result;
    }

    Entry entry(String viewer, String author, String noteId) {
        for (Entry entry : entries(viewer, author)) if (entry.note.id.equals(noteId)) return entry;
        return null;
    }

    boolean liked(String viewer, Entry entry) { return contains("likes", viewer, entry.note.id); }
    boolean saved(String viewer, Entry entry) { return contains("saved", viewer, entry.note.id); }
    void like(String viewer, Entry entry) { if (canRead(viewer, entry)) toggle("likes", viewer, entry.note.id); }
    void bookmark(String viewer, Entry entry) { if (canRead(viewer, entry)) toggle("saved", viewer, entry.note.id); }

    int likes(Entry entry) {
        int count = 0;
        for (User person : users()) if (canRead(person.id, entry) && liked(person.id, entry)) count++;
        return count;
    }

    int receivedLikes(String author) {
        int count = 0;
        for (Entry entry : entries(author, author)) count += likes(entry);
        return count;
    }

    Map<String, Place> locations(String user, boolean visited) {
        Map<String, Place> locations = new LinkedHashMap<>();
        for (Place place : places(user)) {
            if (visited ? place.visited() : place.favorite && !place.visited()) {
                locations.put(place.spot.id, place);
            }
        }
        return locations;
    }

    static int overlap(Set<String> first, Set<String> second) {
        int shared = commonCount(first, second);
        return overlapPercent(shared, first.size() + second.size() - shared);
    }

    private static int commonCount(Set<String> first, Set<String> second) {
        int shared = 0;
        for (String id : first) if (second.contains(id)) shared++;
        return shared;
    }

    private static int overlapPercent(int shared, int total) {
        return total == 0 ? -1 : Math.round(100f * shared / total);
    }

    List<Match> friendFootprints(String viewer) {
        Set<String> mine = locations(viewer, true).keySet();
        List<Match> result = new ArrayList<>();
        for (User friend : users()) {
            if (friends(viewer, friend.id)) {
                result.add(new Match(friend, mine, locations(friend.id, true).keySet()));
            }
        }
        result.sort(Comparator.comparingInt((Match match) -> match.percent).reversed());
        return result;
    }

    List<Match> matches(String viewer, boolean visited) {
        List<Match> result = new ArrayList<>();
        if (!user(viewer).matching) return result;
        Set<String> mine = locations(viewer, visited).keySet();
        for (User candidate : users()) {
            if (!candidate.matching || !friends(viewer, candidate.id)) continue;
            Match match = new Match(candidate, mine, locations(candidate.id, visited).keySet());
            if (match.percent > 0) result.add(match);
        }
        result.sort(Comparator.comparingInt((Match match) -> match.percent).reversed()
                .thenComparing(match -> match.user.name));
        return result;
    }

    List<Message> messages(String viewer, String peer) {
        JSONArray data = object(state, "messages").optJSONArray(conversation(viewer, peer));
        List<Message> result = new ArrayList<>();
        if (data != null) for (int i = 0; i < data.length(); i++) result.add(new Message(data.optJSONObject(i)));
        return result;
    }

    private String conversation(String first, String second) {
        return first.compareTo(second) < 0 ? first + ":" + second : second + ":" + first;
    }

    void send(String from, String to, String body) {
        if (!friends(from, to)) return;
        addMessage(from, to, body, System.currentTimeMillis());
        save();
    }

    private void addMessage(String from, String to, String body, long time) {
        JSONObject messages = object(state, "messages");
        String key = conversation(from, to);
        JSONArray data = messages.optJSONArray(key);
        if (data == null) {
            data = new JSONArray();
            put(messages, key, data);
        }
        JSONObject item = new JSONObject();
        put(item, "sender", from);
        put(item, "body", body);
        put(item, "time", time);
        data.put(item);
    }

    long latest(String viewer, String peer) {
        List<Message> data = messages(viewer, peer);
        return data.isEmpty() ? 0 : data.get(data.size() - 1).time;
    }

    boolean unread(String viewer, String peer) {
        long readThrough = group("reads", viewer).optLong(peer);
        for (Message message : messages(viewer, peer)) {
            if (message.sender.equals(peer) && message.time > readThrough) return true;
        }
        return false;
    }

    boolean unread(String viewer) {
        for (User person : users()) if (!person.id.equals(viewer) && unread(viewer, person.id)) return true;
        return false;
    }

    void markRead(String viewer, String peer) {
        put(group("reads", viewer), peer, latest(viewer, peer));
        save();
    }

    private List<Place> places(String user) {
        try {
            return journal(user).places();
        } catch (IOException | JSONException error) {
            android.util.Log.w("Footprint", "Could not read journal", error);
            return new ArrayList<>();
        }
    }

    private boolean contains(String group, String user, String value) {
        return group(group, user).optBoolean(value);
    }

    private void toggle(String name, String user, String value) {
        JSONObject data = group(name, user);
        if (data.optBoolean(value)) data.remove(value);
        else put(data, value, true);
        save();
    }

    private JSONObject group(String name, String id) { return object(object(state, name), id); }

    private static JSONObject object(JSONObject parent, String key) {
        JSONObject value = parent.optJSONObject(key);
        if (value != null) return value;
        value = new JSONObject();
        put(parent, key, value);
        return value;
    }

    private static void put(JSONObject parent, String key, Object value) {
        try {
            parent.put(key, value);
        } catch (JSONException error) {
            throw new IllegalStateException(error);
        }
    }

    private void save() { prefs.edit().putString("state", state.toString()).apply(); }

    private void addUser(String id, String handle, String name, String bio, boolean matching) {
        put(group("users", id), "handle", handle);
        updateProfile(id, name, bio, "", matching);
    }

    private void seed() throws IOException, JSONException {
        addUser(DEMO, "demo", "小满", "把走过的路留在地图上。", false);
        addUser("lin", "lin", "林间", "周末逛展，也喜欢在湖边散步。", true);
        addUser("qing", "qing", "青禾", "一直在找下一家想去的书店。", true);
        addUser("yu", "yu", "阿屿", "在老街里寻找好吃的。", true);
        addUser(ADMIN, "admin", "地图管理员", "可配置地图服务。", false);

        long now = System.currentTimeMillis();
        JournalStore demo = journal(DEMO);
        if (demo.places().isEmpty()) {
            sample(DEMO, 0, true, "", "", "private", now - 3 * DAY);
            sample(DEMO, 2, true, "", "", "private", now - 2 * DAY);
            sample(DEMO, 3, false, "", "", "private", now - DAY);
        }
        sample("lin", 2, true, "沿着湖边慢慢走", "从解放门进，绕到湖边就能看到城墙。傍晚人少以后很适合散步。", "public", now - DAY);
        sample("lin", 0, true, "给周末的散步备忘", "从颐和路往西走，可以顺路找一家安静的咖啡馆。", "protected", now - 2 * DAY);
        sample("lin", 3, false, "", "", "private", now - DAY);
        sample("qing", 3, false, "把先锋书店留给下个周末", "想去五台山店翻翻散文，也想看看明信片。", "public", now - 2 * DAY);
        sample("qing", 1, true, "在南博待了一下午", "先逛了历史馆，下次打算专门留时间给特展。", "public", now - 3 * DAY);
        sample("yu", 0, true, "", "", "private", now - 3 * DAY);
        sample("yu", 4, true, "老门东的晚饭", "从牌坊一路走到城墙下。天黑前的小巷特别好看。", "public", now - 4 * DAY);
        sample("yu", 3, false, "", "", "private", now - DAY);

        put(group("follows", DEMO), "lin", true);
        put(group("follows", "lin"), DEMO, true);
        put(group("follows", DEMO), "qing", true);
        addMessage("lin", DEMO, "周末想去先锋书店吗？", now - 3_600_000L);
        put(state, "seeded", true);
        save();
    }

    private void sample(String user, int index, boolean visited, String title, String body, String visibility,
                        long time) throws IOException, JSONException {
        Spot spot = PlaceMap.EXAMPLES.get(index);
        List<Note> notes = new ArrayList<>();
        if (!title.isEmpty()) notes.add(new Note("sample-" + user + "-" + index, title, body, time,
                new ArrayList<>(), visibility));
        journal(user).put(new Place(spot, "", notes, true, time, visited ? time : 0, 0));
    }

    private void expandSamples() throws IOException, JSONException {
        addSampleUser("sample-wutong", "梧桐", "喜欢午后的街巷。");
        addSampleUser("sample-xiaoyu", "小雨", "雨天也出门走走。");
        addSampleUser("sample-beichen", "北辰", "在地图上记下值得再去的地方。");
        addSampleUser("sample-shancha", "山茶", "收藏看展和散步路线。");
        addSampleUser("sample-yunshu", "云舒", "跟着书店认识一座城。");
        addSampleUser("sample-tangyuan", "汤圆", "慢慢逛，慢慢吃。");

        sampleFriendship("sample-wutong", "sample-xiaoyu");
        sampleFriendship("sample-beichen", "sample-shancha");
        sampleFriendship("sample-yunshu", "sample-tangyuan");

        long now = System.currentTimeMillis();
        for (int index = 0; index < SAMPLE_IDS.size(); index++) {
            String user = SAMPLE_IDS.get(index);
            JournalStore journal = journal(user);
            Set<String> visibility = new HashSet<>();
            for (Place place : journal.places()) {
                for (Note note : place.notes) visibility.add(note.visibility);
            }
            for (int permission = 0; permission < Note.VISIBILITIES.length; permission++) {
                String scope = Note.VISIBILITIES[permission];
                if (visibility.contains(scope)) continue;
                List<Spot> spots = PlaceMap.EXAMPLES;
                Spot spot = spots.get((index * 2 + permission) % spots.size());
                addSampleNote(journal, user, spot, scope, now - (index + permission) * DAY,
                        index >= 4);
            }
        }
        put(state, "sampleNotesV2", true);
        save();
    }

    private void addSampleUser(String id, String name, String bio) {
        if (!object(state, "users").has(id)) addUser(id, id, name, bio, true);
    }

    private void sampleFriendship(String first, String second) {
        put(group("follows", first), second, true);
        put(group("follows", second), first, true);
    }

    private void addSampleNote(JournalStore journal, String user, Spot spot, String scope, long time, boolean newUser)
            throws IOException, JSONException {
        Place place = journal.get(spot.id);
        if (place == null) {
            place = Place.newPlace(spot);
            if (newUser) {
                boolean visited = !"private".equals(scope);
                place = place.status(true, time, visited ? time : 0, 0);
            }
        }
        String title;
        String body;
        switch (scope) {
            case "public":
                title = "在" + spot.name + "走一走";
                body = "避开最热闹的时段，留一点时间在附近慢慢逛。";
                break;
            case "protected":
                title = "和朋友再去" + spot.name;
                body = "下个周末可以约在入口碰面，逛完再到附近找家店坐坐。";
                break;
            default:
                title = spot.name + "备忘";
                body = "下次出发前看看天气，把这一站和附近想去的地方排到同一天。";
                break;
        }
        List<Note> notes = new ArrayList<>(place.notes);
        notes.add(new Note("sample-v2-" + user + "-" + scope, title, body, time, new ArrayList<>(), scope));
        journal.put(place.details(place.rednote, notes));
    }
}

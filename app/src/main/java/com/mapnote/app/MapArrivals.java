package com.mapnote.app;

import java.util.HashMap;
import java.util.Map;

/** A place can have both a pin and a score. Count the ID once, across both layers. */
final class MapArrivals {
    private static final long GRACE_MS = 650;
    private static final int STAGGER_MS = 170;
    private static final long PRESENT = -1;
    private final Map<String, Entry> entries = new HashMap<>();
    private boolean opening = true;

    private static final class Entry {
        boolean seen;
        long leftAt = PRESENT;
    }

    void begin(long now) {
        // Expire on the next frame even if the map was stationary for a long time.
        entries.values().removeIf(entry -> entry.leftAt != PRESENT && now - entry.leftAt >= GRACE_MS);
        for (Entry entry : entries.values()) entry.seen = false;
    }

    // Negative means the place was already on screen, or only just slipped past the edge.
    int visit(String id, float verticalPosition) {
        Entry entry = entries.get(id);
        boolean fresh = entry == null;
        if (fresh) {
            entry = new Entry();
            entries.put(id, entry);
        }
        entry.seen = true;
        entry.leftAt = PRESENT;
        if (!fresh) return -1;
        return opening ? Math.round(Math.max(0, Math.min(1, verticalPosition)) * STAGGER_MS) : 0;
    }

    void end(long now) {
        for (Entry entry : entries.values()) {
            if (entry.seen) opening = false;
            else if (entry.leftAt == PRESENT) entry.leftAt = now;
        }
    }

    void reset() {
        entries.clear();
        opening = true;
    }
}

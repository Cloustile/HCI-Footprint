package com.mapnote.app;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;

import static com.mapnote.app.JournalStore.*;
import static org.junit.Assert.*;

public class CustomPinTest {
    private static final Spot PIN = Spot.custom("校园集合点", 32.048, 118.797);

    @Test public void sameDisplayedNameAndCoordinatesReuseOnePin() {
        Spot duplicate = Spot.custom(" 校园集合点 ", 32.04800001, 118.79699999);
        assertEquals(PIN.id, duplicate.id);
        assertEquals("32.04800, 118.79700", PIN.address);
        assertNotEquals(PIN.id, Spot.custom("另一家店", PIN.lat, PIN.lng).id);
        assertNotEquals(PIN.id, Spot.custom(PIN.name, PIN.lat, PIN.lng + 0.0001).id);
    }

    @Test public void duplicateDoesNotChangeOverlap() {
        Spot again = Spot.custom(PIN.name, PIN.lat, PIN.lng);
        assertEquals(50, SocialStore.overlap(new HashSet<>(Arrays.asList("bookshop", PIN.id, again.id)),
                Collections.singleton("bookshop")));
    }

    @Test public void oldDuplicatesKeepNotesAttachmentsVisibilityAndLinks() {
        Attachment photo = new Attachment("cover", false);
        Note first = new Note("a", "first", "", 10, Collections.singletonList(photo), "private");
        Note second = new Note("b", "second", "", 20, Collections.emptyList(), "protected");
        Place a = new Place(PIN, "link1", Collections.singletonList(first), true, 100, 0, 300);
        Place b = new Place(PIN, "link2", Collections.singletonList(second), true, 120, 200, 0);
        Place merged = a.mergeDuplicate(b).mergeDuplicate(b);
        assertEquals(Arrays.asList(second, first), merged.notes);
        assertEquals("private", merged.notes.get(1).visibility);
        assertSame(photo, merged.notes.get(1).media.get(0));
        assertTrue(merged.favorite);
        assertEquals(100, merged.favoriteAt);
        assertEquals(200, merged.visitedAt);
        assertEquals(300, merged.plannedAt);
        assertEquals("link1", merged.rednote);
        assertEquals(Collections.singletonList("link2"), merged.mergedLinks);
        assertEquals(merged.mergedLinks, merged.status(true, 100, 0, 300).mergedLinks);
    }
}

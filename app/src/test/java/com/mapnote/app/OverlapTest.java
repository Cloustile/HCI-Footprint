package com.mapnote.app;

import org.junit.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;

public class OverlapTest {
    private static Set<String> places(String... ids) {
        return new HashSet<>(Arrays.asList(ids));
    }

    @Test public void emptyFootprintsAreDistinctFromNoCommonPlaces() {
        assertEquals(-1, SocialStore.overlap(places(), places()));
        assertEquals(0, SocialStore.overlap(places("lake"), places()));
        assertEquals(0, SocialStore.overlap(places("lake"), places("museum")));
    }

    @Test public void aNewCheckInChangesTheScoreButNotTheCommonCount() {
        Set<String> mine = places("lake", "road");
        Set<String> theirs = places("lake", "road");
        assertEquals(100, SocialStore.overlap(mine, theirs));
        mine.add("museum");
        SocialStore.Match match = new SocialStore.Match(null, mine, theirs);
        assertEquals(2, match.shared);
        assertEquals(67, match.percent);
        assertEquals(match.percent, SocialStore.overlap(theirs, mine));
        assertEquals(3, mine.size());
        assertEquals(2, theirs.size());
    }
}

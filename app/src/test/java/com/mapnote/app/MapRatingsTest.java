package com.mapnote.app;

import org.junit.Test;

import java.util.Collections;
import java.util.List;

import static com.mapnote.app.JournalStore.Spot;
import static org.junit.Assert.*;

public class MapRatingsTest {
    @Test public void savedSpotRecoversItsScoreWithoutChangingTheJournal() {
        Spot saved = new Spot("demo-west", "颐和路", "原地址", 32.071, 118.763);
        Spot rated = MapRatings.withRating(saved, PlaceMap.EXAMPLES);
        assertEquals(4.6, rated.rating, .001);
        assertEquals(saved.address, rated.address);
        assertEquals(0, saved.rating, 0);
    }

    @Test public void scoreBelongsToTheExactPlaceAndDoesNotReplaceAnExistingScore() {
        Spot provider = new Spot("amap:123", "玄武湖", "", 32.083, 118.798, 4.7);
        List<Spot> nearby = Collections.singletonList(provider);
        Spot other = new Spot("baidu:123", "玄武湖", "", 32.083, 118.798);
        Spot custom = Spot.custom("玄武湖", 32.083, 118.798);
        Spot rated = new Spot("amap:123", "玄武湖", "", 32.083, 118.798, 4.9);
        assertSame(other, MapRatings.withRating(other, nearby));
        assertSame(custom, MapRatings.withRating(custom, nearby));
        assertSame(rated, MapRatings.withRating(rated, nearby));
    }

    @Test public void badgeCanBeTappedAboveThePhotoAtDifferentDensities() {
        assertTrue(MapRatings.hitSelected(0, -51, 1));
        assertTrue(MapRatings.hitSelected(-32, -120, 2));
        assertFalse(MapRatings.hitSelected(24, -50, 1));
        assertFalse(MapRatings.hitSelected(0, -68, 1));
        assertFalse(MapRatings.hitSelected(0, -30, 1));
    }
}

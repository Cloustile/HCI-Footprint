package com.mapnote.app;

import org.junit.Test;

import static org.junit.Assert.*;

public class MapPopTest {
    @Test public void markerPopsOnceThenReturnsToNormal() {
        assertEquals(1, MapPop.scale(0), .0001f);
        assertEquals(MapPop.PEAK, MapPop.scale(.4f), .0001f);
        assertTrue(MapPop.scale(.76f) < 1);
        assertEquals(1, MapPop.scale(1), .0001f);
        for (int i = 0; i <= 100; i++) {
            float scale = MapPop.scale(i / 100f);
            assertTrue(scale >= .95f && scale <= MapPop.PEAK);
        }
    }

    @Test public void cameraStopsBeforeReboundAndNeverReverses() {
        float previous = MapPop.pan(0);
        assertEquals(0, previous, .0001f);
        for (int i = 1; i <= 100; i++) {
            float progress = MapPop.pan(i / 100f);
            assertTrue(progress >= previous && progress <= 1);
            if (progress < 1) assertEquals(0, MapPop.ratingsAlpha(i / 100f));
            previous = progress;
        }
        assertEquals(1, MapPop.pan(.65f), .0001f);
        assertEquals(255, MapPop.ratingsAlpha(1));
    }
}

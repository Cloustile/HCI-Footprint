package com.mapnote.app;

import org.junit.Test;

import static org.junit.Assert.*;

public class MapArrivalsTest {
    @Test public void openingStaggersTopToBottomAndIgnoresDuplicateLayers() {
        MapArrivals arrivals = new MapArrivals();
        arrivals.begin(0);
        arrivals.end(0); // no locations yet
        arrivals.begin(10);
        int bottom = arrivals.visit("b", .9f);
        int top = arrivals.visit("a", .1f);
        assertTrue(bottom > top && top >= 0);
        assertEquals(-1, arrivals.visit("a", .1f));
        arrivals.end(10);
        arrivals.begin(5000);
        assertEquals(-1, arrivals.visit("a", .9f));
        assertEquals(0, arrivals.visit("c", .7f));
        arrivals.end(5000);
        arrivals.reset();
        arrivals.begin(6000);
        assertTrue(arrivals.visit("a", .5f) > 0);
    }

    @Test public void edgeJitterIsIgnoredAndLongAbsenceRearmsOnlyThatPlace() {
        MapArrivals arrivals = new MapArrivals();
        arrivals.begin(0);
        arrivals.visit("a", .6f);
        arrivals.visit("b", .9f);
        arrivals.end(0);
        arrivals.begin(500);
        arrivals.visit("a", .1f);
        arrivals.end(500);
        arrivals.begin(650);
        assertEquals(-1, arrivals.visit("b", .5f));
        arrivals.visit("a", .1f);
        arrivals.end(650);
        arrivals.begin(700);
        arrivals.visit("a", .2f);
        arrivals.end(700);
        arrivals.begin(2000);
        assertEquals(-1, arrivals.visit("a", .2f));
        assertEquals(0, arrivals.visit("b", .1f));
    }

    @Test public void entryIsGentlerThanSelectionAndSettlesAtFullSize() {
        for (int delay : new int[]{0, 85, 170}) {
            int duration = MapPop.ARRIVAL_MS + delay;
            assertEquals(0, MapPop.arrival((float) delay / duration, delay), .001);
            float fraction = MapPop.arrival((delay + .6f * MapPop.ARRIVAL_MS) / duration, delay);
            float peak = MapPop.ARRIVAL_START + (1 - MapPop.ARRIVAL_START) * fraction;
            assertTrue(peak > 1 && peak < MapPop.PEAK);
            assertEquals(1, MapPop.arrival(1, delay), .001);
        }
    }
}

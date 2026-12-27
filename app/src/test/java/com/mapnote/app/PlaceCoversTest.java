package com.mapnote.app;

import org.junit.Test;

import static com.mapnote.app.JournalStore.Spot;
import static org.junit.Assert.*;

public class PlaceCoversTest {
    @Test public void imageHitAreaScalesWithDisplayDensity() {
        assertTrue(PlaceMap.hitPhoto(24, -44, 1));
        assertTrue(PlaceMap.hitPhoto(-48, -88, 2));
        assertFalse(PlaceMap.hitPhoto(27, -12, 1));
        assertFalse(PlaceMap.hitPhoto(0, -48, 1));
        assertFalse(PlaceMap.hitPhoto(0, 12, 1));
    }

    @Test public void customAndOutOfCityPinsCannotBorrowACoverByName() {
        assertFalse(PlaceCovers.canUseLocalName(Spot.custom("南京博物院", 32.043, 118.828)));
        assertFalse(PlaceCovers.canUseLocalName(new Spot("amap:1", "先锋书店", "", 31.2, 121.5)));
        assertFalse(PlaceCovers.canUseLocalName(new Spot("baidu:1", "总统府", "", 39.9, 116.4)));
    }

    @Test public void localProviderResultsMayMatchTheCatalog() {
        assertTrue(PlaceCovers.canUseLocalName(new Spot("amap:2", "南京博物院", "", 32.043, 118.828)));
        assertTrue(PlaceCovers.canUseLocalName(new Spot("baidu:2", "玄武湖公园", "", 32.083, 118.798)));
    }
}

package com.mapnote.app;

import org.junit.Test;

import static org.junit.Assert.*;

public class DemoViewportTest {
    @Test public void coverageMatchesTheNanjingIllustration() {
        assertTrue(DemoViewport.contains(32.043, 118.828));
        assertTrue(DemoViewport.contains(DemoViewport.NORTH, DemoViewport.WEST));
        assertFalse(DemoViewport.contains(37.422, -122.084));
        assertFalse(DemoViewport.contains(32.048, 118.86));
        assertFalse(DemoViewport.contains(31.99, 118.79));
    }

    @Test public void labelsStayOnTheMapAndClearBothPins() {
        assertEquals(73f, DemoViewport.labelX(50, 23, 120, 360, 5), 0f);
        assertEquals(167f, DemoViewport.labelX(310, 23, 120, 360, 5), 0f);
    }

    @Test public void fitReservesTheBannerBottomInsetAndMarkerPadding() {
        double span = DemoViewport.fitSpan(0.1, 0.04, 400, 800, 160, 40, 50);
        assertEquals(500, 800 * 0.1 / span, 0.0001);
        assertTrue(400 * 0.04 / span <= 300);
    }

    @Test public void singleLocationKeepsTheDefaultZoom() {
        assertEquals(DemoViewport.SPAN, DemoViewport.fitSpan(0, 0, 400, 800, 120, 40, 50), 0);
    }
}

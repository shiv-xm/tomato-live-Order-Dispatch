package com.tomato.common.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GeoAndHashUtilsTest {

    @Test
    void haversineComputesReasonableCityDistance() {
        // Mumbai CST to Bandra (~11.5 - 12.5 km)
        double km = GeoUtils.haversineKm(18.9398, 72.8355, 19.0544, 72.8402);
        assertTrue(km > 11.0 && km < 14.0, "Unexpected distance: " + km);
        assertEquals(0.0, GeoUtils.haversineKm(19.0, 72.0, 19.0, 72.0), 1e-6);
    }

    @Test
    void validatesCoordinateBounds() {
        assertTrue(GeoUtils.isValidCoordinate(19.0760, 72.8777));
        assertFalse(GeoUtils.isValidCoordinate(91.0, 72.8777));
        assertFalse(GeoUtils.isValidCoordinate(19.0760, -181.0));
        assertFalse(GeoUtils.isValidCoordinate(Double.NaN, 72.0));
        assertFalse(GeoUtils.isValidCoordinate(null, 72.0));
    }

    @Test
    void hashingAndConstantTimeEqualsWork() {
        String h1 = HashUtils.sha256Hex("hello");
        String h2 = HashUtils.sha256Hex("hello");
        assertEquals(64, h1.length());
        assertTrue(HashUtils.constantTimeEquals(h1, h2));
        assertFalse(HashUtils.constantTimeEquals(h1, HashUtils.sha256Hex("world")));
    }
}


package com.credx.dispatchhub.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * Regression coverage for the haversine distance bug (audit finding C3):
 * the previous implementation passed raw decimal-degree values into
 * Math.sin/Math.cos, which interpret their argument as radians. This
 * silently inflated every distance by roughly one to two orders of
 * magnitude for any two points that weren't nearly co-located.
 *
 * Expected distances below are cross-checked against known real-world
 * great-circle distances (order of magnitude verified via independent
 * geodesic references), with a tolerance that accounts for haversine's
 * spherical-Earth approximation (~0.3% typical error vs. an ellipsoidal
 * model, so we allow a generous absolute tolerance in km).
 */
class GeoUtilsTest {

    private static final double SF_FERRY_BUILDING_LAT = 37.7955;
    private static final double SF_FERRY_BUILDING_LNG = -122.3937;
    private static final double SF_MARKET_ST_LAT = 37.7749;
    private static final double SF_MARKET_ST_LNG = -122.4194;
    private static final double OAKLAND_JACK_LONDON_LAT = 37.8044;
    private static final double OAKLAND_JACK_LONDON_LNG = -122.2711;

    @Test
    @DisplayName("distanceKm returns 0 for identical coordinates")
    void sameCoordinatesReturnZero() {
        double distance = GeoUtils.distanceKm(37.7749, -122.4194, 37.7749, -122.4194);

        assertThat(distance).isEqualTo(0.0, within(1e-9));
    }

    @Test
    @DisplayName("distanceKm computes the correct short urban distance (San Francisco landmarks)")
    void shortUrbanDistanceIsCorrect() {
        // 101 California St -> Ferry Building, San Francisco: ~1.8 km in reality.
        // The pre-fix (buggy) implementation returned ~120 km for this pair -
        // a ~65x overstatement - because it treated degrees as radians.
        double distance = GeoUtils.distanceKm(37.7849, -122.4094, SF_FERRY_BUILDING_LAT, SF_FERRY_BUILDING_LNG);

        assertThat(distance).isCloseTo(1.8, within(0.5));
    }

    @Test
    @DisplayName("distanceKm computes the correct cross-bay distance (SF to Oakland)")
    void crossBayDistanceIsCorrect() {
        // 1 Market St, San Francisco -> Jack London Sq, Oakland: ~13.4 km in reality.
        // The pre-fix implementation returned ~959 km for this pair.
        double distance = GeoUtils.distanceKm(
                SF_MARKET_ST_LAT, SF_MARKET_ST_LNG, OAKLAND_JACK_LONDON_LAT, OAKLAND_JACK_LONDON_LNG);

        assertThat(distance).isCloseTo(13.4, within(1.0));
    }

    @Test
    @DisplayName("distanceKm is symmetric regardless of point order")
    void distanceIsSymmetric() {
        double forward = GeoUtils.distanceKm(
                SF_MARKET_ST_LAT, SF_MARKET_ST_LNG, OAKLAND_JACK_LONDON_LAT, OAKLAND_JACK_LONDON_LNG);
        double backward = GeoUtils.distanceKm(
                OAKLAND_JACK_LONDON_LAT, OAKLAND_JACK_LONDON_LNG, SF_MARKET_ST_LAT, SF_MARKET_ST_LNG);

        assertThat(forward).isEqualTo(backward, within(1e-9));
    }

    @Test
    @DisplayName("distanceKm never returns a negative distance")
    void distanceIsNeverNegative() {
        double distance = GeoUtils.distanceKm(-33.8688, 151.2093, 51.5074, -0.1278); // Sydney -> London

        assertThat(distance).isPositive();
        // Real-world Sydney-London great-circle distance is ~17,000 km.
        assertThat(distance).isCloseTo(17000.0, within(500.0));
    }

    @Test
    @DisplayName("distanceKm handles the antimeridian / date-line crossing correctly")
    void handlesAntimeridianCrossing() {
        // Two points close together but straddling +/-180 longitude should
        // still resolve to a short distance, not a near-half-Earth-circumference one.
        double distance = GeoUtils.distanceKm(21.3, 179.9, 21.3, -179.9);

        assertThat(distance).isLessThan(50.0);
    }
}

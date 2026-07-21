package com.credx.dispatchhub.util;

/**
 * Distance helpers used by fare estimation and (eventually) nearby-driver search.
 */
public final class GeoUtils {

    private static final double EARTH_RADIUS_KM = 6371.0;

    private GeoUtils() {
    }

    /**
     * Great-circle distance between two lat/lng points, in kilometers.
     *
     * <p>Inputs are in decimal degrees (as used everywhere else in this
     * codebase - see Trip/DriverProfile lat/lng fields). The haversine
     * formula itself operates on radians, so every angular quantity is
     * converted with {@link Math#toRadians(double)} before any trig call.
     * Omitting this conversion (as a previous version of this method did)
     * silently produces distances that are off by roughly one to two orders
     * of magnitude for any pair of points more than a few km apart, because
     * Math.sin/Math.cos interpret their argument as radians regardless of
     * what unit the caller intended.
     */
    public static double distanceKm(double lat1, double lng1, double lat2, double lng2) {
        double lat1Rad = Math.toRadians(lat1);
        double lat2Rad = Math.toRadians(lat2);
        double latDistanceRad = Math.toRadians(lat2 - lat1);
        double lngDistanceRad = Math.toRadians(lng2 - lng1);

        double a = Math.sin(latDistanceRad / 2) * Math.sin(latDistanceRad / 2)
                + Math.cos(lat1Rad) * Math.cos(lat2Rad)
                * Math.sin(lngDistanceRad / 2) * Math.sin(lngDistanceRad / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));

        return EARTH_RADIUS_KM * c;
    }
}

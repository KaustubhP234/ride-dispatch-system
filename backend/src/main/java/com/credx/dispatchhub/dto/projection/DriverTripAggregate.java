package com.credx.dispatchhub.dto.projection;

import java.math.BigDecimal;

/**
 * Result row for TripRepository#aggregateCompletedTripsPerDriver.
 *
 * Populated via a JPQL constructor expression so the COUNT/SUM/GROUP BY
 * happens in the database rather than in application code (see M2 fix in
 * AnalyticsService - the previous implementation pulled every trip row for
 * the period into memory and aggregated with a HashMap).
 */
public class DriverTripAggregate {

    private final Long driverId;
    private final String driverName;
    private final long completedTrips;
    private final BigDecimal totalRevenue;

    public DriverTripAggregate(Long driverId, String driverName, Long completedTrips, BigDecimal totalRevenue) {
        this.driverId = driverId;
        this.driverName = driverName;
        this.completedTrips = completedTrips != null ? completedTrips : 0L;
        this.totalRevenue = totalRevenue != null ? totalRevenue : BigDecimal.ZERO;
    }

    public Long getDriverId() {
        return driverId;
    }

    public String getDriverName() {
        return driverName;
    }

    public long getCompletedTrips() {
        return completedTrips;
    }

    public BigDecimal getTotalRevenue() {
        return totalRevenue;
    }
}

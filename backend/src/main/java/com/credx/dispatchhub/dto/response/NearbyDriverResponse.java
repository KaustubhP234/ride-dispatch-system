package com.credx.dispatchhub.dto.response;

import com.credx.dispatchhub.enums.DriverStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

/**
 * Response shape for GET /api/drivers/nearby - deliberately a separate,
 * leaner DTO from DriverProfileResponse. That response includes the
 * driver's email and phone number, which is appropriate for the
 * ADMIN/DRIVER-only endpoints it's used on but would be an unnecessary
 * PII exposure here, since this endpoint is rider-facing (any
 * authenticated rider can call it while requesting a ride).
 */
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class NearbyDriverResponse {
    private Long driverId;
    private String fullName;
    private String vehicleMake;
    private String vehicleModel;
    private String vehicleColor;
    private String licensePlate;
    private DriverStatus status;
    private BigDecimal rating;
    private double distanceKm;
}

package com.credx.dispatchhub.service;

import com.credx.dispatchhub.dto.request.DriverAvailabilityRequest;
import com.credx.dispatchhub.dto.request.DriverLocationUpdateRequest;
import com.credx.dispatchhub.dto.request.DriverProfileUpdateRequest;
import com.credx.dispatchhub.dto.response.DriverProfileResponse;
import com.credx.dispatchhub.dto.response.NearbyDriverResponse;
import com.credx.dispatchhub.entity.DriverProfile;
import com.credx.dispatchhub.enums.DriverStatus;
import com.credx.dispatchhub.exception.ResourceNotFoundException;
import com.credx.dispatchhub.repository.DriverProfileRepository;
import com.credx.dispatchhub.util.GeoUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class DriverService {

    private final DriverProfileRepository driverProfileRepository;

    @Transactional(readOnly = true)
    public Page<DriverProfileResponse> listDrivers(DriverStatus status, Pageable pageable) {
        // M1 fix: previously used findByStatus/findAll (no join), so mapping
        // each row to DriverProfileResponse triggered a separate SELECT per
        // row for driver.getUser(). The *WithUser variants fetch-join it.
        Page<DriverProfile> page = (status != null)
                ? driverProfileRepository.findByStatusWithUser(status, pageable)
                : driverProfileRepository.findAllWithUser(pageable);
        return page.map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public DriverProfileResponse getDriverById(Long id) {
        DriverProfile driver = driverProfileRepository.findByIdWithUser(id)
                .orElseThrow(() -> new ResourceNotFoundException("Driver not found with id: " + id));
        return toResponse(driver);
    }

    @Transactional(readOnly = true)
    public DriverProfileResponse getDriverByUserId(Long userId) {
        DriverProfile driver = driverProfileRepository.findByUserId(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Driver profile not found for this user"));
        return toResponse(driver);
    }

    @Transactional
    public DriverProfileResponse updateAvailability(Long userId, DriverAvailabilityRequest request) {
        DriverProfile driver = driverProfileRepository.findByUserId(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Driver profile not found for this user"));

        if (driver.getStatus() == DriverStatus.ON_TRIP && request.status() == DriverStatus.AVAILABLE) {
            // A driver mid-trip shouldn't be able to flip straight back to AVAILABLE;
            // trip completion is what does that transition.
            throw new IllegalArgumentException("Cannot go available while a trip is in progress");
        }

        driver.setStatus(request.status());
        return toResponse(driverProfileRepository.save(driver));
    }

    @Transactional
    public DriverProfileResponse updateLocation(Long userId, DriverLocationUpdateRequest request) {
        DriverProfile driver = driverProfileRepository.findByUserId(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Driver profile not found for this user"));

        driver.setCurrentLat(request.lat());
        driver.setCurrentLng(request.lng());
        return toResponse(driverProfileRepository.save(driver));
    }

    @Transactional
    public DriverProfileResponse updateProfile(Long userId, DriverProfileUpdateRequest request) {
        DriverProfile driver = driverProfileRepository.findByUserId(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Driver profile not found for this user"));

        driver.setVehicleMake(request.vehicleMake());
        driver.setVehicleModel(request.vehicleModel());
        driver.setVehicleColor(request.vehicleColor());
        driver.setLicensePlate(request.licensePlate());
        return toResponse(driverProfileRepository.save(driver));
    }

    // Approximate km-per-degree at the equator. Used only to size the
    // bounding-box pre-filter generously (we deliberately over-include
    // candidates here - the precise haversine filter below is what actually
    // enforces radiusKm - this is just to avoid scanning the whole table).
    private static final double KM_PER_DEGREE_LAT = 111.0;
    private static final int MAX_NEARBY_RESULTS = 10;

    /**
     * Finds AVAILABLE drivers within radiusKm of (lat, lng), nearest first.
     *
     * Two-phase search:
     *  1. Bounding-box pre-filter in the database (findAvailableWithinBoundingBox)
     *     narrows the candidate set using simple, indexable lat/lng range
     *     comparisons - cheap even against a large driver table.
     *  2. Precise haversine distance (GeoUtils#distanceKm) over just that
     *     narrowed candidate set, to both enforce the exact radius (the
     *     bounding box is a rectangle, not a circle, so it can admit
     *     candidates slightly outside the true radius near the corners)
     *     and to sort by actual distance.
     *
     * Longitude degrees shrink in real-world distance as you move away from
     * the equator, so the longitude half-width of the box is widened by
     * 1/cos(latitude) to still fully cover the requested radius at any
     * latitude (this matters even for a US-only demo - e.g. San Francisco's
     * ~37.7 degrees N noticeably compresses a degree of longitude).
     */
    @Transactional(readOnly = true)
    public List<NearbyDriverResponse> findNearbyAvailableDrivers(double lat, double lng, double radiusKm) {
        if (radiusKm <= 0) {
            throw new IllegalArgumentException("radiusKm must be greater than zero");
        }
        if (lat < -90 || lat > 90 || lng < -180 || lng > 180) {
            throw new IllegalArgumentException("lat/lng are out of valid range");
        }

        double latDelta = radiusKm / KM_PER_DEGREE_LAT;
        double lngDelta = radiusKm / (KM_PER_DEGREE_LAT * Math.max(Math.cos(Math.toRadians(lat)), 0.01));

        List<DriverProfile> candidates = driverProfileRepository.findAvailableWithinBoundingBox(
                lat - latDelta, lat + latDelta, lng - lngDelta, lng + lngDelta);

        return candidates.stream()
                .filter(d -> d.getCurrentLat() != null && d.getCurrentLng() != null)
                .map(d -> Map.entry(d, GeoUtils.distanceKm(lat, lng, d.getCurrentLat(), d.getCurrentLng())))
                .filter(entry -> entry.getValue() <= radiusKm)
                .sorted(Comparator.comparingDouble(Map.Entry::getValue))
                .limit(MAX_NEARBY_RESULTS)
                .map(entry -> toNearbyResponse(entry.getKey(), entry.getValue()))
                .toList();
    }

    private NearbyDriverResponse toNearbyResponse(DriverProfile driver, double distanceKm) {
        return NearbyDriverResponse.builder()
                .driverId(driver.getId())
                .fullName(driver.getUser().getFullName())
                .vehicleMake(driver.getVehicleMake())
                .vehicleModel(driver.getVehicleModel())
                .vehicleColor(driver.getVehicleColor())
                .licensePlate(driver.getLicensePlate())
                .status(driver.getStatus())
                .rating(driver.getRating())
                .distanceKm(Math.round(distanceKm * 100.0) / 100.0)
                .build();
    }

    private DriverProfileResponse toResponse(DriverProfile driver) {
        return DriverProfileResponse.builder()
                .id(driver.getId())
                .userId(driver.getUser().getId())
                .fullName(driver.getUser().getFullName())
                .email(driver.getUser().getEmail())
                .phoneNumber(driver.getUser().getPhoneNumber())
                .vehicleMake(driver.getVehicleMake())
                .vehicleModel(driver.getVehicleModel())
                .vehicleColor(driver.getVehicleColor())
                .licensePlate(driver.getLicensePlate())
                .status(driver.getStatus())
                .currentLat(driver.getCurrentLat())
                .currentLng(driver.getCurrentLng())
                .rating(driver.getRating())
                .totalTrips(driver.getTotalTrips())
                .build();
    }
}

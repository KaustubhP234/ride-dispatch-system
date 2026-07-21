package com.credx.dispatchhub.service;

import com.credx.dispatchhub.dto.response.NearbyDriverResponse;
import com.credx.dispatchhub.entity.DriverProfile;
import com.credx.dispatchhub.entity.User;
import com.credx.dispatchhub.enums.DriverStatus;
import com.credx.dispatchhub.repository.DriverProfileRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.Mockito.when;

/**
 * Regression coverage for the nearby-available-drivers implementation
 * (Priority 3 feature): bounding-box pre-filter + haversine refine, sort by
 * distance, cap result size, and reject invalid input.
 */
@ExtendWith(MockitoExtension.class)
class DriverServiceTest {

    @Mock
    private DriverProfileRepository driverProfileRepository;

    private DriverService driverService;

    // Pickup point: 101 California St, San Francisco.
    private static final double PICKUP_LAT = 37.7849;
    private static final double PICKUP_LNG = -122.4094;

    @BeforeEach
    void setUp() {
        driverService = new DriverService(driverProfileRepository);
    }

    private DriverProfile driverAt(long id, double lat, double lng) {
        User user = User.builder().id(id).fullName("Driver " + id).build();
        return DriverProfile.builder()
                .id(id)
                .user(user)
                .status(DriverStatus.AVAILABLE)
                .vehicleMake("Toyota")
                .vehicleModel("Camry")
                .licensePlate("PLATE" + id)
                .currentLat(lat)
                .currentLng(lng)
                .build();
    }

    @Test
    void returnsCandidatesSortedByDistanceNearestFirst() {
        // Ferry Building - ~1.8km from pickup.
        DriverProfile far = driverAt(1L, 37.7955, -122.3937);
        // Just a couple blocks from pickup - closer than "far".
        DriverProfile near = driverAt(2L, 37.7855, -122.4090);

        when(driverProfileRepository.findAvailableWithinBoundingBox(anyDouble(), anyDouble(), anyDouble(), anyDouble()))
                .thenReturn(List.of(far, near));

        List<NearbyDriverResponse> result = driverService.findNearbyAvailableDrivers(PICKUP_LAT, PICKUP_LNG, 5.0);

        assertThat(result).hasSize(2);
        assertThat(result.get(0).getDriverId()).isEqualTo(2L); // near comes first
        assertThat(result.get(1).getDriverId()).isEqualTo(1L);
        assertThat(result.get(0).getDistanceKm()).isLessThan(result.get(1).getDistanceKm());
    }

    @Test
    void excludesCandidatesOutsideTheRequestedRadius() {
        // The bounding box is a rectangle so it can admit corner candidates
        // slightly outside the true circular radius - the haversine refine
        // step in the service must filter those back out.
        DriverProfile justOutside = driverAt(1L, 37.90, -122.20); // ~18km away
        DriverProfile withinRadius = driverAt(2L, 37.7860, -122.4090); // <1km away

        when(driverProfileRepository.findAvailableWithinBoundingBox(anyDouble(), anyDouble(), anyDouble(), anyDouble()))
                .thenReturn(List.of(justOutside, withinRadius));

        List<NearbyDriverResponse> result = driverService.findNearbyAvailableDrivers(PICKUP_LAT, PICKUP_LNG, 2.0);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getDriverId()).isEqualTo(2L);
    }

    @Test
    void excludesDriversWithNoRecordedLocation() {
        DriverProfile noLocation = DriverProfile.builder()
                .id(3L)
                .user(User.builder().id(3L).fullName("Ghost Driver").build())
                .status(DriverStatus.AVAILABLE)
                .vehicleMake("Honda").vehicleModel("Civic").licensePlate("NOGPS")
                .currentLat(null).currentLng(null)
                .build();

        when(driverProfileRepository.findAvailableWithinBoundingBox(anyDouble(), anyDouble(), anyDouble(), anyDouble()))
                .thenReturn(List.of(noLocation));

        List<NearbyDriverResponse> result = driverService.findNearbyAvailableDrivers(PICKUP_LAT, PICKUP_LNG, 5.0);

        assertThat(result).isEmpty();
    }

    @Test
    void capsResultsAtMaxNearbyResults() {
        List<DriverProfile> manyDrivers = new java.util.ArrayList<>();
        for (long i = 0; i < 25; i++) {
            // Spread tiny offsets so distances differ and all stay within radius.
            manyDrivers.add(driverAt(i, PICKUP_LAT + (i * 0.0001), PICKUP_LNG));
        }

        when(driverProfileRepository.findAvailableWithinBoundingBox(anyDouble(), anyDouble(), anyDouble(), anyDouble()))
                .thenReturn(manyDrivers);

        List<NearbyDriverResponse> result = driverService.findNearbyAvailableDrivers(PICKUP_LAT, PICKUP_LNG, 5.0);

        assertThat(result).hasSize(10);
    }

    @Test
    void rejectsNonPositiveRadius() {
        assertThatThrownBy(() -> driverService.findNearbyAvailableDrivers(PICKUP_LAT, PICKUP_LNG, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> driverService.findNearbyAvailableDrivers(PICKUP_LAT, PICKUP_LNG, -5))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsOutOfRangeCoordinates() {
        assertThatThrownBy(() -> driverService.findNearbyAvailableDrivers(999, PICKUP_LNG, 5.0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> driverService.findNearbyAvailableDrivers(PICKUP_LAT, 999, 5.0))
                .isInstanceOf(IllegalArgumentException.class);
    }
}

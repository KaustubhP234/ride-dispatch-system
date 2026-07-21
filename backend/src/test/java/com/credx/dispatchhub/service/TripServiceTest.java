package com.credx.dispatchhub.service;

import com.credx.dispatchhub.dto.response.TripResponse;
import com.credx.dispatchhub.entity.DriverProfile;
import com.credx.dispatchhub.entity.Trip;
import com.credx.dispatchhub.entity.User;
import com.credx.dispatchhub.enums.DriverStatus;
import com.credx.dispatchhub.enums.TripStatus;
import com.credx.dispatchhub.enums.UserRole;
import com.credx.dispatchhub.exception.DriverUnavailableException;
import com.credx.dispatchhub.exception.ResourceNotFoundException;
import com.credx.dispatchhub.repository.DriverProfileRepository;
import com.credx.dispatchhub.repository.TripRepository;
import com.credx.dispatchhub.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.OptimisticLockingFailureException;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Regression coverage for C2 (trip ownership / IDOR fix) and C4 (accept-trip
 * race condition fix via optimistic locking).
 */
@ExtendWith(MockitoExtension.class)
class TripServiceTest {

    @Mock
    private TripRepository tripRepository;
    @Mock
    private DriverProfileRepository driverProfileRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private FareEstimationService fareEstimationService;

    private TripService tripService;

    private User rider;
    private User otherRider;
    private User driverUser;
    private DriverProfile driverProfile;
    private Trip trip;

    @BeforeEach
    void setUp() {
        tripService = new TripService(tripRepository, driverProfileRepository, userRepository, fareEstimationService);

        rider = User.builder().id(1L).email("rider@example.com").role(UserRole.RIDER).build();
        otherRider = User.builder().id(2L).email("other@example.com").role(UserRole.RIDER).build();
        driverUser = User.builder().id(3L).email("driver@example.com").role(UserRole.DRIVER).build();
        driverProfile = DriverProfile.builder().id(10L).user(driverUser).status(DriverStatus.AVAILABLE)
                .vehicleMake("Toyota").vehicleModel("Camry").licensePlate("ABC123").build();

        trip = Trip.builder()
                .id(100L)
                .rider(rider)
                .driver(driverProfile)
                .pickupLat(37.7749).pickupLng(-122.4194).pickupAddress("A")
                .dropoffLat(37.7849).dropoffLng(-122.4094).dropoffAddress("B")
                .status(TripStatus.REQUESTED)
                .requestedAt(Instant.now())
                .build();
    }

    // --- C2: getTripById ownership ---

    @Test
    void riderCanViewTheirOwnTrip() {
        when(tripRepository.findByIdWithRiderAndDriver(100L)).thenReturn(Optional.of(trip));

        TripResponse response = tripService.getTripById(100L, rider.getId(), "RIDER");

        assertThat(response.getId()).isEqualTo(100L);
    }

    @Test
    void riderCannotViewAnotherRidersTrip() {
        when(tripRepository.findByIdWithRiderAndDriver(100L)).thenReturn(Optional.of(trip));

        // Must be 404, not 403 - a different exception type would leak that
        // trip 100 exists at all to a caller who doesn't own it.
        assertThatThrownBy(() -> tripService.getTripById(100L, otherRider.getId(), "RIDER"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void assignedDriverCanViewTheTrip() {
        when(tripRepository.findByIdWithRiderAndDriver(100L)).thenReturn(Optional.of(trip));

        TripResponse response = tripService.getTripById(100L, driverUser.getId(), "DRIVER");

        assertThat(response.getId()).isEqualTo(100L);
    }

    @Test
    void unassignedDriverCannotViewTheTrip() {
        when(tripRepository.findByIdWithRiderAndDriver(100L)).thenReturn(Optional.of(trip));

        User anotherDriverUser = User.builder().id(99L).role(UserRole.DRIVER).build();

        assertThatThrownBy(() -> tripService.getTripById(100L, anotherDriverUser.getId(), "DRIVER"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void adminCanViewAnyTrip() {
        when(tripRepository.findByIdWithRiderAndDriver(100L)).thenReturn(Optional.of(trip));

        TripResponse response = tripService.getTripById(100L, 999L, "ADMIN");

        assertThat(response.getId()).isEqualTo(100L);
    }

    // --- C2: cancelTrip ownership ---

    @Test
    void riderCannotCancelAnotherRidersTrip() {
        when(tripRepository.findById(100L)).thenReturn(Optional.of(trip));

        assertThatThrownBy(() -> tripService.cancelTrip(100L, otherRider.getId(), "RIDER", null))
                .isInstanceOf(ResourceNotFoundException.class);

        verify(tripRepository, never()).save(any());
    }

    @Test
    void riderCanCancelTheirOwnTrip() {
        when(tripRepository.findById(100L)).thenReturn(Optional.of(trip));
        when(tripRepository.save(any(Trip.class))).thenAnswer(inv -> inv.getArgument(0));

        TripResponse response = tripService.cancelTrip(100L, rider.getId(), "RIDER", null);

        assertThat(response.getStatus()).isEqualTo(TripStatus.CANCELLED);
    }

    // --- C3: admin force-cancel (AdminController delegates to this same method) ---

    @Test
    void adminCanForceCancelAnyTripAndTheAssignedDriverIsFreed() {
        trip.setStatus(TripStatus.IN_PROGRESS);
        driverProfile.setStatus(DriverStatus.ON_TRIP);
        when(tripRepository.findById(100L)).thenReturn(Optional.of(trip));
        when(tripRepository.save(any(Trip.class))).thenAnswer(inv -> inv.getArgument(0));

        TripResponse response = tripService.cancelTrip(100L, 999L, "ADMIN", null);

        assertThat(response.getStatus()).isEqualTo(TripStatus.CANCELLED);
        assertThat(driverProfile.getStatus()).isEqualTo(DriverStatus.AVAILABLE);
        verify(driverProfileRepository).save(driverProfile);
    }

    @Test
    void adminCannotForceCancelAnAlreadyCompletedTrip() {
        trip.setStatus(TripStatus.COMPLETED);
        when(tripRepository.findById(100L)).thenReturn(Optional.of(trip));

        assertThatThrownBy(() -> tripService.cancelTrip(100L, 999L, "ADMIN", null))
                .isInstanceOf(com.credx.dispatchhub.exception.InvalidTripStateException.class);

        verify(tripRepository, never()).save(any());
    }

    // --- C4: acceptTrip race condition ---

    @Test
    void acceptTripSucceedsWhenDriverIsAvailable() {
        Trip requestedTrip = Trip.builder()
                .id(200L).rider(rider).status(TripStatus.REQUESTED)
                .pickupLat(0.0).pickupLng(0.0).pickupAddress("A")
                .dropoffLat(0.0).dropoffLng(0.0).dropoffAddress("B")
                .requestedAt(Instant.now())
                .build();

        when(tripRepository.findById(200L)).thenReturn(Optional.of(requestedTrip));
        when(driverProfileRepository.findByUserId(driverUser.getId())).thenReturn(Optional.of(driverProfile));
        when(driverProfileRepository.saveAndFlush(driverProfile)).thenReturn(driverProfile);
        when(tripRepository.save(any(Trip.class))).thenAnswer(inv -> inv.getArgument(0));

        TripResponse response = tripService.acceptTrip(200L, driverUser.getId());

        assertThat(response.getStatus()).isEqualTo(TripStatus.ACCEPTED);
        assertThat(driverProfile.getStatus()).isEqualTo(DriverStatus.ON_TRIP);
    }

    @Test
    void acceptTripFailsCleanlyWhenAnotherRequestWinsTheRaceForTheSameDriver() {
        // Simulates two concurrent accept() calls for the same driver: this
        // caller passes the initial "is the driver AVAILABLE" check, but by
        // the time saveAndFlush actually hits the DB, another transaction has
        // already committed and bumped the @Version column - Hibernate/Spring
        // Data surfaces that as OptimisticLockingFailureException.
        Trip requestedTrip = Trip.builder()
                .id(201L).rider(rider).status(TripStatus.REQUESTED)
                .pickupLat(0.0).pickupLng(0.0).pickupAddress("A")
                .dropoffLat(0.0).dropoffLng(0.0).dropoffAddress("B")
                .requestedAt(Instant.now())
                .build();

        when(tripRepository.findById(201L)).thenReturn(Optional.of(requestedTrip));
        when(driverProfileRepository.findByUserId(driverUser.getId())).thenReturn(Optional.of(driverProfile));
        when(driverProfileRepository.saveAndFlush(driverProfile))
                .thenThrow(new OptimisticLockingFailureException("stale version"));

        assertThatThrownBy(() -> tripService.acceptTrip(201L, driverUser.getId()))
                .isInstanceOf(DriverUnavailableException.class)
                .hasMessageContaining("just accepted another trip");

        // The trip must NOT have been mutated/saved if the driver lock failed -
        // it should remain REQUESTED so a different driver can still take it.
        verify(tripRepository, never()).save(any());
        assertThat(requestedTrip.getStatus()).isEqualTo(TripStatus.REQUESTED);
    }
}

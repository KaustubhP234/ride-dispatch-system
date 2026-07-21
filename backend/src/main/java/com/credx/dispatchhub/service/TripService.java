package com.credx.dispatchhub.service;

import com.credx.dispatchhub.dto.request.CancelTripRequest;
import com.credx.dispatchhub.dto.request.CompleteTripRequest;
import com.credx.dispatchhub.dto.request.TripRequest;
import com.credx.dispatchhub.dto.response.FareEstimateResponse;
import com.credx.dispatchhub.dto.response.TripResponse;
import com.credx.dispatchhub.dto.response.TripStatusHistoryResponse;
import com.credx.dispatchhub.entity.DriverProfile;
import com.credx.dispatchhub.entity.Trip;
import com.credx.dispatchhub.entity.TripStatusHistory;
import com.credx.dispatchhub.entity.User;
import com.credx.dispatchhub.enums.DriverStatus;
import com.credx.dispatchhub.enums.TripStatus;
import com.credx.dispatchhub.exception.DriverUnavailableException;
import com.credx.dispatchhub.exception.InvalidTripStateException;
import com.credx.dispatchhub.exception.ResourceNotFoundException;
import com.credx.dispatchhub.repository.DriverProfileRepository;
import com.credx.dispatchhub.repository.TripRepository;
import com.credx.dispatchhub.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

@Service
@RequiredArgsConstructor
public class TripService {

    private final TripRepository tripRepository;
    private final DriverProfileRepository driverProfileRepository;
    private final UserRepository userRepository;
    private final FareEstimationService fareEstimationService;

    @Transactional
    public TripResponse requestTrip(Long riderId, TripRequest request) {
        User rider = userRepository.findById(riderId)
                .orElseThrow(() -> new ResourceNotFoundException("Rider not found"));

        double distanceKm = fareEstimationService.distanceKm(
                request.pickupLat(), request.pickupLng(), request.dropoffLat(), request.dropoffLng());
        double durationMinutes = (distanceKm / 30.0) * 60.0;
        var fare = fareEstimationService.calculateFare(distanceKm, durationMinutes);

        Trip trip = Trip.builder()
                .rider(rider)
                .pickupLat(request.pickupLat())
                .pickupLng(request.pickupLng())
                .pickupAddress(request.pickupAddress())
                .dropoffLat(request.dropoffLat())
                .dropoffLng(request.dropoffLng())
                .dropoffAddress(request.dropoffAddress())
                .status(TripStatus.REQUESTED)
                .requestedAt(Instant.now())
                .fareEstimate(fare)
                .distanceKm(distanceKm)
                .build();

        trip.addStatusHistory(TripStatusHistory.builder()
                .status(TripStatus.REQUESTED)
                .changedAt(Instant.now())
                .build());

        trip = tripRepository.save(trip);
        return toResponse(trip);
    }

    @Transactional(readOnly = true)
    public FareEstimateResponse estimateFare(double pickupLat, double pickupLng, double dropoffLat, double dropoffLng) {
        return fareEstimationService.estimate(pickupLat, pickupLng, dropoffLat, dropoffLng);
    }

    @Transactional(readOnly = true)
    public Page<TripResponse> listTrips(TripStatus status, Pageable pageable) {
        // M1 fix: previously used tripRepository.findAll/findByStatus, which
        // don't join rider/driver - mapping each row to TripResponse then
        // triggered a separate SELECT per row (up to 41 extra queries for a
        // 20-row page). The *WithRiderAndDriver variants fetch-join both in
        // the same query.
        Page<Trip> page = (status != null)
                ? tripRepository.findByStatusWithRiderAndDriver(status, pageable)
                : tripRepository.findAllWithRiderAndDriver(pageable);
        return page.map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public Page<TripResponse> listTripsForRider(Long riderId, TripStatus status, Pageable pageable) {
        Page<Trip> page = (status != null)
                ? tripRepository.findByRiderIdAndStatusWithDriver(riderId, status, pageable)
                : tripRepository.findByRiderIdWithDriver(riderId, pageable);
        return page.map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public Page<TripResponse> listTripsForDriver(Long driverProfileId, Pageable pageable) {
        return tripRepository.findByDriverIdWithRider(driverProfileId, pageable).map(this::toResponse);
    }

    /**
     * Returns a single trip by id, enforcing ownership:
     *  - ADMIN can view any trip.
     *  - RIDER can only view a trip they themselves requested.
     *  - DRIVER can only view a trip currently/previously assigned to them.
     * Any other caller gets a 404 (not 403) so this endpoint can't be used to
     * enumerate the existence of trips that aren't theirs (C2 fix - previously
     * this method returned any trip to any authenticated caller regardless of
     * role or ownership).
     */
    @Transactional(readOnly = true)
    public TripResponse getTripById(Long tripId, Long callerId, String callerRole) {
        Trip trip = tripRepository.findByIdWithRiderAndDriver(tripId)
                .orElseThrow(() -> new ResourceNotFoundException("Trip not found with id: " + tripId));

        assertCallerCanAccessTrip(trip, callerId, callerRole);
        return toResponse(trip);
    }

    @Transactional
    public TripResponse acceptTrip(Long tripId, Long driverUserId) {
        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new ResourceNotFoundException("Trip not found with id: " + tripId));

        if (trip.getStatus() != TripStatus.REQUESTED) {
            throw new InvalidTripStateException("Trip is no longer available to accept");
        }

        DriverProfile driver = driverProfileRepository.findByUserId(driverUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Driver profile not found"));

        if (driver.getStatus() != DriverStatus.AVAILABLE) {
            throw new DriverUnavailableException("Driver is not currently available");
        }

        driver.setStatus(DriverStatus.ON_TRIP);

        // C4 fix: saveAndFlush forces the UPDATE (and therefore DriverProfile's
        // @Version check) to happen right now, at this exact critical section,
        // instead of lazily at transaction commit after the Trip below has
        // already been mutated in memory. If a concurrent accept() for a
        // different trip already won the race for this same driver and
        // committed first, the UPDATE's "WHERE id = ? AND version = ?" clause
        // matches zero rows and Hibernate throws OptimisticLockingFailureException
        // here - before this trip is touched at all, so it stays REQUESTED and
        // remains available for another driver to accept instead of silently
        // double-booking this one.
        try {
            driverProfileRepository.saveAndFlush(driver);
        } catch (OptimisticLockingFailureException ex) {
            throw new DriverUnavailableException(
                    "This driver just accepted another trip. Please try a different driver.");
        }

        trip.setDriver(driver);
        trip.setStatus(TripStatus.ACCEPTED);
        trip.setAcceptedAt(Instant.now());
        trip.addStatusHistory(TripStatusHistory.builder()
                .status(TripStatus.ACCEPTED)
                .changedAt(Instant.now())
                .build());

        return toResponse(tripRepository.save(trip));
    }

    @Transactional
    public TripResponse markArrived(Long tripId, Long driverUserId) {
        Trip trip = getOwnedTripForDriver(tripId, driverUserId);

        if (trip.getStatus() != TripStatus.ACCEPTED) {
            throw new InvalidTripStateException("Trip must be ACCEPTED before the driver can arrive");
        }

        trip.setStatus(TripStatus.ARRIVED);
        trip.setArrivedAt(Instant.now());
        trip.addStatusHistory(TripStatusHistory.builder()
                .status(TripStatus.ARRIVED)
                .changedAt(Instant.now())
                .build());

        return toResponse(tripRepository.save(trip));
    }

    @Transactional
    public TripResponse startTrip(Long tripId, Long driverUserId) {
        Trip trip = getOwnedTripForDriver(tripId, driverUserId);

        if (trip.getStatus() != TripStatus.ARRIVED && trip.getStatus() != TripStatus.ACCEPTED) {
            throw new InvalidTripStateException("Trip must be ACCEPTED or ARRIVED before it can start");
        }

        trip.setStatus(TripStatus.IN_PROGRESS);
        trip.setStartedAt(Instant.now());
        trip.addStatusHistory(TripStatusHistory.builder()
                .status(TripStatus.IN_PROGRESS)
                .changedAt(Instant.now())
                .build());

        return toResponse(tripRepository.save(trip));
    }

    @Transactional
    public TripResponse completeTrip(Long tripId, Long driverUserId, CompleteTripRequest request) {
        Trip trip = getOwnedTripForDriver(tripId, driverUserId);

        if (trip.getStatus() != TripStatus.IN_PROGRESS) {
            throw new InvalidTripStateException("Trip must be IN_PROGRESS before it can be completed");
        }

        var finalFare = (request != null && request.finalFare() != null)
                ? request.finalFare()
                : trip.getFareEstimate();

        trip.setFinalFare(finalFare);
        trip.setStatus(TripStatus.COMPLETED);
        trip.setCompletedAt(Instant.now());
        trip.addStatusHistory(TripStatusHistory.builder()
                .status(TripStatus.COMPLETED)
                .changedAt(Instant.now())
                .build());

        DriverProfile driver = trip.getDriver();
        driver.setStatus(DriverStatus.AVAILABLE);
        driver.setTotalTrips(driver.getTotalTrips() + 1);
        driverProfileRepository.save(driver);

        return toResponse(tripRepository.save(trip));
    }

    /**
     * Cancels a trip. Riders can cancel only their own trip; drivers can
     * cancel only a trip assigned to them; admins can cancel any trip.
     * (C2 fix - previously this only checked trip state, not that the caller
     * actually owned/was assigned to the trip being cancelled.)
     */
    @Transactional
    public TripResponse cancelTrip(Long tripId, Long requesterUserId, String callerRole, CancelTripRequest request) {
        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new ResourceNotFoundException("Trip not found with id: " + tripId));

        assertCallerCanAccessTrip(trip, requesterUserId, callerRole);

        if (trip.getStatus() == TripStatus.COMPLETED || trip.getStatus() == TripStatus.CANCELLED) {
            throw new InvalidTripStateException("Trip is already " + trip.getStatus());
        }

        trip.setStatus(TripStatus.CANCELLED);
        trip.setCancelledAt(Instant.now());
        trip.setCancellationReason(request != null ? request.reason() : null);
        trip.addStatusHistory(TripStatusHistory.builder()
                .status(TripStatus.CANCELLED)
                .changedAt(Instant.now())
                .note(request != null ? request.reason() : null)
                .build());

        if (trip.getDriver() != null && trip.getDriver().getStatus() == DriverStatus.ON_TRIP) {
            DriverProfile driver = trip.getDriver();
            driver.setStatus(DriverStatus.AVAILABLE);
            driverProfileRepository.save(driver);
        }

        return toResponse(tripRepository.save(trip));
    }

    /**
     * Shared ownership check for endpoints reachable by RIDER, DRIVER, or
     * ADMIN (getTripById, cancelTrip). Throws ResourceNotFoundException - not
     * an access-denied error - when the caller doesn't own/isn't assigned to
     * the trip, so a rider/driver probing sequential trip ids can't tell the
     * difference between "doesn't exist" and "exists but isn't yours".
     */
    private void assertCallerCanAccessTrip(Trip trip, Long callerId, String callerRole) {
        boolean authorized = switch (callerRole) {
            case "ADMIN" -> true;
            case "RIDER" -> trip.getRider().getId().equals(callerId);
            case "DRIVER" -> trip.getDriver() != null && trip.getDriver().getUser().getId().equals(callerId);
            default -> false;
        };

        if (!authorized) {
            throw new ResourceNotFoundException("Trip not found with id: " + trip.getId());
        }
    }

    private Trip getOwnedTripForDriver(Long tripId, Long driverUserId) {
        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new ResourceNotFoundException("Trip not found with id: " + tripId));

        if (trip.getDriver() == null || !trip.getDriver().getUser().getId().equals(driverUserId)) {
            throw new InvalidTripStateException("This trip is not assigned to you");
        }
        return trip;
    }

    private TripResponse toResponse(Trip trip) {
        DriverProfile driver = trip.getDriver();

        List<TripStatusHistoryResponse> history = trip.getStatusHistory().stream()
                .map(h -> TripStatusHistoryResponse.builder()
                        .status(h.getStatus())
                        .changedAt(h.getChangedAt())
                        .note(h.getNote())
                        .build())
                .toList();

        return TripResponse.builder()
                .id(trip.getId())
                .riderId(trip.getRider().getId())
                .riderName(trip.getRider().getFullName())
                .driverId(driver != null ? driver.getId() : null)
                .driverName(driver != null ? driver.getUser().getFullName() : null)
                .driverVehicle(driver != null ? (driver.getVehicleMake() + " " + driver.getVehicleModel()) : null)
                .driverLicensePlate(driver != null ? driver.getLicensePlate() : null)
                .pickupLat(trip.getPickupLat())
                .pickupLng(trip.getPickupLng())
                .pickupAddress(trip.getPickupAddress())
                .dropoffLat(trip.getDropoffLat())
                .dropoffLng(trip.getDropoffLng())
                .dropoffAddress(trip.getDropoffAddress())
                .status(trip.getStatus())
                .requestedAt(trip.getRequestedAt())
                .acceptedAt(trip.getAcceptedAt())
                .arrivedAt(trip.getArrivedAt())
                .startedAt(trip.getStartedAt())
                .completedAt(trip.getCompletedAt())
                .cancelledAt(trip.getCancelledAt())
                .cancellationReason(trip.getCancellationReason())
                .fareEstimate(trip.getFareEstimate())
                .finalFare(trip.getFinalFare())
                .distanceKm(trip.getDistanceKm())
                .statusHistory(history)
                .build();
    }
}

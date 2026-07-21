package com.credx.dispatchhub.service;

import com.credx.dispatchhub.dto.request.ReviewRequest;
import com.credx.dispatchhub.dto.response.ReviewResponse;
import com.credx.dispatchhub.entity.DriverProfile;
import com.credx.dispatchhub.entity.Review;
import com.credx.dispatchhub.entity.Trip;
import com.credx.dispatchhub.entity.User;
import com.credx.dispatchhub.enums.DriverStatus;
import com.credx.dispatchhub.enums.TripStatus;
import com.credx.dispatchhub.exception.DuplicateResourceException;
import com.credx.dispatchhub.exception.InvalidTripStateException;
import com.credx.dispatchhub.exception.ResourceNotFoundException;
import com.credx.dispatchhub.repository.DriverProfileRepository;
import com.credx.dispatchhub.repository.ReviewRepository;
import com.credx.dispatchhub.repository.TripRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Regression coverage for the review-submission feature: ownership/status
 * validation, duplicate-review handling, and driver rating recalculation.
 */
@ExtendWith(MockitoExtension.class)
class ReviewServiceTest {

    @Mock
    private ReviewRepository reviewRepository;
    @Mock
    private TripRepository tripRepository;
    @Mock
    private DriverProfileRepository driverProfileRepository;

    private ReviewService reviewService;

    private User rider;
    private DriverProfile driverProfile;
    private Trip completedTrip;

    @BeforeEach
    void setUp() {
        reviewService = new ReviewService(reviewRepository, tripRepository, driverProfileRepository);

        rider = User.builder().id(1L).fullName("Riya Sharma").build();
        User driverUser = User.builder().id(2L).fullName("Devon Carter").build();
        driverProfile = DriverProfile.builder()
                .id(10L).user(driverUser).status(DriverStatus.AVAILABLE)
                .vehicleMake("Toyota").vehicleModel("Camry").licensePlate("ABC123")
                .rating(BigDecimal.valueOf(4.50))
                .build();

        completedTrip = Trip.builder()
                .id(100L)
                .rider(rider)
                .driver(driverProfile)
                .status(TripStatus.COMPLETED)
                .pickupLat(0.0).pickupLng(0.0).pickupAddress("A")
                .dropoffLat(0.0).dropoffLng(0.0).dropoffAddress("B")
                .requestedAt(Instant.now())
                .build();
    }

    @Test
    void submitsReviewAndRecalculatesDriverRating() {
        ReviewRequest request = new ReviewRequest(5, "Great ride!");

        when(tripRepository.findByIdWithRiderAndDriver(100L)).thenReturn(Optional.of(completedTrip));
        when(reviewRepository.findByTripId(100L)).thenReturn(Optional.empty());
        when(reviewRepository.save(any(Review.class))).thenAnswer(inv -> {
            Review r = inv.getArgument(0);
            r.setId(500L);
            return r;
        });
        when(reviewRepository.findAverageRatingByDriverId(10L)).thenReturn(4.75);

        ReviewResponse response = reviewService.submitReview(100L, rider.getId(), request);

        assertThat(response.getId()).isEqualTo(500L);
        assertThat(response.getRating()).isEqualTo(5);
        assertThat(response.getDriverId()).isEqualTo(10L);

        ArgumentCaptor<DriverProfile> savedDriver = ArgumentCaptor.forClass(DriverProfile.class);
        verify(driverProfileRepository).save(savedDriver.capture());
        assertThat(savedDriver.getValue().getRating()).isEqualByComparingTo(BigDecimal.valueOf(4.75).setScale(2));
    }

    @Test
    void rejectsReviewFromSomeoneWhoIsNotTheTripsRider() {
        ReviewRequest request = new ReviewRequest(5, "Not my trip");

        when(tripRepository.findByIdWithRiderAndDriver(100L)).thenReturn(Optional.of(completedTrip));

        assertThatThrownBy(() -> reviewService.submitReview(100L, 999L, request))
                .isInstanceOf(ResourceNotFoundException.class);

        verify(reviewRepository, never()).save(any());
    }

    @Test
    void rejectsReviewForATripThatIsNotCompleted() {
        completedTrip.setStatus(TripStatus.IN_PROGRESS);
        ReviewRequest request = new ReviewRequest(5, "Too early");

        when(tripRepository.findByIdWithRiderAndDriver(100L)).thenReturn(Optional.of(completedTrip));

        assertThatThrownBy(() -> reviewService.submitReview(100L, rider.getId(), request))
                .isInstanceOf(InvalidTripStateException.class);

        verify(reviewRepository, never()).save(any());
    }

    @Test
    void rejectsADuplicateReviewForTheSameTripWithAFriendly409NotARawConstraintError() {
        ReviewRequest request = new ReviewRequest(4, "Second attempt");

        when(tripRepository.findByIdWithRiderAndDriver(100L)).thenReturn(Optional.of(completedTrip));
        when(reviewRepository.findByTripId(100L)).thenReturn(Optional.of(new Review()));

        assertThatThrownBy(() -> reviewService.submitReview(100L, rider.getId(), request))
                .isInstanceOf(DuplicateResourceException.class);

        verify(reviewRepository, never()).save(any());
    }

    @Test
    void rejectsReviewWhenTripHasNoAssignedDriver() {
        completedTrip.setDriver(null);
        ReviewRequest request = new ReviewRequest(5, "No driver?");

        when(tripRepository.findByIdWithRiderAndDriver(100L)).thenReturn(Optional.of(completedTrip));

        assertThatThrownBy(() -> reviewService.submitReview(100L, rider.getId(), request))
                .isInstanceOf(InvalidTripStateException.class);
    }
}

package com.credx.dispatchhub.service;

import com.credx.dispatchhub.dto.request.ReviewRequest;
import com.credx.dispatchhub.dto.response.ReviewResponse;
import com.credx.dispatchhub.entity.DriverProfile;
import com.credx.dispatchhub.entity.Review;
import com.credx.dispatchhub.entity.Trip;
import com.credx.dispatchhub.enums.TripStatus;
import com.credx.dispatchhub.exception.DuplicateResourceException;
import com.credx.dispatchhub.exception.InvalidTripStateException;
import com.credx.dispatchhub.exception.ResourceNotFoundException;
import com.credx.dispatchhub.repository.DriverProfileRepository;
import com.credx.dispatchhub.repository.ReviewRepository;
import com.credx.dispatchhub.repository.TripRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Handles rider -> driver ratings submitted after a trip completes.
 */
@Service
@RequiredArgsConstructor
public class ReviewService {

    private final ReviewRepository reviewRepository;
    private final TripRepository tripRepository;
    private final DriverProfileRepository driverProfileRepository;

    @Transactional
    public ReviewResponse submitReview(Long tripId, Long riderId, ReviewRequest request) {
        Trip trip = tripRepository.findByIdWithRiderAndDriver(tripId)
                .orElseThrow(() -> new ResourceNotFoundException("Trip not found with id: " + tripId));

        // Ownership check: only the rider who took this trip can review it.
        // 404 (not 403) so this can't be used to probe which trip ids exist.
        if (!trip.getRider().getId().equals(riderId)) {
            throw new ResourceNotFoundException("Trip not found with id: " + tripId);
        }

        if (trip.getStatus() != TripStatus.COMPLETED) {
            throw new InvalidTripStateException("Only completed trips can be reviewed");
        }

        if (trip.getDriver() == null) {
            // Shouldn't be reachable in practice (a COMPLETED trip always has a
            // driver assigned), but guard against it explicitly rather than
            // risking a NullPointerException deep in the rating recalculation below.
            throw new InvalidTripStateException("This trip has no assigned driver to review");
        }

        if (reviewRepository.findByTripId(tripId).isPresent()) {
            // Review.trip has a DB-level unique constraint, but we check here
            // first so a duplicate submission gets a clean, friendly 409
            // instead of surfacing a raw constraint-violation error.
            throw new DuplicateResourceException("A review already exists for trip " + tripId);
        }

        DriverProfile driver = trip.getDriver();

        Review review = Review.builder()
                .trip(trip)
                .rider(trip.getRider())
                .driver(driver)
                .rating(request.rating())
                .comment(request.comment())
                .build();
        review = reviewRepository.save(review);

        recalculateDriverRating(driver);

        return toResponse(review);
    }

    /**
     * Recomputes DriverProfile.rating as the exact average of every review
     * for that driver (including the one just submitted). Querying the
     * average directly from the reviews table - rather than maintaining a
     * running average incrementally on DriverProfile - means the stored
     * rating can never drift out of sync with the underlying review data,
     * at the cost of one extra aggregate query per review submission (a
     * cost worth paying: reviews are submitted far less often than, say,
     * trip status changes).
     */
    private void recalculateDriverRating(DriverProfile driver) {
        Double averageRating = reviewRepository.findAverageRatingByDriverId(driver.getId());
        if (averageRating == null) {
            return;
        }
        driver.setRating(BigDecimal.valueOf(averageRating).setScale(2, RoundingMode.HALF_UP));
        driverProfileRepository.save(driver);
    }

    private ReviewResponse toResponse(Review review) {
        return ReviewResponse.builder()
                .id(review.getId())
                .tripId(review.getTrip().getId())
                .driverId(review.getDriver().getId())
                .rating(review.getRating())
                .comment(review.getComment())
                .createdAt(review.getCreatedAt())
                .build();
    }
}


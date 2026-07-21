package com.credx.dispatchhub.repository;

import com.credx.dispatchhub.entity.Review;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ReviewRepository extends JpaRepository<Review, Long> {

    Optional<Review> findByTripId(Long tripId);

    List<Review> findByDriverId(Long driverId);

    // Used to recompute DriverProfile.rating after a new review is submitted.
    // Computing the exact average directly from the reviews table (rather than
    // maintaining a running average on DriverProfile) means the rating can
    // never drift out of sync with the underlying review data.
    @Query("select avg(r.rating) from Review r where r.driver.id = :driverId")
    Double findAverageRatingByDriverId(@Param("driverId") Long driverId);
}

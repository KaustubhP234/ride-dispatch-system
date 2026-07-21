package com.credx.dispatchhub.repository;

import com.credx.dispatchhub.dto.projection.DriverTripAggregate;
import com.credx.dispatchhub.entity.Trip;
import com.credx.dispatchhub.enums.TripStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface TripRepository extends JpaRepository<Trip, Long> {

    // NOTE: this does not eagerly join rider/driver, so anything that iterates
    // the page and touches trip.getRider()/trip.getDriver() will trigger a
    // separate SELECT per row. Kept around since Spring Data derives it
    // automatically and other code may still want the plain version, but
    // TripService's list endpoints use the *WithDriver / *WithRiderAndDriver
    // variants below instead (M1 fix).
    Page<Trip> findAll(Pageable pageable);

    Page<Trip> findByStatus(TripStatus status, Pageable pageable);

    Page<Trip> findByRiderId(Long riderId, Pageable pageable);

    Page<Trip> findByRiderIdAndStatus(Long riderId, TripStatus status, Pageable pageable);

    Page<Trip> findByDriverId(Long driverId, Pageable pageable);

    @Query("select t from Trip t left join fetch t.rider left join fetch t.driver d left join fetch d.user where t.id = :id")
    Optional<Trip> findByIdWithRiderAndDriver(@Param("id") Long id);

    long countByStatusAndRequestedAtBetween(TripStatus status, Instant from, Instant to);

    long countByRequestedAtBetween(Instant from, Instant to);

    List<Trip> findByStatusIn(List<TripStatus> statuses);

    // Used by the admin analytics endpoint. Intentionally simple - pulls every
    // trip row for the period into memory so the service layer can aggregate
    // "trips per driver". Kept for reference/tests, but AnalyticsService now
    // uses aggregateCompletedTripsPerDriver below instead (M2 fix).
    @Query("select t from Trip t where t.requestedAt between :from and :to")
    List<Trip> findAllForAnalytics(@Param("from") Instant from, @Param("to") Instant to);

    // M2 fix: pushes the COUNT/SUM/GROUP BY down to the database instead of
    // loading every trip row for the period into memory and aggregating in a
    // Java HashMap. sum(coalesce(...)) mirrors the original logic of falling
    // back to fareEstimate when finalFare hasn't been set.
    @Query("select new com.credx.dispatchhub.dto.projection.DriverTripAggregate(" +
            "t.driver.id, t.driver.user.fullName, count(t), sum(coalesce(t.finalFare, t.fareEstimate))) " +
            "from Trip t " +
            "where t.status = com.credx.dispatchhub.enums.TripStatus.COMPLETED " +
            "and t.requestedAt between :from and :to " +
            "and t.driver is not null " +
            "group by t.driver.id, t.driver.user.fullName")
    List<DriverTripAggregate> aggregateCompletedTripsPerDriver(@Param("from") Instant from, @Param("to") Instant to);

    // --- M1 fix: fetch-join variants used by TripService's paginated list
    // endpoints, so mapping each row to TripResponse doesn't trigger a
    // separate SELECT per row for rider / driver / driver.user. ---

    @Query(value = "select t from Trip t left join fetch t.rider left join fetch t.driver d left join fetch d.user",
            countQuery = "select count(t) from Trip t")
    Page<Trip> findAllWithRiderAndDriver(Pageable pageable);

    @Query(value = "select t from Trip t left join fetch t.rider left join fetch t.driver d left join fetch d.user where t.status = :status",
            countQuery = "select count(t) from Trip t where t.status = :status")
    Page<Trip> findByStatusWithRiderAndDriver(@Param("status") TripStatus status, Pageable pageable);

    @Query(value = "select t from Trip t left join fetch t.rider left join fetch t.driver d left join fetch d.user where t.rider.id = :riderId",
            countQuery = "select count(t) from Trip t where t.rider.id = :riderId")
    Page<Trip> findByRiderIdWithDriver(@Param("riderId") Long riderId, Pageable pageable);

    @Query(value = "select t from Trip t left join fetch t.rider left join fetch t.driver d left join fetch d.user where t.rider.id = :riderId and t.status = :status",
            countQuery = "select count(t) from Trip t where t.rider.id = :riderId and t.status = :status")
    Page<Trip> findByRiderIdAndStatusWithDriver(@Param("riderId") Long riderId, @Param("status") TripStatus status, Pageable pageable);

    @Query(value = "select t from Trip t left join fetch t.rider left join fetch t.driver d left join fetch d.user where d.id = :driverProfileId",
            countQuery = "select count(t) from Trip t where t.driver.id = :driverProfileId")
    Page<Trip> findByDriverIdWithRider(@Param("driverProfileId") Long driverProfileId, Pageable pageable);
}

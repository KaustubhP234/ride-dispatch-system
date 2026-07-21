package com.credx.dispatchhub.repository;

import com.credx.dispatchhub.entity.DriverProfile;
import com.credx.dispatchhub.enums.DriverStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface DriverProfileRepository extends JpaRepository<DriverProfile, Long> {

    Optional<DriverProfile> findByUserId(Long userId);

    Page<DriverProfile> findByStatus(DriverStatus status, Pageable pageable);

    List<DriverProfile> findByStatus(DriverStatus status);

    @Query("select d from DriverProfile d join fetch d.user where d.id = :id")
    Optional<DriverProfile> findByIdWithUser(@Param("id") Long id);

    // M1 fix (completing the fix already applied to TripRepository): fetch-join
    // variants for the paginated driver-listing endpoint, so mapping each row
    // to DriverProfileResponse doesn't trigger a separate SELECT per row for
    // driver.user (DriverProfile.user is FetchType.LAZY).
    @Query(value = "select d from DriverProfile d join fetch d.user",
            countQuery = "select count(d) from DriverProfile d")
    Page<DriverProfile> findAllWithUser(Pageable pageable);

    @Query(value = "select d from DriverProfile d join fetch d.user where d.status = :status",
            countQuery = "select count(d) from DriverProfile d where d.status = :status")
    Page<DriverProfile> findByStatusWithUser(@Param("status") DriverStatus status, Pageable pageable);

    // Bounding-box pre-filter for "nearby available drivers": narrows the
    // candidate set with a cheap indexed range scan on lat/lng before the
    // service layer applies the precise (and more expensive) haversine
    // distance check + sorts + limits to the final result count. This avoids
    // pulling every AVAILABLE driver in the whole system into memory just to
    // discard most of them - the previous version of this query
    // (findAllAvailableForNearbySearch) did exactly that.
    @Query("select d from DriverProfile d join fetch d.user where d.status = com.credx.dispatchhub.enums.DriverStatus.AVAILABLE "
            + "and d.currentLat between :minLat and :maxLat and d.currentLng between :minLng and :maxLng")
    List<DriverProfile> findAvailableWithinBoundingBox(
            @Param("minLat") double minLat,
            @Param("maxLat") double maxLat,
            @Param("minLng") double minLng,
            @Param("maxLng") double maxLng);
}

package com.tomato.rider;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RiderRepository extends JpaRepository<Rider, UUID> {

    Optional<Rider> findByUserId(UUID userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM Rider r WHERE r.id = :id")
    Optional<Rider> findByIdForUpdate(@Param("id") UUID id);

    @Query("SELECT r FROM Rider r WHERE r.id IN :ids AND r.availabilityStatus = 'ONLINE' AND r.currentLoad < r.capacity")
    List<Rider> findEligibleByIds(@Param("ids") Collection<UUID> ids);

    @Modifying(flushAutomatically = true, clearAutomatically = false)
    @Query(value = """
            UPDATE riders
            SET current_load = current_load + 1
            WHERE id = :riderId
              AND current_load < capacity
              AND availability_status = 'ONLINE'
            """, nativeQuery = true)
    int reserveCapacityAtomic(@Param("riderId") UUID riderId);

    @Modifying(flushAutomatically = true, clearAutomatically = false)
    @Query(value = """
            UPDATE riders
            SET current_load = GREATEST(current_load - 1, 0)
            WHERE id = :riderId
            """, nativeQuery = true)
    int releaseCapacityAtomic(@Param("riderId") UUID riderId);

    @Modifying(flushAutomatically = true, clearAutomatically = false)
    @Query(value = """
            UPDATE riders
            SET availability_status = 'ONLINE',
                last_location_at = :seenAt
            WHERE id = :riderId
            """, nativeQuery = true)
    int markOnline(@Param("riderId") UUID riderId, @Param("seenAt") Instant seenAt);

    @Modifying(flushAutomatically = true, clearAutomatically = false)
    @Query(value = """
            UPDATE riders
            SET availability_status = 'OFFLINE'
            WHERE id IN :riderIds
              AND availability_status = 'ONLINE'
            """, nativeQuery = true)
    int markOfflineByIds(@Param("riderIds") Collection<UUID> riderIds);

    @Query(value = """
            SELECT r.id FROM riders r
            WHERE r.availability_status = 'ONLINE'
              AND (r.last_location_at IS NULL OR r.last_location_at < :cutoff)
            """, nativeQuery = true)
    List<UUID> findStaleOnlineRiderIds(@Param("cutoff") Instant cutoff);

    long countByAvailabilityStatus(AvailabilityStatus status);

    @Query("SELECT COUNT(r) FROM Rider r WHERE r.currentLoad >= 2")
    long countBatchedRiders();
}


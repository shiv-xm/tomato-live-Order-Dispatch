package com.tomato.dispatch;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DispatchOfferRepository extends JpaRepository<DispatchOffer, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM DispatchOffer o WHERE o.id = :id")
    Optional<DispatchOffer> findByIdForUpdate(@Param("id") UUID id);

    @Query(value = """
            SELECT * FROM dispatch_offers
            WHERE rider_id = :riderId
              AND status = 'PENDING'
              AND expires_at > clock_timestamp()
            ORDER BY offered_at ASC
            """, nativeQuery = true)
    List<DispatchOffer> findActivePendingForRider(@Param("riderId") UUID riderId);

    @Query(value = """
            SELECT * FROM dispatch_offers
            WHERE status = 'PENDING'
              AND expires_at <= clock_timestamp()
            ORDER BY expires_at ASC
            LIMIT :limit
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<DispatchOffer> findExpiredPendingForUpdateSkipLocked(@Param("limit") int limit);

    @Query(value = """
            SELECT DISTINCT rider_id FROM dispatch_offers
            WHERE order_id = :orderId
            """, nativeQuery = true)
    List<UUID> findPreviouslyOfferedRiderIds(@Param("orderId") UUID orderId);

    @Query(value = """
            SELECT COUNT(*) FROM dispatch_offers
            WHERE order_id = :orderId
            """, nativeQuery = true)
    long countByOrderId(@Param("orderId") UUID orderId);

    @Query(value = """
            SELECT COUNT(*) > 0 FROM dispatch_offers
            WHERE order_id = :orderId
              AND status = 'PENDING'
              AND expires_at > clock_timestamp()
            """, nativeQuery = true)
    boolean hasActivePendingOffer(@Param("orderId") UUID orderId);

    @Query(value = """
            SELECT COUNT(*) > 0 FROM dispatch_offers
            WHERE order_id = :orderId
              AND status = 'PENDING'
            """, nativeQuery = true)
    boolean hasAnyPendingOffer(@Param("orderId") UUID orderId);

    @Modifying(flushAutomatically = true, clearAutomatically = false)
    @Query(value = """
            INSERT INTO dispatch_offers (id, order_id, rider_id, status, offered_at, expires_at)
            VALUES (:id, :orderId, :riderId, 'PENDING', :offeredAt, :expiresAt)
            ON CONFLICT DO NOTHING
            """, nativeQuery = true)
    int tryInsertPendingOffer(
            @Param("id") UUID id,
            @Param("orderId") UUID orderId,
            @Param("riderId") UUID riderId,
            @Param("offeredAt") java.time.Instant offeredAt,
            @Param("expiresAt") java.time.Instant expiresAt
    );

    @Query(value = """
            SELECT clock_timestamp() < :expiresAt
            """, nativeQuery = true)
    boolean isBeforeDatabaseNow(@Param("expiresAt") java.time.Instant expiresAt);

    @Modifying(flushAutomatically = true, clearAutomatically = false)
    @Query(value = """
            UPDATE dispatch_offers
            SET status = 'CANCELLED',
                responded_at = clock_timestamp()
            WHERE order_id = :orderId
              AND status = 'PENDING'
              AND id <> :acceptedOfferId
            """, nativeQuery = true)
    int cancelCompetingOffers(@Param("orderId") UUID orderId, @Param("acceptedOfferId") UUID acceptedOfferId);

    @Modifying(flushAutomatically = true, clearAutomatically = false)
    @Query(value = """
            UPDATE dispatch_offers
            SET status = 'CANCELLED',
                responded_at = clock_timestamp()
            WHERE order_id = :orderId
              AND status = 'PENDING'
            """, nativeQuery = true)
    int cancelAllPendingOffersForOrder(@Param("orderId") UUID orderId);

    List<DispatchOffer> findByOrderIdOrderByOfferedAtAsc(UUID orderId);

    long countByStatus(OfferStatus status);
}


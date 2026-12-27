package com.tomato.order;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OrderRepository extends JpaRepository<Order, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM Order o WHERE o.id = :id")
    Optional<Order> findByIdForUpdate(@Param("id") UUID id);

    List<Order> findByCustomerIdOrderByCreatedAtDesc(UUID customerId);

    List<Order> findByRestaurantIdOrderByCreatedAtDesc(UUID restaurantId);

    List<Order> findByRiderIdOrderByCreatedAtDesc(UUID riderId);

    List<Order> findByRiderIdAndStatusIn(UUID riderId, List<OrderStatus> statuses);

    @Query("SELECT o FROM Order o WHERE o.status = 'READY' AND o.riderId IS NULL")
    List<Order> findUnassignedReadyOrders();

    @Query("SELECT o FROM Order o WHERE o.status IN ('PLACED', 'ACCEPTED', 'READY', 'PICKED_UP') ORDER BY o.updatedAt ASC")
    List<Order> findActiveOrders();

    @Modifying(flushAutomatically = true, clearAutomatically = false)
    @Query(value = """
            UPDATE orders
            SET rider_id = :riderId,
                updated_at = clock_timestamp()
            WHERE id = :orderId
              AND status = 'READY'
              AND rider_id IS NULL
            """, nativeQuery = true)
    int assignRiderAtomic(@Param("orderId") UUID orderId, @Param("riderId") UUID riderId);

    long countByStatus(OrderStatus status);

    @Query("SELECT COUNT(o) FROM Order o WHERE o.status = 'READY' AND o.riderId IS NULL")
    long countUnassignedReady();
}


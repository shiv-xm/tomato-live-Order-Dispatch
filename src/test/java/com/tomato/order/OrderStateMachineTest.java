package com.tomato.order;

import com.tomato.common.exception.ConflictException;
import com.tomato.common.exception.ForbiddenException;
import com.tomato.common.security.AuthenticatedUser;
import com.tomato.common.security.UserRole;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class OrderStateMachineTest {

    private final OrderStateMachine stateMachine = new OrderStateMachine();

    private Order sampleOrder(UUID customerId, UUID restaurantId) {
        return new Order(customerId, restaurantId, new BigDecimal("250.00"), 19.0760, 72.8777, "Mumbai");
    }

    @Test
    void restaurantOwnerCanAcceptPaidOrderAndMarkReady() {
        UUID custId = UUID.randomUUID();
        UUID restId = UUID.randomUUID();
        Order order = sampleOrder(custId, restId);
        order.setPaymentCompletedAt(Instant.now());
        AuthenticatedUser restActor = new AuthenticatedUser(UUID.randomUUID(), "r@t.com", UserRole.RESTAURANT, restId);

        assertDoesNotThrow(() -> stateMachine.validateTransition(order, OrderStatus.ACCEPTED, restActor));
        order.setStatus(OrderStatus.ACCEPTED);
        assertDoesNotThrow(() -> stateMachine.validateTransition(order, OrderStatus.READY, restActor));
    }

    @Test
    void cannotAcceptUnpaidOrder() {
        UUID restId = UUID.randomUUID();
        Order order = sampleOrder(UUID.randomUUID(), restId);
        AuthenticatedUser restActor = new AuthenticatedUser(UUID.randomUUID(), "r@t.com", UserRole.RESTAURANT, restId);

        assertThrows(ConflictException.class,
                () -> stateMachine.validateTransition(order, OrderStatus.ACCEPTED, restActor));
    }

    @Test
    void cannotJumpDirectlyFromPlacedToReady() {
        UUID restId = UUID.randomUUID();
        Order order = sampleOrder(UUID.randomUUID(), restId);
        order.setPaymentCompletedAt(Instant.now());
        AuthenticatedUser restActor = new AuthenticatedUser(UUID.randomUUID(), "r@t.com", UserRole.RESTAURANT, restId);

        assertThrows(ConflictException.class,
                () -> stateMachine.validateTransition(order, OrderStatus.READY, restActor));
    }

    @Test
    void otherRestaurantCannotAcceptOrder() {
        Order order = sampleOrder(UUID.randomUUID(), UUID.randomUUID());
        order.setPaymentCompletedAt(Instant.now());
        AuthenticatedUser otherRest = new AuthenticatedUser(UUID.randomUUID(), "o@t.com", UserRole.RESTAURANT, UUID.randomUUID());

        assertThrows(ForbiddenException.class,
                () -> stateMachine.validateTransition(order, OrderStatus.ACCEPTED, otherRest));
    }

    @Test
    void onlyAssignedRiderCanPickupAndDeliver() {
        UUID riderId = UUID.randomUUID();
        Order order = sampleOrder(UUID.randomUUID(), UUID.randomUUID());
        order.setStatus(OrderStatus.READY);
        order.setRiderId(riderId);

        AuthenticatedUser assignedRider = new AuthenticatedUser(UUID.randomUUID(), "ri@t.com", UserRole.RIDER, riderId);
        AuthenticatedUser otherRider = new AuthenticatedUser(UUID.randomUUID(), "o@t.com", UserRole.RIDER, UUID.randomUUID());

        assertThrows(ForbiddenException.class,
                () -> stateMachine.validateTransition(order, OrderStatus.PICKED_UP, otherRider));
        assertDoesNotThrow(() -> stateMachine.validateTransition(order, OrderStatus.PICKED_UP, assignedRider));

        order.setStatus(OrderStatus.PICKED_UP);
        assertDoesNotThrow(() -> stateMachine.validateTransition(order, OrderStatus.DELIVERED, assignedRider));
    }

    @Test
    void cannotCancelAfterPickup() {
        UUID custId = UUID.randomUUID();
        Order order = sampleOrder(custId, UUID.randomUUID());
        order.setStatus(OrderStatus.PICKED_UP);
        AuthenticatedUser cust = new AuthenticatedUser(UUID.randomUUID(), "c@t.com", UserRole.CUSTOMER, custId);
        AuthenticatedUser admin = new AuthenticatedUser(UUID.randomUUID(), "a@t.com", UserRole.ADMIN, UUID.randomUUID());

        assertThrows(ConflictException.class,
                () -> stateMachine.validateTransition(order, OrderStatus.CANCELLED, cust));
        assertThrows(ConflictException.class,
                () -> stateMachine.validateTransition(order, OrderStatus.CANCELLED, admin));
    }

    @Test
    void customerOwnerAndAdminCanCancelBeforePickup() {
        UUID custId = UUID.randomUUID();
        Order order = sampleOrder(custId, UUID.randomUUID());
        AuthenticatedUser cust = new AuthenticatedUser(UUID.randomUUID(), "c@t.com", UserRole.CUSTOMER, custId);
        AuthenticatedUser otherCust = new AuthenticatedUser(UUID.randomUUID(), "o@t.com", UserRole.CUSTOMER, UUID.randomUUID());
        AuthenticatedUser admin = new AuthenticatedUser(UUID.randomUUID(), "a@t.com", UserRole.ADMIN, UUID.randomUUID());

        assertDoesNotThrow(() -> stateMachine.validateTransition(order, OrderStatus.CANCELLED, cust));
        assertDoesNotThrow(() -> stateMachine.validateTransition(order, OrderStatus.CANCELLED, admin));
        assertThrows(ForbiddenException.class,
                () -> stateMachine.validateTransition(order, OrderStatus.CANCELLED, otherCust));
    }
}


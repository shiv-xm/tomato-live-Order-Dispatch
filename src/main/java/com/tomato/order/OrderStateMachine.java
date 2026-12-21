package com.tomato.order;

import com.tomato.common.exception.ConflictException;
import com.tomato.common.exception.ForbiddenException;
import com.tomato.common.security.AuthenticatedUser;
import com.tomato.common.security.UserRole;
import org.springframework.stereotype.Service;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

@Service
public class OrderStateMachine {

    private static final Map<OrderStatus, Set<OrderStatus>> ALLOWED_TRANSITIONS = new EnumMap<>(OrderStatus.class);

    static {
        ALLOWED_TRANSITIONS.put(OrderStatus.PLACED, EnumSet.of(OrderStatus.ACCEPTED, OrderStatus.CANCELLED));
        ALLOWED_TRANSITIONS.put(OrderStatus.ACCEPTED, EnumSet.of(OrderStatus.READY, OrderStatus.CANCELLED));
        ALLOWED_TRANSITIONS.put(OrderStatus.READY, EnumSet.of(OrderStatus.PICKED_UP, OrderStatus.CANCELLED));
        ALLOWED_TRANSITIONS.put(OrderStatus.PICKED_UP, EnumSet.of(OrderStatus.DELIVERED));
        ALLOWED_TRANSITIONS.put(OrderStatus.DELIVERED, EnumSet.noneOf(OrderStatus.class));
        ALLOWED_TRANSITIONS.put(OrderStatus.CANCELLED, EnumSet.noneOf(OrderStatus.class));
    }

    public boolean isTransitionAllowed(OrderStatus from, OrderStatus to) {
        return ALLOWED_TRANSITIONS.getOrDefault(from, Set.of()).contains(to);
    }

    public void validateTransition(Order order, OrderStatus target, AuthenticatedUser actor) {
        OrderStatus current = order.getStatus();

        if (!isTransitionAllowed(current, target)) {
            throw new ConflictException(
                    "INVALID_ORDER_TRANSITION",
                    "Cannot transition order from " + current + " to " + target
            );
        }

        if (target == OrderStatus.ACCEPTED && !order.isPaid()) {
            throw new ConflictException(
                    "PAYMENT_REQUIRED",
                    "Order cannot be accepted before payment succeeds"
            );
        }

        if (target == OrderStatus.CANCELLED && current == OrderStatus.PICKED_UP) {
            throw new ConflictException(
                    "CANCELLATION_NOT_ALLOWED",
                    "Order cannot be cancelled after pickup"
            );
        }

        if (actor.isAdmin()) {
            if (target == OrderStatus.CANCELLED) {
                return;
            }
            throw new ForbiddenException("ADMIN may only perform operational cancellation");
        }

        switch (target) {
            case ACCEPTED, READY -> requireRestaurantOwner(order, actor);
            case PICKED_UP -> {
                requireAssignedRider(order, actor);
                if (order.getRiderId() == null) {
                    throw new ConflictException("RIDER_NOT_ASSIGNED", "No rider is assigned to this order");
                }
            }
            case DELIVERED -> requireAssignedRider(order, actor);
            case CANCELLED -> requireCustomerOwner(order, actor);
            case PLACED -> throw new ConflictException("INVALID_ORDER_TRANSITION", "Cannot transition back to PLACED");
        }
    }

    private void requireRestaurantOwner(Order order, AuthenticatedUser actor) {
        if (actor.role() != UserRole.RESTAURANT || !order.getRestaurantId().equals(actor.actorId())) {
            throw new ForbiddenException("Only the owning restaurant can perform this transition");
        }
    }

    private void requireAssignedRider(Order order, AuthenticatedUser actor) {
        if (actor.role() != UserRole.RIDER || order.getRiderId() == null || !order.getRiderId().equals(actor.actorId())) {
            throw new ForbiddenException("Only the assigned rider can perform this transition");
        }
    }

    private void requireCustomerOwner(Order order, AuthenticatedUser actor) {
        if (actor.role() != UserRole.CUSTOMER || !order.getCustomerId().equals(actor.actorId())) {
            throw new ForbiddenException("Only the ordering customer or an admin can cancel this order");
        }
    }
}


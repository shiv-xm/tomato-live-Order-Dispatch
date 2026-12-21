package com.tomato.tracking;

import com.tomato.config.TomatoProperties;
import com.tomato.order.Order;
import com.tomato.order.OrderStatus;
import com.tomato.restaurant.Restaurant;
import com.tomato.user.User;
import com.tomato.common.security.UserRole;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EtaServiceTest {

    private final EtaService etaService = new EtaService(new TomatoProperties(
            null,
            null,
            null,
            new TomatoProperties.Eta(22.0, 3, 2, 15),
            null,
            null,
            null
    ));

    @Test
    void etaDecreasesAsRiderMovesCloserAfterPickup() {
        Restaurant rest = new Restaurant(
                new User("R", "r@t.com", "hash", UserRole.RESTAURANT),
                "Cafe", "Addr", 19.0760, 72.8777
        );
        Order order = new Order(UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("100.00"), 19.1200, 72.8777, "Dest");
        order.setStatus(OrderStatus.PICKED_UP);

        int farEta = etaService.estimateMinutes(order, rest, 19.0760, 72.8777);
        int nearEta = etaService.estimateMinutes(order, rest, 19.1150, 72.8777);

        assertTrue(farEta > nearEta, "Expected far ETA (" + farEta + ") > near ETA (" + nearEta + ")");
        assertTrue(nearEta >= 1);
    }

    @Test
    void deliveredOrderEtaIsZero() {
        Restaurant rest = new Restaurant(
                new User("R", "r@t.com", "hash", UserRole.RESTAURANT),
                "Cafe", "Addr", 19.0760, 72.8777
        );
        Order order = new Order(UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("100.00"), 19.1200, 72.8777, "Dest");
        order.setStatus(OrderStatus.DELIVERED);

        assertEquals(0, etaService.estimateMinutes(order, rest, 19.1200, 72.8777));
    }
}


package com.tomato.support;

import com.tomato.common.exception.ForbiddenException;
import com.tomato.common.exception.ResourceNotFoundException;
import com.tomato.common.security.AuthenticatedUser;
import com.tomato.common.security.UserRole;
import com.tomato.config.TomatoProperties;
import com.tomato.dispatch.DispatchOffer;
import com.tomato.dispatch.DispatchOfferRepository;
import com.tomato.dispatch.OfferStatus;
import com.tomato.location.RiderLocation;
import com.tomato.location.RiderLocationService;
import com.tomato.order.Order;
import com.tomato.order.OrderEventRepository;
import com.tomato.order.OrderRepository;
import com.tomato.order.OrderService;
import com.tomato.order.OrderStatus;
import com.tomato.restaurant.Restaurant;
import com.tomato.restaurant.RestaurantRepository;
import com.tomato.tracking.EtaService;
import com.tomato.user.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pure JUnit 5 tests for SupportTools and DeterministicSupportResponder
 * (uses JDK dynamic proxies + lightweight stubs to avoid ByteBuddy/Mockito attach issues on JDK 25).
 */
class SupportToolsAndFallbackTest {

    private AtomicReference<Order> orderHolder;
    private AtomicReference<Restaurant> restaurantHolder;
    private AtomicReference<List<DispatchOffer>> offersHolder;
    private AtomicReference<Optional<RiderLocation>> locationHolder;
    private AtomicReference<RuntimeException> accessErrorHolder;

    private SupportTools tools;
    private DeterministicSupportResponder responder;

    @BeforeEach
    void setUp() {
        orderHolder = new AtomicReference<>();
        restaurantHolder = new AtomicReference<>();
        offersHolder = new AtomicReference<>(List.of());
        locationHolder = new AtomicReference<>(Optional.empty());
        accessErrorHolder = new AtomicReference<>();

        OrderRepository orderRepo = proxyRepo(OrderRepository.class, (method, args) ->
                "findById".equals(method) ? Optional.ofNullable(orderHolder.get()) : null);
        OrderEventRepository eventRepo = proxyRepo(OrderEventRepository.class, (method, args) -> List.of());
        RestaurantRepository restRepo = proxyRepo(RestaurantRepository.class, (method, args) ->
                "findById".equals(method) ? Optional.ofNullable(restaurantHolder.get()) : null);
        DispatchOfferRepository offerRepo = proxyRepo(DispatchOfferRepository.class, (method, args) ->
                "findByOrderIdOrderByOfferedAtAsc".equals(method) ? offersHolder.get() : List.of());

        OrderService orderService = new OrderService(
                orderRepo, restRepo, null, offerRepo, null, null, null, null, null, null, null,
                new NoOpTxManager(),
                defaultProps()
        ) {
            @Override
            public void verifyReadAccess(Order order, AuthenticatedUser actor) {
                RuntimeException err = accessErrorHolder.get();
                if (err != null) {
                    throw err;
                }
            }
        };

        RiderLocationService locationService = new RiderLocationService(
                null, null, orderRepo, restRepo, new EtaService(defaultProps()), null, defaultProps()
        ) {
            @Override
            public Optional<RiderLocation> getLatestLocation(UUID riderId) {
                return locationHolder.get();
            }
        };

        tools = new SupportTools(
                orderRepo, eventRepo, orderService, restRepo, offerRepo,
                locationService, new EtaService(defaultProps()), defaultProps()
        );
        responder = new DeterministicSupportResponder(tools);
    }

    private TomatoProperties defaultProps() {
        return new TomatoProperties(
                null,
                null,
                new TomatoProperties.Dispatch(30, 8.0, 50, 60, 500, 50, 1000, 5000,
                        "riders:geo", "riders:seen", "riders:loc:", "riders:orders:", "tomato:order:events", 20, 5),
                new TomatoProperties.Eta(22.0, 3, 2, 15),
                new TomatoProperties.Eval(false),
                new TomatoProperties.Ai("", "gemini-2.0-flash", "", 5000),
                null
        );
    }

    @FunctionalInterface
    interface Handler {
        Object handle(String method, Object[] args);
    }

    @SuppressWarnings("unchecked")
    private <T> T proxyRepo(Class<T> iface, Handler handler) {
        return (T) Proxy.newProxyInstance(
                iface.getClassLoader(),
                new Class<?>[]{iface},
                (proxy, method, args) -> handler.handle(method.getName(), args)
        );
    }

    private static class NoOpTxManager implements org.springframework.transaction.PlatformTransactionManager {
        @Override
        public org.springframework.transaction.TransactionStatus getTransaction(org.springframework.transaction.TransactionDefinition def) {
            return null;
        }
        @Override
        public void commit(org.springframework.transaction.TransactionStatus status) {}
        @Override
        public void rollback(org.springframework.transaction.TransactionStatus status) {}
    }

    private Order makeOrder(UUID id, UUID custId, UUID restId) throws Exception {
        Order o = new Order(custId, restId, new BigDecimal("250.00"), 19.09, 72.88, "Test Addr");
        Field f = Order.class.getDeclaredField("id");
        f.setAccessible(true);
        f.set(o, id);
        return o;
    }

    @Test
    void deterministicResponderGroundsAnswerInActualDataWithoutHallucinating() throws Exception {
        UUID orderId = UUID.randomUUID();
        UUID custId = UUID.randomUUID();
        UUID restId = UUID.randomUUID();
        UUID riderId = UUID.randomUUID();

        Order order = makeOrder(orderId, custId, restId);
        order.setPaymentCompletedAt(Instant.now().minusSeconds(600));
        order.setStatus(OrderStatus.READY);
        order.setRiderId(riderId);

        Restaurant rest = new Restaurant(new User("R", "r@t.com", "h", UserRole.RESTAURANT), "Spice", "Addr", 19.076, 72.877);
        AuthenticatedUser actor = new AuthenticatedUser(UUID.randomUUID(), "c@t.com", UserRole.CUSTOMER, custId);

        orderHolder.set(order);
        restaurantHolder.set(rest);
        locationHolder.set(Optional.of(new RiderLocation(19.080, 72.879, 90.0, 20.0, Instant.now().minusSeconds(5))));

        SupportService.SupportResponse resp = responder.answer("Where is my order?", orderId, actor);

        assertEquals("READY", resp.order_status());
        assertEquals("deterministic", resp.source());
        assertTrue(resp.answer().contains("READY"));
        assertTrue(resp.answer().contains("19.08"));
        assertFalse(resp.answer().toLowerCase().contains("delivered"));
    }

    @Test
    void delayAnalysisDetectsPaymentDelayAndHighDemandAndStaleLocation() throws Exception {
        UUID orderId = UUID.randomUUID();
        UUID custId = UUID.randomUUID();
        UUID restId = UUID.randomUUID();
        AuthenticatedUser actor = new AuthenticatedUser(UUID.randomUUID(), "c@t.com", UserRole.CUSTOMER, custId);

        Order unpaid = makeOrder(orderId, custId, restId);
        orderHolder.set(unpaid);
        assertEquals("PAYMENT_DELAY", tools.analyzeDelay(orderId, actor).get("delay_category"));

        Order ready = makeOrder(orderId, custId, restId);
        ready.setPaymentCompletedAt(Instant.now().minusSeconds(900));
        ready.setStatus(OrderStatus.READY);
        DispatchOffer o1 = new DispatchOffer(orderId, UUID.randomUUID(), Instant.now().minusSeconds(90), Instant.now().minusSeconds(60));
        o1.setStatus(OfferStatus.EXPIRED);
        DispatchOffer o2 = new DispatchOffer(orderId, UUID.randomUUID(), Instant.now().minusSeconds(60), Instant.now().minusSeconds(30));
        o2.setStatus(OfferStatus.EXPIRED);
        orderHolder.set(ready);
        offersHolder.set(List.of(o1, o2));
        assertEquals("HIGH_DEMAND", tools.analyzeDelay(orderId, actor).get("delay_category"));

        UUID riderId = UUID.randomUUID();
        ready.setRiderId(riderId);
        locationHolder.set(Optional.of(new RiderLocation(19.08, 72.87, 0.0, 0.0, Instant.now().minusSeconds(120))));
        assertEquals("RIDER_LOCATION_STALE", tools.analyzeDelay(orderId, actor).get("delay_category"));
    }

    @Test
    void enforcesOwnershipAndHandlesMissingOrder() throws Exception {
        UUID orderId = UUID.randomUUID();
        AuthenticatedUser other = new AuthenticatedUser(UUID.randomUUID(), "x@t.com", UserRole.CUSTOMER, UUID.randomUUID());

        orderHolder.set(null);
        assertThrows(ResourceNotFoundException.class, () -> tools.getOrderStatus(orderId, other));

        Order order = makeOrder(orderId, UUID.randomUUID(), UUID.randomUUID());
        orderHolder.set(order);
        accessErrorHolder.set(new ForbiddenException("denied"));
        assertThrows(ForbiddenException.class, () -> tools.getOrderStatus(orderId, other));
    }
}

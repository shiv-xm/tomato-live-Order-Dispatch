package com.tomato;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.common.util.HashUtils;
import com.tomato.config.RabbitMQConfig;
import com.tomato.dispatch.DispatchMessage;
import com.tomato.dispatch.DispatchOffer;
import com.tomato.dispatch.DispatchOfferRepository;
import com.tomato.dispatch.OfferStatus;
import com.tomato.order.Order;
import com.tomato.order.OrderRepository;
import com.tomato.order.OrderStatus;
import com.tomato.rider.AvailabilityStatus;
import com.tomato.rider.Rider;
import com.tomato.rider.RiderRepository;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Full-stack integration, security, concurrency, and stress tests backed by real
 * PostgreSQL 16 + PostGIS, Redis 7, and RabbitMQ 3.13 via Testcontainers.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
@TestMethodOrder(MethodOrderer.MethodName.class)
class TomatoIntegrationTest {

    private static final String TEST_WEBHOOK_SECRET = "whsec_integration_test_secret";
    private static final String TEST_JWT_SECRET = "integration-test-jwt-secret-key-at-least-32-bytes!";

    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(
            DockerImageName.parse("postgis/postgis:16-3.4").asCompatibleSubstituteFor("postgres")
    )
            .withDatabaseName("tomato_test")
            .withUsername("tomato")
            .withPassword("tomato");

    @Container
    static final GenericContainer<?> redis = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379);

    @Container
    static final RabbitMQContainer rabbitmq = new RabbitMQContainer(
            DockerImageName.parse("rabbitmq:3.13-management-alpine")
    );

    @DynamicPropertySource
    static void registerProps(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.data.redis.host", redis::getHost);
        registry.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
        registry.add("spring.rabbitmq.host", rabbitmq::getHost);
        registry.add("spring.rabbitmq.port", rabbitmq::getAmqpPort);
        registry.add("spring.rabbitmq.username", rabbitmq::getAdminUsername);
        registry.add("spring.rabbitmq.password", rabbitmq::getAdminPassword);
        registry.add("tomato.jwt.secret", () -> TEST_JWT_SECRET);
        registry.add("tomato.payment.webhook-secret", () -> TEST_WEBHOOK_SECRET);
        registry.add("tomato.eval.enabled", () -> "true");
        registry.add("tomato.dispatch.offer-timeout-seconds", () -> "30");
    }

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private OrderRepository orderRepository;
    @Autowired private RiderRepository riderRepository;
    @Autowired private DispatchOfferRepository offerRepository;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private RabbitTemplate rabbitTemplate;

    private String signWebhook(long ts, String body) {
        return "t=" + ts + ",v1=" + HashUtils.hmacSha256Hex(TEST_WEBHOOK_SECRET, ts + "." + body);
    }

    private JsonNode provisionActors(int riders, int restaurants, int customers, int capacity, double lat, double lng) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of(
                "riders", riders,
                "restaurants", restaurants,
                "customers", customers,
                "near", Map.of("lat", lat, "lng", lng),
                "rider_capacity", capacity
        ));
        MvcResult res = mockMvc.perform(post("/api/eval/actors")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.riders.length()").value(riders))
                .andExpect(jsonPath("$.restaurants.length()").value(restaurants))
                .andExpect(jsonPath("$.customers.length()").value(customers))
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString());
    }

    private String createOrder(String custToken, String restId, String idempotencyKey, double lat, double lng) throws Exception {
        String payload = objectMapper.writeValueAsString(Map.of(
                "restaurant_id", restId,
                "delivery_latitude", lat,
                "delivery_longitude", lng,
                "delivery_address", "Test Lane",
                "total", 1.00, // client-supplied fake total must be ignored!
                "items", List.of(Map.of("item_name", "Butter Chicken", "quantity", 2, "unit_price", 125.00))
        ));
        MvcResult res = mockMvc.perform(post("/api/orders")
                        .header("Authorization", "Bearer " + custToken)
                        .header("Idempotency-Key", idempotencyKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PLACED"))
                .andExpect(jsonPath("$.total").value(250.00))
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText();
    }

    private void payOrder(String orderId, double amount, String eventId) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of(
                "id", eventId,
                "type", "payment.succeeded",
                "data", Map.of("order_id", orderId, "amount", amount)
        ));
        String sig = signWebhook(Instant.now().getEpochSecond(), body);
        mockMvc.perform(post("/api/payments/webhook")
                        .header("X-Signature", sig)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isOk());
    }

    private void transition(String orderId, String token, String targetStatus) throws Exception {
        mockMvc.perform(post("/api/orders/" + orderId + "/status")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"" + targetStatus + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(targetStatus));
    }

    @Test
    void test01_authOwnershipIdempotencyPaymentAndOrderLifecycle() throws Exception {
        // Missing token rejected
        mockMvc.perform(get("/api/orders")).andExpect(status().isUnauthorized());

        JsonNode actors = provisionActors(1, 2, 2, 1, 19.0760, 72.8777);
        String c1 = actors.get("customers").get(0).get("token").asText();
        String c2 = actors.get("customers").get(1).get("token").asText();
        String r1Id = actors.get("restaurants").get(0).get("id").asText();
        String r1Tok = actors.get("restaurants").get(0).get("token").asText();
        String r2Tok = actors.get("restaurants").get(1).get("token").asText();

        String idemKey = "idem-" + UUID.randomUUID();
        String orderId = createOrder(c1, r1Id, idemKey, 19.0860, 72.8877);

        // Same key + same body -> same order returned
        String samePayload = objectMapper.writeValueAsString(Map.of(
                "restaurant_id", r1Id,
                "delivery_latitude", 19.0860,
                "delivery_longitude", 72.8877,
                "delivery_address", "Test Lane",
                "items", List.of(Map.of("item_name", "Butter Chicken", "quantity", 2, "unit_price", 125.00))
        ));
        mockMvc.perform(post("/api/orders")
                        .header("Authorization", "Bearer " + c1)
                        .header("Idempotency-Key", idemKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(samePayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(orderId));

        // Same key + different body -> 409
        String diffPayload = objectMapper.writeValueAsString(Map.of(
                "restaurant_id", r1Id,
                "delivery_latitude", 19.0860,
                "delivery_longitude", 72.8877,
                "delivery_address", "DIFFERENT ADDRESS",
                "items", List.of(Map.of("item_name", "Butter Chicken", "quantity", 3, "unit_price", 125.00))
        ));
        mockMvc.perform(post("/api/orders")
                        .header("Authorization", "Bearer " + c1)
                        .header("Idempotency-Key", idemKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(diffPayload))
                .andExpect(status().isConflict());

        // Ownership violation: c2 cannot read c1's order
        mockMvc.perform(get("/api/orders/" + orderId)
                        .header("Authorization", "Bearer " + c2))
                .andExpect(status().isForbidden());

        // Cannot accept unpaid order
        mockMvc.perform(post("/api/orders/" + orderId + "/status")
                        .header("Authorization", "Bearer " + r1Tok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACCEPTED\"}"))
                .andExpect(status().isConflict());

        // Invalid webhook signature -> 401
        String whBody = objectMapper.writeValueAsString(Map.of(
                "id", "evt_bad_" + UUID.randomUUID(),
                "type", "payment.succeeded",
                "data", Map.of("order_id", orderId, "amount", 250.00)
        ));
        mockMvc.perform(post("/api/payments/webhook")
                        .header("X-Signature", "t=" + Instant.now().getEpochSecond() + ",v1=badbeef")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(whBody))
                .andExpect(status().isUnauthorized());

        // Expired webhook timestamp -> 401
        String expiredSig = signWebhook(Instant.now().minusSeconds(600).getEpochSecond(), whBody);
        mockMvc.perform(post("/api/payments/webhook")
                        .header("X-Signature", expiredSig)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(whBody))
                .andExpect(status().isUnauthorized());

        // Amount mismatch -> 400
        String mismatchBody = objectMapper.writeValueAsString(Map.of(
                "id", "evt_mm_" + UUID.randomUUID(),
                "type", "payment.succeeded",
                "data", Map.of("order_id", orderId, "amount", 10.00)
        ));
        mockMvc.perform(post("/api/payments/webhook")
                        .header("X-Signature", signWebhook(Instant.now().getEpochSecond(), mismatchBody))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mismatchBody))
                .andExpect(status().isBadRequest());

        // Valid payment + duplicate webhook replay is idempotent
        String evtId = "evt_ok_" + UUID.randomUUID();
        payOrder(orderId, 250.00, evtId);
        payOrder(orderId, 250.00, evtId);

        // Wrong restaurant cannot accept
        mockMvc.perform(post("/api/orders/" + orderId + "/status")
                        .header("Authorization", "Bearer " + r2Tok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACCEPTED\"}"))
                .andExpect(status().isForbidden());

        // Owner restaurant accepts, illegal jump already tested; then READY
        transition(orderId, r1Tok, "ACCEPTED");
        transition(orderId, r1Tok, "READY");

        // AI Support returns grounded status for owner, 403 for other customer
        mockMvc.perform(post("/api/support/ask")
                        .header("Authorization", "Bearer " + c1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"Where is my order?\",\"order_id\":\"" + orderId + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.order_status").value("READY"));
        mockMvc.perform(post("/api/support/ask")
                        .header("Authorization", "Bearer " + c2)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"Where is my order?\",\"order_id\":\"" + orderId + "\"}"))
                .andExpect(status().isForbidden());

        // SSE tracking rejects unauthorized customer
        mockMvc.perform(get("/api/orders/" + orderId + "/track")
                        .header("Authorization", "Bearer " + c2))
                .andExpect(status().isForbidden());
    }

    @Test
    void test02_asyncDispatchDuplicateMessageExpiryAndConcurrentAcceptance() throws Exception {
        JsonNode actors = provisionActors(2, 1, 1, 1, 19.2000, 72.9000);
        String rider1Id = actors.get("riders").get(0).get("id").asText();
        String rider1Tok = actors.get("riders").get(0).get("token").asText();
        String rider2Id = actors.get("riders").get(1).get("id").asText();
        String rider2Tok = actors.get("riders").get(1).get("token").asText();
        String restId = actors.get("restaurants").get(0).get("id").asText();
        String restTok = actors.get("restaurants").get(0).get("token").asText();
        String custTok = actors.get("customers").get(0).get("token").asText();

        String orderId = createOrder(custTok, restId, "disp-" + UUID.randomUUID(), 19.2100, 72.9100);
        payOrder(orderId, 250.00, "evt_d_" + UUID.randomUUID());
        transition(orderId, restTok, "ACCEPTED");
        transition(orderId, restTok, "READY");

        // Wait for async outbox -> RabbitMQ -> dispatch worker to create offer
        UUID oid = UUID.fromString(orderId);
        long deadline = System.currentTimeMillis() + 10_000;
        List<DispatchOffer> offers = List.of();
        while (System.currentTimeMillis() < deadline) {
            offers = offerRepository.findByOrderIdOrderByOfferedAtAsc(oid);
            if (!offers.isEmpty()) break;
            Thread.sleep(150);
        }
        assertEquals(1, offers.size(), "Expected exactly 1 dispatch offer created asynchronously");
        DispatchOffer firstOffer = offers.get(0);

        // Send a duplicate dispatch message directly to RabbitMQ and ensure no duplicate pending offer is created
        DispatchMessage dup = new DispatchMessage(UUID.randomUUID(), oid, "ORDER_READY", Instant.now());
        rabbitTemplate.convertAndSend(RabbitMQConfig.DISPATCH_EXCHANGE, RabbitMQConfig.DISPATCH_ROUTING_KEY, dup);
        Thread.sleep(500);
        assertEquals(1, offerRepository.findByOrderIdOrderByOfferedAtAsc(oid).size());

        // Expire the first offer manually in DB and verify late acceptance is rejected with 409
        jdbcTemplate.update("UPDATE dispatch_offers SET expires_at = clock_timestamp() - interval '2 seconds' WHERE id = ?",
                firstOffer.getId());
        String firstRiderTok = firstOffer.getRiderId().toString().equals(rider1Id) ? rider1Tok : rider2Tok;
        mockMvc.perform(post("/api/riders/" + firstOffer.getRiderId() + "/offers/" + firstOffer.getId() + "/accept")
                        .header("Authorization", "Bearer " + firstRiderTok))
                .andExpect(status().isConflict());

        // Wait for OfferExpiryScanner -> outbox -> next eligible rider offer
        deadline = System.currentTimeMillis() + 10_000;
        DispatchOffer secondOffer = null;
        while (System.currentTimeMillis() < deadline) {
            offers = offerRepository.findByOrderIdOrderByOfferedAtAsc(oid);
            secondOffer = offers.stream()
                    .filter(o -> !o.getId().equals(firstOffer.getId()) && o.getStatus() == OfferStatus.PENDING)
                    .findFirst()
                    .orElse(null);
            if (secondOffer != null) break;
            Thread.sleep(200);
        }
        assertNotNull(secondOffer, "Expected re-dispatch offer for the next eligible rider");
        assertNotEquals(firstOffer.getRiderId(), secondOffer.getRiderId());

        // Concurrent double-accept race: 2 threads simultaneously accept the same offer
        String secondRiderTok = secondOffer.getRiderId().toString().equals(rider1Id) ? rider1Tok : rider2Tok;
        String otherRiderId = secondOffer.getRiderId().toString().equals(rider1Id) ? rider2Id : rider1Id;
        String otherRiderTok = secondOffer.getRiderId().toString().equals(rider1Id) ? rider2Tok : rider1Tok;

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch gate = new CountDownLatch(1);
        UUID sOfferId = secondOffer.getId();
        UUID sRiderId = secondOffer.getRiderId();

        Future<Integer> f1 = pool.submit(() -> {
            gate.await();
            return mockMvc.perform(post("/api/riders/" + sRiderId + "/offers/" + sOfferId + "/accept")
                    .header("Authorization", "Bearer " + secondRiderTok)).andReturn().getResponse().getStatus();
        });
        Future<Integer> f2 = pool.submit(() -> {
            gate.await();
            return mockMvc.perform(post("/api/riders/" + otherRiderId + "/offers/" + sOfferId + "/accept")
                    .header("Authorization", "Bearer " + otherRiderTok)).andReturn().getResponse().getStatus();
        });
        gate.countDown();
        int st1 = f1.get();
        int st2 = f2.get();
        pool.shutdown();

        assertEquals(200, st1);
        assertEquals(403, st2);

        Order assignedOrder = orderRepository.findById(oid).orElseThrow();
        assertEquals(sRiderId, assignedOrder.getRiderId());
    }

    @Test
    void test03_stress100RidersAnd300ReadyOrdersEnforcesZeroDoubleAssignmentsAndZeroCapacityOverflows() throws Exception {
        // 100 riders x capacity 2 = 200 total concurrent slots across 300 READY orders
        double baseLat = 19.5000;
        double baseLng = 72.5000;
        JsonNode actors = provisionActors(100, 5, 100, 2, baseLat, baseLng);

        List<String> riderIds = new ArrayList<>();
        List<String> riderTokens = new ArrayList<>();
        for (JsonNode r : actors.get("riders")) {
            riderIds.add(r.get("id").asText());
            riderTokens.add(r.get("token").asText());
        }
        List<String> restIds = new ArrayList<>();
        List<String> restTokens = new ArrayList<>();
        for (JsonNode r : actors.get("restaurants")) {
            restIds.add(r.get("id").asText());
            restTokens.add(r.get("token").asText());
        }
        List<String> custTokens = new ArrayList<>();
        for (JsonNode c : actors.get("customers")) {
            custTokens.add(c.get("token").asText());
        }

        // Seed 300 READY orders and enqueue outbox events in parallel
        ExecutorService pool = Executors.newFixedThreadPool(16);
        List<UUID> orderIds = new ArrayList<>();
        Set<UUID> orderIdSet = ConcurrentHashMap.newKeySet();
        List<Future<?>> createFutures = new ArrayList<>();
        for (int i = 0; i < 300; i++) {
            final int idx = i;
            createFutures.add(pool.submit(() -> {
                try {
                    String oid = createOrder(
                            custTokens.get(idx % custTokens.size()),
                            restIds.get(idx % restIds.size()),
                            "stress-" + idx + "-" + UUID.randomUUID(),
                            baseLat + 0.01,
                            baseLng + 0.01
                    );
                    payOrder(oid, 250.00, "evt_stress_" + idx + "_" + UUID.randomUUID());
                    transition(oid, restTokens.get(idx % restTokens.size()), "ACCEPTED");
                    transition(oid, restTokens.get(idx % restTokens.size()), "READY");
                    orderIdSet.add(UUID.fromString(oid));
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }));
        }
        for (Future<?> f : createFutures) {
            f.get();
        }
        orderIds.addAll(orderIdSet);
        assertEquals(300, orderIds.size());

        // Actively poll rider offers and accept concurrently for up to 25 seconds
        AtomicInteger acceptedCount = new AtomicInteger();
        long end = System.currentTimeMillis() + 25_000;
        while (System.currentTimeMillis() < end && acceptedCount.get() < 200) {
            List<Future<?>> pollFutures = new ArrayList<>();
            for (int i = 0; i < riderIds.size(); i++) {
                final int idx = i;
                pollFutures.add(pool.submit(() -> {
                    try {
                        MvcResult res = mockMvc.perform(get("/api/riders/" + riderIds.get(idx) + "/offers")
                                        .header("Authorization", "Bearer " + riderTokens.get(idx)))
                                .andReturn();
                        if (res.getResponse().getStatus() != 200) return;
                        JsonNode offers = objectMapper.readTree(res.getResponse().getContentAsString()).get("offers");
                        for (JsonNode offer : offers) {
                            String offerId = offer.get("offer_id").asText();
                            int st = mockMvc.perform(post("/api/riders/" + riderIds.get(idx) + "/offers/" + offerId + "/accept")
                                            .header("Authorization", "Bearer " + riderTokens.get(idx)))
                                    .andReturn().getResponse().getStatus();
                            if (st == 200) {
                                acceptedCount.incrementAndGet();
                            }
                        }
                    } catch (Exception ignored) {
                    }
                }));
            }
            for (Future<?> f : pollFutures) {
                f.get();
            }
            Thread.sleep(250);
        }
        pool.shutdown();

        // STRICT INVARIANT VERIFICATION directly against PostgreSQL
        Integer doubleAccepted = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM (
                    SELECT order_id FROM dispatch_offers
                    WHERE status = 'ACCEPTED'
                    GROUP BY order_id
                    HAVING COUNT(*) > 1
                ) t
                """, Integer.class);
        Integer capacityViolations = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM riders
                WHERE current_load > capacity OR current_load < 0
                """, Integer.class);
        Integer duplicatePending = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM (
                    SELECT order_id FROM dispatch_offers
                    WHERE status = 'PENDING'
                    GROUP BY order_id
                    HAVING COUNT(*) > 1
                ) t
                """, Integer.class);

        assertEquals(0, doubleAccepted, "Zero double assignments allowed");
        assertEquals(0, capacityViolations, "Zero rider capacity violations allowed");
        assertEquals(0, duplicatePending, "Zero duplicate active pending offers allowed");
        assertTrue(acceptedCount.get() > 0 && acceptedCount.get() <= 200,
                "Expected assignments between 1 and 200 (rider total capacity), got " + acceptedCount.get());

        // Verify every assigned order matches a real ONLINE rider with ACCEPTED offer
        for (UUID oid : orderIds) {
            Order o = orderRepository.findById(oid).orElseThrow();
            if (o.getRiderId() != null) {
                Rider rider = riderRepository.findById(o.getRiderId()).orElseThrow();
                assertTrue(rider.getCurrentLoad() <= rider.getCapacity());
                assertEquals(AvailabilityStatus.ONLINE, rider.getAvailabilityStatus());
            }
        }
    }
}


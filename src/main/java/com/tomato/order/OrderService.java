package com.tomato.order;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.common.exception.BadRequestException;
import com.tomato.common.exception.ConflictException;
import com.tomato.common.exception.ForbiddenException;
import com.tomato.common.exception.ResourceNotFoundException;
import com.tomato.common.security.AuthenticatedUser;
import com.tomato.common.security.UserRole;
import com.tomato.common.util.HashUtils;
import com.tomato.config.TomatoProperties;
import com.tomato.dispatch.DispatchOfferRepository;
import com.tomato.dispatch.OutboxService;
import com.tomato.order.dto.CreateOrderRequest;
import com.tomato.order.dto.OrderItemRequest;
import com.tomato.order.dto.OrderResponse;
import com.tomato.order.dto.UpdateOrderStatusRequest;
import com.tomato.restaurant.Restaurant;
import com.tomato.restaurant.RestaurantRepository;
import com.tomato.rider.RiderRepository;
import com.tomato.tracking.RealtimeEventPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);

    private final OrderRepository orderRepository;
    private final RestaurantRepository restaurantRepository;
    private final RiderRepository riderRepository;
    private final DispatchOfferRepository dispatchOfferRepository;
    private final IdempotencyRecordRepository idempotencyRecordRepository;
    private final OrderStateMachine orderStateMachine;
    private final OrderEventService orderEventService;
    private final OutboxService outboxService;
    private final RealtimeEventPublisher realtimeEventPublisher;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;
    private final String riderOrdersPrefix;

    public OrderService(
            OrderRepository orderRepository,
            RestaurantRepository restaurantRepository,
            RiderRepository riderRepository,
            DispatchOfferRepository dispatchOfferRepository,
            IdempotencyRecordRepository idempotencyRecordRepository,
            OrderStateMachine orderStateMachine,
            OrderEventService orderEventService,
            OutboxService outboxService,
            RealtimeEventPublisher realtimeEventPublisher,
            StringRedisTemplate redisTemplate,
            ObjectMapper objectMapper,
            PlatformTransactionManager transactionManager,
            TomatoProperties properties
    ) {
        this.orderRepository = orderRepository;
        this.restaurantRepository = restaurantRepository;
        this.riderRepository = riderRepository;
        this.dispatchOfferRepository = dispatchOfferRepository;
        this.idempotencyRecordRepository = idempotencyRecordRepository;
        this.orderStateMachine = orderStateMachine;
        this.orderEventService = orderEventService;
        this.outboxService = outboxService;
        this.realtimeEventPublisher = realtimeEventPublisher;
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.riderOrdersPrefix = properties.dispatch().redisRiderOrdersPrefix();
    }

    public record CreateOrderResult(OrderResponse response, boolean replayed) {
    }

    public CreateOrderResult createOrder(CreateOrderRequest request, String idempotencyKey, AuthenticatedUser actor) {
        if (actor.role() != UserRole.CUSTOMER || actor.actorId() == null) {
            throw new ForbiddenException("Only customers can place orders");
        }
        UUID customerId = actor.actorId();
        String normalizedKey = (idempotencyKey != null && !idempotencyKey.isBlank()) ? idempotencyKey.trim() : null;
        String requestHash = computeCanonicalHash(request);

        if (normalizedKey != null) {
            Optional<OrderResponse> existing = checkExistingIdempotency(normalizedKey, customerId, requestHash);
            if (existing.isPresent()) {
                return new CreateOrderResult(existing.get(), true);
            }
        }

        try {
            OrderResponse created = transactionTemplate.execute(
                    status -> doCreateOrder(request, customerId, normalizedKey, requestHash)
            );
            return new CreateOrderResult(created, false);
        } catch (DataIntegrityViolationException ex) {
            if (normalizedKey != null) {
                Optional<OrderResponse> existing = checkExistingIdempotency(normalizedKey, customerId, requestHash);
                if (existing.isPresent()) {
                    return new CreateOrderResult(existing.get(), true);
                }
            }
            throw ex;
        }
    }

    private Optional<OrderResponse> checkExistingIdempotency(String key, UUID customerId, String requestHash) {
        Optional<IdempotencyRecord> recordOpt = idempotencyRecordRepository.findByIdempotencyKeyAndCustomerId(key, customerId);
        if (recordOpt.isEmpty()) {
            return Optional.empty();
        }
        IdempotencyRecord record = recordOpt.get();
        if (!record.getRequestHash().equals(requestHash)) {
            throw new ConflictException(
                    "IDEMPOTENCY_KEY_REUSED",
                    "Idempotency-Key was already used with a different request payload"
            );
        }
        try {
            return Optional.of(objectMapper.readValue(record.getResponseBody(), OrderResponse.class));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to deserialize stored idempotency response", e);
        }
    }

    private OrderResponse doCreateOrder(
            CreateOrderRequest request,
            UUID customerId,
            String idempotencyKey,
            String requestHash
    ) {
        Restaurant restaurant = restaurantRepository.findById(request.restaurant_id())
                .orElseThrow(() -> new ResourceNotFoundException("Restaurant not found: " + request.restaurant_id()));
        if (!restaurant.isActive()) {
            throw new BadRequestException("RESTAURANT_INACTIVE", "Restaurant is currently not accepting orders");
        }

        // Always compute total strictly on the server from validated item quantities and prices
        BigDecimal total = BigDecimal.ZERO;
        for (OrderItemRequest item : request.items()) {
            BigDecimal lineTotal = item.unit_price()
                    .setScale(2, RoundingMode.HALF_UP)
                    .multiply(BigDecimal.valueOf(item.quantity()));
            total = total.add(lineTotal);
        }
        total = total.setScale(2, RoundingMode.HALF_UP);
        if (total.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BadRequestException("Order total must be greater than zero");
        }

        Order order = new Order(
                customerId,
                restaurant.getId(),
                total,
                request.delivery_latitude(),
                request.delivery_longitude(),
                request.delivery_address().trim()
        );
        for (OrderItemRequest item : request.items()) {
            order.addItem(
                    item.item_name().trim(),
                    item.quantity(),
                    item.unit_price().setScale(2, RoundingMode.HALF_UP)
            );
        }

        order = orderRepository.saveAndFlush(order);
        OrderEvent event = orderEventService.record(order.getId(), "ORDER_PLACED", Map.of(
                "status", OrderStatus.PLACED.name(),
                "total", total,
                "restaurant_id", restaurant.getId().toString()
        ));

        OrderResponse response = OrderResponse.from(order);

        if (idempotencyKey != null) {
            try {
                String responseJson = objectMapper.writeValueAsString(response);
                idempotencyRecordRepository.saveAndFlush(
                        new IdempotencyRecord(idempotencyKey, customerId, requestHash, responseJson)
                );
            } catch (JsonProcessingException e) {
                throw new IllegalStateException("Failed to serialize order response for idempotency", e);
            }
        }

        realtimeEventPublisher.publishAfterCommit(order.getId(), event.getSeq(), "order_status", Map.of(
                "order_id", order.getId().toString(),
                "status", OrderStatus.PLACED.name()
        ));
        return response;
    }

    @Transactional
    public OrderResponse updateStatus(UUID orderId, UpdateOrderStatusRequest request, AuthenticatedUser actor) {
        // Strict canonical lock ordering: order -> rider -> offer
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found: " + orderId));

        OrderStatus target = request.status();
        orderStateMachine.validateTransition(order, target, actor);

        Instant now = Instant.now();
        OrderStatus previous = order.getStatus();
        order.setStatus(target);
        order.setUpdatedAt(now);

        UUID riderToRelease = null;
        switch (target) {
            case ACCEPTED -> order.setAcceptedAt(now);
            case READY -> {
                order.setReadyAt(now);
                outboxService.enqueue(order.getId(), "ORDER_READY", Map.of(
                        "order_id", order.getId().toString(),
                        "restaurant_id", order.getRestaurantId().toString(),
                        "triggered_at", now.toString(),
                        "reason", "INITIAL_READY"
                ));
            }
            case PICKED_UP -> order.setPickedUpAt(now);
            case DELIVERED -> {
                order.setDeliveredAt(now);
                riderToRelease = order.getRiderId();
            }
            case CANCELLED -> {
                order.setCancelledAt(now);
                order.setCancellationReason(request.reason());
                dispatchOfferRepository.cancelAllPendingOffersForOrder(order.getId());
                riderToRelease = order.getRiderId();
            }
            default -> {
            }
        }

        if (riderToRelease != null) {
            riderRepository.findByIdForUpdate(riderToRelease);
            riderRepository.releaseCapacityAtomic(riderToRelease);
            UUID finalRiderId = riderToRelease;
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    removeActiveOrderFromRedis(finalRiderId, order.getId());
                }
            });
        }

        orderRepository.saveAndFlush(order);

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("from_status", previous.name());
        meta.put("status", target.name());
        meta.put("actor_role", actor.role().name());
        if (request.reason() != null && !request.reason().isBlank()) {
            meta.put("reason", request.reason());
        }
        OrderEvent event = orderEventService.record(order.getId(), "ORDER_" + target.name(), meta);

        Map<String, Object> realtimePayload = new LinkedHashMap<>();
        realtimePayload.put("order_id", order.getId().toString());
        realtimePayload.put("status", target.name());
        if (order.getRiderId() != null) {
            realtimePayload.put("rider_id", order.getRiderId().toString());
        }
        String eventName = (target == OrderStatus.DELIVERED) ? "delivery_completed" : "order_status";
        realtimeEventPublisher.publishAfterCommit(order.getId(), event.getSeq(), eventName, realtimePayload);

        return OrderResponse.from(order);
    }

    @Transactional(readOnly = true)
    public OrderResponse getOrder(UUID orderId, AuthenticatedUser actor) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found: " + orderId));
        verifyReadAccess(order, actor);
        return OrderResponse.from(order);
    }

    @Transactional(readOnly = true)
    public List<OrderResponse> listOrders(AuthenticatedUser actor) {
        List<Order> orders = switch (actor.role()) {
            case ADMIN -> orderRepository.findAll();
            case CUSTOMER -> orderRepository.findByCustomerIdOrderByCreatedAtDesc(actor.actorId());
            case RESTAURANT -> orderRepository.findByRestaurantIdOrderByCreatedAtDesc(actor.actorId());
            case RIDER -> orderRepository.findByRiderIdOrderByCreatedAtDesc(actor.actorId());
        };
        return orders.stream().map(OrderResponse::from).toList();
    }

    public void verifyReadAccess(Order order, AuthenticatedUser actor) {
        if (actor.isAdmin()) {
            return;
        }
        boolean allowed = switch (actor.role()) {
            case CUSTOMER -> order.getCustomerId().equals(actor.actorId());
            case RESTAURANT -> order.getRestaurantId().equals(actor.actorId());
            case RIDER -> order.getRiderId() != null && order.getRiderId().equals(actor.actorId());
            case ADMIN -> true;
        };
        if (!allowed) {
            throw new ForbiddenException("You do not have access to this order");
        }
    }

    private void removeActiveOrderFromRedis(UUID riderId, UUID orderId) {
        try {
            redisTemplate.opsForSet().remove(riderOrdersPrefix + riderId, orderId.toString());
        } catch (Exception e) {
            log.warn("Failed to remove active order {} from Redis for rider {}: {}", orderId, riderId, e.getMessage());
        }
    }

    String computeCanonicalHash(CreateOrderRequest request) {
        List<Map<String, Object>> normalizedItems = request.items().stream()
                .sorted(Comparator.comparing(OrderItemRequest::item_name)
                        .thenComparing(OrderItemRequest::quantity)
                        .thenComparing(i -> i.unit_price().setScale(2, RoundingMode.HALF_UP)))
                .map(i -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("item_name", i.item_name().trim());
                    m.put("quantity", i.quantity());
                    m.put("unit_price", i.unit_price().setScale(2, RoundingMode.HALF_UP).toPlainString());
                    return m;
                })
                .toList();

        Map<String, Object> canonical = new LinkedHashMap<>();
        canonical.put("restaurant_id", request.restaurant_id().toString());
        canonical.put("delivery_latitude", BigDecimal.valueOf(request.delivery_latitude()).stripTrailingZeros().toPlainString());
        canonical.put("delivery_longitude", BigDecimal.valueOf(request.delivery_longitude()).stripTrailingZeros().toPlainString());
        canonical.put("delivery_address", request.delivery_address().trim());
        canonical.put("items", normalizedItems);

        try {
            return HashUtils.sha256Hex(objectMapper.writeValueAsString(canonical));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to hash order request", e);
        }
    }
}


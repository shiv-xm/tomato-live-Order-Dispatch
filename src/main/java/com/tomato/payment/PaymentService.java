package com.tomato.payment;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.common.exception.BadRequestException;
import com.tomato.common.exception.ResourceNotFoundException;
import com.tomato.order.Order;
import com.tomato.order.OrderEvent;
import com.tomato.order.OrderEventService;
import com.tomato.order.OrderRepository;
import com.tomato.order.OrderStatus;
import com.tomato.tracking.RealtimeEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Service
public class PaymentService {

    private final WebhookSignatureVerifier signatureVerifier;
    private final WebhookEventRepository webhookEventRepository;
    private final PaymentRepository paymentRepository;
    private final OrderRepository orderRepository;
    private final OrderEventService orderEventService;
    private final RealtimeEventPublisher realtimeEventPublisher;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;

    public PaymentService(
            WebhookSignatureVerifier signatureVerifier,
            WebhookEventRepository webhookEventRepository,
            PaymentRepository paymentRepository,
            OrderRepository orderRepository,
            OrderEventService orderEventService,
            RealtimeEventPublisher realtimeEventPublisher,
            ObjectMapper objectMapper,
            PlatformTransactionManager transactionManager
    ) {
        this.signatureVerifier = signatureVerifier;
        this.webhookEventRepository = webhookEventRepository;
        this.paymentRepository = paymentRepository;
        this.orderRepository = orderRepository;
        this.orderEventService = orderEventService;
        this.realtimeEventPublisher = realtimeEventPublisher;
        this.objectMapper = objectMapper;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public record PaymentWebhookPayload(
            String id,
            String type,
            PaymentWebhookData data
    ) {
    }

    public record PaymentWebhookData(
            @JsonAlias("orderId") UUID order_id,
            BigDecimal amount
    ) {
    }

    public record WebhookResponse(
            String status,
            String event_id,
            UUID order_id
    ) {
    }

    public WebhookResponse processWebhook(String signatureHeader, byte[] rawBody) {
        signatureVerifier.verify(signatureHeader, rawBody);

        PaymentWebhookPayload payload;
        try {
            payload = objectMapper.readValue(rawBody, PaymentWebhookPayload.class);
        } catch (IOException e) {
            throw new BadRequestException("INVALID_WEBHOOK_PAYLOAD", "Malformed webhook JSON body");
        }

        if (payload.id() == null || payload.id().isBlank() || payload.type() == null || payload.type().isBlank()) {
            throw new BadRequestException("INVALID_WEBHOOK_PAYLOAD", "Webhook id and type are required");
        }

        try {
            return transactionTemplate.execute(status -> doProcessWebhook(payload));
        } catch (DataIntegrityViolationException ex) {
            if (webhookEventRepository.existsByProviderEventId(payload.id())) {
                UUID orderId = payload.data() != null ? payload.data().order_id() : null;
                return new WebhookResponse("already_processed", payload.id(), orderId);
            }
            throw ex;
        }
    }

    private WebhookResponse doProcessWebhook(PaymentWebhookPayload payload) {
        int claimed = webhookEventRepository.tryInsert(UUID.randomUUID(), payload.id(), payload.type(), "PROCESSING");
        if (claimed == 0) {
            UUID orderId = payload.data() != null ? payload.data().order_id() : null;
            return new WebhookResponse("already_processed", payload.id(), orderId);
        }

        if ("payment.succeeded".equals(payload.type())) {
            return handlePaymentSucceeded(payload);
        }

        if ("payment.failed".equals(payload.type())) {
            return handlePaymentFailed(payload);
        }

        webhookEventRepository.updateStatus(payload.id(), "IGNORED");
        return new WebhookResponse("ignored", payload.id(), payload.data() != null ? payload.data().order_id() : null);
    }

    private WebhookResponse handlePaymentSucceeded(PaymentWebhookPayload payload) {
        PaymentWebhookData data = validateData(payload);
        Order order = orderRepository.findByIdForUpdate(data.order_id())
                .orElseThrow(() -> new ResourceNotFoundException("Order not found: " + data.order_id()));

        BigDecimal webhookAmount = data.amount().setScale(2, RoundingMode.HALF_UP);
        BigDecimal orderAmount = order.getTotal().setScale(2, RoundingMode.HALF_UP);
        if (webhookAmount.compareTo(orderAmount) != 0) {
            throw new BadRequestException(
                    "AMOUNT_MISMATCH",
                    "Payment amount " + webhookAmount + " does not match order total " + orderAmount
            );
        }

        if (order.getStatus() == OrderStatus.CANCELLED) {
            webhookEventRepository.updateStatus(payload.id(), "IGNORED");
            orderEventService.record(order.getId(), "PAYMENT_RECEIVED_AFTER_CANCEL", Map.of(
                    "provider_event_id", payload.id(),
                    "amount", webhookAmount
            ));
            return new WebhookResponse("order_cancelled", payload.id(), order.getId());
        }

        if (paymentRepository.existsByOrderIdAndStatus(order.getId(), "SUCCEEDED")) {
            webhookEventRepository.updateStatus(payload.id(), "IGNORED");
            return new WebhookResponse("already_paid", payload.id(), order.getId());
        }

        webhookEventRepository.updateStatus(payload.id(), "PROCESSED");
        paymentRepository.saveAndFlush(new Payment(order.getId(), webhookAmount, "SUCCEEDED", payload.id()));

        Instant now = Instant.now();
        order.setPaymentCompletedAt(now);
        order.setUpdatedAt(now);
        orderRepository.saveAndFlush(order);

        OrderEvent event = orderEventService.record(order.getId(), "PAYMENT_SUCCEEDED", Map.of(
                "provider_event_id", payload.id(),
                "amount", webhookAmount,
                "status", order.getStatus().name()
        ));

        realtimeEventPublisher.publishAfterCommit(order.getId(), event.getSeq(), "order_status", Map.of(
                "order_id", order.getId().toString(),
                "status", order.getStatus().name(),
                "payment_status", "SUCCEEDED"
        ));

        return new WebhookResponse("processed", payload.id(), order.getId());
    }

    private WebhookResponse handlePaymentFailed(PaymentWebhookPayload payload) {
        PaymentWebhookData data = validateData(payload);
        Order order = orderRepository.findByIdForUpdate(data.order_id())
                .orElseThrow(() -> new ResourceNotFoundException("Order not found: " + data.order_id()));

        BigDecimal webhookAmount = data.amount().setScale(2, RoundingMode.HALF_UP);
        webhookEventRepository.updateStatus(payload.id(), "PROCESSED");
        paymentRepository.saveAndFlush(new Payment(order.getId(), webhookAmount, "FAILED", payload.id()));

        OrderEvent event = orderEventService.record(order.getId(), "PAYMENT_FAILED", Map.of(
                "provider_event_id", payload.id(),
                "amount", webhookAmount
        ));

        realtimeEventPublisher.publishAfterCommit(order.getId(), event.getSeq(), "order_status", Map.of(
                "order_id", order.getId().toString(),
                "status", order.getStatus().name(),
                "payment_status", "FAILED"
        ));

        return new WebhookResponse("processed", payload.id(), order.getId());
    }

    private PaymentWebhookData validateData(PaymentWebhookPayload payload) {
        if (payload.data() == null || payload.data().order_id() == null || payload.data().amount() == null) {
            throw new BadRequestException("INVALID_WEBHOOK_PAYLOAD", "data.order_id and data.amount are required");
        }
        if (payload.data().amount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BadRequestException("INVALID_WEBHOOK_PAYLOAD", "data.amount must be positive");
        }
        return payload.data();
    }
}


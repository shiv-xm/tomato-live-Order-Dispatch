package com.tomato.payment;

import com.tomato.common.exception.UnauthorizedException;
import com.tomato.common.util.HashUtils;
import com.tomato.config.TomatoProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class WebhookSignatureVerifierTest {

    private static final String SECRET = "test-webhook-secret-key";
    private WebhookSignatureVerifier verifier;

    @BeforeEach
    void setUp() {
        TomatoProperties props = new TomatoProperties(
                new TomatoProperties.Jwt("12345678901234567890123456789012", 3600),
                new TomatoProperties.Payment(SECRET, 300),
                null,
                null,
                new TomatoProperties.Eval(false),
                null,
                null
        );
        verifier = new WebhookSignatureVerifier(props);
    }

    private String sign(long timestamp, String body) {
        String sig = HashUtils.hmacSha256Hex(SECRET, timestamp + "." + body);
        return "t=" + timestamp + ",v1=" + sig;
    }

    @Test
    void acceptsValidFreshSignature() {
        Instant now = Instant.now();
        String body = "{\"id\":\"evt_1\",\"type\":\"payment.succeeded\"}";
        String header = sign(now.getEpochSecond(), body);

        assertDoesNotThrow(() -> verifier.verify(header, body.getBytes(StandardCharsets.UTF_8), now));
    }

    @Test
    void rejectsTamperedBodyEvenWhitespaceChange() {
        Instant now = Instant.now();
        String body = "{\"id\":\"evt_1\",\"type\":\"payment.succeeded\"}";
        String header = sign(now.getEpochSecond(), body);
        String tampered = "{\"id\": \"evt_1\",\"type\":\"payment.succeeded\"}";

        assertThrows(UnauthorizedException.class,
                () -> verifier.verify(header, tampered.getBytes(StandardCharsets.UTF_8), now));
    }

    @Test
    void rejectsWrongSignature() {
        Instant now = Instant.now();
        String body = "{\"id\":\"evt_1\"}";
        String header = "t=" + now.getEpochSecond() + ",v1=deadbeef";

        assertThrows(UnauthorizedException.class,
                () -> verifier.verify(header, body.getBytes(StandardCharsets.UTF_8), now));
    }

    @Test
    void rejectsExpiredTimestampOutsideFiveMinuteWindow() {
        Instant now = Instant.now();
        String body = "{\"id\":\"evt_1\"}";
        String oldHeader = sign(now.minusSeconds(301).getEpochSecond(), body);
        String futureHeader = sign(now.plusSeconds(301).getEpochSecond(), body);

        assertThrows(UnauthorizedException.class,
                () -> verifier.verify(oldHeader, body.getBytes(StandardCharsets.UTF_8), now));
        assertThrows(UnauthorizedException.class,
                () -> verifier.verify(futureHeader, body.getBytes(StandardCharsets.UTF_8), now));
    }

    @Test
    void rejectsMissingOrMalformedHeader() {
        Instant now = Instant.now();
        byte[] body = "{}".getBytes(StandardCharsets.UTF_8);

        assertThrows(UnauthorizedException.class, () -> verifier.verify(null, body, now));
        assertThrows(UnauthorizedException.class, () -> verifier.verify("invalid", body, now));
        assertThrows(UnauthorizedException.class, () -> verifier.verify("t=abc,v1=123", body, now));
    }
}


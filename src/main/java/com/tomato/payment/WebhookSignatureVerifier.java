package com.tomato.payment;

import com.tomato.common.exception.UnauthorizedException;
import com.tomato.common.util.HashUtils;
import com.tomato.config.TomatoProperties;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

@Component
public class WebhookSignatureVerifier {

    private final String webhookSecret;
    private final long toleranceSeconds;

    public WebhookSignatureVerifier(TomatoProperties properties) {
        this.webhookSecret = properties.payment() != null ? properties.payment().webhookSecret() : "";
        this.toleranceSeconds = properties.payment() != null ? properties.payment().toleranceSeconds() : 300;
    }

    public void verify(String signatureHeader, byte[] rawBody) {
        verify(signatureHeader, rawBody, Instant.now());
    }

    public void verify(String signatureHeader, byte[] rawBody, Instant now) {
        if (webhookSecret == null || webhookSecret.isBlank()) {
            throw new IllegalStateException("PAYMENT_WEBHOOK_SECRET is not configured");
        }
        if (signatureHeader == null || signatureHeader.isBlank()) {
            throw new UnauthorizedException("MISSING_SIGNATURE", "Missing X-Signature header");
        }

        Map<String, String> parts = parseHeader(signatureHeader);
        String timestampStr = parts.get("t");
        String providedSig = parts.get("v1");
        if (timestampStr == null || providedSig == null || providedSig.isBlank()) {
            throw new UnauthorizedException("INVALID_SIGNATURE_FORMAT", "X-Signature must contain t=<unix>,v1=<hex>");
        }

        long timestamp;
        try {
            timestamp = Long.parseLong(timestampStr);
        } catch (NumberFormatException e) {
            throw new UnauthorizedException("INVALID_SIGNATURE_TIMESTAMP", "Invalid webhook timestamp");
        }

        long delta = Math.abs(now.getEpochSecond() - timestamp);
        if (delta > toleranceSeconds) {
            throw new UnauthorizedException("EXPIRED_WEBHOOK_SIGNATURE", "Webhook timestamp is outside tolerance window");
        }

        String signedPayload = timestampStr + "." + new String(rawBody, StandardCharsets.UTF_8);
        String expectedSig = HashUtils.hmacSha256Hex(webhookSecret, signedPayload);
        if (!HashUtils.constantTimeEquals(expectedSig, providedSig.trim().toLowerCase())) {
            throw new UnauthorizedException("INVALID_SIGNATURE", "Webhook signature verification failed");
        }
    }

    private Map<String, String> parseHeader(String header) {
        Map<String, String> map = new HashMap<>();
        for (String token : header.split(",")) {
            int eq = token.indexOf('=');
            if (eq > 0 && eq < token.length() - 1) {
                String k = token.substring(0, eq).trim();
                String v = token.substring(eq + 1).trim();
                map.put(k, v);
            }
        }
        return map;
    }
}


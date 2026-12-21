package com.tomato.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "tomato")
public record TomatoProperties(
        Jwt jwt,
        Payment payment,
        Dispatch dispatch,
        Eta eta,
        Eval eval,
        Ai ai,
        RateLimit rateLimit
) {
    public record Jwt(String secret, long expirationSeconds) {
        public Jwt {
            if (expirationSeconds <= 0) {
                expirationSeconds = 86400;
            }
        }
    }

    public record Payment(String webhookSecret, long toleranceSeconds) {
        public Payment {
            if (toleranceSeconds <= 0) {
                toleranceSeconds = 300;
            }
        }
    }

    public record Dispatch(
            int offerTimeoutSeconds,
            double searchRadiusKm,
            int maxCandidatesPerQuery,
            int riderStaleSeconds,
            long outboxPollIntervalMs,
            int outboxBatchSize,
            long expiryScanIntervalMs,
            long offlineScanIntervalMs,
            String redisGeoKey,
            String redisSeenKey,
            String redisLocPrefix,
            String redisRiderOrdersPrefix,
            String redisPubsubChannel,
            int maxOfferAttempts,
            int retryDelaySeconds
    ) {
        public Dispatch {
            if (offerTimeoutSeconds <= 0) offerTimeoutSeconds = 30;
            if (searchRadiusKm <= 0) searchRadiusKm = 8.0;
            if (maxCandidatesPerQuery <= 0) maxCandidatesPerQuery = 50;
            if (riderStaleSeconds <= 0) riderStaleSeconds = 60;
            if (outboxBatchSize <= 0) outboxBatchSize = 50;
            if (maxOfferAttempts <= 0) maxOfferAttempts = 20;
            if (retryDelaySeconds <= 0) retryDelaySeconds = 5;
        }
    }

    public record Eta(
            double averageSpeedKmh,
            int pickupBufferMinutes,
            int dropoffBufferMinutes,
            int defaultPrepMinutes
    ) {
        public Eta {
            if (averageSpeedKmh <= 0) averageSpeedKmh = 22.0;
        }
    }

    public record Eval(boolean enabled) {
    }

    public record Ai(String apiKey, String model, String endpoint, int timeoutMs) {
        public Ai {
            if (model == null || model.isBlank()) model = "gemini-2.0-flash";
            if (endpoint == null || endpoint.isBlank()) endpoint = "https://generativelanguage.googleapis.com/v1beta/models";
            if (timeoutMs <= 0) timeoutMs = 8000;
        }
    }

    public record RateLimit(
            boolean enabled,
            int authPerMinute,
            int ordersPerMinute,
            int locationPerMinute
    ) {
    }
}


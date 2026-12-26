package com.tomato.location;

import com.tomato.config.TomatoProperties;
import com.tomato.rider.RiderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Component
public class OfflineRiderDetector {

    private static final Logger log = LoggerFactory.getLogger(OfflineRiderDetector.class);

    private final StringRedisTemplate redisTemplate;
    private final RiderLocationService locationService;
    private final RiderRepository riderRepository;
    private final String seenKey;
    private final int staleSeconds;

    public OfflineRiderDetector(
            StringRedisTemplate redisTemplate,
            RiderLocationService locationService,
            RiderRepository riderRepository,
            TomatoProperties properties
    ) {
        this.redisTemplate = redisTemplate;
        this.locationService = locationService;
        this.riderRepository = riderRepository;
        this.seenKey = properties.dispatch().redisSeenKey();
        this.staleSeconds = properties.dispatch().riderStaleSeconds();
    }

    @Scheduled(fixedDelayString = "${tomato.dispatch.offline-scan-interval-ms:5000}")
    @Transactional
    public void detectAndMarkOffline() {
        Instant cutoff = Instant.now().minusSeconds(staleSeconds);
        long cutoffMs = cutoff.toEpochMilli();
        Set<UUID> staleIds = new LinkedHashSet<>();

        boolean redisAvailable = true;
        try {
            Set<String> expiredMembers = redisTemplate.opsForZSet()
                    .rangeByScore(seenKey, 0, cutoffMs);
            if (expiredMembers != null) {
                for (String m : expiredMembers) {
                    try {
                        staleIds.add(UUID.fromString(m));
                    } catch (IllegalArgumentException ignored) {
                    }
                }
            }
        } catch (Exception e) {
            redisAvailable = false;
            log.warn("Failed to scan stale riders in Redis: {}", e.getMessage());
        }

        // Belt-and-suspenders DB check for riders whose last_location_at exceeded stale window.
        // Guard against premature eviction when the Redis online-flag cache delays DB timestamp sync:
        // if Redis shows a fresh ping (>= cutoffMs), sync DB instead of marking the rider OFFLINE.
        List<UUID> dbStaleIds = riderRepository.findStaleOnlineRiderIds(cutoff);
        for (UUID riderId : dbStaleIds) {
            if (staleIds.contains(riderId)) {
                continue;
            }
            if (redisAvailable) {
                try {
                    Double seenMs = redisTemplate.opsForZSet().score(seenKey, riderId.toString());
                    if (seenMs != null && seenMs >= cutoffMs) {
                        riderRepository.markOnline(riderId, Instant.ofEpochMilli(seenMs.longValue()));
                        continue;
                    }
                } catch (Exception e) {
                    log.warn("Failed to verify Redis freshness for rider {}: {}", riderId, e.getMessage());
                }
            }
            staleIds.add(riderId);
        }

        if (staleIds.isEmpty()) {
            return;
        }

        List<UUID> idList = new ArrayList<>(staleIds);
        locationService.removeFromActiveGeo(idList);
        int updated = riderRepository.markOfflineByIds(idList);
        if (updated > 0) {
            log.info("Marked {} stale rider(s) OFFLINE (silent > {}s)", updated, staleSeconds);
        }
    }
}


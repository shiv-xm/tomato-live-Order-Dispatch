package com.tomato.support;

import com.tomato.common.security.AuthenticatedUser;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class DeterministicSupportResponder {

    private final SupportTools supportTools;

    public DeterministicSupportResponder(SupportTools supportTools) {
        this.supportTools = supportTools;
    }

    public SupportService.SupportResponse answer(String question, UUID orderId, AuthenticatedUser actor) {
        Map<String, Object> details = supportTools.getOrderDetails(orderId, actor);
        Map<String, Object> status = supportTools.getOrderStatus(orderId, actor);
        Map<String, Object> location = supportTools.getRiderLocation(orderId, actor);
        Map<String, Object> eta = supportTools.getOrderETA(orderId, actor);
        Map<String, Object> delay = supportTools.analyzeDelay(orderId, actor);

        String currentStatus = String.valueOf(status.get("status"));
        String q = question != null ? question.toLowerCase() : "";
        boolean asksDelay = q.contains("late") || q.contains("delay") || q.contains("why") || q.contains("slow") || q.contains("taking");

        StringBuilder reply = new StringBuilder();
        reply.append("Order ").append(orderId).append(" is currently ").append(currentStatus).append(".");

        if (Boolean.FALSE.equals(details.get("paid"))) {
            reply.append(" Payment has not been completed yet.");
        }

        if ("DELIVERED".equals(currentStatus)) {
            reply.append(" Delivered at ").append(details.get("delivered_at")).append(".");
        } else if ("CANCELLED".equals(currentStatus)) {
            reply.append(" This order has been cancelled.");
        } else {
            if (Boolean.TRUE.equals(location.get("available"))) {
                reply.append(" Rider is at (")
                        .append(location.get("latitude")).append(", ")
                        .append(location.get("longitude")).append(")");
                if (Boolean.TRUE.equals(location.get("stale"))) {
                    reply.append(" [location is stale, last updated ")
                            .append(location.get("age_seconds")).append("s ago]");
                }
                reply.append(".");
            } else if (Boolean.TRUE.equals(details.get("rider_assigned"))) {
                reply.append(" A rider is assigned, but live GPS location is currently unavailable.");
            } else if ("READY".equals(currentStatus)) {
                reply.append(" The order is ready and awaiting rider assignment.");
            } else {
                reply.append(" No rider is assigned yet.");
            }

            if (Boolean.TRUE.equals(eta.get("eta_available"))) {
                reply.append(" Estimated ETA is ").append(eta.get("eta_minutes")).append(" minute(s).");
            }
        }

        String delayCategory = asksDelay ? String.valueOf(delay.get("delay_category")) : null;
        if (asksDelay) {
            reply.append(" Delay analysis (").append(delayCategory).append("): ")
                    .append(delay.get("explanation"));
        }

        Map<String, Object> context = new LinkedHashMap<>();
        context.put("order", details);
        context.put("rider_location", location);
        context.put("eta", eta);
        context.put("delay_analysis", delay);

        return new SupportService.SupportResponse(
                orderId,
                reply.toString(),
                currentStatus,
                delayCategory,
                "deterministic",
                List.of("getOrderDetails", "getOrderStatus", "getRiderLocation", "getOrderETA", "analyzeDelay"),
                context
        );
    }
}


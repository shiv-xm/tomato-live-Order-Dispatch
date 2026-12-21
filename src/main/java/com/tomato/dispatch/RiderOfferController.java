package com.tomato.dispatch;

import com.tomato.common.security.AuthenticatedUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/riders")
@Tag(name = "Rider Offers", description = "Pending dispatch offers and concurrency-safe acceptance/rejection")
public class RiderOfferController {

    private final OfferAcceptanceService offerAcceptanceService;

    public RiderOfferController(OfferAcceptanceService offerAcceptanceService) {
        this.offerAcceptanceService = offerAcceptanceService;
    }

    @GetMapping("/{id}/offers")
    @Operation(summary = "List active pending unexpired dispatch offers for a rider")
    public OfferAcceptanceService.OffersListResponse getPendingOffers(
            @PathVariable UUID id,
            @AuthenticationPrincipal AuthenticatedUser user
    ) {
        return offerAcceptanceService.listPendingOffers(id, user);
    }

    @PostMapping("/{id}/offers/{offerId}/accept")
    @Operation(summary = "Atomically accept a dispatch offer (enforces ownership, expiry, capacity, single assignment)")
    public OfferAcceptanceService.OfferActionResponse acceptOffer(
            @PathVariable UUID id,
            @PathVariable UUID offerId,
            @AuthenticationPrincipal AuthenticatedUser user
    ) {
        return offerAcceptanceService.acceptOffer(id, offerId, user);
    }

    @PostMapping("/{id}/offers/{offerId}/reject")
    @Operation(summary = "Reject a dispatch offer and trigger re-dispatch to the next eligible rider")
    public OfferAcceptanceService.OfferActionResponse rejectOffer(
            @PathVariable UUID id,
            @PathVariable UUID offerId,
            @AuthenticationPrincipal AuthenticatedUser user
    ) {
        return offerAcceptanceService.rejectOffer(id, offerId, user);
    }
}


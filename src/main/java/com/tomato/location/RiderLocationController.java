package com.tomato.location;

import com.tomato.common.security.AuthenticatedUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/riders")
@Tag(name = "Rider Location", description = "High-frequency GPS ingestion into Redis GEO")
public class RiderLocationController {

    private final RiderLocationService locationService;

    public RiderLocationController(RiderLocationService locationService) {
        this.locationService = locationService;
    }

    @PostMapping("/{id}/location")
    @Operation(summary = "Update rider GPS location in Redis GEO (5s cadence)")
    public Map<String, Object> updateLocation(
            @PathVariable UUID id,
            @Valid @RequestBody RiderLocationUpdateRequest request,
            @AuthenticationPrincipal AuthenticatedUser user
    ) {
        return locationService.updateLocation(id, request, user);
    }
}


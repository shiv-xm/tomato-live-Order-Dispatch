package com.tomato.support;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.tomato.common.security.AuthenticatedUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/support")
@Tag(name = "AI Support", description = "Tool-grounded AI customer support with Gemini function calling & deterministic fallback")
public class SupportController {

    private final SupportService supportService;

    public SupportController(SupportService supportService) {
        this.supportService = supportService;
    }

    public record SupportAskRequest(
            @NotBlank @Size(max = 1000) String question,
            @NotNull @JsonAlias("orderId") UUID order_id
    ) {
    }

    @PostMapping("/ask")
    @Operation(summary = "Ask a question about an order (grounded strictly in real backend data)")
    public SupportService.SupportResponse ask(
            @Valid @RequestBody SupportAskRequest request,
            @AuthenticationPrincipal AuthenticatedUser user
    ) {
        return supportService.ask(request.question(), request.order_id(), user);
    }
}


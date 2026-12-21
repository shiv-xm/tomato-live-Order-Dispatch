package com.tomato.support;

import com.tomato.common.security.AuthenticatedUser;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class SupportService {

    private final GeminiSupportClient geminiClient;
    private final DeterministicSupportResponder deterministicResponder;

    public SupportService(
            GeminiSupportClient geminiClient,
            DeterministicSupportResponder deterministicResponder
    ) {
        this.geminiClient = geminiClient;
        this.deterministicResponder = deterministicResponder;
    }

    public record SupportResponse(
            UUID order_id,
            String answer,
            String order_status,
            String delay_category,
            String source,
            List<String> tools_used,
            Map<String, Object> data
    ) {
    }

    public SupportResponse ask(String question, UUID orderId, AuthenticatedUser actor) {
        // Authorization is ALWAYS enforced inside SupportTools even before LLM executes.
        if (geminiClient.isConfigured()) {
            SupportResponse aiResponse = geminiClient.askGemini(question, orderId, actor);
            if (aiResponse != null) {
                return aiResponse;
            }
        }
        return deterministicResponder.answer(question, orderId, actor);
    }
}


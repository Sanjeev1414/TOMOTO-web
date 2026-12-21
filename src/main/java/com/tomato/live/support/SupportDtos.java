package com.tomato.live.support;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public final class SupportDtos {

    private SupportDtos() {
    }

    public record AskRequest(
            @JsonAlias("orderId") UUID orderId,
            @NotBlank @Size(max = 500) @JsonAlias({"message", "q", "query", "text"}) String question) {
    }

    /** Everything except "answer" comes from the database, not from the LLM. */
    public record AskResponse(String answer, UUID orderId, String status, String delayReason, Long etaSeconds,
                              String delayExplanation, String answerSource) {
    }
}

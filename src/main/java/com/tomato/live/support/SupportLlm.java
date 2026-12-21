package com.tomato.live.support;

import java.util.Optional;
import java.util.UUID;

/**
 * The LLM provider, behind an interface: production uses Claude, tests use a fake.
 * The model receives the question and tools; it must call tools to learn anything about the order.
 */
public interface SupportLlm {

    /** Runs one tool for the current caller. Implemented by SupportService (with the caller's access checks). */
    interface ToolRunner {
        SupportTools.ToolResult run(String toolName, String orderId);
    }

    /** Returns the answer sentence, or empty if the model could not produce one (refusal, error). */
    Optional<String> answer(UUID orderId, String question, ToolRunner tools);

    boolean enabled();
}

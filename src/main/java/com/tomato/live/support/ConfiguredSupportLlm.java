package com.tomato.live.support;

import com.tomato.live.common.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * Picks the LLM provider from configuration, once, at startup:
 * LLM_PROVIDER = gemini | anthropic | auto (default). "auto" looks at the key: AIza... = Gemini, sk-ant-... = Claude.
 * LLM_MODEL is optional; each provider has a sensible default. No key = disabled = template answers.
 */
@Component
public class ConfiguredSupportLlm implements SupportLlm {

    private static final Logger log = LoggerFactory.getLogger(ConfiguredSupportLlm.class);
    static final String DEFAULT_GEMINI_MODEL = "gemini-2.5-flash";
    static final String DEFAULT_CLAUDE_MODEL = "claude-opus-5-5";

    private final SupportLlm delegate;
    private final String description;

    public ConfiguredSupportLlm(AppProperties props, ObjectMapper json) {
        AppProperties.Llm cfg = props.llm();
        String key = cfg.apiKey() == null ? "" : cfg.apiKey().trim();
        String provider = resolveProvider(cfg.provider(), key);
        String model = cfg.model() == null || cfg.model().isBlank()
                ? ("gemini".equals(provider) ? DEFAULT_GEMINI_MODEL : DEFAULT_CLAUDE_MODEL) : cfg.model().trim();
        if (key.isEmpty() || "none".equals(provider)) {
            delegate = null;
            description = "disabled (no LLM_API_KEY): template answers";
        } else if ("gemini".equals(provider)) {
            delegate = new GeminiSupportLlm(key, model, cfg.timeoutMs(), json);
            description = "Gemini " + model;
        } else {
            delegate = new ClaudeSupportLlm(key, model, cfg.timeoutMs());
            description = "Claude " + model;
        }
        log.info("AI support LLM: {}", description);
    }

    static String resolveProvider(String configured, String key) {
        String p = configured == null ? "auto" : configured.trim().toLowerCase(Locale.ROOT);
        if (p.equals("gemini") || p.equals("google")) {
            return "gemini";
        }
        if (p.equals("anthropic") || p.equals("claude")) {
            return "anthropic";
        }
        if (key.startsWith("AIza")) {
            return "gemini";
        }
        return key.isEmpty() ? "none" : "anthropic";
    }

    public String description() {
        return description;
    }

    @Override
    public Optional<String> answer(UUID orderId, String question, ToolRunner tools) {
        return delegate == null ? Optional.empty() : delegate.answer(orderId, question, tools);
    }

    @Override
    public boolean enabled() {
        return delegate != null;
    }
}

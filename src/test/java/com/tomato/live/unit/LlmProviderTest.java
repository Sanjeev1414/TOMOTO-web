package com.tomato.live.unit;

import com.tomato.live.common.AppProperties;
import com.tomato.live.support.ConfiguredSupportLlm;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** LLM_PROVIDER / key-prefix selection: Gemini, Claude, or disabled (template answers). */
class LlmProviderTest {

    private static ConfiguredSupportLlm with(String provider, String key) {
        AppProperties props = new AppProperties("postgresql://x@h/db", 4, "x".repeat(40), "whsec", false, "a@b.c", "",
                new AppProperties.Dispatch(4, 30, 3000, 20000, 2000, 100), new AppProperties.Location(60),
                new AppProperties.RateLimit(1200, 20, 30, 300), new AppProperties.Llm(provider, key, "", 1000),
                new AppProperties.Otp(true, 300, 30, 5));
        return new ConfiguredSupportLlm(props, JsonMapper.builder().build());
    }

    @Test
    void noKeyMeansTemplateAnswers() {
        assertThat(with("auto", "").enabled()).isFalse();
        assertThat(with("gemini", "").enabled()).isFalse();
    }

    @Test
    void geminiChosenByProviderOrByKeyPrefix() {
        assertThat(with("gemini", "some-key").description()).startsWith("Gemini gemini-2.5-flash");
        assertThat(with("auto", "AIzaFakeKey").description()).startsWith("Gemini");
    }

    @Test
    void claudeChosenByProviderOrOtherKeys() {
        assertThat(with("anthropic", "k").description()).startsWith("Claude claude-opus-5-5");
        assertThat(with("auto", "sk-ant-fake").description()).startsWith("Claude");
    }
}

package com.tomato.live.testkit;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** Test replacements: a movable clock and a fake LLM. */
@TestConfiguration
public class TestBeans {

    @Bean
    @Primary
    public MutableClock mutableClock() {
        return new MutableClock();
    }

    @Bean
    @Primary
    public FakeLlm fakeLlm() {
        return new FakeLlm();
    }
}

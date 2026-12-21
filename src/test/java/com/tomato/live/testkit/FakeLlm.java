package com.tomato.live.testkit;

import com.tomato.live.support.SupportLlm;

import java.util.Optional;
import java.util.UUID;
import java.util.function.BiFunction;

/** A scriptable stand-in for Claude. Each test decides what "the model" does. */
public class FakeLlm implements SupportLlm {

    private volatile boolean enabled;
    private volatile BiFunction<UUID, ToolRunner, Optional<String>> behaviour;
    private volatile String lastQuestion;

    public void reset() {
        enabled = false;
        behaviour = null;
        lastQuestion = null;
    }

    public void respondWith(BiFunction<UUID, ToolRunner, Optional<String>> behaviour) {
        this.enabled = true;
        this.behaviour = behaviour;
    }

    public String lastQuestion() {
        return lastQuestion;
    }

    @Override
    public Optional<String> answer(UUID orderId, String question, ToolRunner tools) {
        lastQuestion = question;
        return behaviour == null ? Optional.empty() : behaviour.apply(orderId, tools);
    }

    @Override
    public boolean enabled() {
        return enabled;
    }
}

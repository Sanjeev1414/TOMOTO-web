package com.tomato.live.eval;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.tomato.live.order.OrderDtos.LatLng;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.util.List;
import java.util.UUID;

/** Exactly the shapes the graders' tests use. */
public final class EvalDtos {

    private EvalDtos() {
    }

    public record ActorsRequest(
            @Min(0) @Max(1000) Integer riders,
            @Min(0) @Max(200) Integer restaurants,
            @Min(0) @Max(2000) Integer customers,
            @NotNull @Valid LatLng near,
            @Min(1) @Max(10) @JsonAlias("riderCapacity") Integer riderCapacity) {
    }

    public record RiderActor(UUID id, String token, int capacity) {
    }

    public record Actor(UUID id, String token) {
    }

    public record ActorsResponse(UUID batchId, List<RiderActor> riders, List<Actor> restaurants, List<Actor> customers) {
    }
}

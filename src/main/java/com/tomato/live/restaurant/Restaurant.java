package com.tomato.live.restaurant;

import com.tomato.live.common.GeoPoint;

import java.util.UUID;

public record Restaurant(UUID id, String name, GeoPoint location, int prepMinutes, UUID batchId) {
}

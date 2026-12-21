package com.tomato.live.restaurant;

import com.tomato.live.common.GeoPoint;

import java.util.UUID;

/** demo = one of the seeded demo restaurants; its orders are only carried by demo riders. */
public record Restaurant(UUID id, String name, GeoPoint location, int prepMinutes, UUID batchId, boolean demo) {
}

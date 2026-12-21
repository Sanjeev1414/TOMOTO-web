package com.tomato.live.order;

import com.tomato.live.order.OrderDtos.CreateOrderRequest;
import com.tomato.live.order.OrderDtos.ItemRequest;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;

/**
 * SHA-256 of a canonical form of the parsed request. Same meaning = same hash, even if the
 * client changes spaces or key order. Used to detect "same Idempotency-Key, different body".
 */
public final class RequestHash {

    private RequestHash() {
    }

    public static String of(CreateOrderRequest req) {
        StringBuilder canonical = new StringBuilder();
        canonical.append("restaurant=").append(req.restaurantId());
        if (req.items() != null) {
            for (ItemRequest item : req.items()) {
                canonical.append("|item=").append(item.menuItemId())
                        .append(',').append(item.name() == null ? "" : item.name().trim().toLowerCase(Locale.ROOT))
                        .append(',').append(item.quantity() == null ? 1 : item.quantity());
            }
        }
        if (req.dropoff() != null) {
            canonical.append("|drop=").append(String.format(Locale.ROOT, "%.6f,%.6f",
                    req.dropoff().lat(), req.dropoff().lng()));
        }
        return sha256(canonical.toString());
    }

    static String sha256(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available", e);
        }
    }
}

package com.tomato.live.tracking;

import com.tomato.live.common.GeoPoint;
import com.tomato.live.location.RiderLocationStore;
import com.tomato.live.order.Order;
import com.tomato.live.order.OrderDtos.Eta;
import com.tomato.live.order.OrderStatus;
import com.tomato.live.tracking.EtaCalculator.EtaInput;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Holds the open SSE connections of THIS instance, grouped by order id.
 * Each connection caches the few order facts the ETA needs, so a location ping costs
 * zero database queries: Redis message in -> ETA computed in memory -> SSE event out.
 * Lookup per event is O(1) (hash map) + O(subscribers of that order).
 */
@Component
public class TrackingHub implements MessageListener {

    private static final Logger log = LoggerFactory.getLogger(TrackingHub.class);
    static final long EMITTER_TIMEOUT_MS = 30 * 60_000L;

    /** One open SSE connection. */
    static final class Subscription {
        final UUID orderId;
        final SseEmitter emitter;
        EtaInput state;
        GeoPoint riderPosition;

        Subscription(UUID orderId, SseEmitter emitter) {
            this.orderId = orderId;
            this.emitter = emitter;
        }
    }

    private final Map<UUID, Set<Subscription>> byOrder = new ConcurrentHashMap<>();
    private final RiderLocationStore locations;
    private final ObjectMapper json;
    private final Clock clock;

    public TrackingHub(RiderLocationStore locations, ObjectMapper json, Clock clock) {
        this.locations = locations;
        this.json = json;
        this.clock = clock;
    }

    /**
     * Opens the stream. Order matters, to never miss an event:
     * 1. start listening, 2. THEN read the order, 3. send the snapshot first.
     * Events that arrive meanwhile wait on the lock and are delivered after the snapshot.
     */
    public SseEmitter subscribe(UUID orderId, Supplier<Order> loadOrder) {
        SseEmitter emitter = new SseEmitter(EMITTER_TIMEOUT_MS);
        Subscription sub = new Subscription(orderId, emitter);
        synchronized (sub) {
            byOrder.computeIfAbsent(orderId, k -> ConcurrentHashMap.newKeySet()).add(sub);
            Order order;
            try {
                order = loadOrder.get();
            } catch (RuntimeException e) {
                remove(sub);
                throw e;
            }
            sub.state = EtaInput.of(order);
            sub.riderPosition = order.riderId() == null ? null : locations.position(order.riderId());
            if (!send(sub, "snapshot", payload(sub, "snapshot"))) {
                return emitter;
            }
            if (order.status().isTerminal()) {
                remove(sub);
                emitter.complete();
                return emitter;
            }
        }
        Runnable cleanup = () -> remove(sub);
        emitter.onCompletion(cleanup);
        emitter.onTimeout(cleanup);
        emitter.onError(e -> cleanup.run());
        return emitter;
    }

    /** Called by Redis for every message on the "tracking" channel. */
    @Override
    public void onMessage(Message message, byte[] pattern) {
        TrackingEvent event;
        try {
            event = json.readValue(new String(message.getBody(), StandardCharsets.UTF_8), TrackingEvent.class);
        } catch (RuntimeException e) {
            log.warn("Ignoring bad tracking message: {}", e.getMessage());
            return;
        }
        Set<Subscription> subs = byOrder.get(event.orderId());
        if (subs == null) {
            return;
        }
        for (Subscription sub : subs) {
            deliver(sub, event);
        }
    }

    private void deliver(Subscription sub, TrackingEvent event) {
        synchronized (sub) {
            switch (event.type()) {
                case "location" -> sub.riderPosition = new GeoPoint(event.lat(), event.lng());
                case "rider_assigned" -> {
                    sub.state = sub.state.withRider(event.riderId());
                    sub.riderPosition = locations.position(event.riderId());
                }
                case "status" -> {
                    OrderStatus next = OrderStatus.valueOf(event.status());
                    if (next.ordinal() < sub.state.status().ordinal()) {
                        return; // older than our snapshot: statuses only move forward
                    }
                    sub.state = sub.state.withStatus(next, event.at());
                }
                default -> {
                    return;
                }
            }
            boolean sent = send(sub, event.type(), payload(sub, event.type()));
            if (sent && sub.state.status().isTerminal()) {
                sub.emitter.complete(); // delivered or cancelled: the stream ends
                remove(sub);
            }
        }
    }

    /** Keeps proxies from closing idle connections, and detects dead clients. Every 15 seconds. */
    @Scheduled(fixedRate = 15_000)
    public void heartbeat() {
        Map<String, Object> beat = Map.of("at", clock.instant().toString());
        byOrder.values().forEach(subs -> subs.forEach(sub -> {
            synchronized (sub) {
                send(sub, "heartbeat", beat);
            }
        }));
    }

    /** On shutdown, end every stream so graceful shutdown does not wait for long-lived SSE clients. */
    @PreDestroy
    public void closeAll() {
        byOrder.values().forEach(subs -> subs.forEach(sub -> {
            try {
                sub.emitter.complete();
            } catch (RuntimeException ignored) {
                // already closed
            }
        }));
        byOrder.clear();
    }

    public int openConnections() {
        return byOrder.values().stream().mapToInt(Set::size).sum();
    }

    private Map<String, Object> payload(Subscription sub, String type) {
        Instant now = clock.instant();
        Eta eta = EtaCalculator.estimate(sub.state, sub.riderPosition, now);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", type);
        body.put("order_id", sub.orderId);
        body.put("status", sub.state.status().name());
        body.put("rider_id", sub.state.riderId());
        body.put("rider_location", sub.riderPosition == null ? null
                : Map.of("lat", sub.riderPosition.lat(), "lng", sub.riderPosition.lng()));
        body.put("eta_seconds", eta == null ? null : eta.seconds());
        body.put("eta_at", eta == null ? null : eta.at().toString());
        body.put("eta_phase", eta == null ? null : eta.phase());
        body.put("eta_note", EtaCalculator.NOTE);
        body.put("at", now.toString());
        return body;
    }

    private boolean send(Subscription sub, String eventName, Object data) {
        try {
            sub.emitter.send(SseEmitter.event().name(eventName).data(json.writeValueAsString(data)));
            return true;
        } catch (IOException | IllegalStateException e) {
            remove(sub); // client went away
            return false;
        }
    }

    private void remove(Subscription sub) {
        byOrder.computeIfPresent(sub.orderId, (id, subs) -> {
            subs.remove(sub);
            return subs.isEmpty() ? null : subs;
        });
    }
}

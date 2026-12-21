package com.tomato.live.tracking;

import com.tomato.live.common.AfterCommit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.DefaultStringRedisConnection;
import org.springframework.data.redis.connection.StringRedisConnection;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

/**
 * Publishes tracking events to Redis channel "tracking". Every app instance subscribes, so a customer
 * connected to instance A still hears a rider ping that landed on instance B.
 * Events are published only AFTER the database transaction commits.
 */
@Component
public class TrackingPublisher {

    public static final String CHANNEL = "tracking";
    private static final Logger log = LoggerFactory.getLogger(TrackingPublisher.class);

    private final StringRedisTemplate redis;
    private final ObjectMapper json;

    public TrackingPublisher(StringRedisTemplate redis, ObjectMapper json) {
        this.redis = redis;
        this.json = json;
    }

    public void publishAfterCommit(TrackingEvent event) {
        AfterCommit.run(() -> publishNow(List.of(event)));
    }

    /** Several events in one pipelined round trip. A Redis hiccup must never fail the business action. */
    public void publishNow(List<TrackingEvent> events) {
        if (events.isEmpty()) {
            return;
        }
        try {
            List<String> payloads = events.stream().map(json::writeValueAsString).toList();
            redis.executePipelined((RedisCallback<Object>) connection -> {
                StringRedisConnection c = new DefaultStringRedisConnection(connection);
                payloads.forEach(p -> c.publish(CHANNEL, p));
                return null;
            });
        } catch (RuntimeException e) {
            log.warn("Could not publish tracking events: {}", e.getMessage());
        }
    }
}

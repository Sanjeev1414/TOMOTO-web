package com.tomato.live.location;

import com.tomato.live.common.AppProperties;
import com.tomato.live.common.GeoPoint;
import org.springframework.data.geo.Circle;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.GeoResult;
import org.springframework.data.geo.GeoResults;
import org.springframework.data.redis.connection.RedisGeoCommands.DistanceUnit;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.connection.RedisGeoCommands.GeoLocation;
import org.springframework.data.redis.connection.RedisGeoCommands.GeoRadiusCommandArgs;
import org.springframework.data.redis.connection.DefaultStringRedisConnection;
import org.springframework.data.redis.connection.StringRedisConnection;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Rider positions live only in Redis.
 * riders:geo   GEO set (a sorted set keyed by geohash): member = rider id, value = position.
 * riders:seen  sorted set: member = rider id, score = last ping time in epoch millis.
 * Memory is O(number of riders), not O(number of pings): each ping overwrites the previous one.
 */
@Component
public class RiderLocationStore {

    public static final String GEO_KEY = "riders:geo";
    public static final String SEEN_KEY = "riders:seen";

    public record NearbyRider(UUID riderId, double distanceM) {
    }

    private final StringRedisTemplate redis;
    private final Clock clock;
    private final long offlineAfterMs;

    public RiderLocationStore(StringRedisTemplate redis, Clock clock, AppProperties props) {
        this.redis = redis;
        this.clock = clock;
        this.offlineAfterMs = props.location().offlineAfterSeconds() * 1000L;
    }

    /**
     * One ping = GEOADD + ZADD (+ SMEMBERS of the rider's active orders) in ONE pipelined round trip.
     * O(log N) per write. Returns the rider's active order ids, so the caller can publish tracking events.
     */
    public Set<String> save(UUID riderId, GeoPoint point) {
        String member = riderId.toString();
        long now = clock.millis();
        List<Object> results = redis.executePipelined((RedisCallback<Object>) connection -> {
            StringRedisConnection c = new DefaultStringRedisConnection(connection);
            c.geoAdd(GEO_KEY, new Point(point.lng(), point.lat()), member);
            c.zAdd(SEEN_KEY, now, member);
            c.sMembers(activeOrdersKey(riderId));
            return null;
        });
        @SuppressWarnings("unchecked")
        Set<String> orders = (Set<String>) results.get(2);
        return orders == null ? Set.of() : orders;
    }

    /** Bulk save for eval actors: N riders in one pipeline, one round trip. */
    public void saveAll(List<UUID> riderIds, List<GeoPoint> points) {
        long now = clock.millis();
        redis.executePipelined((RedisCallback<Object>) connection -> {
            StringRedisConnection c = new DefaultStringRedisConnection(connection);
            for (int i = 0; i < riderIds.size(); i++) {
                GeoPoint p = points.get(i);
                c.geoAdd(GEO_KEY, new Point(p.lng(), p.lat()), riderIds.get(i).toString());
                c.zAdd(SEEN_KEY, now, riderIds.get(i).toString());
            }
            return null;
        });
    }

    /**
     * Online riders within the radius, nearest first.
     * GEORADIUS is O(N + log M) (N = riders inside the radius); the online check is one pipelined ZSCORE per candidate.
     * GEORADIUS (not GEOSEARCH) so it also works on Redis 5 for local development.
     */
    public List<NearbyRider> findNearbyOnline(GeoPoint center, double radiusM, int limit) {
        GeoResults<GeoLocation<String>> found = redis.opsForGeo().radius(GEO_KEY,
                new Circle(new Point(center.lng(), center.lat()), new Distance(radiusM, DistanceUnit.METERS)),
                GeoRadiusCommandArgs.newGeoRadiusArgs().includeDistance().sortAscending().limit(limit));
        if (found == null || found.getContent().isEmpty()) {
            return List.of();
        }
        List<GeoResult<GeoLocation<String>>> hits = found.getContent();
        List<Object> lastSeen = redis.executePipelined((RedisCallback<Object>) connection -> {
            StringRedisConnection c = new DefaultStringRedisConnection(connection);
            hits.forEach(h -> c.zScore(SEEN_KEY, h.getContent().getName()));
            return null;
        });
        long onlineSince = clock.millis() - offlineAfterMs;
        List<NearbyRider> online = new ArrayList<>(hits.size());
        for (int i = 0; i < hits.size(); i++) {
            Double seen = (Double) lastSeen.get(i);
            if (seen != null && seen >= onlineSince) {
                online.add(new NearbyRider(UUID.fromString(hits.get(i).getContent().getName()),
                        hits.get(i).getDistance().getValue()));
            }
        }
        return online;
    }

    /** Last known position, or null. O(1) after the hash lookup. */
    public GeoPoint position(UUID riderId) {
        List<Point> points = redis.opsForGeo().position(GEO_KEY, riderId.toString());
        if (points == null || points.isEmpty() || points.get(0) == null) {
            return null;
        }
        return new GeoPoint(points.get(0).getY(), points.get(0).getX());
    }

    public record RiderPosition(UUID riderId, GeoPoint point) {
    }

    /** For the ops map: up to `limit` online riders and their positions, in 2 round trips. */
    public List<RiderPosition> onlinePositions(int limit) {
        long since = clock.millis() - offlineAfterMs;
        Set<String> ids = redis.opsForZSet().reverseRangeByScore(SEEN_KEY, since, Double.POSITIVE_INFINITY, 0, limit);
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        List<String> idList = List.copyOf(ids);
        List<Point> points = redis.opsForGeo().position(GEO_KEY, idList.toArray(String[]::new));
        List<RiderPosition> result = new ArrayList<>(idList.size());
        for (int i = 0; i < idList.size(); i++) {
            Point p = points == null ? null : points.get(i);
            if (p != null) {
                result.add(new RiderPosition(UUID.fromString(idList.get(i)), new GeoPoint(p.getY(), p.getX())));
            }
        }
        return result;
    }

    public long onlineCount() {
        Long n = redis.opsForZSet().count(SEEN_KEY, clock.millis() - offlineAfterMs, Double.POSITIVE_INFINITY);
        return n == null ? 0 : n;
    }

    public boolean isOnline(UUID riderId) {
        Double seen = redis.opsForZSet().score(SEEN_KEY, riderId.toString());
        return seen != null && seen >= clock.millis() - offlineAfterMs;
    }

    /** Removes riders silent for longer than the offline window from both keys. Returns how many. */
    public int removeOffline() {
        long cutoff = clock.millis() - offlineAfterMs;
        Set<String> stale = redis.opsForZSet().rangeByScore(SEEN_KEY, Double.NEGATIVE_INFINITY, cutoff - 1);
        if (stale == null || stale.isEmpty()) {
            return 0;
        }
        String[] members = stale.toArray(String[]::new);
        redis.executePipelined((RedisCallback<Object>) connection -> {
            StringRedisConnection c = new DefaultStringRedisConnection(connection);
            c.zRem(GEO_KEY, members);
            c.zRem(SEEN_KEY, members);
            return null;
        });
        return members.length;
    }

    /** Active (assigned, not delivered) orders per rider, so a ping knows whom to notify without Postgres. */
    public void addActiveOrder(UUID riderId, UUID orderId) {
        redis.opsForSet().add(activeOrdersKey(riderId), orderId.toString());
    }

    public void removeActiveOrder(UUID riderId, UUID orderId) {
        redis.opsForSet().remove(activeOrdersKey(riderId), orderId.toString());
    }

    static String activeOrdersKey(UUID riderId) {
        return "rider:" + riderId + ":orders";
    }
}

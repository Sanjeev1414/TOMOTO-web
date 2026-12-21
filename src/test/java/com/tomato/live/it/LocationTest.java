package com.tomato.live.it;

import com.tomato.live.common.GeoPoint;
import com.tomato.live.location.RiderLocationStore;
import com.tomato.live.location.RiderLocationStore.NearbyRider;
import com.tomato.live.testkit.Api;
import com.tomato.live.testkit.Api.Actor;
import com.tomato.live.testkit.Api.Response;
import com.tomato.live.testkit.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class LocationTest extends IntegrationTest {

    private static final GeoPoint CENTER = new GeoPoint(12.9716, 77.5946);

    @Autowired
    RiderLocationStore store;

    private List<Actor> riders(int n) {
        JsonNode a = api.actors(n, 0, 0, CENTER.lat(), CENTER.lng());
        return java.util.stream.StreamSupport.stream(a.get("riders").spliterator(), false).map(Api::actor).toList();
    }

    private void ping(Actor rider, GeoPoint p) {
        Api.require(api.post("/api/riders/" + rider.id() + "/location", rider.token(), Map.of("lat", p.lat(), "lng", p.lng())), 202);
    }

    @Test
    void nearestRidersComeFirst() {
        List<Actor> rs = riders(3);
        ping(rs.get(0), CENTER.offsetMeters(1500, 0));
        ping(rs.get(1), CENTER.offsetMeters(200, 0));
        ping(rs.get(2), CENTER.offsetMeters(800, 0));
        List<UUID> nearest = store.findNearbyOnline(CENTER, 3000, 10).stream().map(NearbyRider::riderId).toList();
        assertThat(nearest).containsExactly(rs.get(1).id(), rs.get(2).id(), rs.get(0).id());
    }

    @Test
    void riderSilentFor60SecondsIsNotReturned() {
        List<Actor> rs = riders(2);
        clock.advance(Duration.ofSeconds(45));
        ping(rs.get(0), CENTER.offsetMeters(300, 0)); // rider 0 pings again; rider 1 stays silent
        clock.advance(Duration.ofSeconds(20));        // rider 1 is now silent for 65 s, rider 0 for 20 s
        List<UUID> online = store.findNearbyOnline(CENTER, 5000, 10).stream().map(NearbyRider::riderId).toList();
        assertThat(online).containsExactly(rs.get(0).id());
        assertThat(store.isOnline(rs.get(1).id())).isFalse();

        assertThat(store.removeOffline()).isEqualTo(1); // cleanup removes rider 1 from Redis
        assertThat(redis.opsForZSet().zCard(RiderLocationStore.GEO_KEY)).isEqualTo(1);
    }

    @Test
    void riderCannotUpdateAnotherRider() {
        List<Actor> rs = riders(2);
        Response r = api.post("/api/riders/" + rs.get(1).id() + "/location", rs.get(0).token(), Map.of("lat", 12.9, "lng", 77.5));
        assertThat(r.status()).isEqualTo(403);
    }

    @Test
    void invalidCoordinatesAre400() {
        Actor rider = riders(1).get(0);
        assertThat(api.post("/api/riders/" + rider.id() + "/location", rider.token(), Map.of("lat", 91, "lng", 77.5)).status()).isEqualTo(400);
        assertThat(api.post("/api/riders/" + rider.id() + "/location", rider.token(), Map.of("lat", 12.9)).status()).isEqualTo(400);
    }

    @Test
    void pingsDoNotWriteToPostgres() {
        Actor rider = riders(1).get(0);
        long before = jdbc.sql("SELECT xact_commit FROM pg_stat_database WHERE datname = current_database()").query(Long.class).single();
        for (int i = 0; i < 50; i++) {
            ping(rider, CENTER.offsetMeters(i * 10, 0));
        }
        long after = jdbc.sql("SELECT xact_commit FROM pg_stat_database WHERE datname = current_database()").query(Long.class).single();
        // Stats are approximate and other background reads happen, but 50 pings must not cause ~50 commits.
        assertThat(after - before).isLessThan(25);
    }
}

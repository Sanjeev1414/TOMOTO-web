package com.tomato.live.eval;

import com.tomato.live.auth.JwtService;
import com.tomato.live.auth.Role;
import com.tomato.live.auth.UserRepository;
import com.tomato.live.auth.UserRepository.NewUser;
import com.tomato.live.common.GeoPoint;
import com.tomato.live.dispatch.RiderRepository;
import com.tomato.live.eval.EvalDtos.Actor;
import com.tomato.live.eval.EvalDtos.ActorsRequest;
import com.tomato.live.eval.EvalDtos.ActorsResponse;
import com.tomato.live.eval.EvalDtos.RiderActor;
import com.tomato.live.location.RiderLocationStore;
import com.tomato.live.restaurant.RestaurantRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Creates test actors in bulk: a few batch INSERTs and one Redis pipeline, whatever the count.
 * All actors of one call share a batch_id: their orders are offered to riders of the same batch first,
 * so riders left over from an earlier test run do not steal offers.
 */
@Service
public class EvalService {

    static final Duration TOKEN_TTL = Duration.ofHours(24);
    private static final double SPREAD_M = 2000; // actors are placed within ~2 km of "near"
    private static final int PREP_MINUTES = 10;

    private final UserRepository users;
    private final RestaurantRepository restaurants;
    private final RiderRepository riders;
    private final RiderLocationStore locations;
    private final JwtService jwt;

    public EvalService(UserRepository users, RestaurantRepository restaurants, RiderRepository riders,
                       RiderLocationStore locations, JwtService jwt) {
        this.users = users;
        this.restaurants = restaurants;
        this.riders = riders;
        this.locations = locations;
        this.jwt = jwt;
    }

    @Transactional
    public ActorsResponse create(ActorsRequest req) {
        UUID batchId = UUID.randomUUID();
        GeoPoint near = new GeoPoint(req.near().lat(), req.near().lng());
        int capacity = req.riderCapacity() == null ? 2 : req.riderCapacity();
        String tag = batchId.toString().substring(0, 8);

        List<NewUser> newUsers = new ArrayList<>();
        List<UUID> riderIds = makeUsers(newUsers, Role.RIDER, count(req.riders()), near, batchId, "Rider " + tag);
        List<UUID> restaurantIds = makeUsers(newUsers, Role.RESTAURANT, count(req.restaurants()), near, batchId, "Restaurant " + tag);
        List<UUID> customerIds = makeUsers(newUsers, Role.CUSTOMER, count(req.customers()), near, batchId, "Customer " + tag);

        users.insertAll(newUsers);
        restaurants.insertAllWithDefaultMenu(restaurantIds, PREP_MINUTES);
        riders.insertAll(riderIds, capacity, batchId);

        // Eval riders start online, placed near the given point. Written inside the request so a Redis
        // failure fails the call (and rolls back the rows). A rollback after this leaves only harmless
        // Redis entries: matching always requires the rider row in Postgres.
        List<GeoPoint> riderPoints = newUsers.stream().filter(u -> u.role() == Role.RIDER)
                .map(u -> new GeoPoint(u.lat(), u.lng())).toList();
        locations.saveAll(riderIds, riderPoints);

        return new ActorsResponse(batchId,
                riderIds.stream().map(id -> new RiderActor(id, jwt.issue(id, Role.RIDER, TOKEN_TTL), capacity)).toList(),
                tokens(restaurantIds, Role.RESTAURANT),
                tokens(customerIds, Role.CUSTOMER));
    }

    private List<UUID> makeUsers(List<NewUser> sink, Role role, int count, GeoPoint near, UUID batchId, String name) {
        List<UUID> ids = new ArrayList<>(count);
        ThreadLocalRandom random = ThreadLocalRandom.current();
        for (int i = 0; i < count; i++) {
            UUID id = UUID.randomUUID();
            GeoPoint p = near.offsetMeters(random.nextDouble(-SPREAD_M, SPREAD_M), random.nextDouble(-SPREAD_M, SPREAD_M));
            sink.add(new NewUser(id, role, null, null, name + " #" + (i + 1), p.lat(), p.lng(), batchId));
            ids.add(id);
        }
        return ids;
    }

    private List<Actor> tokens(List<UUID> ids, Role role) {
        return ids.stream().map(id -> new Actor(id, jwt.issue(id, role, TOKEN_TTL))).toList();
    }

    private static int count(Integer n) {
        return n == null ? 0 : n;
    }
}

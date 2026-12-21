package com.tomato.live.dispatch;

import com.tomato.live.dispatch.DispatchMatcher.Match;
import com.tomato.live.dispatch.RiderRepository.RiderState;
import com.tomato.live.location.RiderLocationStore.NearbyRider;
import com.tomato.live.order.Order;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Writes "why this rider?" for each dispatch attempt: the riders considered, their distance,
 * and why each one ahead of the chosen rider was skipped. Explains at most 10 candidates.
 */
@Component
public class DecisionLog {

    static final int MAX_EXPLAINED = 10;

    private final DecisionRepository decisions;
    private final RiderRepository riders;
    private final OfferRepository offers;
    private final ObjectMapper json;

    public DecisionLog(DecisionRepository decisions, RiderRepository riders, OfferRepository offers, ObjectMapper json) {
        this.decisions = decisions;
        this.riders = riders;
        this.offers = offers;
        this.json = json;
    }

    public void offered(Order order, Match match, UUID offerId, int radiusM) {
        decisions.insert(order.id(), offerId, match.riderId(), radiusM, "OFFERED", explain(order, match));
    }

    public void noRider(Order order, Match match, int radiusM) {
        decisions.insert(order.id(), null, null, radiusM, "NO_RIDER_AVAILABLE", explain(order, match));
    }

    private String explain(Order order, Match match) {
        List<NearbyRider> shown = match.candidates().subList(0, Math.min(MAX_EXPLAINED, match.candidates().size()));
        Map<UUID, RiderState> states = riders.snapshot(shown.stream().map(NearbyRider::riderId).toList()).stream()
                .collect(Collectors.toMap(RiderState::id, Function.identity()));
        Set<UUID> recentlyOffered = offers.recentlyOfferedRiders(order.id());
        List<Map<String, Object>> rows = new ArrayList<>(shown.size());
        for (NearbyRider candidate : shown) {
            RiderState state = states.get(candidate.riderId());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("rider_id", candidate.riderId());
            row.put("distance_m", Math.round(candidate.distanceM()));
            row.put("load", state == null ? null : state.load());
            row.put("capacity", state == null ? null : state.capacity());
            row.put("reason", reason(order, match, candidate, state, recentlyOffered));
            rows.add(row);
        }
        return json.writeValueAsString(Map.of("online_nearby", match.candidates().size(), "candidates", rows));
    }

    private static String reason(Order order, Match match, NearbyRider candidate, RiderState state, Set<UUID> recentlyOffered) {
        if (candidate.riderId().equals(match.riderId())) {
            return "chosen";
        }
        if (state == null) {
            return "skipped: not a registered rider";
        }
        if (recentlyOffered.contains(candidate.riderId())) {
            return "skipped: already offered this order recently (ignored or rejected it)";
        }
        if (state.load() >= state.capacity()) {
            return "skipped: at capacity";
        }
        if (!Objects.equals(state.batchId(), order.batchId())) {
            return "lower priority: from a different test batch";
        }
        return match.found() ? "lower priority: farther, or not on the same route as the chosen rider"
                : "skipped: row was locked by another worker";
    }
}

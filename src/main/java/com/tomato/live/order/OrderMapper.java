package com.tomato.live.order;

import com.tomato.live.common.GeoPoint;
import com.tomato.live.location.RiderLocationStore;
import com.tomato.live.order.OrderDtos.Eta;
import com.tomato.live.order.OrderDtos.ItemLine;
import com.tomato.live.order.OrderDtos.LatLng;
import com.tomato.live.order.OrderDtos.OrderResponse;
import com.tomato.live.tracking.EtaCalculator;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.util.List;

/** Table row -> API response. Adds the rider's live position (Redis) and the ETA. */
@Component
public class OrderMapper {

    private static final TypeReference<List<ItemLine>> ITEM_LIST = new TypeReference<>() {
    };

    private final ObjectMapper json;
    private final RiderLocationStore locations;
    private final Clock clock;

    public OrderMapper(ObjectMapper json, RiderLocationStore locations, Clock clock) {
        this.json = json;
        this.locations = locations;
        this.clock = clock;
    }

    public String itemsToJson(List<ItemLine> items) {
        return json.writeValueAsString(items);
    }

    public List<ItemLine> itemsFromJson(String itemsJson) {
        return json.readValue(itemsJson, ITEM_LIST);
    }

    public OrderResponse toResponse(Order o) {
        GeoPoint riderPos = o.riderId() != null && !o.status().isTerminal() ? locations.position(o.riderId()) : null;
        Eta eta = EtaCalculator.estimate(EtaCalculator.EtaInput.of(o), riderPos, clock.instant());
        return new OrderResponse(
                o.id(), o.status().name(), o.total(), "INR", o.paid(),
                o.customerId(), o.restaurantId(), o.riderId(),
                json.readValue(o.itemsJson(), ITEM_LIST),
                latLng(o.pickup()), latLng(o.drop()), latLng(riderPos), eta,
                o.createdAt(), o.paidAt(), o.acceptedAt(), o.readyAt(), o.firstOfferAt(),
                o.assignedAt(), o.pickedUpAt(), o.deliveredAt(), o.cancelledAt(),
                o.bill().subtotal(), o.bill().discount(), o.bill().deliveryFee(), o.bill().taxes(), o.bill().couponCode());
    }

    private static LatLng latLng(GeoPoint p) {
        return p == null ? null : new LatLng(p.lat(), p.lng());
    }
}

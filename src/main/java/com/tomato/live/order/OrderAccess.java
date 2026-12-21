package com.tomato.live.order;

import com.tomato.live.auth.CurrentUser;
import com.tomato.live.common.ApiException;
import com.tomato.live.dispatch.OfferRepository;
import org.springframework.stereotype.Component;

/**
 * "Is this YOUR order?" An order can be seen by its customer, its restaurant, its assigned rider,
 * a rider who currently holds an offer for it, and admins. Everyone else gets 403.
 */
@Component
public class OrderAccess {

    private final OfferRepository offers;

    public OrderAccess(OfferRepository offers) {
        this.offers = offers;
    }

    public void requireCanView(Order order, CurrentUser user) {
        if (!canView(order, user)) {
            throw ApiException.forbidden("This order does not belong to you");
        }
    }

    public boolean canView(Order order, CurrentUser user) {
        return switch (user.role()) {
            case ADMIN -> true;
            case CUSTOMER -> order.customerId().equals(user.id());
            case RESTAURANT -> order.restaurantId().equals(user.id());
            case RIDER -> user.id().equals(order.riderId()) || offers.riderHasLiveOffer(order.id(), user.id());
        };
    }
}

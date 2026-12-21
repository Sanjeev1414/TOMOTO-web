package com.tomato.live.order;

import com.tomato.live.auth.CurrentUser;
import com.tomato.live.auth.Role;
import com.tomato.live.auth.UserRepository;
import com.tomato.live.common.ApiException;
import com.tomato.live.common.GeoPoint;
import com.tomato.live.dispatch.DispatchLifecycle;
import com.tomato.live.order.OrderDtos.CreateOrderRequest;
import com.tomato.live.order.OrderDtos.ItemLine;
import com.tomato.live.order.OrderDtos.StatusChangeRequest;
import com.tomato.live.order.OrderStateMachine.Transition;
import com.tomato.live.restaurant.Restaurant;
import com.tomato.live.restaurant.RestaurantRepository;
import com.tomato.live.tracking.TrackingEvent;
import com.tomato.live.tracking.TrackingPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/** Business rules for orders: create (idempotent), read, and change status (state machine). */
@Service
public class OrderService {

    public record CreateResult(Order order, boolean created) {
    }

    private static final Pattern IDEMPOTENCY_KEY = Pattern.compile("[\\x21-\\x7E]{1,128}"); // printable ASCII
    /** No drop point given and no home address: deliver ~1.5 km from the restaurant (see DECISIONS.md). */
    private static final double DEFAULT_DROP_OFFSET_M = 1500;

    private final OrderRepository orders;
    private final RestaurantRepository restaurants;
    private final UserRepository users;
    private final OrderMapper mapper;
    private final OrderAccess access;
    private final DispatchLifecycle dispatch;
    private final TrackingPublisher tracking;
    private final Clock clock;

    public OrderService(OrderRepository orders, RestaurantRepository restaurants, UserRepository users,
                        OrderMapper mapper, OrderAccess access, DispatchLifecycle dispatch,
                        TrackingPublisher tracking, Clock clock) {
        this.orders = orders;
        this.restaurants = restaurants;
        this.users = users;
        this.mapper = mapper;
        this.access = access;
        this.dispatch = dispatch;
        this.tracking = tracking;
        this.clock = clock;
    }

    /**
     * Same key + same body -> the original order (created=false).
     * Same key + different body -> 409. The unique constraint makes this safe under parallel requests.
     */
    @Transactional
    public CreateResult create(CurrentUser customer, String idempotencyKey, CreateOrderRequest req) {
        if (idempotencyKey == null || !IDEMPOTENCY_KEY.matcher(idempotencyKey).matches()) {
            throw ApiException.badRequest("IDEMPOTENCY_KEY_REQUIRED", "Idempotency-Key header must be 1-128 printable characters");
        }
        String hash = RequestHash.of(req);
        var existing = orders.findByCustomerAndKey(customer.id(), idempotencyKey);
        if (existing.isPresent()) {
            return replay(existing.get(), hash);
        }
        Restaurant restaurant = restaurants.findById(req.restaurantId())
                .orElseThrow(() -> ApiException.notFound("RESTAURANT_NOT_FOUND", "Restaurant not found"));
        List<ItemLine> lines = OrderPricing.price(req.items(), restaurants.menu(restaurant.id()));
        BigDecimal total = OrderPricing.total(lines);
        var customerRow = users.findById(customer.id()).orElseThrow(
                () -> ApiException.unauthorized("INVALID_TOKEN", "Customer account no longer exists"));
        GeoPoint drop = dropPoint(req, customerRow, restaurant);

        var inserted = orders.insertIfKeyUnused(new OrderRepository.NewOrder(UUID.randomUUID(), customer.id(),
                restaurant.id(), total, mapper.itemsToJson(lines), restaurant.location(), drop,
                restaurant.prepMinutes(), customerRow.batchId(), restaurant.demo(), idempotencyKey, hash,
                new Order.Bill(total, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, null)));
        if (inserted.isEmpty()) {
            // Lost the race to a parallel request with the same key: it has committed by now.
            return replay(orders.findByCustomerAndKey(customer.id(), idempotencyKey).orElseThrow(), hash);
        }
        Order order = inserted.get();
        orders.insertEvent(order.id(), null, OrderStatus.PLACED.name(), customer.id(), Role.CUSTOMER, null);
        tracking.publishAfterCommit(TrackingEvent.status(order.id(), OrderStatus.PLACED.name(), null, clock.instant()));
        return new CreateResult(order, true);
    }

    /**
     * Checkout from the cart. Called by CartService inside ITS transaction (cart row locked).
     * Same table, same idempotency key rule, same PLACED event and tracking publish as create().
     * A repeated key returns the original order (the cart is already empty by then, so no body check).
     */
    public CreateResult placeFromCart(CurrentUser customer, String idempotencyKey, Restaurant restaurant,
                                      List<ItemLine> lines, Order.Bill bill, BigDecimal total, GeoPoint drop) {
        if (idempotencyKey == null || !IDEMPOTENCY_KEY.matcher(idempotencyKey).matches()) {
            throw ApiException.badRequest("IDEMPOTENCY_KEY_REQUIRED", "Idempotency-Key header must be 1-128 printable characters");
        }
        var existing = orders.findByCustomerAndKey(customer.id(), idempotencyKey);
        if (existing.isPresent()) {
            return new CreateResult(existing.get(), false);
        }
        var customerRow = users.findById(customer.id()).orElseThrow();
        Order order = orders.insertIfKeyUnused(new OrderRepository.NewOrder(UUID.randomUUID(), customer.id(),
                        restaurant.id(), total, mapper.itemsToJson(lines), restaurant.location(), drop,
                        restaurant.prepMinutes(), customerRow.batchId(), restaurant.demo(), idempotencyKey,
                        "cart:" + idempotencyKey, bill))
                .orElseThrow(() -> ApiException.conflict("CONFLICT", "Order with this key is being created"));
        orders.insertEvent(order.id(), null, OrderStatus.PLACED.name(), customer.id(), Role.CUSTOMER, "from cart");
        tracking.publishAfterCommit(TrackingEvent.status(order.id(), OrderStatus.PLACED.name(), null, clock.instant()));
        return new CreateResult(order, true);
    }

    public Order get(CurrentUser user, UUID orderId) {
        Order order = orders.findById(orderId).orElseThrow(OrderService::orderNotFound);
        access.requireCanView(order, user);
        return order;
    }

    /**
     * Every status change: lock the order row (FOR UPDATE), check the state machine table, check the
     * caller owns the order, apply side effects, record an order_event, all in ONE transaction.
     * Tracking events go out only after commit.
     */
    @Transactional
    public Order changeStatus(CurrentUser user, UUID orderId, StatusChangeRequest req) {
        OrderStatus to = parseStatus(req.status());
        Order order = orders.lockById(orderId).orElseThrow(OrderService::orderNotFound);
        access.requireCanView(order, user);
        Transition transition = OrderStateMachine.find(order.status(), to).orElseThrow(() ->
                ApiException.conflict("ILLEGAL_TRANSITION", "Cannot move an order from " + order.status() + " to " + to,
                        Map.of("from", order.status().name(), "to", to.name())));
        if (!transition.allowedRoles().contains(user.role())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ROLE_NOT_ALLOWED",
                    "Role " + user.role() + " cannot move an order to " + to,
                    Map.of("allowed_roles", transition.allowedRoles().stream().map(Enum::name).sorted().toList()));
        }
        requireOwnership(order, user);
        if (to == OrderStatus.ACCEPTED && !order.paid()) {
            throw ApiException.conflict("PAYMENT_REQUIRED", "The order cannot be accepted before payment succeeds");
        }

        orders.updateStatus(order.id(), to);
        switch (to) {
            case READY -> dispatch.onReady(order);
            case DELIVERED -> dispatch.onDelivered(order);
            case CANCELLED -> dispatch.onCancelled(order);
            default -> { /* ACCEPTED, PICKED_UP: no dispatch side effect */ }
        }
        orders.insertEvent(order.id(), order.status(), to.name(), user.id(), user.role(), req.reason());
        tracking.publishAfterCommit(TrackingEvent.status(order.id(), to.name(), order.riderId(), clock.instant()));
        return orders.findById(order.id()).orElseThrow();
    }

    /** "My orders": 50 newest, item summary like "2 x Masala Dosa, 1 x Filter Coffee". */
    public List<Map<String, Object>> myOrders(CurrentUser user) {
        if (!user.is(Role.CUSTOMER)) {
            throw ApiException.forbidden("Only customers have an order history");
        }
        return orders.cardsForCustomer(user.id(), 50).stream().map(c -> {
            List<ItemLine> lines = mapper.itemsFromJson(c.itemsJson());
            String summary = lines.stream().map(l -> l.quantity() + " x " + l.name())
                    .reduce((a, b) -> a + ", " + b).orElse("");
            Map<String, Object> row = new java.util.LinkedHashMap<>();
            row.put("id", c.id());
            row.put("status", c.status());
            row.put("total", c.total());
            row.put("paid", c.paid());
            row.put("created_at", c.createdAt());
            row.put("delivered_at", c.deliveredAt());
            row.put("restaurant", Map.of("id", c.restaurantId(), "name", c.restaurantName(),
                    "emoji", c.restaurantEmoji() == null ? "🍽️" : c.restaurantEmoji()));
            row.put("item_summary", summary);
            row.put("item_count", lines.stream().mapToInt(ItemLine::quantity).sum());
            return row;
        }).toList();
    }

    public List<OrderRepository.OrderEvent> timeline(CurrentUser user, UUID orderId) {
        get(user, orderId);
        return orders.timeline(orderId);
    }

    private CreateResult replay(Order existing, String hash) {
        if (!existing.requestHash().equals(hash)) {
            throw ApiException.conflict("IDEMPOTENCY_KEY_REUSED",
                    "This Idempotency-Key was already used with a different request body",
                    Map.of("order_id", existing.id()));
        }
        return new CreateResult(existing, false);
    }

    /** Restaurant: only its own orders. Rider: only the order assigned to them. */
    private static void requireOwnership(Order order, CurrentUser user) {
        boolean owns = switch (user.role()) {
            case ADMIN -> true;
            case CUSTOMER -> order.customerId().equals(user.id());
            case RESTAURANT -> order.restaurantId().equals(user.id());
            case RIDER -> user.id().equals(order.riderId());
        };
        if (!owns) {
            throw ApiException.forbidden(user.is(Role.RIDER)
                    ? "Only the rider assigned to this order can update it"
                    : "This order does not belong to you");
        }
    }

    private static GeoPoint dropPoint(CreateOrderRequest req, UserRepository.UserRow customer, Restaurant restaurant) {
        if (req.dropoff() != null) {
            return new GeoPoint(req.dropoff().lat(), req.dropoff().lng());
        }
        if (customer.lat() != null && customer.lng() != null) {
            return new GeoPoint(customer.lat(), customer.lng());
        }
        return restaurant.location().offsetMeters(DEFAULT_DROP_OFFSET_M, 0);
    }

    private static OrderStatus parseStatus(String raw) {
        String normalized = raw.trim().toUpperCase(Locale.ROOT).replace(' ', '_').replace('-', '_');
        if (normalized.equals("CANCELED")) {
            normalized = "CANCELLED";
        }
        try {
            return OrderStatus.valueOf(normalized);
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("INVALID_STATUS", "Unknown status '" + raw + "'");
        }
    }

    static ApiException orderNotFound() {
        return ApiException.notFound("ORDER_NOT_FOUND", "Order not found");
    }
}

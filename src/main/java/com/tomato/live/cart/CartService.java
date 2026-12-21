package com.tomato.live.cart;

import com.tomato.live.auth.CurrentUser;
import com.tomato.live.cart.BillCalculator.Bill;
import com.tomato.live.cart.BillCalculator.Coupon;
import com.tomato.live.cart.CartDtos.Cart;
import com.tomato.live.cart.CartDtos.CartLine;
import com.tomato.live.cart.CartDtos.CouponView;
import com.tomato.live.cart.CartDtos.DeliverTo;
import com.tomato.live.cart.CartDtos.RestaurantRef;
import com.tomato.live.cart.CartRepository.CartRow;
import com.tomato.live.cart.CartRepository.ItemRow;
import com.tomato.live.common.ApiException;
import com.tomato.live.common.GeoPoint;
import com.tomato.live.demo.DemoAutomation;
import com.tomato.live.order.Order;
import com.tomato.live.order.OrderDtos.ItemLine;
import com.tomato.live.order.OrderRepository;
import com.tomato.live.order.OrderService;
import com.tomato.live.profile.ProfileDtos.Profile;
import com.tomato.live.profile.ProfileRepository;
import com.tomato.live.restaurant.Restaurant;
import com.tomato.live.restaurant.RestaurantRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Server-side cart: one per customer, one restaurant at a time. The bill is always recomputed on the
 * server from current menu prices (O(items)); the client never sends a price or a total.
 */
@Service
public class CartService {

    static final int MAX_LINES = 30;

    private final CartRepository carts;
    private final RestaurantRepository restaurants;
    private final ProfileRepository profiles;
    private final OrderRepository orders;
    private final OrderService orderService;
    private final DemoAutomation demo;

    public CartService(CartRepository carts, RestaurantRepository restaurants, ProfileRepository profiles,
                       OrderRepository orders, OrderService orderService, DemoAutomation demo) {
        this.demo = demo;
        this.carts = carts;
        this.restaurants = restaurants;
        this.profiles = profiles;
        this.orders = orders;
        this.orderService = orderService;
    }

    public Cart view(CurrentUser user) {
        return carts.find(user.id()).map(row -> build(user, row)).orElse(Cart.empty());
    }

    @Transactional
    public Cart setItem(CurrentUser user, UUID menuItemId, int quantity, boolean replace) {
        UUID itemRestaurant = carts.restaurantOfAvailableItem(menuItemId)
                .orElseThrow(() -> ApiException.notFound("ITEM_NOT_FOUND", "This item is not available"));
        CartRow cart = carts.lock(user.id()).orElse(null);
        if (cart != null && !cart.restaurantId().equals(itemRestaurant)) {
            if (!replace) {
                throw ApiException.conflict("CART_OTHER_RESTAURANT",
                        "Your cart has items from another restaurant. Start a new cart?",
                        Map.of("cart_restaurant_id", cart.restaurantId()));
            }
            carts.delete(user.id());
            cart = null;
        }
        if (quantity == 0) {
            if (cart != null) {
                carts.removeItem(user.id(), menuItemId);
                if (carts.items(user.id()).isEmpty()) {
                    carts.delete(user.id()); // last item removed: no empty carts lying around
                }
            }
            return view(user);
        }
        if (cart == null) {
            carts.create(user.id(), itemRestaurant);
        } else if (carts.items(user.id()).size() >= MAX_LINES) {
            throw ApiException.badRequest("CART_FULL", "A cart can hold at most " + MAX_LINES + " different items");
        }
        carts.setQuantity(user.id(), menuItemId, quantity);
        return view(user);
    }

    @Transactional
    public Cart clear(CurrentUser user) {
        carts.delete(user.id());
        return Cart.empty();
    }

    @Transactional
    public Cart applyCoupon(CurrentUser user, String rawCode) {
        String code = rawCode.trim().toUpperCase(Locale.ROOT);
        Coupon coupon = carts.coupon(code)
                .orElseThrow(() -> ApiException.badRequest("INVALID_COUPON", "This coupon code does not exist"));
        CartRow cart = carts.lock(user.id())
                .orElseThrow(() -> ApiException.badRequest("CART_EMPTY", "Add items before applying a coupon"));
        String why = BillCalculator.whyNot(coupon, subtotal(carts.items(user.id())), orders.hasPreviousOrder(user.id()));
        if (why != null) {
            throw ApiException.conflict("COUPON_NOT_APPLICABLE", why);
        }
        carts.setCoupon(user.id(), coupon.code());
        return build(user, new CartRow(cart.restaurantId(), coupon.code()));
    }

    @Transactional
    public Cart removeCoupon(CurrentUser user) {
        carts.setCoupon(user.id(), null);
        return view(user);
    }

    public List<CouponView> coupons(CurrentUser user) {
        BigDecimal subtotal = subtotal(carts.items(user.id()));
        boolean previous = orders.hasPreviousOrder(user.id());
        return carts.activeCoupons().stream().map(c -> {
            String why = BillCalculator.whyNot(c, subtotal, previous);
            return new CouponView(c.code(), c.title(), carts.couponDescription(c.code()), why == null,
                    why == null ? "Applicable on your cart" : why);
        }).toList();
    }

    /**
     * Place the order. One transaction with the cart row locked, so a double tap cannot create two orders
     * (the second call finds the same Idempotency-Key, or an empty cart).
     */
    @Transactional
    public OrderService.CreateResult checkout(CurrentUser user, String idempotencyKey) {
        // Lock FIRST, then look for the key: a parallel tap waits here, and once the first tap commits
        // it sees that order (READ COMMITTED: each statement sees the latest commits) and replays it.
        var lockedCart = carts.lock(user.id());
        var replay = idempotencyKey == null ? null : orders.findByCustomerAndKey(user.id(), idempotencyKey).orElse(null);
        if (replay != null) {
            return new OrderService.CreateResult(replay, false);
        }
        CartRow cart = lockedCart.orElseThrow(() -> ApiException.badRequest("CART_EMPTY", "Your cart is empty"));
        List<ItemRow> items = carts.items(user.id());
        if (items.isEmpty()) {
            throw ApiException.badRequest("CART_EMPTY", "Your cart is empty");
        }
        if (items.stream().anyMatch(i -> !i.available())) {
            throw ApiException.conflict("ITEM_UNAVAILABLE", "Some items are no longer available. Please remove them.");
        }
        Profile profile = profiles.find(user.id()).orElseThrow();
        if (profile.address() == null) {
            throw ApiException.badRequest("ADDRESS_REQUIRED", "Add a delivery address first");
        }
        Restaurant restaurant = restaurants.findById(cart.restaurantId()).orElseThrow();
        GeoPoint drop = new GeoPoint(profile.address().lat(), profile.address().lng());
        Bill bill = bill(user, cart, items, restaurant, drop);
        boolean couponApplied = bill.coupon() != null && bill.coupon().applied();
        List<ItemLine> lines = items.stream().map(i -> new ItemLine(i.menuItemId(), i.name(), i.quantity(),
                i.unitPrice(), i.unitPrice().multiply(BigDecimal.valueOf(i.quantity())))).toList();
        var result = orderService.placeFromCart(user, idempotencyKey, restaurant, lines,
                new Order.Bill(bill.subtotal(), bill.discount(), bill.deliveryFee(), bill.taxes(),
                        couponApplied ? bill.coupon().code() : null),
                bill.total(), drop);
        carts.delete(user.id());
        if (restaurant.demo()) {
            demo.wake(); // demo kitchens and riders start playing this order
        }
        return result;
    }

    private Cart build(CurrentUser user, CartRow row) {
        List<ItemRow> items = carts.items(user.id());
        if (items.isEmpty()) {
            return Cart.empty();
        }
        Restaurant restaurant = restaurants.findById(row.restaurantId()).orElseThrow();
        Profile profile = profiles.find(user.id()).orElse(null);
        GeoPoint drop = profile != null && profile.address() != null
                ? new GeoPoint(profile.address().lat(), profile.address().lng()) : restaurant.location();
        List<CartLine> lines = items.stream().map(i -> new CartLine(i.menuItemId(), i.name(), i.emoji(), i.veg(),
                i.unitPrice(), i.quantity(), i.unitPrice().multiply(BigDecimal.valueOf(i.quantity())), i.available()))
                .toList();
        var ref = restaurants.catalogRef(restaurant.id());
        return new Cart(new RestaurantRef(restaurant.id(), restaurant.name(), ref.emoji(), ref.area()), lines,
                items.stream().mapToInt(ItemRow::quantity).sum(), bill(user, row, items, restaurant, drop),
                profile == null || profile.address() == null ? null
                        : new DeliverTo(profile.address().label(), profile.address().line(), profile.address().area()),
                profile != null && profile.address() != null && items.stream().allMatch(ItemRow::available));
    }

    private Bill bill(CurrentUser user, CartRow row, List<ItemRow> items, Restaurant restaurant, GeoPoint drop) {
        Coupon coupon = row.couponCode() == null ? null : carts.coupon(row.couponCode()).orElse(null);
        return BillCalculator.calculate(subtotal(items), restaurant.location().distanceTo(drop), coupon,
                coupon != null && orders.hasPreviousOrder(user.id()));
    }

    private static BigDecimal subtotal(List<ItemRow> items) {
        return items.stream().map(i -> i.unitPrice().multiply(BigDecimal.valueOf(i.quantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}

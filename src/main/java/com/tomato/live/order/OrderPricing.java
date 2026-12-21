package com.tomato.live.order;

import com.tomato.live.order.OrderDtos.ItemLine;
import com.tomato.live.order.OrderDtos.ItemRequest;
import com.tomato.live.restaurant.MenuItem;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * The server calculates the total from ITS menu prices. A price sent by the client is ignored,
 * so nobody can order a pizza for 1 rupee. Money is BigDecimal, never double.
 * Time O(items + menu), space O(menu).
 */
public final class OrderPricing {

    /** Price for an item the menu does not know (the brief does not define menus; see DECISIONS.md). */
    static final BigDecimal UNKNOWN_ITEM_PRICE = new BigDecimal("149.00");

    private OrderPricing() {
    }

    public static List<ItemLine> price(List<ItemRequest> requested, List<MenuItem> menu) {
        Map<UUID, MenuItem> byId = new HashMap<>();
        Map<String, MenuItem> byName = new HashMap<>();
        for (MenuItem m : menu) {
            byId.put(m.id(), m);
            byName.put(m.name().toLowerCase(Locale.ROOT), m);
        }
        if (requested == null || requested.isEmpty()) {
            MenuItem first = menu.isEmpty() ? null : menu.get(0);
            return List.of(first == null
                    ? line(null, "Chef's special", 1, UNKNOWN_ITEM_PRICE)
                    : line(first.id(), first.name(), 1, first.price()));
        }
        List<ItemLine> lines = new ArrayList<>(requested.size());
        for (ItemRequest item : requested) {
            int qty = item.quantity() == null ? 1 : item.quantity();
            MenuItem match = item.menuItemId() != null ? byId.get(item.menuItemId()) : null;
            if (match == null && item.name() != null) {
                match = byName.get(item.name().trim().toLowerCase(Locale.ROOT));
            }
            lines.add(match != null
                    ? line(match.id(), match.name(), qty, match.price())
                    : line(null, item.name() == null || item.name().isBlank() ? "Item" : item.name().trim(), qty,
                    UNKNOWN_ITEM_PRICE));
        }
        return lines;
    }

    public static BigDecimal total(List<ItemLine> lines) {
        return lines.stream().map(ItemLine::lineTotal).reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
    }

    private static ItemLine line(UUID id, String name, int qty, BigDecimal unitPrice) {
        BigDecimal lineTotal = unitPrice.multiply(BigDecimal.valueOf(qty)).setScale(2, RoundingMode.HALF_UP);
        return new ItemLine(id, name, qty, unitPrice.setScale(2, RoundingMode.HALF_UP), lineTotal);
    }
}

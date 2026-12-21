package com.tomato.live.catalog;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** JSON shapes of the catalog (the "shop window"). Never table rows. */
public final class CatalogDtos {

    private CatalogDtos() {
    }

    /** One card in the restaurant list. */
    public record RestaurantCard(UUID id, String name, String cuisine, String area, BigDecimal rating,
                                 Integer costForTwo, String emoji, boolean pureVeg, long distanceM,
                                 int deliveryMinutes, boolean demo) {
    }

    public record MenuItemView(UUID id, String name, String description, BigDecimal price, boolean veg,
                               String emoji) {
    }

    /** One category of the menu, e.g. "Starters" with its items. */
    public record MenuSection(String category, List<MenuItemView> items) {
    }

    public record RestaurantDetail(RestaurantCard restaurant, double lat, double lng, int prepMinutes,
                                   List<MenuSection> menu) {
    }
}

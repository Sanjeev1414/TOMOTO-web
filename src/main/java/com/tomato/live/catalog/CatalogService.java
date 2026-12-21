package com.tomato.live.catalog;

import com.tomato.live.catalog.CatalogDtos.MenuItemView;
import com.tomato.live.catalog.CatalogDtos.MenuSection;
import com.tomato.live.catalog.CatalogDtos.RestaurantCard;
import com.tomato.live.catalog.CatalogDtos.RestaurantDetail;
import com.tomato.live.catalog.CatalogRepository.CategorisedItem;
import com.tomato.live.catalog.CatalogRepository.RestaurantRow;
import com.tomato.live.common.ApiException;
import com.tomato.live.tracking.EtaCalculator;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Builds the restaurant list and the menu page. */
@Service
public class CatalogService {

    /** Where the app starts when the client sends no location: Indiranagar, Bengaluru (the demo area). */
    public static final double DEFAULT_LAT = 12.9719;
    public static final double DEFAULT_LNG = 77.6412;
    static final double MAX_DISTANCE_M = 15_000;

    private final CatalogRepository catalog;

    public CatalogService(CatalogRepository catalog) {
        this.catalog = catalog;
    }

    public List<RestaurantCard> nearby(Double lat, Double lng, String cuisine, boolean vegOnly, int limit) {
        String cuisineFilter = cuisine == null || cuisine.isBlank() ? null : cuisine.trim().toLowerCase(Locale.ROOT);
        return catalog.nearby(orDefault(lat, DEFAULT_LAT), orDefault(lng, DEFAULT_LNG), cuisineFilter, vegOnly,
                        MAX_DISTANCE_M, limit)
                .stream().map(CatalogService::card).toList();
    }

    public RestaurantDetail detail(UUID id, Double lat, Double lng) {
        RestaurantRow row = catalog.find(id, orDefault(lat, DEFAULT_LAT), orDefault(lng, DEFAULT_LNG))
                .orElseThrow(() -> ApiException.notFound("RESTAURANT_NOT_FOUND", "Restaurant not found"));
        return new RestaurantDetail(card(row), row.lat(), row.lng(), row.prepMinutes(), group(catalog.menu(id)));
    }

    /** Groups items by category, keeping menu order. One pass: O(items). */
    static List<MenuSection> group(List<CategorisedItem> items) {
        Map<String, List<MenuItemView>> sections = new LinkedHashMap<>();
        for (CategorisedItem ci : items) {
            sections.computeIfAbsent(ci.category(), k -> new ArrayList<>()).add(ci.item());
        }
        List<MenuSection> result = new ArrayList<>(sections.size());
        sections.forEach((category, list) -> result.add(new MenuSection(category, list)));
        return result;
    }

    /** Delivery time shown on the card = prep time + ride time (same formula as the live ETA). */
    static RestaurantCard card(RestaurantRow r) {
        double rideSeconds = r.distanceM() * EtaCalculator.ROAD_FACTOR / (EtaCalculator.AVG_SPEED_KMH * 1000 / 3600);
        int deliveryMinutes = (int) Math.round(r.prepMinutes() + rideSeconds / 60);
        return new RestaurantCard(r.id(), r.name(), r.cuisine(), r.area(), r.rating(), r.costForTwo(), r.emoji(),
                r.pureVeg(), Math.round(r.distanceM()), deliveryMinutes, r.demo());
    }

    private static double orDefault(Double value, double fallback) {
        return value == null ? fallback : value;
    }
}

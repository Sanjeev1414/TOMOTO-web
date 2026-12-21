package com.tomato.live.restaurant;

import com.tomato.live.common.ApiException;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Public menu, so clients know which menu_item_id / name to order. */
@RestController
@Tag(name = "Restaurants")
public class MenuController {

    private final RestaurantRepository restaurants;

    public MenuController(RestaurantRepository restaurants) {
        this.restaurants = restaurants;
    }

    @GetMapping("/api/restaurants/{id}/menu")
    public Map<String, List<MenuItem>> menu(@PathVariable UUID id) {
        restaurants.findById(id).orElseThrow(() -> ApiException.notFound("RESTAURANT_NOT_FOUND", "Restaurant not found"));
        return Map.of("items", restaurants.menu(id));
    }
}

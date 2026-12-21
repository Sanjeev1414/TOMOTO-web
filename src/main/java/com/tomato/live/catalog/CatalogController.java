package com.tomato.live.catalog;

import com.tomato.live.catalog.CatalogDtos.RestaurantCard;
import com.tomato.live.catalog.CatalogDtos.RestaurantDetail;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Public, read-only: anyone can browse restaurants and menus before logging in. */
@RestController
@RequestMapping("/api/restaurants")
@Tag(name = "Catalog")
public class CatalogController {

    private final CatalogService catalog;

    public CatalogController(CatalogService catalog) {
        this.catalog = catalog;
    }

    @GetMapping
    @Operation(summary = "Nearby restaurants, nearest first. Without lat/lng the demo area (Indiranagar, Bengaluru) is used.")
    public Map<String, List<RestaurantCard>> nearby(
            @RequestParam(required = false) @DecimalMin("-90") @DecimalMax("90") Double lat,
            @RequestParam(required = false) @DecimalMin("-180") @DecimalMax("180") Double lng,
            @RequestParam(required = false) @Size(max = 40) String cuisine,
            @RequestParam(name = "veg_only", defaultValue = "false") boolean vegOnly,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int limit) {
        return Map.of("restaurants", catalog.nearby(lat, lng, cuisine, vegOnly, limit));
    }

    @GetMapping("/{id}")
    @Operation(summary = "One restaurant with its menu grouped by category")
    public RestaurantDetail detail(@PathVariable UUID id,
                                   @RequestParam(required = false) @DecimalMin("-90") @DecimalMax("90") Double lat,
                                   @RequestParam(required = false) @DecimalMin("-180") @DecimalMax("180") Double lng) {
        return catalog.detail(id, lat, lng);
    }
}

package com.tomato.live.location;

import com.tomato.live.auth.CurrentUser;
import com.tomato.live.common.GeoPoint;
import com.tomato.live.location.LocationService.PingResult;
import com.tomato.live.order.OrderDtos.LatLng;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@Tag(name = "Rider location")
public class LocationController {

    private final LocationService locationService;

    public LocationController(LocationService locationService) {
        this.locationService = locationService;
    }

    @PostMapping("/api/riders/{riderId}/location")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Operation(summary = "Rider location ping (every ~5 s). Body: {\"lat\": 12.97, \"lng\": 77.59}. Riders silent for 60 s go offline.")
    public PingResult ping(@PathVariable UUID riderId, @Valid @RequestBody LatLng body, CurrentUser user) {
        return locationService.ping(user, riderId, new GeoPoint(body.lat(), body.lng()));
    }
}

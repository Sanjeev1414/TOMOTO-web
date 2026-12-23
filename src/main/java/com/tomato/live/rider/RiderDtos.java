package com.tomato.live.rider;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class RiderDtos {

    private RiderDtos() {
    }

    /** The delivery-partner form shown after the first OTP login. */
    public record OnboardingRequest(
            @NotBlank @Size(max = 100) String name,
            @NotBlank @Pattern(regexp = "(?i)bike|scooter|ev|cycle", message = "must be bike, scooter, ev or cycle")
            @JsonAlias("vehicleType") String vehicleType,
            @Size(max = 13) @JsonAlias("vehicleNumber") String vehicleNumber,
            @Size(max = 20) @JsonAlias({"licenceNumber", "license_number", "licenseNumber"}) String licenceNumber,
            @NotBlank @Size(max = 40) @JsonAlias("workArea") String workArea) {
    }

    /** licence_last4 only: the full licence number never leaves the server. */
    public record RiderProfile(UUID id, String name, String phone, boolean onboarded, String vehicleType,
                               String vehicleNumber, String licenceLast4, String workArea,
                               Double workAreaLat, Double workAreaLng, Integer capacity, int deliveredToday) {
    }

    /** An order the rider is carrying now (READY = go to the restaurant, PICKED_UP = go to the customer). */
    public record RiderTask(UUID orderId, String status, String restaurantName, String customerName,
                            String dropAddress, double pickupLat, double pickupLng, double dropLat, double dropLng,
                            BigDecimal total, int itemCount, Instant assignedAt) {
    }

    public record RiderTasks(List<RiderTask> tasks) {
    }
}

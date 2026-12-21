package com.tomato.live.profile;

import com.tomato.live.common.GeoPoint;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The Bengaluru areas we deliver to, with their centre coordinates. The SERVER owns these coordinates:
 * a client picks an area by name and cannot place itself anywhere it likes.
 * A "current location" from the phone is accepted only inside the service radius around the city centre.
 */
public final class DeliveryAreas {

    public record Area(String name, double lat, double lng) {
    }

    private static final GeoPoint CITY_CENTRE = new GeoPoint(12.9716, 77.5946);
    static final double SERVICE_RADIUS_M = 30_000;

    private static final Map<String, Area> AREAS = new LinkedHashMap<>();

    static {
        add("Indiranagar", 12.9719, 77.6412);
        add("Koramangala", 12.9352, 77.6245);
        add("HSR Layout", 12.9116, 77.6474);
        add("MG Road", 12.9756, 77.6066);
        add("Domlur", 12.9609, 77.6387);
        add("Ulsoor", 12.9817, 77.6286);
        add("Jayanagar", 12.9308, 77.5838);
        add("BTM Layout", 12.9166, 77.6101);
        add("Malleshwaram", 13.0035, 77.5710);
        add("Whitefield", 12.9698, 77.7500);
    }

    private DeliveryAreas() {
    }

    private static void add(String name, double lat, double lng) {
        AREAS.put(name.toLowerCase(), new Area(name, lat, lng));
    }

    public static List<Area> all() {
        return List.copyOf(AREAS.values());
    }

    public static Optional<Area> find(String name) {
        return name == null ? Optional.empty() : Optional.ofNullable(AREAS.get(name.trim().toLowerCase()));
    }

    public static boolean inServiceArea(GeoPoint p) {
        return CITY_CENTRE.distanceTo(p) <= SERVICE_RADIUS_M;
    }
}

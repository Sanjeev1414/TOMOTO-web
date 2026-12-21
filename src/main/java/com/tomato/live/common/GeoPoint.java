package com.tomato.live.common;

/** A latitude/longitude pair, plus the one distance formula the app uses. */
public record GeoPoint(double lat, double lng) {

    private static final double EARTH_RADIUS_M = 6_371_000;

    /** Great-circle (haversine) distance in metres. O(1). */
    public double distanceTo(GeoPoint other) {
        double dLat = Math.toRadians(other.lat - lat);
        double dLng = Math.toRadians(other.lng - lng);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat)) * Math.cos(Math.toRadians(other.lat))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 2 * EARTH_RADIUS_M * Math.asin(Math.sqrt(a));
    }

    /** A point moved by the given metres north and east. Used to place eval actors near a point. */
    public GeoPoint offsetMeters(double northM, double eastM) {
        double dLat = northM / 111_320d;
        double dLng = eastM / (111_320d * Math.cos(Math.toRadians(lat)));
        return new GeoPoint(lat + dLat, lng + dLng);
    }
}

package com.tomato.live.common;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Neon and Render give DATABASE_URL as postgresql://user:pass@host/db?sslmode=require.
 * JDBC needs jdbc:postgresql://host/db with the user and password passed separately.
 */
public record DatabaseUrl(String jdbcUrl, String username, String password) {

    public static DatabaseUrl parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalStateException("DATABASE_URL is not set");
        }
        if (raw.startsWith("jdbc:")) {
            return new DatabaseUrl(raw, null, null);
        }
        URI uri = URI.create(raw.replaceFirst("^postgres(ql)?://", "http://"));
        String user = null;
        String pass = null;
        if (uri.getRawUserInfo() != null) {
            String[] parts = uri.getRawUserInfo().split(":", 2);
            user = decode(parts[0]);
            pass = parts.length > 1 ? decode(parts[1]) : null;
        }
        int port = uri.getPort() == -1 ? 5432 : uri.getPort();
        String query = keepSupportedParams(uri.getRawQuery());
        String jdbc = "jdbc:postgresql://" + uri.getHost() + ":" + port + uri.getRawPath()
                + (query.isEmpty() ? "" : "?" + query);
        return new DatabaseUrl(jdbc, user, pass);
    }

    /** pgjdbc does not understand libpq's channel_binding; drop it, keep the rest (sslmode, ...). */
    private static String keepSupportedParams(String rawQuery) {
        if (rawQuery == null || rawQuery.isBlank()) {
            return "";
        }
        List<String> kept = new ArrayList<>();
        for (String param : rawQuery.split("&")) {
            if (!param.startsWith("channel_binding=")) {
                kept.add(param);
            }
        }
        return String.join("&", kept);
    }

    private static String decode(String value) {
        return URLDecoder.decode(value, StandardCharsets.UTF_8);
    }
}

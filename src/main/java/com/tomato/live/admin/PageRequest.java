package com.tomato.live.admin;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Page numbers for admin lists: page is 1-based, size rows per page (default 10, max 50).
 * The database returns only that page (LIMIT size OFFSET offset), plus one COUNT for the pager,
 * so memory and response size stay O(size) however big the table grows.
 */
public record PageRequest(int page, int size) {

    public static final int DEFAULT_SIZE = 10;
    public static final int MAX_SIZE = 50;

    public int offset() {
        return (page - 1) * size;
    }

    /** {"<key>": rows, "page", "size", "total", "total_pages"}; keeps the old list key so clients keep working. */
    public Map<String, Object> body(String key, List<Map<String, Object>> rows, long total) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put(key, rows);
        m.put("page", page);
        m.put("size", size);
        m.put("total", total);
        m.put("total_pages", Math.max(1, (total + size - 1) / size));
        return m;
    }
}

package com.tomato.live.common;

import java.util.Map;

/** The single error shape: {"error": {"code", "message", "details", "request_id"}}. */
public record ErrorResponse(Body error) {

    public record Body(String code, String message, Map<String, Object> details, String requestId) {
    }

    public static ErrorResponse of(String code, String message, Map<String, Object> details, String requestId) {
        return new ErrorResponse(new Body(code, message, details == null ? Map.of() : details, requestId));
    }
}

package com.tomato.live.common;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.Map;

/**
 * Writes our error JSON directly to the response. Used by code that runs before Spring MVC
 * (security 401/403 handlers, rate limit filter), where @RestControllerAdvice cannot help.
 */
@Component
public class ErrorWriter {

    private final ObjectMapper json;

    public ErrorWriter(ObjectMapper json) {
        this.json = json;
    }

    public void write(HttpServletRequest request, HttpServletResponse response, int status,
                      String code, String message, Map<String, Object> details) throws IOException {
        if (response.isCommitted()) {
            return;
        }
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        ErrorResponse body = ErrorResponse.of(code, message, details, RequestIdFilter.currentId(request));
        response.getWriter().write(json.writeValueAsString(body));
    }
}

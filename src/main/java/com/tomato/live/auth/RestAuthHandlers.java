package com.tomato.live.auth;

import com.tomato.live.common.ErrorWriter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.Map;

/**
 * 401 = "I don't know who you are" (no token, bad token, expired token).
 * 403 = "I know you, but your role cannot do this".
 * Both are written in our single error format.
 */
@Component
public class RestAuthHandlers implements AuthenticationEntryPoint, AccessDeniedHandler {

    private final ErrorWriter errorWriter;

    public RestAuthHandlers(ErrorWriter errorWriter) {
        this.errorWriter = errorWriter;
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response, AuthenticationException e)
            throws IOException {
        boolean hadToken = request.getHeader("Authorization") != null || request.getParameter("access_token") != null;
        String code = hadToken ? "INVALID_TOKEN" : "UNAUTHORIZED";
        String message = hadToken ? "Token is invalid or expired" : "A valid Bearer token is required";
        errorWriter.write(request, response, 401, code, message, Map.of());
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response, AccessDeniedException e)
            throws IOException {
        errorWriter.write(request, response, 403, "FORBIDDEN", "Your role is not allowed to do this", Map.of());
    }
}

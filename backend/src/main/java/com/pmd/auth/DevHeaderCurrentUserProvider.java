package com.pmd.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import com.pmd.common.ApiException;

import jakarta.servlet.http.HttpServletRequest;

/**
 * TEMPORARY login stand-in, active only in the {@code dev} and {@code test} profiles.
 *
 * <p>Reads the user id from the {@code X-Dev-User-Id} request header (the pages send it when
 * opened with {@code ?as=<userId>}), falling back to {@code app.dev.default-user-id}.
 * Anyone can claim to be anyone, so this must never run in production: replace it with
 * a real login-backed {@link CurrentUserProvider}.
 */
@Component
@Profile({ "dev", "test" })
public class DevHeaderCurrentUserProvider implements CurrentUserProvider {

    public static final String HEADER = "X-Dev-User-Id";

    private final HttpServletRequest request; // Spring injects a proxy that points at the current request
    private final Integer defaultUserId;

    public DevHeaderCurrentUserProvider(HttpServletRequest request,
            @Value("${app.dev.default-user-id:#{null}}") Integer defaultUserId) {
        this.request = request;
        this.defaultUserId = defaultUserId;
    }

    @Override
    public int currentUserId() {
        String header = request.getHeader(HEADER);
        if (header != null && !header.isBlank()) {
            try {
                return Integer.parseInt(header.trim());
            } catch (NumberFormatException e) {
                throw ApiException.unauthorized(HEADER + " must be a user id number");
            }
        }
        if (defaultUserId != null) {
            return defaultUserId;
        }
        throw ApiException.unauthorized("Not logged in (dev mode: add ?as=<userId> to the page URL)");
    }
}

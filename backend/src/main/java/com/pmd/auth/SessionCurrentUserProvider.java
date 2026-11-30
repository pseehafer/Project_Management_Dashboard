package com.pmd.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.pmd.common.ApiException;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

/**
 * The signed-in user is the id stored in the HTTP session by {@link AuthController} at sign-in.
 *
 * <p>For the automated tests only ({@code app.auth.header-login-enabled=true} in
 * application-test.properties), a request without a session may instead name its user in the
 * {@code X-Dev-User-Id} header. That setting is off everywhere else, because anyone could
 * claim to be anyone with it.
 */
@Component
public class SessionCurrentUserProvider implements CurrentUserProvider {

    /** Session attribute holding the signed-in user's id. */
    public static final String SESSION_USER_ID = "userId";
    public static final String HEADER = "X-Dev-User-Id";

    private final HttpServletRequest request; // Spring injects a proxy that points at the current request
    private final boolean headerLoginEnabled;

    public SessionCurrentUserProvider(HttpServletRequest request,
            @Value("${app.auth.header-login-enabled:false}") boolean headerLoginEnabled) {
        this.request = request;
        this.headerLoginEnabled = headerLoginEnabled;
    }

    @Override
    public int currentUserId() {
        HttpSession session = request.getSession(false);
        if (session != null && session.getAttribute(SESSION_USER_ID) instanceof Integer userId) {
            return userId;
        }
        if (headerLoginEnabled) {
            String header = request.getHeader(HEADER);
            if (header != null && !header.isBlank()) {
                try {
                    return Integer.parseInt(header.strip());
                } catch (NumberFormatException e) {
                    throw ApiException.unauthorized(HEADER + " must be a user id number");
                }
            }
        }
        throw ApiException.unauthorized("Please sign in");
    }
}

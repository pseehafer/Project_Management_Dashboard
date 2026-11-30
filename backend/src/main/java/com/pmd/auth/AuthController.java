package com.pmd.auth;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.pmd.user.AccountService;
import com.pmd.user.AccountViews.AuthResponse;
import com.pmd.user.AccountViews.LoginRequest;
import com.pmd.user.AccountViews.ProfileView;
import com.pmd.user.AccountViews.RegisterRequest;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

/** Create account (TC-01), sign in, sign out, and "who am I". */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AccountService accounts;
    private final CurrentUserProvider currentUser;

    public AuthController(AccountService accounts, CurrentUserProvider currentUser) {
        this.accounts = accounts;
        this.currentUser = currentUser;
    }

    /** Creates the account and signs the new user in. */
    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthResponse register(@RequestBody RegisterRequest body, HttpServletRequest request) {
        int userId = accounts.register(body);
        signIn(request, userId);
        return new AuthResponse("Account Created Successfully", accounts.profile(userId));
    }

    @PostMapping("/login")
    public AuthResponse login(@RequestBody LoginRequest body, HttpServletRequest request) {
        int userId = accounts.login(body);
        signIn(request, userId);
        return new AuthResponse("Signed in", accounts.profile(userId));
    }

    /** Ends the session. Fine to call when already signed out. */
    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
    }

    /** The signed-in user, or 401: pages call this to decide whether to send you to the sign-in page. */
    @GetMapping("/me")
    public ProfileView me() {
        return accounts.profile(currentUser.currentUserId());
    }

    /**
     * Stores the user in the session. An existing session gets a new id first, so an id someone
     * planted before sign-in is useless afterwards (session fixation).
     */
    private static void signIn(HttpServletRequest request, int userId) {
        if (request.getSession(false) != null) {
            request.changeSessionId();
        }
        request.getSession(true).setAttribute(SessionCurrentUserProvider.SESSION_USER_ID, userId);
    }
}

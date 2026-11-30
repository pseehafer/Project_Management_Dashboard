package com.pmd.user;

import java.util.Locale;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.pmd.common.ApiException;
import com.pmd.user.AccountViews.LoginRequest;
import com.pmd.user.AccountViews.ProfileView;
import com.pmd.user.AccountViews.RegisterRequest;

/** Creating accounts and checking sign-ins. Passwords are only ever stored as BCrypt hashes (NFR-3). */
@Service
public class AccountService {

    private final UserRepository users;
    private final PasswordEncoder passwords;
    /** Checked when the email doesn't exist, so that answer takes as long as a wrong password. */
    private final String dummyHash;

    public AccountService(UserRepository users, PasswordEncoder passwords) {
        this.users = users;
        this.passwords = passwords;
        this.dummyHash = passwords.encode("not-anyone's-password");
    }

    /** TC-01. @return the new user's id */
    @Transactional
    public int register(RegisterRequest request) {
        String name = AccountRules.name(request.name());
        String username = AccountRules.username(request.username());
        String email = AccountRules.email(request.email());
        String password = AccountRules.newPassword(request.password());

        if (users.emailTaken(email)) {
            throw ApiException.conflict("EMAIL_TAKEN", "An account with that email already exists");
        }
        if (users.usernameTaken(username, null)) {
            throw usernameTaken(username);
        }
        try {
            return users.insert(name, username, email, passwords.encode(password));
        } catch (DuplicateKeyException race) {
            // Someone else took the email or username a moment ago (UNIQUE index).
            throw ApiException.conflict("ACCOUNT_TAKEN", "That email or username was just taken; try another");
        }
    }

    /**
     * @return the user's id
     * @throws ApiException 401 with the same message whether the email or the password is wrong
     */
    @Transactional(readOnly = true)
    public int login(LoginRequest request) {
        String email = request.email() == null ? "" : request.email().strip().toLowerCase(Locale.ROOT);
        String password = request.password() == null ? "" : request.password();
        if (!AccountRules.fitsBcrypt(password)) {
            throw wrongLogin();
        }
        UserRecord user = users.findByEmail(email).orElse(null);
        String hash = user == null ? dummyHash : user.passwordHash();
        boolean matches = passwords.matches(password, hash);
        if (user == null || !matches) {
            throw wrongLogin();
        }
        return user.id();
    }

    /** The signed-in user's profile. A session for a user that no longer exists counts as signed out. */
    @Transactional(readOnly = true)
    public ProfileView profile(int userId) {
        return users.findById(userId)
                .map(ProfileView::of)
                .orElseThrow(() -> ApiException.unauthorized("Please sign in again"));
    }

    /** Same answer for an unknown email and a wrong password, so it doesn't reveal who has an account. */
    private static ApiException wrongLogin() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "BAD_CREDENTIALS", "Incorrect email or password");
    }

    static ApiException usernameTaken(String username) {
        return ApiException.conflict("USERNAME_TAKEN", "The username \"" + username + "\" is already taken");
    }
}

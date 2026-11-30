package com.pmd.user;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Pattern;

import com.pmd.common.ApiException;

/**
 * Checks and cleans up what people type into the account and profile forms. Each method returns
 * the cleaned value or throws a 400 with a message the page can show as-is. Limits match the
 * column sizes in the {@code user} table.
 */
public final class AccountRules {

    public static final int MIN_PASSWORD_LENGTH = 8;
    /** BCrypt only reads the first 72 bytes of a password, so longer ones are refused. */
    public static final int MAX_PASSWORD_BYTES = 72;

    private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9_.-]{3,25}");
    private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");

    private AccountRules() {
    }

    public static String name(String raw) {
        String name = raw == null ? "" : raw.strip();
        if (name.isEmpty() || name.length() > 99) {
            throw ApiException.badRequest("INVALID_NAME", "Enter a name of up to 99 characters");
        }
        return name;
    }

    public static String username(String raw) {
        String username = raw == null ? "" : raw.strip();
        if (!USERNAME.matcher(username).matches()) {
            throw ApiException.badRequest("INVALID_USERNAME",
                    "Usernames are 3 to 25 characters: letters, numbers, dots, dashes and underscores");
        }
        return username;
    }

    /** Emails are compared and stored lower-case, so "Alice@UWEC.edu" signs in as "alice@uwec.edu". */
    public static String email(String raw) {
        String email = raw == null ? "" : raw.strip().toLowerCase(Locale.ROOT);
        if (email.length() > 100 || !EMAIL.matcher(email).matches()) {
            throw ApiException.badRequest("INVALID_EMAIL", "Enter a valid email address");
        }
        return email;
    }

    /** @return the bio, or null when it was left empty (which clears it) */
    public static String bio(String raw) {
        String bio = raw == null ? "" : raw.strip();
        if (bio.length() > 500) {
            throw ApiException.badRequest("INVALID_BIO", "Bios can be at most 500 characters");
        }
        return bio.isEmpty() ? null : bio;
    }

    /** @return the company name, or null when it was left empty (which clears it) */
    public static String company(String raw) {
        String company = raw == null ? "" : raw.strip();
        if (company.length() > 99) {
            throw ApiException.badRequest("INVALID_COMPANY", "Company names can be at most 99 characters");
        }
        return company.isEmpty() ? null : company;
    }

    /** A new password (sign-up or change). Not trimmed: spaces are allowed and count. */
    public static String newPassword(String raw) {
        if (raw == null || raw.length() < MIN_PASSWORD_LENGTH) {
            throw ApiException.badRequest("WEAK_PASSWORD",
                    "Passwords need at least " + MIN_PASSWORD_LENGTH + " characters");
        }
        if (!fitsBcrypt(raw)) {
            throw ApiException.badRequest("PASSWORD_TOO_LONG", "Passwords can be at most 72 characters");
        }
        return raw;
    }

    static boolean fitsBcrypt(String password) {
        return password.getBytes(StandardCharsets.UTF_8).length <= MAX_PASSWORD_BYTES;
    }
}

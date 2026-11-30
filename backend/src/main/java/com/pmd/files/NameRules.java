package com.pmd.files;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import com.pmd.common.ApiException;

/**
 * Rules for file and folder names. Pure functions with no database access, so they are
 * easy to unit test.
 *
 * <p>Names are compared case-insensitively ("Report.pdf" and "report.pdf" clash), matching
 * MySQL's default collation and Windows, so exported zips always extract cleanly.
 */
public final class NameRules {

    public static final int MAX_LENGTH = 255;

    /** Characters Windows/macOS/Linux can't all store, plus control characters. */
    private static final Pattern FORBIDDEN = Pattern.compile("[/\\\\:*?\"<>|\\p{Cntrl}]");

    private NameRules() {
    }

    /**
     * Trims and checks a user-typed name.
     *
     * @return the trimmed name
     * @throws ApiException 400 INVALID_NAME if it can't be used
     */
    public static String validate(String raw) {
        String name = raw == null ? "" : raw.strip();
        if (name.isEmpty()) {
            throw invalid("Name can't be empty");
        }
        if (name.length() > MAX_LENGTH) {
            throw invalid("Name can be at most " + MAX_LENGTH + " characters");
        }
        if (name.equals(".") || name.equals("..")) {
            throw invalid("\"" + name + "\" can't be used as a name");
        }
        if (FORBIDDEN.matcher(name).find()) {
            throw invalid("Name can't contain / \\ : * ? \" < > | or control characters");
        }
        return name;
    }

    /** Browsers may send "C:\fakepath\a.pdf" or "folder/a.pdf"; keep only the file name. */
    public static String fromUpload(String originalFilename) {
        if (originalFilename == null) {
            return "";
        }
        int cut = Math.max(originalFilename.lastIndexOf('/'), originalFilename.lastIndexOf('\\'));
        return originalFilename.substring(cut + 1);
    }

    /** Lower-case extension without the dot ("Report.PDF" gives "pdf"); "" if there is none. */
    public static String extension(String name) {
        int dot = name.lastIndexOf('.');
        if (dot <= 0 || dot == name.length() - 1) {
            return "";
        }
        return name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    /** The form used to compare names. */
    public static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    /**
     * Auto-rename: returns {@code name} if it is free, otherwise "name (1).ext", "name (2).ext", ...
     * The number goes before the last dot, so "a.tar.gz" becomes "a.tar (1).gz", and a dotfile
     * like ".env" becomes ".env (1)".
     *
     * @param takenKeys names already used in the folder, as {@link #key(String)} values
     */
    public static String nextAvailable(String name, Set<String> takenKeys) {
        if (!takenKeys.contains(key(name))) {
            return name;
        }
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        for (int n = 1;; n++) {
            String suffix = " (" + n + ")";
            int room = MAX_LENGTH - suffix.length() - ext.length();
            String candidate = room > 0
                    ? truncate(base, room) + suffix + ext
                    : truncate(name, MAX_LENGTH - suffix.length()) + suffix; // absurdly long extension
            if (!takenKeys.contains(key(candidate))) {
                return candidate;
            }
        }
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }

    private static ApiException invalid(String message) {
        return ApiException.badRequest("INVALID_NAME", message);
    }
}

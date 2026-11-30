package com.pmd.files;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import com.pmd.common.ApiException;

/**
 * Rules for file and folder names, kept free of database calls so they're easy to unit test.
 *
 * <p>Names are compared ignoring case ("Report.pdf" and "report.pdf" clash). That matches MySQL's
 * default collation and Windows, so exported zips always extract cleanly.
 */
public final class NameRules {

    public static final int MAX_LENGTH = 255;

    /** Characters that Windows, macOS and Linux can't all store, plus control characters. */
    static final Pattern FORBIDDEN_CHARS = Pattern.compile("[/\\\\:*?\"<>|\\p{Cntrl}]");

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
        if (FORBIDDEN_CHARS.matcher(name).find()) {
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
     * Auto-rename: returns {@code name} if it's free, otherwise "name (1).ext", "name (2).ext", and
     * so on. The number goes before the last dot ("a.tar.gz" becomes "a.tar (1).gz"); a dotfile
     * like ".env" becomes ".env (1)". {@code takenKeys} holds the folder's names as {@link #key} values.
     */
    public static String nextAvailable(String name, Set<String> takenKeys) {
        if (!takenKeys.contains(key(name))) {
            return name;
        }
        // A dot at position 0 starts a dotfile name, not an extension.
        int dot = name.lastIndexOf('.');
        String base = name;
        String ext = "";
        if (dot > 0) {
            base = name.substring(0, dot);
            ext = name.substring(dot);
        }
        for (int n = 1;; n++) {
            String suffix = " (" + n + ")";
            int roomForBase = MAX_LENGTH - suffix.length() - ext.length();
            String candidate;
            if (roomForBase > 0) {
                candidate = truncate(base, roomForBase) + suffix + ext;
            } else {
                // The extension alone is too long to keep, so just cut the whole name.
                candidate = truncate(name, MAX_LENGTH - suffix.length()) + suffix;
            }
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

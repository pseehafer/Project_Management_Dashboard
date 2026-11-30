package com.pmd.user;

/** JSON request and response bodies for accounts and profiles. */
public final class AccountViews {

    private AccountViews() {
    }

    public record RegisterRequest(String name, String username, String email, String password) {
    }

    public record LoginRequest(String email, String password) {
    }

    /**
     * What the pages know about a user. Never includes the password hash.
     *
     * @param avatarUrl where to load the profile picture, or null to show the default icon
     */
    public record ProfileView(int id, String name, String username, String email, String bio, String company,
            String avatarUrl) {

        public static ProfileView of(UserRecord user) {
            String avatarUrl = user.avatarVersion() == null ? null
                    : "/api/users/" + user.id() + "/avatar?v=" + user.avatarVersion();
            return new ProfileView(user.id(), user.name(), user.username(), user.email(), user.bio(),
                    user.company(), avatarUrl);
        }
    }

    /** Reply to sign-up and sign-in: a message to show (TC-01) and who is now signed in. */
    public record AuthResponse(String message, ProfileView user) {
    }
}

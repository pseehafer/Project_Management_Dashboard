package com.pmd.user;

/**
 * A row of {@code user}, with its company's name and its picture's version filled in.
 *
 * @param company       the company's name, or null
 * @param avatarVersion when the profile picture last changed (epoch millis), or null if there is none
 */
public record UserRecord(int id, String name, String username, String email, String passwordHash, String bio,
        String company, Long avatarVersion) {
}

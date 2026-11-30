package com.pmd.user;

import java.sql.Timestamp;
import java.util.Optional;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

/**
 * Reads and writes {@code user}. Emails are stored lower-case (see {@link AccountRules#email}),
 * and username checks ignore case, so "Alice" and "alice" can't both exist.
 */
@Repository
public class UserRepository {

    private static final String SELECT_USER = """
            SELECT u.id, u.name, u.username, u.email, u.password_hash, u.bio,
                   c.name AS company, a.updated_at AS avatar_updated_at
            FROM user u
            LEFT JOIN company c ON c.id = u.company_id
            LEFT JOIN user_avatar a ON a.user_id = u.id
            """;

    private static final RowMapper<UserRecord> MAPPER = (rs, row) -> {
        Timestamp avatarUpdated = rs.getTimestamp("avatar_updated_at");
        return new UserRecord(
                rs.getInt("id"),
                rs.getString("name"),
                rs.getString("username"),
                rs.getString("email"),
                rs.getString("password_hash"),
                rs.getString("bio"),
                rs.getString("company"),
                avatarUpdated == null ? null : avatarUpdated.getTime());
    };

    private final JdbcClient jdbc;

    public UserRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<UserRecord> findById(int id) {
        return jdbc.sql(SELECT_USER + "WHERE u.id = :id")
                .param("id", id)
                .query(MAPPER)
                .optional();
    }

    /** @param email already lower-cased */
    public Optional<UserRecord> findByEmail(String email) {
        return jdbc.sql(SELECT_USER + "WHERE u.email = :email")
                .param("email", email)
                .query(MAPPER)
                .optional();
    }

    public boolean emailTaken(String email) {
        return jdbc.sql("SELECT COUNT(*) FROM user WHERE LOWER(email) = LOWER(:email)")
                .param("email", email)
                .query(Integer.class)
                .single() > 0;
    }

    /** @param exceptUserId a user whose own username doesn't count (when they rename), or null */
    public boolean usernameTaken(String username, Integer exceptUserId) {
        return jdbc.sql("""
                SELECT COUNT(*) FROM user
                WHERE LOWER(username) = LOWER(:username) AND (:exceptId IS NULL OR id <> :exceptId)
                """)
                .param("username", username)
                .param("exceptId", exceptUserId)
                .query(Integer.class)
                .single() > 0;
    }

    /** @return the new user's id */
    public int insert(String name, String username, String email, String passwordHash) {
        KeyHolder key = new GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO user (name, username, email, password_hash)
                VALUES (:name, :username, :email, :passwordHash)
                """)
                .param("name", name)
                .param("username", username)
                .param("email", email)
                .param("passwordHash", passwordHash)
                .update(key, "id");
        return key.getKey().intValue();
    }
}

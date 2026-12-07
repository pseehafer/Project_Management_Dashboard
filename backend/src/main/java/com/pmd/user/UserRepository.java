package com.pmd.user;

import java.sql.Timestamp;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import org.springframework.dao.DuplicateKeyException;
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

    /**
     * People whose username or name contains {@code text} (ignoring case), apart from one user
     * (the person searching). Usernames that start with the text come first.
     * {@code %} and {@code _} in the text are matched literally, not as wildcards.
     */
    public List<UserRecord> search(String text, int excludeUserId, int limit) {
        String escaped = text.toLowerCase(Locale.ROOT)
                .replace("!", "!!").replace("%", "!%").replace("_", "!_");
        return jdbc.sql(SELECT_USER + """
                WHERE u.id <> :excludeUserId
                  AND (LOWER(u.username) LIKE :contains ESCAPE '!' OR LOWER(u.name) LIKE :contains ESCAPE '!')
                ORDER BY CASE WHEN LOWER(u.username) LIKE :prefix ESCAPE '!' THEN 0 ELSE 1 END, u.username
                LIMIT :limit
                """)
                .param("excludeUserId", excludeUserId)
                .param("contains", "%" + escaped + "%")
                .param("prefix", escaped + "%")
                .param("limit", limit)
                .query(MAPPER)
                .list();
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

    public void updateName(int userId, String name) {
        updateColumn(userId, "UPDATE user SET name = :value WHERE id = :id", name);
    }

    public void updateUsername(int userId, String username) {
        updateColumn(userId, "UPDATE user SET username = :value WHERE id = :id", username);
    }

    /** @param bio null clears it */
    public void updateBio(int userId, String bio) {
        updateColumn(userId, "UPDATE user SET bio = :value WHERE id = :id", bio);
    }

    /** @param companyId null clears it */
    public void updateCompany(int userId, Integer companyId) {
        updateColumn(userId, "UPDATE user SET company_id = :value WHERE id = :id", companyId);
    }

    public void updatePasswordHash(int userId, String passwordHash) {
        updateColumn(userId, "UPDATE user SET password_hash = :value WHERE id = :id", passwordHash);
    }

    private void updateColumn(int userId, String sql, Object value) {
        jdbc.sql(sql).param("value", value).param("id", userId).update();
    }

    // ---------------------------------------------------------------- companies

    /** The id of the company with this name (ignoring case), created with just a name if there is none. */
    public int findOrCreateCompany(String name) {
        Optional<Integer> existing = findCompany(name);
        if (existing.isPresent()) {
            return existing.get();
        }
        try {
            KeyHolder key = new GeneratedKeyHolder();
            jdbc.sql("INSERT INTO company (name) VALUES (:name)").param("name", name).update(key, "id");
            return key.getKey().intValue();
        } catch (DuplicateKeyException race) {
            // Another request created it a moment ago (uq_company_name).
            return findCompany(name).orElseThrow(() -> race);
        }
    }

    private Optional<Integer> findCompany(String name) {
        return jdbc.sql("SELECT id FROM company WHERE LOWER(name) = LOWER(:name) ORDER BY id")
                .param("name", name)
                .query(Integer.class)
                .optional();
    }

    // ---------------------------------------------------------------- profile pictures

    public Optional<Avatar> findAvatar(int userId) {
        return jdbc.sql("SELECT content, mime_type FROM user_avatar WHERE user_id = :userId")
                .param("userId", userId)
                .query((rs, row) -> new Avatar(rs.getBytes("content"), rs.getString("mime_type")))
                .optional();
    }

    /** Replaces the user's picture; updated_at gets a new value, so the picture's URL changes too. */
    public void saveAvatar(int userId, byte[] content, String mimeType) {
        deleteAvatar(userId);
        jdbc.sql("""
                INSERT INTO user_avatar (user_id, content, mime_type, updated_at)
                VALUES (:userId, :content, :mimeType, :updatedAt)
                """)
                .param("userId", userId)
                .param("content", content)
                .param("mimeType", mimeType)
                .param("updatedAt", new Timestamp(System.currentTimeMillis()))
                .update();
    }

    public void deleteAvatar(int userId) {
        jdbc.sql("DELETE FROM user_avatar WHERE user_id = :userId").param("userId", userId).update();
    }

    /** A stored profile picture. */
    public record Avatar(byte[] content, String mimeType) {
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

package rw.mku.baggage.infrastructure.persistence;

import rw.mku.baggage.domain.Role;
import rw.mku.baggage.domain.model.PasswordHash;
import rw.mku.baggage.domain.model.User;
import rw.mku.baggage.domain.repository.UserRepository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * JDBC implementation of {@link UserRepository}.
 *
 * <p>Note what {@link #findByUsername} does <em>not</em> do: it does not lower-case the input
 * into the SQL string or build a {@code LIKE} pattern by concatenation. The value is bound as a
 * parameter, so {@code admin' OR '1'='1} is looked up as a literal username and simply not
 * found.</p>
 */
public final class JdbcUserRepository extends JdbcSupport implements UserRepository {

    private static final String COLUMNS =
            "id, username, full_name, user_role, password_hash, active, created_at, last_login_at";

    public JdbcUserRepository(Database database) {
        super(database);
    }

    @Override
    public Optional<User> findById(Long id) {
        if (id == null) {
            return Optional.empty();
        }
        return queryOne("SELECT " + COLUMNS + " FROM app_user WHERE id = ?",
                ps -> ps.setLong(1, id), JdbcUserRepository::mapUser);
    }

    @Override
    public Optional<User> findByUsername(String username) {
        if (username == null || username.isBlank()) {
            return Optional.empty();
        }
        return queryOne("SELECT " + COLUMNS + " FROM app_user WHERE username = ?",
                ps -> ps.setString(1, username.trim().toLowerCase(java.util.Locale.ROOT)),
                JdbcUserRepository::mapUser);
    }

    @Override
    public List<User> findAll() {
        return queryList("SELECT " + COLUMNS + " FROM app_user ORDER BY username",
                Binder.NONE, JdbcUserRepository::mapUser);
    }

    @Override
    public List<User> findByRole(Role role) {
        return queryList("SELECT " + COLUMNS + " FROM app_user WHERE user_role = ? ORDER BY username",
                ps -> ps.setString(1, role.name()), JdbcUserRepository::mapUser);
    }

    @Override
    public List<User> findActive() {
        return queryList("SELECT " + COLUMNS + " FROM app_user WHERE active = TRUE ORDER BY username",
                Binder.NONE, JdbcUserRepository::mapUser);
    }

    @Override
    public User save(User entity) {
        if (entity.id() == null) {
            long id = insertReturningKey("""
                    INSERT INTO app_user
                        (username, full_name, user_role, password_hash, active, created_at, last_login_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """, ps -> {
                ps.setString(1, entity.username());
                ps.setString(2, entity.fullName());
                ps.setString(3, entity.role().name());
                ps.setString(4, entity.passwordHash().encoded());
                ps.setBoolean(5, entity.active());
                setInstant(ps, 6, entity.createdAt());
                setInstant(ps, 7, entity.lastLoginAt());
            });
            return entity.withId(id);
        }

        int rows = update("""
                UPDATE app_user
                   SET username = ?, full_name = ?, user_role = ?, password_hash = ?,
                       active = ?, last_login_at = ?
                 WHERE id = ?
                """, ps -> {
            ps.setString(1, entity.username());
            ps.setString(2, entity.fullName());
            ps.setString(3, entity.role().name());
            ps.setString(4, entity.passwordHash().encoded());
            ps.setBoolean(5, entity.active());
            setInstant(ps, 6, entity.lastLoginAt());
            ps.setLong(7, entity.id());
        });
        if (rows == 0) {
            throw new DataAccessException("User " + entity.id() + " no longer exists");
        }
        return entity;
    }

    @Override
    public void touchLastLogin(long userId, Instant when) {
        update("UPDATE app_user SET last_login_at = ? WHERE id = ?", ps -> {
            setInstant(ps, 1, when);
            ps.setLong(2, userId);
        });
    }

    @Override
    public boolean deleteById(Long id) {
        // Accounts are disabled rather than deleted so the audit trail keeps naming a real user.
        return id != null && update("UPDATE app_user SET active = FALSE WHERE id = ?",
                ps -> ps.setLong(1, id)) > 0;
    }

    @Override
    public boolean existsById(Long id) {
        return id != null && queryLong("SELECT COUNT(*) FROM app_user WHERE id = ?",
                ps -> ps.setLong(1, id), 0) > 0;
    }

    @Override
    public long count() {
        return queryLong("SELECT COUNT(*) FROM app_user", Binder.NONE, 0);
    }

    static User mapUser(ResultSet rs) throws SQLException {
        return new User(
                rs.getLong("id"),
                rs.getString("username"),
                rs.getString("full_name"),
                Role.valueOf(rs.getString("user_role")),
                new PasswordHash(rs.getString("password_hash")),
                rs.getBoolean("active"),
                getInstant(rs, "created_at"),
                getInstant(rs, "last_login_at"));
    }
}

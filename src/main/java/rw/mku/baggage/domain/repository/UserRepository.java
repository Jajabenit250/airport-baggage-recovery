package rw.mku.baggage.domain.repository;

import rw.mku.baggage.domain.Role;
import rw.mku.baggage.domain.model.User;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Persistence port for staff accounts. */
public interface UserRepository extends Repository<User, Long> {

    Optional<User> findByUsername(String username);

    List<User> findByRole(Role role);

    List<User> findActive();

    /** Records a successful sign-in without rewriting the rest of the account. */
    void touchLastLogin(long userId, Instant when);
}

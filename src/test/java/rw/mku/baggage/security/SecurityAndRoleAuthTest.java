package rw.mku.baggage.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import rw.mku.baggage.application.security.Session;
import rw.mku.baggage.domain.Permission;
import rw.mku.baggage.domain.Role;
import rw.mku.baggage.domain.exception.AuthorizationException;
import rw.mku.baggage.domain.model.PasswordHash;
import rw.mku.baggage.domain.model.User;
import rw.mku.baggage.infrastructure.security.Pbkdf2PasswordHasher;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Security & Role-Based Authorization Tests")
class SecurityAndRoleAuthTest {

    private final Pbkdf2PasswordHasher hasher = new Pbkdf2PasswordHasher();

    @Test
    @DisplayName("Hashes passwords with PBKDF2 and verifies valid matching password")
    void testPbkdf2PasswordHashing() {
        char[] password = "Baggage#2026".toCharArray();
        PasswordHash hash = hasher.hash(password);

        assertTrue(hasher.matches(password, hash));
        assertFalse(hasher.matches("WrongPassword".toCharArray(), hash));
    }

    @Test
    @DisplayName("Session.require throws AuthorizationException on missing role permission")
    void testRoleAuthorization() {
        PasswordHash hash = hasher.hash("Baggage#2026".toCharArray());
        Instant now = Instant.now();

        User handler = new User(10L, "j.habimana", "Jean Habimana",
                Role.BAGGAGE_HANDLER, hash, true, now, now);

        Session handlerSession = new Session("token-123", handler, "device-01",
                now, now, now.plusSeconds(3600), now.plusSeconds(28800));

        // Handler has CASE_VIEW
        assertDoesNotThrow(() -> handlerSession.require(Permission.CASE_VIEW));

        // Handler lacks RELEASE_EXCEPTIONAL_APPROVE — throws AuthorizationException
        assertThrows(AuthorizationException.class, () -> handlerSession.require(Permission.RELEASE_EXCEPTIONAL_APPROVE));
    }
}

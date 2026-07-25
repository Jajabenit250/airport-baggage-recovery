package rw.mku.baggage.domain.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Generic persistence port.
 *
 * <p>Declared in the domain and implemented in {@code infrastructure.persistence}, so the
 * dependency arrow points inward: services talk to this interface and know nothing about JDBC,
 * H2 or SQL. Swapping in a different database — or an in-memory double in a unit test — is a
 * constructor argument, not a rewrite.</p>
 *
 * <p>The type parameters are genuine generics rather than {@code Object}: {@code ID} keeps
 * identifier types from being mixed up (a case id cannot be passed where a user id is expected)
 * and {@code T} removes every cast from calling code.</p>
 *
 * @param <T>  aggregate type managed by this repository
 * @param <ID> identifier type of that aggregate
 */
public interface Repository<T, ID> {

    /** The entity with this identifier, or empty when it does not exist. */
    Optional<T> findById(ID id);

    /** Every entity. Only used for small reference tables; large sets go through queries. */
    List<T> findAll();

    /**
     * Inserts a new entity or updates an existing one, returning the stored state including any
     * generated identifier and incremented version.
     */
    T save(T entity);

    /** Removes an entity. Returns false when nothing matched. */
    boolean deleteById(ID id);

    boolean existsById(ID id);

    long count();

    /** Bulk insert used by the seed loader; implementations batch the statements. */
    default List<T> saveAll(Collection<? extends T> entities) {
        return entities.stream().map(this::save).toList();
    }
}

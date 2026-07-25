package rw.mku.baggage.domain.repository;

import rw.mku.baggage.domain.model.StorageLocation;

import java.util.List;
import java.util.Optional;

/** Persistence port for the location reference table. */
public interface StorageLocationRepository extends Repository<StorageLocation, String> {

    Optional<StorageLocation> findByCode(String code);

    List<StorageLocation> findByTerminal(String terminal);

    List<StorageLocation> findSecure();
}

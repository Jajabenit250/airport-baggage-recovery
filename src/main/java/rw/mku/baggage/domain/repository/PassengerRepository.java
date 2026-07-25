package rw.mku.baggage.domain.repository;

import rw.mku.baggage.domain.model.Passenger;

import java.util.List;
import java.util.Optional;

/** Persistence port for passenger records. */
public interface PassengerRepository extends Repository<Passenger, Long> {

    Optional<Passenger> findByRecordLocator(String recordLocator);

    /** Name search used when a passenger cannot quote their case reference. */
    List<Passenger> searchByName(String fragment, int limit);
}

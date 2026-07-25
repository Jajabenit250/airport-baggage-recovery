package rw.mku.baggage.domain.model;

import rw.mku.baggage.domain.exception.ValidationException;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The flight the bag should have travelled on, plus the passenger's onward connection if any.
 *
 * <p>The connection is what drives urgency: a bag whose owner flies on in ninety minutes needs a
 * different search priority from one whose journey ended, which is why
 * {@code ConnectionRiskSearchPriorityPolicy} reads {@link #timeToConnection(Instant)}.</p>
 *
 * @param carrierCode        two-letter IATA airline code, e.g. {@code RW}
 * @param flightNumber       numeric flight number, 1-4 digits
 * @param originAirport      three-letter IATA departure station
 * @param destinationAirport three-letter IATA arrival station
 * @param scheduledArrival   scheduled arrival of the flight the bag was checked onto
 * @param connectionDeparture departure of the passenger's onward flight, null when none
 */
public record FlightSegment(String carrierCode,
                            String flightNumber,
                            String originAirport,
                            String destinationAirport,
                            Instant scheduledArrival,
                            Instant connectionDeparture) {

    private static final Pattern CARRIER = Pattern.compile("^[A-Z0-9]{2}$");
    private static final Pattern NUMBER = Pattern.compile("^\\d{1,4}[A-Z]?$");
    private static final Pattern AIRPORT = Pattern.compile("^[A-Z]{3}$");

    public FlightSegment {
        var errors = new ValidationException.Collector();
        carrierCode = upper(carrierCode);
        flightNumber = upper(flightNumber);
        originAirport = upper(originAirport);
        destinationAirport = upper(destinationAirport);

        errors.check(carrierCode != null && CARRIER.matcher(carrierCode).matches(),
                "carrierCode", "must be a 2-character IATA airline code");
        errors.check(flightNumber != null && NUMBER.matcher(flightNumber).matches(),
                "flightNumber", "must be 1-4 digits with an optional suffix letter");
        errors.check(originAirport != null && AIRPORT.matcher(originAirport).matches(),
                "originAirport", "must be a 3-letter IATA station code");
        errors.check(destinationAirport != null && AIRPORT.matcher(destinationAirport).matches(),
                "destinationAirport", "must be a 3-letter IATA station code");
        errors.check(originAirport == null || !originAirport.equals(destinationAirport),
                "destinationAirport", "must differ from the origin");
        errors.check(scheduledArrival != null, "scheduledArrival", "is required");
        errors.check(connectionDeparture == null || scheduledArrival == null
                        || !connectionDeparture.isBefore(scheduledArrival),
                "connectionDeparture", "cannot be earlier than the scheduled arrival");
        errors.throwIfInvalid("Flight segment");
    }

    private static String upper(String raw) {
        return raw == null ? null : raw.trim().toUpperCase(Locale.ROOT);
    }

    /** Display form: {@code RW412 KGL to DXB}. */
    public String designator() {
        return carrierCode + flightNumber;
    }

    public String route() {
        return originAirport + " to " + destinationAirport;
    }

    public Optional<Instant> connection() {
        return Optional.ofNullable(connectionDeparture);
    }

    public boolean hasConnection() {
        return connectionDeparture != null;
    }

    /** Time left before the onward flight departs, empty when the journey ends here. */
    public Optional<Duration> timeToConnection(Instant now) {
        return connection().map(departure -> Duration.between(now, departure));
    }
}

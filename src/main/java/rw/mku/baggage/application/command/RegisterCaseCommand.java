package rw.mku.baggage.application.command;

import rw.mku.baggage.domain.MishandlingType;
import rw.mku.baggage.domain.Priority;

import java.time.Instant;
import java.util.List;

/**
 * Everything needed to register a baggage case, as one immutable value.
 *
 * <p>Command objects rather than long parameter lists: the Swing form, the servlet form and the
 * test fixtures all build the same type, so adding a field later is a compile error at every
 * call site instead of a silently mis-ordered argument. Fields are raw strings because they come
 * straight from a form; the service converts them into value objects, and that conversion is
 * where validation happens.</p>
 */
public record RegisterCaseCommand(String bagTag,
                                  String passengerName,
                                  String recordLocator,
                                  String email,
                                  String phone,
                                  String deliveryAddress,
                                  String documentSuffix,
                                  String carrierCode,
                                  String flightNumber,
                                  String originAirport,
                                  String destinationAirport,
                                  Instant scheduledArrival,
                                  Instant connectionDeparture,
                                  MishandlingType mishandlingType,
                                  String description,
                                  String damageNotes,
                                  List<String> photoHashes,
                                  Priority requestedPriority) {

    public RegisterCaseCommand {
        photoHashes = photoHashes == null ? List.of() : List.copyOf(photoHashes);
    }

    public static Builder builder() {
        return new Builder();
    }

    /** Mutable builder for form code; the built command itself stays immutable. */
    public static final class Builder {
        private String bagTag;
        private String passengerName;
        private String recordLocator;
        private String email;
        private String phone;
        private String deliveryAddress;
        private String documentSuffix;
        private String carrierCode;
        private String flightNumber;
        private String originAirport;
        private String destinationAirport;
        private Instant scheduledArrival;
        private Instant connectionDeparture;
        private MishandlingType mishandlingType = MishandlingType.MISSING;
        private String description;
        private String damageNotes;
        private List<String> photoHashes = List.of();
        private Priority requestedPriority;

        public Builder bagTag(String value) { this.bagTag = value; return this; }
        public Builder passengerName(String value) { this.passengerName = value; return this; }
        public Builder recordLocator(String value) { this.recordLocator = value; return this; }
        public Builder email(String value) { this.email = value; return this; }
        public Builder phone(String value) { this.phone = value; return this; }
        public Builder deliveryAddress(String value) { this.deliveryAddress = value; return this; }
        public Builder documentSuffix(String value) { this.documentSuffix = value; return this; }
        public Builder carrierCode(String value) { this.carrierCode = value; return this; }
        public Builder flightNumber(String value) { this.flightNumber = value; return this; }
        public Builder originAirport(String value) { this.originAirport = value; return this; }
        public Builder destinationAirport(String value) { this.destinationAirport = value; return this; }
        public Builder scheduledArrival(Instant value) { this.scheduledArrival = value; return this; }
        public Builder connectionDeparture(Instant value) { this.connectionDeparture = value; return this; }
        public Builder mishandlingType(MishandlingType value) { this.mishandlingType = value; return this; }
        public Builder description(String value) { this.description = value; return this; }
        public Builder damageNotes(String value) { this.damageNotes = value; return this; }
        public Builder photoHashes(List<String> value) { this.photoHashes = value; return this; }
        public Builder requestedPriority(Priority value) { this.requestedPriority = value; return this; }

        public RegisterCaseCommand build() {
            return new RegisterCaseCommand(bagTag, passengerName, recordLocator, email, phone,
                    deliveryAddress, documentSuffix, carrierCode, flightNumber, originAirport,
                    destinationAirport, scheduledArrival, connectionDeparture, mishandlingType,
                    description, damageNotes, photoHashes, requestedPriority);
        }
    }
}

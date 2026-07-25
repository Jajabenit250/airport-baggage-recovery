package rw.mku.baggage.domain.repository;

import rw.mku.baggage.domain.CaseStatus;
import rw.mku.baggage.domain.MishandlingType;
import rw.mku.baggage.domain.Priority;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;

/**
 * Immutable search criteria for baggage cases.
 *
 * <p>Every component is a typed value or an enum, never a fragment of SQL. The repository turns
 * this object into a parameterised statement, so a query built from user input cannot smuggle in
 * a predicate — the free-text {@link #text} field ends up as a bound {@code ?} parameter like
 * everything else.</p>
 *
 * @param text        free text matched against reference, tag, passenger name and PNR
 * @param statuses    restrict to these lifecycle states, empty means any
 * @param priorities  restrict to these priorities, empty means any
 * @param types       restrict to these mishandling types, empty means any
 * @param reportedFrom inclusive lower bound on report time
 * @param reportedTo   exclusive upper bound on report time
 * @param custodianId restrict to cases currently held by this user
 * @param overdueOnly only cases past their priority's search target
 * @param limit       maximum rows, always applied
 * @param offset      rows to skip, for paging
 */
public record CaseQuery(String text,
                        Set<CaseStatus> statuses,
                        Set<Priority> priorities,
                        Set<MishandlingType> types,
                        Instant reportedFrom,
                        Instant reportedTo,
                        Long custodianId,
                        boolean overdueOnly,
                        int limit,
                        int offset) {

    /** Hard ceiling; a client cannot ask for an unbounded result set. */
    public static final int MAX_LIMIT = 500;

    public CaseQuery {
        text = text == null || text.isBlank() ? null : text.trim();
        statuses = statuses == null ? Set.of() : Set.copyOf(statuses);
        priorities = priorities == null ? Set.of() : Set.copyOf(priorities);
        types = types == null ? Set.of() : Set.copyOf(types);
        limit = limit <= 0 ? 100 : Math.min(limit, MAX_LIMIT);
        offset = Math.max(0, offset);
        if (reportedFrom != null && reportedTo != null && reportedTo.isBefore(reportedFrom)) {
            throw new IllegalArgumentException("reportedTo must not be before reportedFrom");
        }
    }

    public static CaseQuery all() {
        return new Builder().build();
    }

    public static CaseQuery openCases() {
        return new Builder()
                .statuses(Set.of(CaseStatus.REPORTED, CaseStatus.SEARCHING, CaseStatus.LOCATED,
                        CaseStatus.IN_CUSTODY, CaseStatus.READY_FOR_RELEASE))
                .build();
    }

    public static Builder builder() {
        return new Builder();
    }

    public Optional<String> searchText() {
        return Optional.ofNullable(text);
    }

    public Optional<Instant> from() {
        return Optional.ofNullable(reportedFrom);
    }

    public Optional<Instant> to() {
        return Optional.ofNullable(reportedTo);
    }

    public Optional<Long> custodian() {
        return Optional.ofNullable(custodianId);
    }

    /** Fluent builder; the record itself stays the immutable, validated result. */
    public static final class Builder {
        private String text;
        private Set<CaseStatus> statuses = Set.of();
        private Set<Priority> priorities = Set.of();
        private Set<MishandlingType> types = Set.of();
        private Instant reportedFrom;
        private Instant reportedTo;
        private Long custodianId;
        private boolean overdueOnly;
        private int limit = 100;
        private int offset;

        public Builder text(String value) {
            this.text = value;
            return this;
        }

        public Builder statuses(Set<CaseStatus> value) {
            this.statuses = value;
            return this;
        }

        public Builder priorities(Set<Priority> value) {
            this.priorities = value;
            return this;
        }

        public Builder types(Set<MishandlingType> value) {
            this.types = value;
            return this;
        }

        public Builder reportedBetween(Instant fromInclusive, Instant toExclusive) {
            this.reportedFrom = fromInclusive;
            this.reportedTo = toExclusive;
            return this;
        }

        public Builder custodian(Long value) {
            this.custodianId = value;
            return this;
        }

        public Builder overdueOnly(boolean value) {
            this.overdueOnly = value;
            return this;
        }

        public Builder limit(int value) {
            this.limit = value;
            return this;
        }

        public Builder offset(int value) {
            this.offset = value;
            return this;
        }

        public CaseQuery build() {
            return new CaseQuery(text, statuses, priorities, types, reportedFrom, reportedTo,
                    custodianId, overdueOnly, limit, offset);
        }
    }
}

-- ---------------------------------------------------------------------------
-- Airport Baggage Recovery and Chain-of-Custody System
-- Schema for MySQL 8.0.16 or later (CHECK constraints are only enforced from
-- that version; earlier servers parse and silently ignore them).
--
-- Design notes
--   * Every timestamp is DATETIME(3) holding UTC. MySQL's TIMESTAMP type would
--     convert on the way in and out using the session time zone, so the same
--     custody record would read differently from two clients — unacceptable for
--     evidence. DATETIME stores exactly what is written, and the JDBC layer
--     writes UTC on every path.
--   * Indexes are declared inside CREATE TABLE because MySQL has no
--     CREATE INDEX IF NOT EXISTS; combined with CREATE TABLE IF NOT EXISTS this
--     keeps the whole script idempotent.
--   * CHECK constraints repeat the domain invariants. The application enforces
--     them first for a good error message; the database enforces them again so
--     no client, script or future service can bypass them.
--   * Idempotency keys (request_id) are UNIQUE. That is what makes a retried
--     scan or custody transfer safe: the second insert fails on the constraint
--     instead of duplicating the event.
--   * InnoDB throughout, for transactions, foreign keys and the row locks that
--     SELECT ... FOR UPDATE relies on to settle concurrent custody transfers.
-- ---------------------------------------------------------------------------

CREATE TABLE IF NOT EXISTS app_user (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    username        VARCHAR(32)  NOT NULL,
    full_name       VARCHAR(80)  NOT NULL,
    user_role       VARCHAR(32)  NOT NULL,
    password_hash   VARCHAR(512) NOT NULL,
    active          BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at      DATETIME(3)  NOT NULL,
    last_login_at   DATETIME(3)  NULL,
    PRIMARY KEY (id),
    CONSTRAINT uq_user_username UNIQUE (username),
    CONSTRAINT ck_user_role CHECK (user_role IN
        ('PASSENGER_SERVICE_AGENT','BAGGAGE_HANDLER','COURIER','SUPERVISOR','ADMINISTRATOR')),
    CONSTRAINT ck_user_hash CHECK (password_hash LIKE 'pbkdf2-%')
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE IF NOT EXISTS passenger (
    id               BIGINT      NOT NULL AUTO_INCREMENT,
    full_name        VARCHAR(80) NOT NULL,
    record_locator   VARCHAR(8)  NOT NULL,
    email            VARCHAR(160) NULL,
    phone            VARCHAR(32)  NULL,
    delivery_address VARCHAR(400) NULL,
    document_suffix  VARCHAR(4)   NULL,
    PRIMARY KEY (id),
    INDEX ix_passenger_locator (record_locator),
    INDEX ix_passenger_name (full_name),
    CONSTRAINT ck_passenger_contact CHECK (email IS NOT NULL OR phone IS NOT NULL)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE IF NOT EXISTS storage_location (
    code       VARCHAR(24)  NOT NULL,
    terminal   VARCHAR(40)  NOT NULL,
    zone_code  VARCHAR(12)  NOT NULL,
    label      VARCHAR(120) NOT NULL,
    is_secure  BOOLEAN      NOT NULL DEFAULT FALSE,
    PRIMARY KEY (code)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- Per-station, per-year counter behind CaseReference.generate(...).
CREATE TABLE IF NOT EXISTS case_sequence (
    station_code CHAR(3) NOT NULL,
    seq_year     INT     NOT NULL,
    next_value   BIGINT  NOT NULL,
    PRIMARY KEY (station_code, seq_year)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE IF NOT EXISTS baggage_case (
    id                   BIGINT       NOT NULL AUTO_INCREMENT,
    reference            VARCHAR(16)  NOT NULL,
    bag_tag              CHAR(10)     NOT NULL,
    passenger_id         BIGINT       NOT NULL,
    carrier_code         VARCHAR(2)   NOT NULL,
    flight_number        VARCHAR(5)   NOT NULL,
    origin_airport       CHAR(3)      NOT NULL,
    destination_airport  CHAR(3)      NOT NULL,
    scheduled_arrival    DATETIME(3)  NOT NULL,
    connection_departure DATETIME(3)  NULL,
    mishandling_type     VARCHAR(12)  NOT NULL,
    status               VARCHAR(20)  NOT NULL,
    priority             VARCHAR(12)  NOT NULL,
    description          VARCHAR(1000) NOT NULL,
    damage_notes         VARCHAR(2000) NULL,
    damage_photos        VARCHAR(1000) NULL,
    damage_recorded_at   DATETIME(3)  NULL,
    current_custodian_id BIGINT       NULL,
    current_location     VARCHAR(24)  NULL,
    reported_at          DATETIME(3)  NOT NULL,
    located_at           DATETIME(3)  NULL,
    released_at          DATETIME(3)  NULL,
    closed_at            DATETIME(3)  NULL,
    opened_by            VARCHAR(32)  NOT NULL,
    version              BIGINT       NOT NULL DEFAULT 0,

    -- One OPEN case per bag tag, enforced by the database rather than by a check
    -- in application code. The generated column is NULL for finished cases, and a
    -- unique index ignores NULLs, so history can hold many closed cases per tag.
    open_bag_tag CHAR(10) GENERATED ALWAYS AS
        (CASE WHEN status IN ('RELEASED','CLOSED') THEN NULL ELSE bag_tag END) STORED,

    PRIMARY KEY (id),
    CONSTRAINT uq_case_reference UNIQUE (reference),
    CONSTRAINT uq_case_open_bag_tag UNIQUE (open_bag_tag),
    INDEX ix_case_status (status),
    INDEX ix_case_bag_tag (bag_tag),
    INDEX ix_case_reported_at (reported_at),
    INDEX ix_case_custodian (current_custodian_id),
    CONSTRAINT fk_case_passenger FOREIGN KEY (passenger_id) REFERENCES passenger (id),
    CONSTRAINT fk_case_custodian FOREIGN KEY (current_custodian_id) REFERENCES app_user (id),
    CONSTRAINT fk_case_location FOREIGN KEY (current_location) REFERENCES storage_location (code),
    CONSTRAINT ck_case_status CHECK (status IN
        ('REPORTED','SEARCHING','LOCATED','IN_CUSTODY','READY_FOR_RELEASE','RELEASED','CLOSED')),
    CONSTRAINT ck_case_priority CHECK (priority IN ('LOW','STANDARD','HIGH','CRITICAL')),
    CONSTRAINT ck_case_type CHECK (mishandling_type IN ('MISSING','DAMAGED','MISROUTED','PILFERED')),
    -- A bag that is in custody must name who holds it and where it is.
    CONSTRAINT ck_case_custody CHECK (
        status NOT IN ('IN_CUSTODY','READY_FOR_RELEASE')
        OR (current_custodian_id IS NOT NULL AND current_location IS NOT NULL)),
    -- A released or closed case must carry the timestamp that proves it.
    CONSTRAINT ck_case_released CHECK (status <> 'RELEASED' OR released_at IS NOT NULL),
    CONSTRAINT ck_case_closed   CHECK (status <> 'CLOSED'   OR closed_at   IS NOT NULL),
    -- Damaged and pilfered bags are invalid without evidence.
    CONSTRAINT ck_case_evidence CHECK (
        mishandling_type NOT IN ('DAMAGED','PILFERED') OR damage_notes IS NOT NULL),
    CONSTRAINT ck_case_version CHECK (version >= 0)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE IF NOT EXISTS scan_event (
    id             BIGINT      NOT NULL AUTO_INCREMENT,
    bag_tag        CHAR(10)    NOT NULL,
    scan_type      VARCHAR(12) NOT NULL,
    location_code  VARCHAR(24) NOT NULL,
    device_id      VARCHAR(32) NOT NULL,
    operator_id    BIGINT      NULL,
    case_reference VARCHAR(16) NULL,
    occurred_at    DATETIME(3) NOT NULL,
    recorded_at    DATETIME(3) NOT NULL,
    request_id     VARCHAR(64) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uq_scan_request UNIQUE (request_id),
    INDEX ix_scan_case (case_reference, occurred_at),
    INDEX ix_scan_bag_tag (bag_tag, occurred_at),
    INDEX ix_scan_recorded (recorded_at),
    CONSTRAINT fk_scan_operator FOREIGN KEY (operator_id) REFERENCES app_user (id),
    CONSTRAINT fk_scan_case FOREIGN KEY (case_reference) REFERENCES baggage_case (reference),
    CONSTRAINT fk_scan_location FOREIGN KEY (location_code) REFERENCES storage_location (code),
    CONSTRAINT ck_scan_type CHECK (scan_type IN
        ('SIGHTING','MATCH','STORE','RETRIEVE','LOAD','HANDOVER'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE IF NOT EXISTS custody_transfer (
    id                BIGINT      NOT NULL AUTO_INCREMENT,
    case_reference    VARCHAR(16) NOT NULL,
    from_custodian_id BIGINT      NULL,
    to_custodian_id   BIGINT      NOT NULL,
    location_code     VARCHAR(24) NOT NULL,
    device_id         VARCHAR(32) NOT NULL,
    acknowledgement   VARCHAR(64) NOT NULL,
    note              VARCHAR(500) NULL,
    occurred_at       DATETIME(3) NOT NULL,
    recorded_at       DATETIME(3) NOT NULL,
    request_id        VARCHAR(64) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uq_custody_request UNIQUE (request_id),
    INDEX ix_custody_case (case_reference, occurred_at),
    INDEX ix_custody_to (to_custodian_id),
    CONSTRAINT fk_custody_case FOREIGN KEY (case_reference) REFERENCES baggage_case (reference),
    CONSTRAINT fk_custody_from FOREIGN KEY (from_custodian_id) REFERENCES app_user (id),
    CONSTRAINT fk_custody_to   FOREIGN KEY (to_custodian_id) REFERENCES app_user (id),
    CONSTRAINT fk_custody_location FOREIGN KEY (location_code) REFERENCES storage_location (code),
    CONSTRAINT ck_custody_parties CHECK (
        from_custodian_id IS NULL OR from_custodian_id <> to_custodian_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE IF NOT EXISTS release_record (
    id                BIGINT       NOT NULL AUTO_INCREMENT,
    case_reference    VARCHAR(16)  NOT NULL,
    released_by       BIGINT       NOT NULL,
    decision          VARCHAR(200) NOT NULL,
    policy_name       VARCHAR(40)  NOT NULL,
    supervisor_id     BIGINT       NULL,
    supervisor_reason VARCHAR(500) NULL,
    receipt_code      VARCHAR(32)  NOT NULL,
    released_at       DATETIME(3)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uq_release_case UNIQUE (case_reference),
    CONSTRAINT uq_release_receipt UNIQUE (receipt_code),
    CONSTRAINT fk_release_case FOREIGN KEY (case_reference) REFERENCES baggage_case (reference),
    CONSTRAINT fk_release_by FOREIGN KEY (released_by) REFERENCES app_user (id),
    CONSTRAINT fk_release_supervisor FOREIGN KEY (supervisor_id) REFERENCES app_user (id),
    -- An exceptional release must name both the approving supervisor and the reason.
    CONSTRAINT ck_release_exception CHECK (
        (supervisor_id IS NULL AND supervisor_reason IS NULL)
        OR (supervisor_id IS NOT NULL AND supervisor_reason IS NOT NULL))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE IF NOT EXISTS delivery_task (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    case_reference VARCHAR(16)  NOT NULL,
    courier_id     BIGINT       NULL,
    address        VARCHAR(400) NOT NULL,
    status         VARCHAR(12)  NOT NULL,
    created_at     DATETIME(3)  NOT NULL,
    due_by         DATETIME(3)  NOT NULL,
    assigned_at    DATETIME(3)  NULL,
    completed_at   DATETIME(3)  NULL,
    failure_reason VARCHAR(300) NULL,
    PRIMARY KEY (id),
    CONSTRAINT uq_delivery_case UNIQUE (case_reference),
    INDEX ix_delivery_status (status),
    INDEX ix_delivery_courier (courier_id),
    CONSTRAINT fk_delivery_case FOREIGN KEY (case_reference) REFERENCES baggage_case (reference),
    CONSTRAINT fk_delivery_courier FOREIGN KEY (courier_id) REFERENCES app_user (id),
    CONSTRAINT ck_delivery_status CHECK (status IN
        ('PENDING','ASSIGNED','IN_TRANSIT','DELIVERED','FAILED','CANCELLED')),
    CONSTRAINT ck_delivery_courier CHECK (status = 'PENDING' OR courier_id IS NOT NULL),
    CONSTRAINT ck_delivery_failure CHECK (status <> 'FAILED' OR failure_reason IS NOT NULL),
    CONSTRAINT ck_delivery_done CHECK (status <> 'DELIVERED' OR completed_at IS NOT NULL),
    CONSTRAINT ck_delivery_due CHECK (due_by > created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE IF NOT EXISTS audit_event (
    id             BIGINT      NOT NULL AUTO_INCREMENT,
    occurred_at    DATETIME(3) NOT NULL,
    actor_id       BIGINT      NULL,
    actor_name     VARCHAR(64) NOT NULL,
    action         VARCHAR(48) NOT NULL,
    entity_type    VARCHAR(32) NOT NULL,
    entity_id      VARCHAR(64) NULL,
    outcome        VARCHAR(10) NOT NULL,
    detail         VARCHAR(1000) NULL,
    correlation_id VARCHAR(64) NULL,
    PRIMARY KEY (id),
    INDEX ix_audit_occurred (occurred_at),
    INDEX ix_audit_entity (entity_type, entity_id),
    INDEX ix_audit_correlation (correlation_id),
    INDEX ix_audit_actor (actor_id),
    CONSTRAINT ck_audit_outcome CHECK (outcome IN ('SUCCESS','DENIED','FAILED'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

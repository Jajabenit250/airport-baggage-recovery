-- ---------------------------------------------------------------------------
-- Reference data for MySQL. Safe to run repeatedly: every statement is an
-- INSERT ... ON DUPLICATE KEY UPDATE, so re-running the bootstrap refreshes the
-- rows rather than duplicating or failing on them.
--
-- Only non-sensitive reference data lives here. Staff accounts are created by
-- DemoDataSeeder instead, because a password verifier has to be produced by
-- PBKDF2 at run time — putting a hash in a checked-in script would be a
-- credential in source control, which is exactly what the security review
-- forbids.
-- ---------------------------------------------------------------------------

INSERT INTO storage_location (code, terminal, zone_code, label, is_secure) VALUES
    ('T1-DESK-01',  'Terminal 1', 'DESK',     'Terminal 1 baggage service desk',    TRUE),
    ('T1-BELT-03',  'Terminal 1', 'BELT',     'Terminal 1 arrivals belt 3',         FALSE),
    ('T1-STORE-A1', 'Terminal 1', 'STORE',    'Terminal 1 secure store, rack A1',   TRUE),
    ('T1-STORE-A2', 'Terminal 1', 'STORE',    'Terminal 1 secure store, rack A2',   TRUE),
    ('T2-DESK-01',  'Terminal 2', 'DESK',     'Terminal 2 baggage service desk',    TRUE),
    ('T2-BELT-07',  'Terminal 2', 'BELT',     'Terminal 2 arrivals belt 7',         FALSE),
    ('T2-STORE-B1', 'Terminal 2', 'STORE',    'Terminal 2 secure store, rack B1',   TRUE),
    ('SORT-HALL',   'Airside',    'BELT',     'Central sortation hall',             FALSE),
    ('VAN-KGL-01',  'Landside',   'VEHICLE',  'Courier van KGL-01',                 FALSE),
    ('VAN-KGL-02',  'Landside',   'VEHICLE',  'Courier van KGL-02',                 FALSE),
    ('HANDOVER-01', 'Landside',   'HANDOVER', 'Passenger handover point, arrivals',  TRUE)
AS new_location
ON DUPLICATE KEY UPDATE
    terminal  = new_location.terminal,
    zone_code = new_location.zone_code,
    label     = new_location.label,
    is_secure = new_location.is_secure;

INSERT INTO case_sequence (station_code, seq_year, next_value) VALUES ('KGL', 2026, 1)
AS new_sequence
ON DUPLICATE KEY UPDATE station_code = new_sequence.station_code;

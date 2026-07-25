-- ---------------------------------------------------------------------------
-- Reference data. Safe to run repeatedly: every statement is a MERGE keyed on
-- the primary key, so re-running the bootstrap never duplicates a row.
--
-- Only non-sensitive reference data lives here. Staff accounts are created by
-- DemoDataSeeder instead, because a password verifier has to be produced by
-- PBKDF2 at run time — putting a hash in a checked-in script would be a
-- credential in source control, which is exactly what the security review
-- forbids.
-- ---------------------------------------------------------------------------

MERGE INTO storage_location (code, terminal, zone_code, label, is_secure) KEY (code) VALUES
    ('T1-DESK-01',  'Terminal 1', 'DESK',     'Terminal 1 baggage service desk',       TRUE),
    ('T1-BELT-03',  'Terminal 1', 'BELT',     'Terminal 1 arrivals belt 3',            FALSE),
    ('T1-STORE-A1', 'Terminal 1', 'STORE',    'Terminal 1 secure store, rack A1',      TRUE),
    ('T1-STORE-A2', 'Terminal 1', 'STORE',    'Terminal 1 secure store, rack A2',      TRUE),
    ('T2-DESK-01',  'Terminal 2', 'DESK',     'Terminal 2 baggage service desk',       TRUE),
    ('T2-BELT-07',  'Terminal 2', 'BELT',     'Terminal 2 arrivals belt 7',            FALSE),
    ('T2-STORE-B1', 'Terminal 2', 'STORE',    'Terminal 2 secure store, rack B1',      TRUE),
    ('SORT-HALL',   'Airside',    'BELT',     'Central sortation hall',                FALSE),
    ('VAN-KGL-01',  'Landside',   'VEHICLE',  'Courier van KGL-01',                    FALSE),
    ('VAN-KGL-02',  'Landside',   'VEHICLE',  'Courier van KGL-02',                    FALSE),
    ('HANDOVER-01', 'Landside',   'HANDOVER', 'Passenger handover point, arrivals',    TRUE);

MERGE INTO case_sequence (station_code, seq_year, next_value) KEY (station_code, seq_year) VALUES
    ('KGL', 2026, 1);

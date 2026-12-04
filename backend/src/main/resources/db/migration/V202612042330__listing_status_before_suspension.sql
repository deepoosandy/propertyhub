-- listing module: REINSTATE restores the status a listing had before SUSPEND (REQ-002 rule 9, T-018).
-- Set on suspend (ACTIVE or PAUSED), cleared on reinstate; NULL for every other listing.

ALTER TABLE properties
    ADD COLUMN status_before_suspension VARCHAR(32) NULL AFTER status,
    ADD CONSTRAINT ck_properties_status_before_suspension
        CHECK (status_before_suspension IS NULL
               OR status_before_suspension COLLATE utf8mb4_bin IN ('ACTIVE', 'PAUSED'));

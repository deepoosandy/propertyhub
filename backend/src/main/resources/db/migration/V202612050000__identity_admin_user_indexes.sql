-- T-020 admin user search (GET /admin/users) and broker verification queue order.

-- Phone suffix search: reversed phone so "last N digits" becomes an indexable prefix (LIKE 'rev%').
-- Separate statements: adding a VIRTUAL column alone is ALGORITHM=INSTANT; the index builds
-- online (INPLACE, LOCK=NONE) afterwards.
ALTER TABLE users
    ADD COLUMN phone_reversed VARCHAR(16) GENERATED ALWAYS AS (REVERSE(phone)) VIRTUAL;
CREATE INDEX ix_users_phone_reversed ON users (phone_reversed);

-- Admin user list, newest first, soft-deleted rows excluded (deleted_at IS NULL is a ref lookup).
CREATE INDEX ix_users_deleted_created ON users (deleted_at, created_at);

-- Admin role filter (PK is (user_id, role), so lookups by role alone need their own index).
CREATE INDEX ix_user_roles_role ON user_roles (role);

-- Verification queue: set only when a profile enters PENDING, so later edits keep its place.
ALTER TABLE broker_profiles
    ADD COLUMN verification_requested_at DATETIME(6) NULL AFTER verified_at;
UPDATE broker_profiles
   SET verification_requested_at = updated_at
 WHERE verification_status = 'PENDING';

-- Admin brokerVerification filter; PENDING queue sorts oldest request first.
CREATE INDEX ix_broker_profiles_status_requested
    ON broker_profiles (verification_status, verification_requested_at);

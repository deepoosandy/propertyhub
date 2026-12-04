-- listing module: moderation outcome visible to the poster and review-queue ordering (T-008, REQ-002).
-- rejection_reason_code / rejection_note: last REJECT decision; cleared when the poster resubmits or renews.
-- submitted_at: when the listing last entered PENDING_REVIEW (submit, renew, material edit of a live listing).

ALTER TABLE properties
    ADD COLUMN rejection_reason_code VARCHAR(50)   NULL AFTER expires_at,
    ADD COLUMN rejection_note        VARCHAR(1000) NULL AFTER rejection_reason_code,
    ADD COLUMN submitted_at          DATETIME(6)   NULL AFTER rejection_note;

-- listings already waiting for review keep their relative order
UPDATE properties SET submitted_at = updated_at WHERE status = 'PENDING_REVIEW' AND submitted_at IS NULL;

-- moderation queue: status filter, oldest submitted first
CREATE INDEX idx_review_queue ON properties (status, submitted_at);

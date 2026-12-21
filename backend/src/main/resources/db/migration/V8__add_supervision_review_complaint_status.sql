-- V7 introduced the application-level cooldown state.  Use a separate
-- migration so databases that have already applied V7 keep a valid Flyway
-- history and receive the required database constraint update.
ALTER TABLE complaints DROP CONSTRAINT IF EXISTS complaints_status_check;
ALTER TABLE complaints ADD CONSTRAINT complaints_status_check CHECK (status IN (
  'PENDING_VERIFICATION', 'SUPERVISION_REVIEW', 'REJECTED', 'VERIFIED',
  'ASSIGNMENT_QUEUED', 'ASSIGNED', 'IN_PROGRESS', 'CLEANUP_SUBMITTED',
  'CLOSED', 'CANCELLED'
));

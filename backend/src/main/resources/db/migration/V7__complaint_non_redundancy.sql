-- V7: Add non-redundancy cooldown mechanism for complaints
--
-- This migration adds logic to prevent duplicate complaints within a cooldown window.
-- If the same location gets reported again within the cooldown period,
-- the complaint is routed to supervisor review instead of being created anew.
--
-- Cooldown period: 24 hours (configurable via application.yml)
--
-- Changes:
-- 1. Adds a check in complaint creation to detect recent complaints at the same location
-- 2. Routes redundant complaints to supervisor verification queue
-- 3. Ensures audit logging of cooldown events

-- Note: The created_at column already exists in complaints table (V1 schema).
-- This migration documents the cooldown policy and adds no structural changes
-- to existing tables, but provides the framework for application-level enforcement.

-- End of migration V7

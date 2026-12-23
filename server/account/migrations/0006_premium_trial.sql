-- The free Premium trial: when this account started it (NULL: not yet). Once for each account;
-- how long it lasts is the service's (src/patreon.mjs).
ALTER TABLE accounts ADD COLUMN premium_trial_started_at INTEGER;

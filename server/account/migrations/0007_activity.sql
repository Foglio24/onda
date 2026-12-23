-- Which apps an account uses and on which days: what the developer's dashboard counts, and what
-- "Scarica i tuoi dati" gives back. No device identifiers and no addresses. Rows not seen for 400
-- days are deleted (src/activity.mjs).
CREATE TABLE account_apps (
  account_id TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
  -- iphone, ipad, mac, android, windows or web (the account page); apple and other for versions of
  -- the apps that don't say which they are.
  platform TEXT NOT NULL,
  version TEXT,
  look TEXT,
  first_seen_at INTEGER NOT NULL,
  last_seen_at INTEGER NOT NULL,
  PRIMARY KEY (account_id, platform)
);

CREATE TABLE account_days (
  account_id TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
  -- YYYY-MM-DD, in Italy.
  day TEXT NOT NULL,
  PRIMARY KEY (account_id, day)
);
CREATE INDEX account_days_day ON account_days(day);

-- Whether the activity goes back to the account's first day: not for the accounts from before this.
ALTER TABLE accounts ADD COLUMN activity_complete INTEGER NOT NULL DEFAULT 1 CHECK (activity_complete IN (0, 1));
UPDATE accounts SET activity_complete = 0;

-- The account that can open the dashboard, set in the database only (see README), and until when a
-- session has it open.
ALTER TABLE accounts ADD COLUMN developer INTEGER NOT NULL DEFAULT 0 CHECK (developer IN (0, 1));
ALTER TABLE sessions ADD COLUMN developer_until INTEGER;

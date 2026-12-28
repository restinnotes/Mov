CREATE TABLE IF NOT EXISTS open_stats_daily (
  contributor TEXT NOT NULL,
  day TEXT NOT NULL,
  entries TEXT NOT NULL,
  updated_at INTEGER NOT NULL,
  PRIMARY KEY(contributor, day)
) WITHOUT ROWID;

CREATE INDEX IF NOT EXISTS idx_open_stats_daily_day ON open_stats_daily(day);

-- The date the citizen says their complaint was resolved; empty while it is open.
ALTER TABLE tracked_complaints ADD COLUMN resolved_on DATE;

-- Public totals are counted per state
CREATE INDEX idx_tracked_complaints_state ON tracked_complaints(state);

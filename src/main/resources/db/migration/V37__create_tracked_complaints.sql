-- A citizen's own note of a complaint made on an official channel. Nothing is sent anywhere.
CREATE TABLE tracked_complaints (
    id          BIGSERIAL PRIMARY KEY,
    user_id     BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    state       VARCHAR(60) NOT NULL,
    problem     VARCHAR(120) NOT NULL,
    body        VARCHAR(200) NOT NULL,
    reference   VARCHAR(60) NOT NULL,
    filed_on    DATE NOT NULL,
    limit_hours INTEGER,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_tracked_complaints_user ON tracked_complaints(user_id, id);

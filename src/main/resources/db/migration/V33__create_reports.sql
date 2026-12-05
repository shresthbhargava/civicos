ALTER TABLE departments ADD COLUMN is_demo BOOLEAN NOT NULL DEFAULT FALSE;

-- Demonstration departments. They are not real public bodies.
INSERT INTO departments (name, code, jurisdiction_level, is_demo) VALUES
    ('Demo Municipal Roads Department', 'DEMO_ROADS', 'LOCAL', TRUE),
    ('Demo Sanitation Department', 'DEMO_SANITATION', 'LOCAL', TRUE),
    ('Demo Water Supply Department', 'DEMO_WATER', 'LOCAL', TRUE),
    ('Demo Drainage Department', 'DEMO_DRAINAGE', 'LOCAL', TRUE),
    ('Demo Street Lighting Department', 'DEMO_LIGHTING', 'LOCAL', TRUE),
    ('Demo Public Works Department', 'DEMO_WORKS', 'LOCAL', TRUE);

CREATE TABLE report_categories (
    code VARCHAR(30) PRIMARY KEY,
    name VARCHAR(100) NOT NULL
);

INSERT INTO report_categories (code, name) VALUES
    ('ROAD_DAMAGE', 'Road damage'),
    ('GARBAGE', 'Garbage'),
    ('WATER_SUPPLY', 'Water supply'),
    ('DRAINAGE', 'Drainage'),
    ('STREETLIGHT', 'Streetlight'),
    ('OTHER_INFRASTRUCTURE', 'Other public infrastructure');

CREATE TABLE reports (
    id                  BIGSERIAL PRIMARY KEY,
    tracking_id         VARCHAR(20) NOT NULL UNIQUE,
    reporter_id         BIGINT NOT NULL REFERENCES users(id),
    category_code       VARCHAR(30) NOT NULL REFERENCES report_categories(code),
    description         TEXT NOT NULL,
    latitude            DOUBLE PRECISION NOT NULL CHECK (latitude BETWEEN -90 AND 90),
    longitude           DOUBLE PRECISION NOT NULL CHECK (longitude BETWEEN -180 AND 180),
    address_hint        VARCHAR(200),
    department_id       BIGINT REFERENCES departments(id),
    assigned_officer_id BIGINT REFERENCES users(id),
    status              VARCHAR(20) NOT NULL CHECK (status IN
                            ('SUBMITTED','ACKNOWLEDGED','ASSIGNED','IN_PROGRESS','RESOLVED','REJECTED')),
    version             BIGINT NOT NULL,
    idempotency_key     UUID NOT NULL,
    created_at          TIMESTAMPTZ NOT NULL,
    updated_at          TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_reports_reporter_key UNIQUE (reporter_id, idempotency_key)
);

CREATE INDEX idx_reports_department_status ON reports(department_id, status);
CREATE INDEX idx_reports_reporter ON reports(reporter_id);

CREATE TABLE report_events (
    id              BIGSERIAL PRIMARY KEY,
    report_id       BIGINT NOT NULL REFERENCES reports(id),
    actor_id        BIGINT REFERENCES users(id),
    actor_role      VARCHAR(20) NOT NULL,
    type            VARCHAR(30) NOT NULL,
    from_status     VARCHAR(20),
    to_status       VARCHAR(20),
    note            VARCHAR(2000),
    citizen_visible BOOLEAN NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_report_events_report ON report_events(report_id, id);

-- History is append-only, whatever the application code does
CREATE FUNCTION report_events_reject_change() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'report_events is append-only';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER report_events_no_change
    BEFORE UPDATE OR DELETE ON report_events
    FOR EACH ROW EXECUTE FUNCTION report_events_reject_change();

CREATE TRIGGER report_events_no_truncate
    BEFORE TRUNCATE ON report_events
    FOR EACH STATEMENT EXECUTE FUNCTION report_events_reject_change();

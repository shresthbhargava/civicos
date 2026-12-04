CREATE EXTENSION IF NOT EXISTS postgis;

-- Illustrative wards over central Delhi. They are not official boundaries.
CREATE TABLE wards (
    code     VARCHAR(20) PRIMARY KEY,
    name     VARCHAR(100) NOT NULL,
    boundary geometry(Polygon, 4326) NOT NULL
);

CREATE INDEX idx_wards_boundary ON wards USING GIST (boundary);

-- ST_MakeEnvelope takes west, south, east, north (longitude before latitude)
INSERT INTO wards (code, name, boundary) VALUES
    ('DW-1', 'Demo Ward 1', ST_MakeEnvelope(77.14, 28.615, 77.21, 28.68, 4326)),
    ('DW-2', 'Demo Ward 2', ST_MakeEnvelope(77.21, 28.615, 77.28, 28.68, 4326)),
    ('DW-3', 'Demo Ward 3', ST_MakeEnvelope(77.14, 28.55, 77.21, 28.615, 4326)),
    ('DW-4', 'Demo Ward 4', ST_MakeEnvelope(77.21, 28.55, 77.28, 28.615, 4326));

CREATE TABLE routing_rules (
    ward_code     VARCHAR(20) NOT NULL REFERENCES wards(code),
    category_code VARCHAR(30) NOT NULL REFERENCES report_categories(code),
    department_id BIGINT NOT NULL REFERENCES departments(id),
    PRIMARY KEY (ward_code, category_code)
);

-- OTHER_INFRASTRUCTURE has no rule on purpose: an admin decides where it goes
INSERT INTO routing_rules (ward_code, category_code, department_id)
SELECT w.code, r.category_code, d.id
FROM wards w
CROSS JOIN (VALUES
    ('ROAD_DAMAGE', 'DEMO_ROADS'),
    ('GARBAGE', 'DEMO_SANITATION'),
    ('WATER_SUPPLY', 'DEMO_WATER'),
    ('DRAINAGE', 'DEMO_DRAINAGE'),
    ('STREETLIGHT', 'DEMO_LIGHTING')
) AS r(category_code, department_code)
JOIN departments d ON d.code = r.department_code;

CREATE TABLE officer_wards (
    officer_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    ward_code  VARCHAR(20) NOT NULL REFERENCES wards(code),
    PRIMARY KEY (officer_id, ward_code)
);

-- Officers created before wards existed keep the reach they had
INSERT INTO officer_wards (officer_id, ward_code)
SELECT u.id, w.code FROM users u CROSS JOIN wards w WHERE u.role = 'OFFICER';

-- Reports filed before this migration have no ward
ALTER TABLE reports
    ADD COLUMN ward_code VARCHAR(20) REFERENCES wards(code),
    ADD COLUMN suggested_officer_id BIGINT REFERENCES users(id);

-- Automatic routing has no human actor
ALTER TABLE report_events ALTER COLUMN actor_role DROP NOT NULL;

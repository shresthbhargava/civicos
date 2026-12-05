-- The demonstration reporting workflow of V33 was removed from the product.
-- Applied migrations are never deleted, so its objects are dropped here.
DROP TABLE IF EXISTS officer_wards, routing_rules, wards, report_evidence, report_events, reports, report_categories;
DROP FUNCTION IF EXISTS report_events_reject_change();
UPDATE users SET department_id = NULL WHERE department_id IN (SELECT id FROM departments WHERE is_demo);
DELETE FROM departments WHERE is_demo;
ALTER TABLE departments DROP COLUMN is_demo;

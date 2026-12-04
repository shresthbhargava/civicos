-- Seeded officials have not been checked against an official source, so none are shown
-- publicly until someone verifies them.
ALTER TABLE officials ADD COLUMN verified BOOLEAN NOT NULL DEFAULT FALSE;

-- Supabase publishes every table in the public schema through its Data API
-- (https://<project>.supabase.co/rest/v1/...), reached with the project's anon key.
-- CivicOS never uses that API: the browser talks only to the Spring backend,
-- and the backend connects as the owner of these tables.
--
-- 1. Turn on row-level security for every table here. With RLS on and no policy,
--    the Data API roles (anon, authenticated) see and change no rows at all.
--    The owner is not subject to RLS unless FORCE ROW LEVEL SECURITY is set,
--    so the backend keeps working as before.
DO $$
DECLARE
    t record;
BEGIN
    FOR t IN
        SELECT c.relname
        FROM pg_class c
        JOIN pg_namespace n ON n.oid = c.relnamespace
        WHERE n.nspname = 'public'
          AND c.relkind IN ('r', 'p')
          AND NOT c.relrowsecurity
          -- Flyway holds a lock on its own history table while this runs, so
          -- altering it here would wait forever. afterMigrate.sql handles it.
          AND c.relname <> 'flyway_schema_history'
    LOOP
        EXECUTE format('ALTER TABLE public.%I ENABLE ROW LEVEL SECURITY', t.relname);
    END LOOP;
END $$;

-- 2. Take away the table rights Supabase grants those roles by default, so that
--    even a policy added by mistake later could not open a table to the API.
--    Plain PostgreSQL (local, CI, tests) has no such roles, so this step is skipped there.
DO $$
DECLARE
    api_role text;
BEGIN
    FOREACH api_role IN ARRAY ARRAY['anon', 'authenticated'] LOOP
        IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = api_role) THEN
            EXECUTE format('REVOKE ALL ON ALL TABLES IN SCHEMA public FROM %I', api_role);
            EXECUTE format('REVOKE ALL ON ALL SEQUENCES IN SCHEMA public FROM %I', api_role);
            -- Tables this user creates in later migrations start without those rights too
            EXECUTE format('ALTER DEFAULT PRIVILEGES IN SCHEMA public REVOKE ALL ON TABLES FROM %I', api_role);
            EXECUTE format('ALTER DEFAULT PRIVILEGES IN SCHEMA public REVOKE ALL ON SEQUENCES FROM %I', api_role);
        END IF;
    END LOOP;
END $$;

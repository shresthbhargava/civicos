-- Flyway runs this after every migrate, once its history table is no longer in use.
-- Turn row-level security on for that table too, so Supabase's Data API cannot read or
-- rewrite the migration history. It does nothing once RLS is already on.
DO $$
BEGIN
    IF EXISTS (
        SELECT 1
        FROM pg_class c
        JOIN pg_namespace n ON n.oid = c.relnamespace
        WHERE n.nspname = 'public'
          AND c.relname = 'flyway_schema_history'
          AND NOT c.relrowsecurity
    ) THEN
        ALTER TABLE public.flyway_schema_history ENABLE ROW LEVEL SECURITY;
    END IF;
END $$;

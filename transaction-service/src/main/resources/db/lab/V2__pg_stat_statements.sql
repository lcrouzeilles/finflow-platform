-- Per-query timings for the PostgreSQL dashboard (postgres-exporter's
-- stat_statements collector). The library is preloaded only by the lab's
-- postgres command; elsewhere the extension exists but collects nothing.
CREATE EXTENSION IF NOT EXISTS pg_stat_statements WITH SCHEMA public;

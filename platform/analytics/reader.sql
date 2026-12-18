-- psql, run as owner in the existing application database. Supply the login separately.
-- Example: psql -v reader=recreated_reader -f reader.sql
BEGIN;
GRANT USAGE ON SCHEMA public TO :"reader";
GRANT SELECT (id,minecraft_uuid,platform_user_id,started_at,ended_at,duration_seconds)
  ON public.telemetry_session TO :"reader";
GRANT SELECT (id,minecraft_uuid,platform_user_id,subject_id,type,detail,occurred_at,duration_seconds,received_at)
  ON public.telemetry_event TO :"reader";
GRANT SELECT (id,platform_user_id,attempt_id,type,code,numeric_value,elapsed_ms,version,occurred_at,received_at)
  ON public.launcher_telemetry_event TO :"reader";
-- Restrict player names and profile fields to the source DB. The collector reads only the roster count.
CREATE OR REPLACE VIEW public.analytics_boot_status AS
  SELECT boot_id,observed_at,online,dropped_events,ccec_version,received_at,
    CASE WHEN players='' THEN 0 ELSE cardinality(string_to_array(players,',')) END AS player_count
  FROM public.server_bridge_boot;
GRANT SELECT ON public.analytics_boot_status TO :"reader";
CREATE OR REPLACE VIEW public.analytics_city_names AS
  SELECT city->>'id' AS id,city->>'name' AS name FROM public.companion_snapshot
  CROSS JOIN LATERAL jsonb_array_elements(payload::jsonb->'cities') AS city;
GRANT SELECT ON public.analytics_city_names TO :"reader";
COMMIT;

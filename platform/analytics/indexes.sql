-- Optional. Run separately outside a transaction in a maintenance window.
CREATE INDEX CONCURRENTLY IF NOT EXISTS ix_analytics_event_received ON public.telemetry_event(received_at);
CREATE INDEX CONCURRENTLY IF NOT EXISTS ix_analytics_launcher_received ON public.launcher_telemetry_event(received_at);
CREATE INDEX CONCURRENTLY IF NOT EXISTS ix_analytics_session_start ON public.telemetry_session(started_at);
CREATE INDEX CONCURRENTLY IF NOT EXISTS ix_analytics_session_end ON public.telemetry_session(ended_at);

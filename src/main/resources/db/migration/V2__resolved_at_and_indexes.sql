-- GhostTrace 0.2.0: momento da resolução e índices das novas consultas.
ALTER TABLE incidents ADD COLUMN resolved_at TIMESTAMPTZ;

-- Detecção e timeline filtram por fingerprint + janela de tempo.
CREATE INDEX idx_events_fingerprint_occurred ON events (fingerprint, occurred_at);
-- Lista de incidentes filtra por status e ordena pela última ocorrência.
CREATE INDEX idx_incidents_status_last_seen ON incidents (status, last_seen_at DESC);
-- Replays de um incidente, do mais recente para o mais antigo.
CREATE INDEX idx_replays_incident_created ON replays (incident_id, created_at DESC);

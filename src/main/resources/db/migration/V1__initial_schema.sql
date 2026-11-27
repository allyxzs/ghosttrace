-- GhostTrace: esquema inicial
CREATE EXTENSION IF NOT EXISTS pgcrypto;

CREATE TABLE events (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    trace_id        VARCHAR(64)  NOT NULL,
    span_id         VARCHAR(32),
    parent_span_id  VARCHAR(32),
    service_name    VARCHAR(120) NOT NULL,
    environment     VARCHAR(60),
    event_type      VARCHAR(40)  NOT NULL,
    severity        VARCHAR(20)  NOT NULL,
    operation       VARCHAR(200),
    message         VARCHAR(500),
    exception_type  VARCHAR(250),
    fingerprint     VARCHAR(64),
    http_status     INTEGER,
    duration_ms     BIGINT,
    occurred_at     TIMESTAMPTZ  NOT NULL,
    received_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    attributes      JSONB
);

-- Índice composto: atende buscas por trace (timeline) e a verificação de
-- duplicidade do consumidor (trace_id + serviço + tipo + instante).
CREATE INDEX idx_events_trace       ON events (trace_id, service_name, event_type, occurred_at);
CREATE INDEX idx_events_fingerprint ON events (fingerprint);
CREATE INDEX idx_events_occurred    ON events (occurred_at);

CREATE TABLE incidents (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    fingerprint      VARCHAR(64)  NOT NULL UNIQUE,
    exception_type   VARCHAR(250) NOT NULL,
    service_name     VARCHAR(120) NOT NULL,
    status           VARCHAR(40)  NOT NULL,
    occurrence_count INTEGER      NOT NULL,
    first_seen_at    TIMESTAMPTZ  NOT NULL,
    last_seen_at     TIMESTAMPTZ  NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE replays (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    incident_id   UUID NOT NULL REFERENCES incidents (id),
    status        VARCHAR(40) NOT NULL,
    scenario_json JSONB,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

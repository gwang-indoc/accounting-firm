CREATE TABLE audit_logs (
    id              BIGSERIAL PRIMARY KEY,

    -- WHO
    performed_by    BIGINT          REFERENCES users(id) ON DELETE SET NULL,
    actor_role      VARCHAR(10)     NOT NULL,   -- 'ADMIN' | 'USER' | 'SYSTEM' | 'UNKNOWN'
    actor_email     VARCHAR(255)    NOT NULL,   -- immutable snapshot; authoritative identity if user is later deleted

    -- WHAT
    action          VARCHAR(50)     NOT NULL,
    resource_type   VARCHAR(50)     NOT NULL,
    resource_id     BIGINT,                     -- NULL when there is no single affected row (failed logins, bulk downloads, exports)

    -- CONTEXT
    client_id       BIGINT,                     -- denormalized for fast client-scoped queries; NULL for auth events
    ip_address      VARCHAR(45),
    user_agent      VARCHAR(512),
    description     TEXT,

    -- CHANGE DETAIL (updates only; changed fields, not full snapshots)
    old_values      JSONB,
    new_values      JSONB,

    -- WHEN
    performed_at    TIMESTAMPTZ     NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_audit_logs_client_id       ON audit_logs(client_id, performed_at DESC);
CREATE INDEX idx_audit_logs_performed_by    ON audit_logs(performed_by, performed_at DESC);
CREATE INDEX idx_audit_logs_resource        ON audit_logs(resource_type, resource_id, performed_at DESC);
CREATE INDEX idx_audit_logs_performed_at    ON audit_logs(performed_at DESC);
CREATE INDEX idx_audit_logs_action          ON audit_logs(action);

CREATE TABLE identity.staff_user (
    id uuid PRIMARY KEY,
    username text NOT NULL UNIQUE CHECK (username = lower(username)),
    display_name text NOT NULL,
    password_hash text NOT NULL,
    status text NOT NULL CHECK (status IN ('ACTIVE', 'DISABLED')),
    locale text NOT NULL DEFAULT 'fr' CHECK (locale IN ('fr', 'ar')),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    revision bigint NOT NULL DEFAULT 0
);
CREATE TABLE identity.role (code text PRIMARY KEY);
CREATE TABLE identity.permission (code text PRIMARY KEY);
CREATE TABLE identity.user_role (
    user_id uuid NOT NULL REFERENCES identity.staff_user(id),
    role_code text NOT NULL REFERENCES identity.role(code),
    PRIMARY KEY (user_id, role_code)
);
CREATE TABLE identity.role_permission (
    role_code text NOT NULL REFERENCES identity.role(code),
    permission_code text NOT NULL REFERENCES identity.permission(code),
    PRIMARY KEY (role_code, permission_code)
);
CREATE TABLE identity.audit_entry (
    id uuid PRIMARY KEY,
    actor_user_id uuid REFERENCES identity.staff_user(id),
    action text NOT NULL,
    outcome text NOT NULL,
    recorded_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX audit_entry_actor_time ON identity.audit_entry(actor_user_id, recorded_at);
INSERT INTO identity.role VALUES ('ADMIN'), ('PLANNER'), ('DISPATCHER'), ('MANAGER');
INSERT INTO identity.permission VALUES ('NETWORK_READ'), ('NETWORK_WRITE'), ('RUN_READ'), ('RUN_START');
INSERT INTO identity.role_permission VALUES
    ('PLANNER', 'NETWORK_READ'), ('PLANNER', 'NETWORK_WRITE'), ('PLANNER', 'RUN_READ'),
    ('DISPATCHER', 'NETWORK_READ'), ('DISPATCHER', 'RUN_READ'), ('DISPATCHER', 'RUN_START'),
    ('MANAGER', 'NETWORK_READ'), ('MANAGER', 'RUN_READ');

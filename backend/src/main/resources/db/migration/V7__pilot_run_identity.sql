-- An approved pilot is provisioned explicitly after qualification and staff review.
CREATE TABLE simulation.pilot_release (
    scenario_version_id uuid PRIMARY KEY,
    plan_version_id uuid NOT NULL REFERENCES scheduling.imported_plan(id),
    service_date date NOT NULL,
    seed integer NOT NULL CHECK (seed >= 0),
    horizon_ms bigint NOT NULL CHECK (horizon_ms BETWEEN 1 AND 9007199254740991),
    snapshot_sha char(64) NOT NULL CHECK (snapshot_sha ~ '^[0-9a-f]{64}$'),
    manifest jsonb NOT NULL CHECK (jsonb_typeof(manifest) = 'object'),
    CHECK (snapshot_sha = encode(sha256(convert_to(manifest::text, 'UTF8')), 'hex')),
    approved_by uuid NOT NULL REFERENCES identity.staff_user(id),
    approved_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE simulation.run (
    id uuid PRIMARY KEY,
    scenario_version_id uuid NOT NULL REFERENCES simulation.pilot_release(scenario_version_id),
    plan_version_id uuid NOT NULL REFERENCES scheduling.imported_plan(id),
    service_date date NOT NULL,
    seed integer NOT NULL,
    horizon_ms bigint NOT NULL,
    pace_mode text NOT NULL CHECK (pace_mode IN ('PACED', 'FAST')),
    snapshot_sha char(64) NOT NULL,
    input_manifest jsonb NOT NULL,
    requested_by uuid NOT NULL REFERENCES identity.staff_user(id),
    idempotency_key text NOT NULL CHECK (length(idempotency_key) BETWEEN 1 AND 128),
    status text NOT NULL DEFAULT 'CREATED' CHECK (status IN ('CREATED','INITIALIZING','RUNNING','PAUSED','FINALIZING','VALIDATING','COMPLETED','FAILED','CANCELLED')),
    revision bigint NOT NULL DEFAULT 0,
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (requested_by, idempotency_key)
);

CREATE TABLE simulation.execution_attempt (
    id uuid PRIMARY KEY,
    run_id uuid NOT NULL REFERENCES simulation.run(id),
    attempt_no integer NOT NULL CHECK (attempt_no > 0),
    token_digest char(64) NOT NULL CHECK (token_digest ~ '^[0-9a-f]{64}$'),
    last_ack_sequence bigint NOT NULL DEFAULT 0 CHECK (last_ack_sequence >= 0),
    state text NOT NULL DEFAULT 'RESERVED',
    UNIQUE (run_id, attempt_no),
    UNIQUE (run_id, id)
);

CREATE TABLE simulation.execution_slot (
    slot_key text PRIMARY KEY,
    run_id uuid UNIQUE,
    attempt_id uuid,
    reserved_at timestamptz,
    CHECK ((run_id IS NULL) = (attempt_id IS NULL)),
    FOREIGN KEY (run_id, attempt_id) REFERENCES simulation.execution_attempt(run_id,id)
);
INSERT INTO simulation.execution_slot(slot_key) VALUES ('SUMO');

CREATE TABLE integration.pilot_start_command (
    id uuid PRIMARY KEY,
    run_id uuid NOT NULL UNIQUE,
    attempt_id uuid NOT NULL,
    status text NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','DELIVERING','ACKNOWLEDGED','FAILED','CANCELLED')),
    created_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (run_id, attempt_id) REFERENCES simulation.execution_attempt(run_id,id)
);

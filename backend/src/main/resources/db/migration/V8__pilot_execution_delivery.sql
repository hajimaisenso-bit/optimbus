INSERT INTO identity.permission VALUES ('RUN_RELEASE');

CREATE FUNCTION simulation.reject_pilot_release_mutation() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'Published pilot releases are immutable';
END;
$$;
CREATE TRIGGER immutable_pilot_release BEFORE UPDATE OR DELETE ON simulation.pilot_release
    FOR EACH ROW EXECUTE FUNCTION simulation.reject_pilot_release_mutation();

ALTER TABLE simulation.execution_attempt
    ADD COLUMN last_status_sequence bigint NOT NULL DEFAULT 0,
    ADD COLUMN last_status jsonb,
    ADD COLUMN heartbeat_at timestamptz,
    ADD COLUMN process_terminated boolean NOT NULL DEFAULT false,
    ADD COLUMN sim_time_ms bigint,
    ADD COLUMN failure_code text;

CREATE TABLE integration.pilot_batch_receipt (
    run_id uuid NOT NULL,
    attempt_id uuid NOT NULL,
    first_sequence bigint NOT NULL CHECK (first_sequence > 0),
    last_sequence bigint NOT NULL CHECK (last_sequence >= first_sequence),
    batch_sha char(64) NOT NULL,
    persisted_at timestamptz,
    PRIMARY KEY (run_id, attempt_id, first_sequence),
    FOREIGN KEY (run_id, attempt_id) REFERENCES simulation.execution_attempt(run_id,id)
);

ALTER TABLE integration.pilot_start_command
    ADD COLUMN application_state text NOT NULL DEFAULT 'PENDING' CHECK (application_state IN ('PENDING','APPLIED','REJECTED')),
    ADD COLUMN application_reason text,
    ADD COLUMN applied_at timestamptz;

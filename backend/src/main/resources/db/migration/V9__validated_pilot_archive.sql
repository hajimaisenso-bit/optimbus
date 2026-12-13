CREATE TABLE simulation.pilot_archive (
    run_id uuid PRIMARY KEY,
    attempt_id uuid NOT NULL,
    manifest jsonb NOT NULL,
    manifest_sha char(64) NOT NULL,
    replay_sha char(64) NOT NULL,
    validated_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (run_id, attempt_id) REFERENCES simulation.execution_attempt(run_id, id)
);

ALTER TABLE simulation.run ADD COLUMN archive_failure text;

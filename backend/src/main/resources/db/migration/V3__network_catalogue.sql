CREATE TABLE transport.source_dataset (
    id uuid PRIMARY KEY,
    source_key text NOT NULL UNIQUE,
    name text NOT NULL
);

CREATE TABLE transport.network_version (
    id uuid PRIMARY KEY,
    dataset_id uuid NOT NULL REFERENCES transport.source_dataset(id),
    version_no integer NOT NULL CHECK (version_no > 0),
    source_sha char(64) NOT NULL,
    validation_report jsonb NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (dataset_id, version_no),
    UNIQUE (dataset_id, source_sha)
);

CREATE TABLE transport.line_identity (
    id uuid PRIMARY KEY,
    dataset_id uuid NOT NULL REFERENCES transport.source_dataset(id),
    external_route_id text NOT NULL,
    UNIQUE (dataset_id, external_route_id)
);

CREATE TABLE transport.line_definition (
    network_version_id uuid NOT NULL REFERENCES transport.network_version(id),
    line_id uuid NOT NULL REFERENCES transport.line_identity(id),
    public_code text NOT NULL,
    name text NOT NULL,
    PRIMARY KEY (network_version_id, line_id)
);

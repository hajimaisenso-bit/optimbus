CREATE TABLE transport.network_import (
    id uuid PRIMARY KEY,
    source_key text NOT NULL,
    dataset_name text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    status text NOT NULL CHECK (status IN ('pending','ready','rejected','confirmed')),
    archive bytea,
    preview jsonb,
    error text,
    version_id uuid REFERENCES transport.network_version(id)
);
CREATE INDEX network_import_pending ON transport.network_import(created_at) WHERE status = 'pending';

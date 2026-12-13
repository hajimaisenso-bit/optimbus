CREATE TABLE transport.route_pattern (
    id uuid PRIMARY KEY,
    network_version_id uuid NOT NULL REFERENCES transport.network_version,
    source_route_id text NOT NULL,
    direction text,
    destination text,
    shape_id text,
    stops jsonb NOT NULL,
    coordinates jsonb,
    UNIQUE(network_version_id,id)
);
CREATE INDEX route_pattern_line ON transport.route_pattern(network_version_id, source_route_id);
CREATE TABLE transport.pattern_trip (
    network_version_id uuid NOT NULL,
    trip_id text NOT NULL,
    pattern_id uuid NOT NULL,
    PRIMARY KEY(network_version_id,trip_id),
    FOREIGN KEY(network_version_id,pattern_id) REFERENCES transport.route_pattern(network_version_id,id)
);
CREATE INDEX pattern_trip_lookup ON transport.pattern_trip(pattern_id,trip_id);

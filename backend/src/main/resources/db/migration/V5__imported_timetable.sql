CREATE TABLE scheduling.imported_plan (
    id uuid PRIMARY KEY,
    network_version_id uuid NOT NULL UNIQUE REFERENCES transport.network_version(id)
);
CREATE TABLE scheduling.service_calendar (
    plan_id uuid NOT NULL REFERENCES scheduling.imported_plan(id),
    source_id text NOT NULL,
    starts date,
    ends date,
    weekdays integer NOT NULL CHECK (weekdays BETWEEN 0 AND 127),
    PRIMARY KEY(plan_id, source_id)
);
CREATE TABLE scheduling.service_exception (
    plan_id uuid NOT NULL,
    service_id text NOT NULL,
    service_date date NOT NULL,
    added boolean NOT NULL,
    PRIMARY KEY(plan_id, service_id, service_date),
    FOREIGN KEY(plan_id, service_id) REFERENCES scheduling.service_calendar
);
CREATE TABLE scheduling.imported_trip (
    plan_id uuid NOT NULL REFERENCES scheduling.imported_plan(id),
    source_id text NOT NULL,
    service_id text NOT NULL,
    route_id text NOT NULL,
    direction text,
    headsign text,
    shape_id text,
    PRIMARY KEY(plan_id, source_id),
    FOREIGN KEY(plan_id, service_id) REFERENCES scheduling.service_calendar
);
CREATE INDEX imported_trip_by_line ON scheduling.imported_trip(plan_id,route_id,service_id);
CREATE TABLE scheduling.imported_stop_time (
    plan_id uuid NOT NULL,
    trip_id text NOT NULL,
    sequence integer NOT NULL,
    stop_id text NOT NULL,
    arrival_s integer CHECK (arrival_s >= 0),
    departure_s integer CHECK (departure_s >= 0),
    pickup_type integer NOT NULL,
    dropoff_type integer NOT NULL,
    timepoint integer,
    PRIMARY KEY(plan_id,trip_id,sequence),
    FOREIGN KEY(plan_id,trip_id) REFERENCES scheduling.imported_trip
);

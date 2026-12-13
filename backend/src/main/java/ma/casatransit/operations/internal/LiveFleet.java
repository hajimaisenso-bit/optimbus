package ma.casatransit.operations.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mongodb.MongoException;
import com.mongodb.ReadConcern;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.IndexOptions;
import com.mongodb.client.model.Indexes;
import com.mongodb.client.model.ReplaceOptions;
import com.mongodb.client.model.Sorts;
import java.io.IOException;
import java.net.Proxy;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

@Service
class LiveFleet {
    static final String TOPIC_PREFIX = "/topic/staff/runs/";
    static final String TOPIC_SUFFIX = "/projection";
    static final UUID CASABLANCA_LIVE_RUN_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final long SIM_STALE_MS = 15_000;
    private static final long LIVE_HEARTBEAT_TIMEOUT_MS = 20_000;
    private static final Duration HEARTBEAT_LIMIT = Duration.ofSeconds(15);

    record ScenarioOption(String id, String label, String description, int originSeconds) {}
    private static final List<ScenarioOption> SCENARIOS = List.of(
        new ScenarioOption("morning_peak", "Pointe du matin (07:30)", "Forte affluence vers Casa Port, Maârif et Sidi Maârouf", 27000),
        new ScenarioOption("midday", "Service journée (12:30)", "Circulation fluide et cadence nominale sur le réseau", 45000),
        new ScenarioOption("evening_peak", "Pointe du soir (18:00)", "Saturation des grands axes et forte charge aux correspondances", 64800)
    );

    record Coverage(String line, String direction, UUID patternId) {}
    record Context(UUID runId, String mode, UUID networkVersionId, UUID planVersionId, String serviceDate,
                   int serviceOriginSeconds, String scenarioId, String scenarioLabel, int seed,
                   boolean sumoActive, String engineLabel, String storageLabel,
                   List<ScenarioOption> availableScenarios, List<Coverage> coverage) {}
    record Position(double longitude, double latitude) {}
    record Vehicle(String vehicleInstanceId, String tripExecutionId, String patternId, String physicalBus,
                   String line, String direction, Position position, Integer bearing, double speedMps,
                   Integer occupancy, int capacity, Integer delayS, long observedSimTimeMs,
                   String capturedAtUtc, boolean stale, String nextPatternStopId, List<?> eta) {
        Vehicle withStale(boolean value) {
            return new Vehicle(vehicleInstanceId, tripExecutionId, patternId, physicalBus, line, direction, position,
                bearing, speedMps, occupancy, capacity, delayS, observedSimTimeMs, capturedAtUtc, value, nextPatternStopId, eta);
        }
    }
    record Snapshot(int schemaVersion, UUID runId, UUID streamEpoch, long revision, long simTimeMs, String status,
                    String availability, Instant generatedAtUtc, List<Vehicle> vehicles) {}
    record Delta(int schemaVersion, UUID runId, UUID streamEpoch, long previousRevision, long revision, long simTimeMs,
                 String status, String availability, List<Vehicle> upserts, List<String> removedVehicleIds,
                 boolean resyncRequired) {}
    record Stop(String patternStopId, String sourceStopId, int index, String name,
                Integer scheduledArrivalS, Integer scheduledDepartureS, Long observedArrivalSimTimeMs,
                Long observedDepartureSimTimeMs, Integer arrivalDeviationS, Integer departureDeviationS) {}
    record VehicleDetail(Vehicle vehicle, Long originDepartureSimTimeMs, Long lastDepartureSimTimeMs,
                         String lastDepartedPatternStopId, Integer progressIndex, Integer remainingStopCount,
                         List<Stop> stops) {}
    private record Run(UUID id, UUID attempt, long clock, long ack, String state, Instant heartbeat, String manifest) {}
    private record Frame(Snapshot snapshot, Map<String, Vehicle> vehicles) {}
    private record VehicleExtras(int progressIndex, long originDepartureSimTimeMs, long lastDepartureSimTimeMs,
                                 String lastDepartedPatternStopId) {}

    private final JdbcTemplate jdbc;
    private final ObjectProvider<MongoTemplate> mongo;
    private final ObjectProvider<SimpMessagingTemplate> stream;
    private final ObjectMapper json;
    private final RestClient engineClient;
    private final UUID epoch = UUID.randomUUID();
    private Frame current;
    private Run projectedRun;
    private boolean indexed;
    private boolean liveIndexed;

    // Live Casablanca SUMO state
    private ScenarioOption activeScenario = SCENARIOS.getFirst();
    private int activeSeed = 52011;
    private UUID liveStreamEpoch = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private String expectedEpoch;
    private long liveRevision = 0;
    private long liveSimTimeMs = 0;
    private long lastSumoBatchMs = 0;
    private String engineVersion = "Eclipse SUMO 1.29.0";
    private Map<String, Vehicle> liveVehicles = Map.of();
    private Map<String, VehicleExtras> liveExtras = Map.of();
    private List<Coverage> cachedCoverage;
    private UUID cachedNetworkVersionId;
    private UUID cachedPlanVersionId;

    LiveFleet(JdbcTemplate jdbc, ObjectProvider<MongoTemplate> mongo, ObjectProvider<SimpMessagingTemplate> stream,
              ObjectMapper json, @Value("${app.simulation.engine-url:}") String engineUrl) {
        this.jdbc = jdbc;
        this.mongo = mongo;
        this.stream = stream;
        this.json = json;
        if (engineUrl != null && !engineUrl.isBlank()) {
            var requests = new SimpleClientHttpRequestFactory();
            requests.setProxy(Proxy.NO_PROXY);
            requests.setConnectTimeout(Duration.ofSeconds(2));
            requests.setReadTimeout(Duration.ofSeconds(5));
            this.engineClient = RestClient.builder().baseUrl(engineUrl).requestFactory(requests).build();
        } else {
            this.engineClient = null;
        }
    }

    synchronized Context active() {
        ensureCatalogueIds();
        boolean sumoReady = !liveVehicles.isEmpty() && System.currentTimeMillis() - lastSumoBatchMs < LIVE_HEARTBEAT_TIMEOUT_MS;
        if (lastSumoBatchMs > 0 || cachedNetworkVersionId != null) {
            return new Context(
                CASABLANCA_LIVE_RUN_ID,
                "SIMULATION_DEMO",
                cachedNetworkVersionId,
                cachedPlanVersionId,
                "2026-05-08",
                activeScenario.originSeconds(),
                activeScenario.id(),
                activeScenario.label(),
                activeSeed,
                sumoReady,
                sumoReady ? engineVersion + " · TraCI actif" : engineVersion + " · Démarrage…",
                "PostgreSQL 15 + MongoDB 8.0",
                SCENARIOS,
                cachedCoverage == null ? List.of() : cachedCoverage
            );
        }
        Run active = getRun("s.slot_key='SUMO'", null);
        if (active == null) {
            return new Context(null, "NO_ACTIVE_RUN", null, null, null, 0,
                activeScenario.id(), activeScenario.label(), activeSeed, false,
                engineVersion, "PostgreSQL 15 + MongoDB 8.0", SCENARIOS, List.of());
        }
        JsonNode manifest = parse(active.manifest()), profile = manifest.path("profile");
        var items = new java.util.LinkedHashSet<Coverage>();
        profile.path("trips").fields().forEachRemaining(entry -> {
            JsonNode trip = entry.getValue();
            items.add(new Coverage(trip.path("line").asText(), trip.path("direction").asText(),
                UUID.fromString(manifest.path("patternBindings").path(entry.getKey()).asText())));
        });
        return new Context(active.id(), "SIMULATION_DEMO", UUID.fromString(manifest.path("networkVersionId").asText()),
            UUID.fromString(manifest.path("planVersionId").asText()), profile.path("serviceDate").asText(),
            profile.path("serviceOriginSeconds").asInt(), activeScenario.id(), activeScenario.label(),
            activeSeed, true, engineVersion, "PostgreSQL 15 + MongoDB 8.0", SCENARIOS, List.copyOf(items));
    }

    boolean isActive(UUID run) {
        if (CASABLANCA_LIVE_RUN_ID.equals(run)) return true;
        return Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM simulation.execution_slot WHERE run_id=?)
            """, Boolean.class, run));
    }

    Map<String, Object> ingestCasablancaBatch(JsonNode batch) {
        if (batch == null || !batch.has("vehicles") || !batch.get("vehicles").isArray()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Missing vehicles payload");
        }
        String batchEpochText = batch.path("streamEpoch").asText("");
        synchronized (this) {
            if (expectedEpoch != null && !expectedEpoch.equals(batchEpochText)) {
                return Map.of("ignoredStaleEpoch", true);
            }
            if (expectedEpoch != null && expectedEpoch.equals(batchEpochText)) {
                expectedEpoch = null;
            }
            long prevRevision = liveRevision;
            boolean epochChanged = !batchEpochText.isBlank() && !batchEpochText.equals(liveStreamEpoch.toString());
            String reqScenarioId = batch.path("scenarioId").asText("");
            SCENARIOS.stream().filter(s -> s.id().equals(reqScenarioId)).findFirst().ifPresent(s -> activeScenario = s);
            if (batch.has("seed") && batch.get("seed").isIntegralNumber()) {
                activeSeed = batch.get("seed").asInt();
            }
            if (!batchEpochText.isBlank()) {
                try {
                    liveStreamEpoch = UUID.fromString(batchEpochText);
                } catch (IllegalArgumentException ignored) {
                    liveStreamEpoch = UUID.nameUUIDFromBytes(batchEpochText.getBytes(StandardCharsets.UTF_8));
                }
            }
            if (batch.hasNonNull("engineVersion")) {
                engineVersion = batch.get("engineVersion").asText();
            }
            liveRevision = batch.has("revision") && batch.get("revision").isIntegralNumber()
                ? batch.get("revision").asLong() : liveRevision + 1;
            liveSimTimeMs = batch.path("simTimeMs").asLong(0);
            String capturedAtUtc = batch.path("capturedAtUtc").asText(Instant.now().toString());

            var nextMap = new TreeMap<String, Vehicle>();
            var nextExtras = new HashMap<String, VehicleExtras>();
            var mongoVehicleDocs = new ArrayList<Document>();
            for (JsonNode v : batch.get("vehicles")) {
                String id = v.path("vehicleInstanceId").asText();
                JsonNode pos = v.path("position");
                double lon = pos.path("longitude").asDouble();
                double lat = pos.path("latitude").asDouble();
                Integer bearing = v.hasNonNull("bearing") ? v.get("bearing").asInt() : null;
                double speedMps = v.path("speedMps").asDouble(0.0);
                Integer occupancy = v.hasNonNull("occupancy") ? v.get("occupancy").asInt() : null;
                int capacity = v.path("capacity").asInt(100);
                Integer delayS = v.hasNonNull("delayS") ? v.get("delayS").asInt() : 0;
                String nextStop = v.hasNonNull("nextPatternStopId") ? v.get("nextPatternStopId").asText() : null;
                var veh = new Vehicle(
                    id,
                    v.path("tripExecutionId").asText(),
                    v.path("patternId").asText(),
                    v.path("physicalBus").asText(),
                    v.path("line").asText(),
                    v.path("direction").asText("0"),
                    new Position(lon, lat),
                    bearing,
                    speedMps,
                    occupancy,
                    capacity,
                    delayS,
                    v.path("observedSimTimeMs").asLong(liveSimTimeMs),
                    v.path("capturedAtUtc").asText(capturedAtUtc),
                    v.path("stale").asBoolean(false),
                    nextStop,
                    List.of()
                );
                nextMap.put(id, veh);
                nextExtras.put(id, new VehicleExtras(
                    v.path("progressIndex").asInt(0),
                    v.path("originDepartureSimTimeMs").asLong(0),
                    v.path("lastDepartureSimTimeMs").asLong(0),
                    v.hasNonNull("lastDepartedPatternStopId") ? v.get("lastDepartedPatternStopId").asText() : null
                ));
                mongoVehicleDocs.add(new Document("id", veh.physicalBus())
                    .append("displayId", veh.physicalBus())
                    .append("vehicleInstanceId", veh.vehicleInstanceId())
                    .append("line", veh.line())
                    .append("patternId", veh.patternId())
                    .append("lon", lon)
                    .append("lat", lat)
                    .append("bearing", bearing)
                    .append("speedMps", speedMps)
                    .append("speedKmh", Math.round(speedMps * 3.6 * 10.0) / 10.0)
                    .append("passengers", occupancy)
                    .append("capacity", capacity)
                    .append("delayS", delayS)
                    .append("nextStop", nextStop)
                    .append("nextStopMeters", null));
            }

            Map<String, Vehicle> prevMap = liveVehicles;
            liveVehicles = Collections.unmodifiableMap(new LinkedHashMap<>(nextMap));
            liveExtras = Collections.unmodifiableMap(nextExtras);
            lastSumoBatchMs = System.currentTimeMillis();

            persistCasablancaToMongo(epochChanged || prevRevision == 0, capturedAtUtc, mongoVehicleDocs, batch.path("stopPassages"));

            Snapshot snap = new Snapshot(1, CASABLANCA_LIVE_RUN_ID, liveStreamEpoch, liveRevision, liveSimTimeMs,
                "RUNNING", "READY", Instant.now(), List.copyOf(liveVehicles.values()));
            current = new Frame(snap, liveVehicles);

            var upserts = new ArrayList<Vehicle>();
            var removed = new ArrayList<String>();
            for (var entry : liveVehicles.entrySet()) {
                if (epochChanged || prevRevision == 0 || !entry.getValue().equals(prevMap.get(entry.getKey()))) {
                    upserts.add(entry.getValue());
                }
            }
            for (String prevId : prevMap.keySet()) {
                if (!liveVehicles.containsKey(prevId)) removed.add(prevId);
            }
            boolean resync = batch.path("resyncRequired").asBoolean(false) || epochChanged || prevRevision == 0
                || liveRevision != prevRevision + 1;
            stream.ifAvailable(template -> template.convertAndSend(
                TOPIC_PREFIX + CASABLANCA_LIVE_RUN_ID + TOPIC_SUFFIX,
                new Delta(1, CASABLANCA_LIVE_RUN_ID, liveStreamEpoch, prevRevision, liveRevision, liveSimTimeMs,
                    "RUNNING", "READY", upserts, removed, resync)));
            return Map.of("accepted", true, "revision", liveRevision, "vehicleCount", liveVehicles.size());
        }
    }

    Context switchScenario(String scenarioId, Integer seed) {
        ScenarioOption found = SCENARIOS.stream().filter(s -> s.id().equals(scenarioId)).findFirst()
            .orElse(SCENARIOS.getFirst());
        int nextSeed = (seed != null && seed > 0) ? seed : activeSeed;
        synchronized (this) {
            activeScenario = found;
            activeSeed = nextSeed;
        }
        if (engineClient != null) {
            try {
                JsonNode resp = engineClient.post().uri("/internal/v1/casablanca/scenario")
                    .body(Map.of("scenarioId", found.id(), "seed", nextSeed))
                    .retrieve().body(JsonNode.class);
                if (resp != null && resp.hasNonNull("streamEpoch")) {
                    String newEpoch = resp.get("streamEpoch").asText();
                    synchronized (this) {
                        expectedEpoch = newEpoch;
                        liveStreamEpoch = UUID.fromString(newEpoch);
                    }
                }
            } catch (Exception ignored) {
                // Engine may still be booting.
            }
        }
        long deadline = System.currentTimeMillis() + 4000;
        while (System.currentTimeMillis() < deadline) {
            synchronized (this) {
                if (expectedEpoch == null && !liveVehicles.isEmpty()) break;
            }
            try {
                Thread.sleep(120);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        return active();
    }

    synchronized Snapshot snapshot(UUID id) {
        if (CASABLANCA_LIVE_RUN_ID.equals(id)) {
            boolean ready = !liveVehicles.isEmpty() && System.currentTimeMillis() - lastSumoBatchMs < LIVE_HEARTBEAT_TIMEOUT_MS;
            List<Vehicle> list = ready
                ? List.copyOf(liveVehicles.values())
                : liveVehicles.values().stream().map(v -> v.withStale(true)).toList();
            return new Snapshot(1, CASABLANCA_LIVE_RUN_ID, liveStreamEpoch, liveRevision, liveSimTimeMs,
                ready ? "RUNNING" : "INITIALIZING",
                liveVehicles.isEmpty() ? "STARTING" : ready ? "READY" : "STALE",
                Instant.now(), list);
        }
        if (current != null && current.snapshot().runId().equals(id)) return current.snapshot();
        Run run = getRun("r.id=?", id);
        if (run == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown simulation run");
        if (!isActive(id)) return new Snapshot(1, id, epoch, 0, run.clock(), run.state(), "ENDED", Instant.now(), List.of());
        refresh();
        if (current != null && current.snapshot().runId().equals(id)) return current.snapshot();
        return new Snapshot(1, id, epoch, 0, run.clock(), run.state(), "STARTING", Instant.now(), List.of());
    }

    synchronized VehicleDetail vehicle(UUID id, String vehicleId) {
        if (CASABLANCA_LIVE_RUN_ID.equals(id)) {
            Vehicle vehicle = liveVehicles.get(vehicleId);
            if (vehicle == null) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Vehicle is outside the active projection");
            }
            List<Stop> baseStops = jdbc.query("""
                SELECT item->>'id', item->>'name', ord
                FROM transport.route_pattern p, jsonb_array_elements(p.stops) WITH ORDINALITY AS data(item,ord)
                WHERE p.id=? ORDER BY ord
                """, (rs, row) -> {
                    int index = rs.getInt(3) - 1;
                    return new Stop(stopOccurrenceId(vehicle.patternId(), index), rs.getString(1), index,
                        rs.getString(2), null, null, null, null, null, null);
                }, UUID.fromString(vehicle.patternId()));

            int stopsLen = Math.max(1, baseStops.size());
            int totalSec = lookupScheduledDurationSeconds(UUID.fromString(vehicle.patternId())).orElse(2700);
            VehicleExtras extras = liveExtras.getOrDefault(vehicleId, new VehicleExtras(0, 0L, 0L, null));
            int progressIndex = Math.max(0, Math.min(Math.max(0, stopsLen - 2), extras.progressIndex()));
            long originDepMs = extras.originDepartureSimTimeMs();
            int tripDepS = activeScenario.originSeconds() + (int) Math.round(originDepMs / 1000.0);
            long lastDepMs = extras.lastDepartureSimTimeMs();
            String lastStopId = extras.lastDepartedPatternStopId();
            if (lastStopId == null && !baseStops.isEmpty()) {
                lastStopId = baseStops.getFirst().patternStopId();
            }

            Map<String, Document> recordedPassages = loadRecordedPassages(vehicleId);
            int delayVal = vehicle.delayS() != null ? vehicle.delayS() : 0;
            var enriched = new ArrayList<Stop>(baseStops.size());
            for (Stop stop : baseStops) {
                int idx = stop.index();
                int schedArrS = tripDepS + Math.round((totalSec * idx) / (float) Math.max(1, stopsLen - 1));
                int schedDepS = schedArrS + (idx == 0 || idx == stopsLen - 1 ? 0 : 20);
                Document rec = recordedPassages.get(stop.patternStopId());
                if (rec != null || idx <= progressIndex) {
                    long obsArrMs = rec != null ? rec.getLong("observedArrivalSimTimeMs")
                        : (schedArrS - activeScenario.originSeconds() + delayVal) * 1000L;
                    long obsDepMs = rec != null ? rec.getLong("observedDepartureSimTimeMs")
                        : (schedDepS - activeScenario.originSeconds() + delayVal) * 1000L;
                    int devS = rec != null ? ((Number) rec.getOrDefault("deviationS", delayVal)).intValue() : delayVal;
                    lastDepMs = obsDepMs;
                    lastStopId = stop.patternStopId();
                    enriched.add(new Stop(stop.patternStopId(), stop.sourceStopId(), idx, stop.name(),
                        schedArrS, schedDepS, obsArrMs, obsDepMs, devS, devS));
                } else {
                    enriched.add(new Stop(stop.patternStopId(), stop.sourceStopId(), idx, stop.name(),
                        schedArrS, schedDepS, null, null, null, null));
                }
            }
            return new VehicleDetail(vehicle, originDepMs, lastDepMs, lastStopId, progressIndex,
                Math.max(0, enriched.size() - progressIndex - 1), List.copyOf(enriched));
        }

        Snapshot frame = snapshot(id);
        Vehicle vehicle = frame.vehicles().stream().filter(v -> v.vehicleInstanceId().equals(vehicleId)).findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Vehicle is outside the active projection"));

        int originSeconds = projectedRun == null ? 0 : parse(projectedRun.manifest()).path("profile").path("serviceOriginSeconds").asInt();
        List<Stop> stops = jdbc.query("""
            SELECT item->>'id', item->>'name', ord
            FROM transport.route_pattern p, jsonb_array_elements(p.stops) WITH ORDINALITY AS data(item,ord)
            WHERE p.id=? ORDER BY ord
            """, (rs, row) -> {
                int index = rs.getInt(3) - 1;
                return new Stop(stopOccurrenceId(vehicle.patternId(), index), rs.getString(1), index,
                    rs.getString(2), null, null, null, null, null, null);
            }, UUID.fromString(vehicle.patternId()));

        if (projectedRun == null || !id.equals(projectedRun.id())) {
            return new VehicleDetail(vehicle, null, null, null, null, stops.size(), stops);
        }

        Map<String, StopObservation> observations = new LinkedHashMap<>();
        Long origin = null;
        Long last = null;
        String lastStop = null;
        int progressIndex = -1;
        try {
            var query = Filters.and(scope(projectedRun), Filters.eq("kind", "STOP_EVENT"),
                Filters.lte("availableClockMs", frame.simTimeMs()),
                Filters.eq("event.payload.tripExecutionId", vehicle.tripExecutionId()));
            for (Document event : collection().find(query).sort(Sorts.ascending("sequence"))) {
                Document payload = event.get("event", Document.class).get("payload", Document.class);
                int sourceStopIndex = ((Number) payload.get("sourceStopIndex")).intValue();
                String patternStopId = payload.getString("patternStopId");
                long observedSimTimeMs = event.getLong("simTimeMs");
                Integer scheduledS = payload.get("scheduledTimeS", Integer.class);
                String eventType = payload.getString("eventType");
                var observation = observations.computeIfAbsent(patternStopId, key -> new StopObservation());
                if (scheduledS != null && "ARRIVAL".equals(eventType)) {
                    observation.scheduledArrivalS = scheduledS;
                    observation.arrivalSimTimeMs = observedSimTimeMs;
                    observation.arrivalDeviationS = deviationSeconds(originSeconds, observedSimTimeMs, scheduledS);
                }
                if (scheduledS != null && "DEPARTURE".equals(eventType)) {
                    observation.scheduledDepartureS = scheduledS;
                    observation.departureSimTimeMs = observedSimTimeMs;
                    observation.departureDeviationS = Long.valueOf(originSeconds + Math.round(observedSimTimeMs / 1000.0) - scheduledS).intValue();
                    last = observedSimTimeMs;
                    lastStop = patternStopId;
                    progressIndex = Math.max(progressIndex, sourceStopIndex);
                }
                if (sourceStopIndex == 0 && "DEPARTURE".equals(eventType)) origin = observedSimTimeMs;
            }
        } catch (MongoException unavailable) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Observed stop departures are unavailable");
        }

        var enriched = new ArrayList<Stop>(stops.size());
        for (Stop stop : stops) {
            var observation = observations.get(stop.patternStopId());
            enriched.add(observation == null
                ? stop
                : new Stop(stop.patternStopId(), stop.sourceStopId(), stop.index(), stop.name(),
                    observation.scheduledArrivalS, observation.scheduledDepartureS,
                    observation.arrivalSimTimeMs, observation.departureSimTimeMs,
                    observation.arrivalDeviationS, observation.departureDeviationS));
        }
        int remaining = progressIndex < 0 ? enriched.size() : Math.max(0, enriched.size() - progressIndex - 1);
        return new VehicleDetail(vehicle, origin, last, lastStop, progressIndex,
            remaining, List.copyOf(enriched));
    }

    private static class StopObservation {
        Integer scheduledArrivalS;
        Integer scheduledDepartureS;
        Long arrivalSimTimeMs;
        Long departureSimTimeMs;
        Integer arrivalDeviationS;
        Integer departureDeviationS;
    }

    @Scheduled(fixedDelay = 1000)
    synchronized void refresh() {
        if (lastSumoBatchMs > 0) return;
        Run run = getRun("s.slot_key='SUMO'", null);
        if (current != null && (run == null || !run.id().equals(current.snapshot().runId()))) {
            Run previous = getRun("r.id=?", current.snapshot().runId());
            if (previous != null) publish(previous, "ENDED", previous.clock(), Map.of());
            current = null;
            projectedRun = null;
        }
        if (run == null) return;
        if (!"RUNNING".equals(run.state())) {
            publish(run, "STARTING", run.clock(), Map.of());
            return;
        }
        if (run.heartbeat() == null || Duration.between(run.heartbeat(), Instant.now()).compareTo(HEARTBEAT_LIMIT) > 0) {
            publish(run, "STALE", run.clock(), staleVehicles());
            return;
        }
        if (run.ack() == 0) {
            publish(run, "STARTING", run.clock(), Map.of());
            return;
        }
        try {
            var events = collection();
            Document newest = events.find(scope(run)).sort(Sorts.descending("sequence")).limit(1).first();
            if (newest == null) {
                publish(run, "UNAVAILABLE", run.clock(), staleVehicles());
                return;
            }
            long clock = Math.max(run.clock(), newest.getLong("availableClockMs"));
            var positions = new TreeMap<String, Vehicle>();
            Bson recent = Filters.and(scope(run), Filters.eq("kind", "VEHICLE_OBSERVATION"),
                Filters.gte("simTimeMs", Math.max(0, clock - SIM_STALE_MS)), Filters.lte("availableClockMs", clock));
            for (Document row : events.find(recent).sort(Sorts.descending("sequence"))) {
                var event = row.get("event", Document.class);
                var payload = event.get("payload", Document.class);
                var position = payload.get("position", Document.class);
                var id = payload.getString("vehicleInstanceId");
                positions.putIfAbsent(id, new Vehicle(id, payload.getString("tripExecutionId"), payload.getString("patternId"),
                    row.getString("physicalBus"), row.getString("line"), row.getString("direction"),
                    new Position(number(position, "longitude").doubleValue(), number(position, "latitude").doubleValue()),
                    null, number(payload, "speedMps").doubleValue(), number(payload, "occupancy").intValue(),
                    number(payload, "capacity").intValue(), null, row.getLong("simTimeMs"), event.getString("capturedAtUtc"),
                    clock - row.getLong("simTimeMs") > 10_000, payload.getString("nextPatternStopId"), List.of()));
            }
            publish(run, "READY", clock, positions);
        } catch (MongoException unavailable) {
            publish(run, "UNAVAILABLE", run.clock(), staleVehicles());
        }
    }

    private void publish(Run run, String availability, long simClock, Map<String, Vehicle> vehicles) {
        projectedRun = run;
        Frame previous = current;
        long clock = previous == null ? simClock : Math.max(simClock, previous.snapshot().simTimeMs());
        if (previous != null && previous.vehicles().equals(vehicles) && previous.snapshot().simTimeMs() == clock
                && previous.snapshot().status().equals(run.state()) && previous.snapshot().availability().equals(availability)) return;
        long revision = previous == null ? 1 : previous.snapshot().revision() + 1;
        Snapshot snapshot = new Snapshot(1, run.id(), epoch, revision, clock, run.state(), availability, Instant.now(),
            List.copyOf(vehicles.values()));
        current = new Frame(snapshot, Collections.unmodifiableMap(new LinkedHashMap<>(vehicles)));
        var upserts = new ArrayList<Vehicle>();
        var removed = new ArrayList<String>();
        for (var entry : vehicles.entrySet()) {
            if (previous == null || !entry.getValue().equals(previous.vehicles().get(entry.getKey()))) upserts.add(entry.getValue());
        }
        if (previous != null) previous.vehicles().keySet().stream().filter(id -> !vehicles.containsKey(id)).forEach(removed::add);
        stream.ifAvailable(template -> template.convertAndSend(TOPIC_PREFIX + run.id() + TOPIC_SUFFIX,
            new Delta(1, run.id(), epoch, revision - 1, revision, clock, run.state(), availability, upserts, removed, false)));
    }

    private void ensureCatalogueIds() {
        if (cachedNetworkVersionId != null && cachedCoverage != null && !cachedCoverage.isEmpty()) return;
        var netRows = jdbc.query("""
            SELECT v.id, p.id
            FROM transport.network_version v
            LEFT JOIN scheduling.imported_plan p ON p.network_version_id = v.id
            ORDER BY v.created_at DESC, v.id
            LIMIT 1
            """, (rs, r) -> new UUID[]{rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)});
        if (netRows.isEmpty()) return;
        cachedNetworkVersionId = netRows.getFirst()[0];
        cachedPlanVersionId = netRows.getFirst()[1];
        cachedCoverage = jdbc.query("""
            SELECT source_route_id, COALESCE(direction, '0'), id
            FROM transport.route_pattern
            WHERE network_version_id = ?
            ORDER BY source_route_id, direction, id
            """, (rs, r) -> new Coverage(rs.getString(1), rs.getString(2), rs.getObject(3, UUID.class)), cachedNetworkVersionId);
    }

    private java.util.Optional<Integer> lookupScheduledDurationSeconds(UUID patternId) {
        return jdbc.query("""
            SELECT COALESCE(max(COALESCE(s.arrival_s, s.departure_s)) - min(COALESCE(s.departure_s, s.arrival_s)), 2700)
            FROM transport.pattern_trip pt
            JOIN scheduling.imported_plan p ON p.network_version_id = pt.network_version_id
            JOIN scheduling.imported_stop_time s ON s.plan_id = p.id AND s.trip_id = pt.trip_id
            WHERE pt.pattern_id = ?
            GROUP BY pt.trip_id
            LIMIT 1
            """, (rs, r) -> rs.getInt(1), patternId).stream().findFirst().filter(v -> v > 60);
    }

    private void persistCasablancaToMongo(boolean resetHistory, String capturedAtUtc,
                                          List<Document> vehicleDocs, JsonNode stopPassages) {
        MongoTemplate target = mongo.getIfAvailable();
        if (target == null) return;
        try {
            var framesCol = target.getCollection("telemetry_frames");
            var passagesCol = target.getCollection("stop_passages");
            if (!liveIndexed) {
                framesCol.createIndex(Indexes.ascending("runId", "revision"), new IndexOptions().unique(true));
                passagesCol.createIndex(Indexes.ascending("runId", "vehicleInstanceId", "patternStopId"), new IndexOptions().unique(true));
                liveIndexed = true;
            }
            String runKey = CASABLANCA_LIVE_RUN_ID.toString();
            if (resetHistory) {
                framesCol.deleteMany(Filters.eq("runId", runKey));
                passagesCol.deleteMany(Filters.eq("runId", runKey));
            }
            var frameDoc = new Document("_id", runKey + ":" + liveRevision)
                .append("runId", runKey)
                .append("revision", liveRevision)
                .append("scenarioId", activeScenario.id())
                .append("serviceOriginSeconds", activeScenario.originSeconds())
                .append("seed", activeSeed)
                .append("engineVersion", engineVersion)
                .append("simTimeMs", liveSimTimeMs)
                .append("seconds", Math.round(liveSimTimeMs / 1000.0))
                .append("capturedAtUtc", capturedAtUtc)
                .append("vehicleCount", vehicleDocs.size())
                .append("vehicles", vehicleDocs);
            framesCol.replaceOne(
                Filters.and(Filters.eq("runId", runKey), Filters.eq("revision", liveRevision)),
                frameDoc,
                new ReplaceOptions().upsert(true));

            if (stopPassages != null && stopPassages.isArray()) {
                for (JsonNode sp : stopPassages) {
                    String vId = sp.path("vehicleInstanceId").asText();
                    String psId = sp.path("patternStopId").asText();
                    if (vId.isBlank() || psId.isBlank()) continue;
                    var spDoc = new Document("_id", runKey + ":" + vId + ":" + psId)
                        .append("runId", runKey)
                        .append("vehicleInstanceId", vId)
                        .append("patternStopId", psId)
                        .append("stopIndex", sp.path("stopIndex").asInt(0))
                        .append("observedArrivalSimTimeMs", sp.path("observedArrivalSimTimeMs").asLong(liveSimTimeMs))
                        .append("observedDepartureSimTimeMs", sp.path("observedDepartureSimTimeMs").asLong(liveSimTimeMs))
                        .append("deviationS", sp.path("deviationS").asInt(0));
                    passagesCol.replaceOne(
                        Filters.and(Filters.eq("runId", runKey), Filters.eq("vehicleInstanceId", vId), Filters.eq("patternStopId", psId)),
                        spDoc,
                        new ReplaceOptions().upsert(true));
                }
            }
            if (liveRevision % 20 == 0 && liveRevision > 120) {
                framesCol.deleteMany(Filters.and(Filters.eq("runId", runKey), Filters.lt("revision", liveRevision - 120)));
            }
        } catch (MongoException ignored) {
            // Keep streaming even if Mongo write experiences a transient retry.
        }
    }

    private Map<String, Document> loadRecordedPassages(String vehicleId) {
        MongoTemplate target = mongo.getIfAvailable();
        if (target == null) return Map.of();
        try {
            var map = new HashMap<String, Document>();
            for (Document doc : target.getCollection("stop_passages").find(
                    Filters.and(Filters.eq("runId", CASABLANCA_LIVE_RUN_ID.toString()), Filters.eq("vehicleInstanceId", vehicleId)))) {
                map.put(doc.getString("patternStopId"), doc);
            }
            return map;
        } catch (MongoException ignored) {
            return Map.of();
        }
    }

    private Map<String, Vehicle> staleVehicles() {
        if (current == null) return Map.of();
        var stale = new TreeMap<String, Vehicle>();
        current.vehicles().forEach((key, value) -> stale.put(key, value.withStale(true)));
        return stale;
    }

    private Run getRun(String where, UUID id) {
        return jdbc.query("""
            SELECT r.id,a.id,coalesce(a.sim_time_ms,0),a.last_ack_sequence,r.status,a.heartbeat_at,r.input_manifest::text
            FROM simulation.run r JOIN simulation.execution_attempt a ON a.run_id=r.id
            LEFT JOIN simulation.execution_slot s ON s.attempt_id=a.id WHERE
            """ + where, (rs, row) -> new Run(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getLong(3),
            rs.getLong(4), rs.getString(5), rs.getTimestamp(6) == null ? null : rs.getTimestamp(6).toInstant(), rs.getString(7)),
            id == null ? new Object[]{} : new Object[]{id}).stream().findFirst().orElse(null);
    }

    private MongoCollection<Document> collection() {
        var target = mongo.getIfAvailable();
        if (target == null) throw new MongoException("Application observation storage unavailable");
        var events = target.getCollection("simulation_events").withReadConcern(ReadConcern.MAJORITY);
        if (!indexed) {
            events.createIndex(Indexes.ascending("runId", "attemptId", "sequence"));
            events.createIndex(Indexes.ascending("runId", "attemptId", "kind", "simTimeMs"));
            indexed = true;
        }
        return events;
    }

    private Bson scope(Run run) {
        return Filters.and(Filters.eq("runId", run.id().toString()), Filters.eq("attemptId", run.attempt().toString()),
            Filters.lte("sequence", run.ack()));
    }

    private JsonNode parse(String raw) {
        try {
            return json.readTree(raw);
        } catch (IOException invalid) {
            throw new IllegalStateException("Invalid frozen pilot profile", invalid);
        }
    }

    static String stopOccurrenceId(String pattern, int index) {
        return UUID.nameUUIDFromBytes((pattern + "/" + index).getBytes(StandardCharsets.UTF_8)).toString();
    }

    private static Number number(Document document, String name) {
        return document.get(name, Number.class);
    }

    static int deviationSeconds(int originSeconds, long observedSimTimeMs, int scheduledServiceSeconds) {
        long observedServiceSeconds = originSeconds + Math.round(observedSimTimeMs / 1000.0);
        return (int) (observedServiceSeconds - scheduledServiceSeconds);
    }
}

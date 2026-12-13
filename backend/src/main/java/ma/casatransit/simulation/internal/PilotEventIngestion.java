package ma.casatransit.simulation.internal;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.mongodb.ReadConcern;
import com.mongodb.WriteConcern;
import com.mongodb.client.model.BulkWriteOptions;
import com.mongodb.client.model.UpdateOneModel;
import com.mongodb.client.model.UpdateOptions;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SchemaValidatorsConfig;
import com.networknt.schema.SpecVersion;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bson.Document;
import org.erdtman.jcs.JsonCanonicalizer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
class PilotEventIngestion {
    record Receipt(UUID runId, UUID attemptId, long firstSequence, long lastSequence, String batchSha256,
                   int eventCount, long ackThroughSequence, Instant persistedAtUtc) {}
    record Batch(long first, long last, String digest, JsonNode events) {}
    private record Pending(Instant persistedAt, long last, String sha) {}
    private record Trip(String key, JsonNode source, String pattern, String vehicle, List<String> stops) {}

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final ObjectProvider<MongoTemplate> mongo;
    private final ObjectMapper json;
    private final JsonSchema schema;
    private final String mongoUri;

    PilotEventIngestion(JdbcTemplate jdbc, TransactionTemplate transactions, ObjectProvider<MongoTemplate> mongo,
                        ObjectMapper json, @Value("${spring.data.mongodb.uri:}") String mongoUri) throws IOException {
        this.jdbc = jdbc;
        this.transactions = transactions;
        this.mongo = mongo;
        this.mongoUri = mongoUri;
        this.json = json.copy().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
        try (var input = new ClassPathResource("contracts/schemas/event-batch.schema.json").getInputStream()) {
            schema = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012)
                .getSchema(input, SchemaValidatorsConfig.builder().failFast(true).formatAssertionsEnabled(true).build());
        }
    }

    Receipt ingest(UUID run, UUID attempt, byte[] raw) {
        Batch batch = validate(run, attempt, raw);
        String source = jdbc.queryForObject("SELECT input_manifest::text FROM simulation.run WHERE id=?", String.class, run);
        List<Document> documents = documents(run, attempt, batch.events(), parse(source.getBytes(StandardCharsets.UTF_8)));

        Receipt existing = transactions.execute(tx -> {
            long watermark = lockAttempt(run, attempt);
            Pending previous = pending(run, attempt, batch.first());
            if (previous != null && (previous.last() != batch.last() || !previous.sha().equals(batch.digest()))) {
                throw conflict("Batch conflicts with the reserved sequence", watermark + 1);
            }
            if (previous != null && previous.persistedAt() != null) {
                return receipt(run, attempt, batch, watermark, previous.persistedAt());
            }
            requireActive(run, attempt);
            if (batch.first() != watermark + 1) throw conflict("Batch is out of order", watermark + 1);
            if (previous == null) {
                jdbc.update("""
                    INSERT INTO integration.pilot_batch_receipt(run_id,attempt_id,first_sequence,last_sequence,batch_sha)
                    VALUES (?,?,?,?,?)
                    """, run, attempt, batch.first(), batch.last(), batch.digest());
            }
            return null;
        });
        if (existing != null) return existing;
        persist(documents);
        return transactions.execute(tx -> {
            long watermark = lockAttempt(run, attempt);
            Pending current = pending(run, attempt, batch.first());
            if (current.persistedAt() != null) return receipt(run, attempt, batch, watermark, current.persistedAt());
            requireActive(run, attempt);
            if (watermark + 1 != batch.first()) throw conflict("Batch is out of order", watermark + 1);
            Instant saved = jdbc.queryForObject("""
                UPDATE integration.pilot_batch_receipt SET persisted_at=now()
                WHERE run_id=? AND attempt_id=? AND first_sequence=? RETURNING persisted_at
                """, (rs, row) -> rs.getTimestamp(1).toInstant(), run, attempt, batch.first());
            jdbc.update("UPDATE simulation.execution_attempt SET last_ack_sequence=? WHERE id=?", batch.last(), attempt);
            return receipt(run, attempt, batch, batch.last(), saved);
        });
    }

    private void persist(List<Document> documents) {
        MongoTemplate target = mongo.getIfAvailable();
        if (target == null || mongoUri.isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Application event storage unavailable");
        }
        var mongoSettings = new com.mongodb.ConnectionString(mongoUri);
        if (!mongoSettings.getHosts().equals(List.of("127.0.0.1:37017"))
                || !"casatransit_app".equals(mongoSettings.getDatabase()) || !"casatransit_app".equals(target.getDb().getName())) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Application event store is not isolated");
        }
        var collection = target.getCollection("simulation_events")
            .withReadConcern(ReadConcern.MAJORITY).withWriteConcern(WriteConcern.MAJORITY.withJournal(true));
        var operations = documents.stream().map(event -> new UpdateOneModel<Document>(
            new Document("_id", event.getString("_id")).append("payloadSha256", event.getString("payloadSha256")),
            new Document("$setOnInsert", event), new UpdateOptions().upsert(true))).toList();
        try {
            try {
                collection.bulkWrite(operations, new BulkWriteOptions().ordered(false));
            } catch (com.mongodb.MongoBulkWriteException concurrent) {
                if (concurrent.getWriteConcernError() != null || concurrent.getWriteErrors().isEmpty()
                        || concurrent.getWriteErrors().stream().anyMatch(error -> error.getCode() != 11000)) throw concurrent;
                // A retry can race a successful upsert after a lost HTTP response. Verify the stored claims.
            }
            var ids = documents.stream().map(doc -> doc.getString("_id")).toList();
            Map<String, String> stored = new HashMap<>();
            for (var doc : collection.find(new Document("_id", new Document("$in", ids)))
                    .projection(new Document("payloadSha256", 1))) {
                stored.put(doc.getString("_id"), doc.getString("payloadSha256"));
            }
            for (var expected : documents) {
                String actual = stored.get(expected.getString("_id"));
                if (actual == null) {
                    throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Batch persistence is incomplete");
                }
                if (!actual.equals(expected.getString("payloadSha256"))) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "Stored event identity conflict");
                }
            }
        } catch (com.mongodb.MongoException unavailable) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Application event storage unavailable");
        }
    }

    private long lockAttempt(UUID run, UUID attempt) {
        return jdbc.queryForObject("""
            SELECT last_ack_sequence FROM simulation.execution_attempt WHERE run_id=? AND id=? FOR UPDATE
            """, Long.class, run, attempt);
    }

    private void requireActive(UUID run, UUID attempt) {
        Boolean active = jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM simulation.execution_slot s JOIN simulation.execution_attempt a ON a.id=s.attempt_id
                WHERE s.run_id=? AND s.attempt_id=? AND a.state='RUNNING' AND NOT a.process_terminated)
            """, Boolean.class, run, attempt);
        if (!Boolean.TRUE.equals(active)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Execution attempt is not accepting live events");
        }
    }

    private Pending pending(UUID run, UUID attempt, long first) {
        return jdbc.query("""
            SELECT persisted_at,last_sequence,batch_sha FROM integration.pilot_batch_receipt
            WHERE run_id=? AND attempt_id=? AND first_sequence=?
            """, (rs, row) -> new Pending(rs.getTimestamp(1) == null ? null : rs.getTimestamp(1).toInstant(),
                rs.getLong(2), rs.getString(3)), run, attempt, first).stream().findFirst().orElse(null);
    }

    private Receipt receipt(UUID run, UUID attempt, Batch batch, long ack, Instant saved) {
        return new Receipt(run, attempt, batch.first(), batch.last(), batch.digest(),
            batch.events().size(), ack, saved);
    }

    Batch validate(UUID run, UUID attempt, byte[] raw) {
        JsonNode body = parse(raw);
        if (body == null || !schema.validate(body).isEmpty()) throw invalid("Invalid event batch schema");
        if (!run.toString().equals(body.path("runId").asText()) || !attempt.toString().equals(body.path("attemptId").asText())) {
            throw invalid("Batch identity differs from the execution path");
        }
        long first = body.path("firstSequence").asLong(), last = body.path("lastSequence").asLong();
        JsonNode events = body.path("events");
        if (last - first + 1 != events.size()) throw invalid("Invalid sequence range");
        long sequence = first;
        long clock = -1;
        for (JsonNode event : events) {
            long simTime = event.path("simTimeMs").longValue();
            if (!run.toString().equals(event.path("runId").asText())
                    || !attempt.toString().equals(event.path("attemptId").asText())
                    || event.path("sequence").asLong() != sequence
                    || !event.path("eventId").asText().equals(run + ":" + attempt + ":" + sequence)
                    || simTime < clock || simTime > 10_800_000
                    || simTime > event.path("availableClockMs").asLong()
                    || !"SUMO".equals(event.path("source").asText())) throw invalid("Invalid event identity, sequence or clock");
            verifyDigest(event, "payloadSha256");
            clock = simTime;
            sequence++;
        }
        verifyDigest(body, "batchSha256");
        return new Batch(first, last, body.path("batchSha256").asText(), events);
    }

    private List<Document> documents(UUID run, UUID attempt, JsonNode events, JsonNode manifest) {
        JsonNode profile = manifest.path("profile");
        Map<String, Trip> trips = new HashMap<>();
        profile.path("trips").fields().forEachRemaining(entry -> {
            String pattern = manifest.path("patternBindings").path(entry.getKey()).asText();
            JsonNode source = entry.getValue();
            int count = profile.path("patternStops").path(source.path("scientificPattern").asText()).size();
            List<String> stops = java.util.stream.IntStream.range(0, count).mapToObj(index -> identity(pattern, Integer.toString(index))).toList();
            trips.put(identity(run.toString(), attempt.toString(), "trip", entry.getKey()), new Trip(entry.getKey(),
                source, pattern, identity(run.toString(), attempt.toString(), "vehicle", source.path("vehicle").asText()), stops));
        });
        var result = new ArrayList<Document>();
        for (JsonNode event : events) {
            JsonNode payload = event.path("payload");
            Trip trip = trips.get(payload.path("tripExecutionId").asText());
            if (trip == null || !trip.vehicle().equals(payload.path("vehicleInstanceId").asText())
                    || payload.has("patternId") && !trip.pattern().equals(payload.path("patternId").asText())
                    || !validOccurrence(event, payload, trip)) throw invalid("Event is outside the frozen pilot occurrence mapping");
            var raw = Document.parse(event.toString());
            result.add(new Document("_id", event.path("eventId").asText())
                .append("payloadSha256", event.path("payloadSha256").asText())
                .append("runId", run.toString()).append("attemptId", attempt.toString())
                .append("sequence", event.path("sequence").asLong()).append("kind", event.path("kind").asText())
                .append("simTimeMs", event.path("simTimeMs").asLong()).append("availableClockMs", event.path("availableClockMs").asLong())
                .append("receivedAt", new Date())
                .append("networkVersionId", manifest.path("networkVersionId").asText())
                .append("planVersionId", manifest.path("planVersionId").asText())
                .append("scientificExperimentId", profile.path("scientificExperimentId").asText())
                .append("scientificTripKey", trip.key()).append("sourceTripId", trip.source().path("sourceTripId").asText())
                .append("physicalBus", trip.source().path("vehicle").asText())
                .append("line", trip.source().path("line").asText()).append("direction", trip.source().path("direction").asText())
                .append("patternId", trip.pattern()).append("event", raw));
        }
        return result;
    }

    private boolean validOccurrence(JsonNode event, JsonNode payload, Trip trip) {
        return switch (event.path("kind").asText()) {
            case "VEHICLE_OBSERVATION" -> trip.stops().contains(payload.path("nextPatternStopId").asText());
            case "STOP_EVENT" -> {
                long index = payload.path("sourceStopIndex").asLong();
                yield index >= 0 && index < trip.stops().size()
                    && trip.stops().get((int) index).equals(payload.path("patternStopId").asText());
            }
            case "PASSENGER_SERVICE_EVENT" -> trip.stops().contains(payload.path("patternStopId").asText())
                && payload.path("stopEventId").asText().startsWith(event.path("runId").asText() + ":" + event.path("attemptId").asText() + ":");
            default -> false;
        };
    }

    static String identity(String... parts) {
        return UUID.nameUUIDFromBytes(String.join("/", parts).getBytes(StandardCharsets.UTF_8)).toString();
    }

    private JsonNode parse(byte[] bytes) {
        try {
            return json.readTree(bytes);
        } catch (IOException invalid) {
            throw invalid("Malformed JSON or duplicate field");
        }
    }

    private void verifyDigest(JsonNode value, String field) {
        ObjectNode content = value.deepCopy();
        String supplied = content.remove(field).asText();
        try {
            String actual = PilotExecutionAuth.sha256(new JsonCanonicalizer(content.toString()).getEncodedUTF8());
            if (!actual.equals(supplied)) throw invalid("Event checksum mismatch");
        } catch (IOException | IllegalArgumentException error) {
            throw invalid("Invalid canonical JSON value");
        }
    }

    private ResponseStatusException invalid(String detail) {
        return new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, detail);
    }

    private ResponseStatusException conflict(String detail, long expected) {
        var failure = new ResponseStatusException(HttpStatus.CONFLICT, detail);
        failure.getBody().setProperty("expectedSequence", expected);
        return failure;
    }
}

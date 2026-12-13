package ma.casatransit.simulation.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.erdtman.jcs.JsonCanonicalizer;
import com.mongodb.ReadConcern;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.Sorts;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import org.bson.Document;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
class PilotArchives {
    private static final Map<String, Integer> EXPECTED = Map.of(
        "VEHICLE_OBSERVATION", 21213, "STOP_EVENT", 2652, "PASSENGER_SERVICE_EVENT", 1326);

    private record Candidate(UUID run, UUID attempt, long ack, String inputHash, long horizon) {}

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final ObjectProvider<MongoTemplate> mongo;
    private final TransactionTemplate transactions;
    private final Path root;

    PilotArchives(JdbcTemplate jdbc, ObjectMapper json, ObjectProvider<MongoTemplate> mongo,
                  TransactionTemplate transactions, @Value("${APP_SIMULATION_WORK_ROOT:}") String root) {
        this.jdbc = jdbc;
        this.json = json;
        this.mongo = mongo;
        this.transactions = transactions;
        this.root = root.isBlank() ? null : Path.of(root).toAbsolutePath().normalize();
    }

    @Scheduled(fixedDelay = 5000)
    void reconcile() {
        if (root == null || mongo.getIfAvailable() == null) return;
        var runs = jdbc.query("""
            SELECT r.id, a.id, a.last_ack_sequence, r.snapshot_sha, r.horizon_ms
            FROM simulation.run r JOIN simulation.execution_attempt a ON a.run_id=r.id
            WHERE r.status='FINALIZING' AND a.process_terminated AND r.archive_failure IS NULL
            ORDER BY r.created_at LIMIT 8
            """, (rs, row) -> new Candidate(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                rs.getLong(3), rs.getString(4), rs.getLong(5)));
        for (Candidate candidate : runs) {
            Path directory = root.resolve(candidate.run().toString()).resolve(candidate.attempt().toString());
            Path manifestPath = directory.resolve("final-manifest.json");
            if (Files.isRegularFile(directory.resolve("archive-error.log"))) {
                fail(candidate, "ARCHIVE_WRITE_FAILED");
            } else if (Files.isRegularFile(manifestPath)) {
                try {
                    validate(candidate, directory, manifestPath);
                } catch (IllegalArgumentException | com.fasterxml.jackson.core.JsonProcessingException invalid) {
                    fail(candidate, "ARCHIVE_VALIDATION_FAILED");
                } catch (IOException | com.mongodb.MongoException unavailable) {
                    // Retry transient filesystem and database failures without changing the outcome.
                }
            }
        }
    }

    private void validate(Candidate candidate, Path directory, Path manifestPath) throws IOException {
        if (Files.size(manifestPath) > 16 * 1024) throw new IllegalArgumentException("Oversized manifest");
        byte[] encoded = Files.readAllBytes(manifestPath);
        JsonNode manifest = json.readTree(encoded);
        Path comparisonPath = directory.resolve("scientific/comparison.json");
        Path replayPath = directory.resolve("final-replay.json");
        if (!Files.isRegularFile(comparisonPath) || !Files.isRegularFile(replayPath)
                || Files.size(comparisonPath) > 128 * 1024 || Files.size(replayPath) > 16L * 1024 * 1024
                || !manifest.path("runId").asText().equals(candidate.run().toString())
                || !manifest.path("attemptId").asText().equals(candidate.attempt().toString())
                || !manifest.path("inputSha256").asText().equals(candidate.inputHash())
                || manifest.path("finalSequence").asLong(-1) != candidate.ack()
                || !manifest.path("comparisonSha256").asText().equals(hash(comparisonPath))
                || !manifest.path("replaySha256").asText().equals(hash(replayPath))) {
            throw new IllegalArgumentException("Archive references differ");
        }
        JsonNode comparison = json.readTree(Files.readAllBytes(comparisonPath));
        JsonNode validation = comparison.path("validation");
        if (!comparison.path("scientificParity").asBoolean() || !validation.path("passed").asBoolean()
                || validation.path("simulation_end_s").asLong(-1) * 1000 != candidate.horizon()
                || !validation.path("passenger_conservation").asBoolean()) {
            throw new IllegalArgumentException("Scientific validation failed");
        }

        var receipts = jdbc.query("""
            SELECT first_sequence, last_sequence FROM integration.pilot_batch_receipt
            WHERE run_id=? AND attempt_id=? AND persisted_at IS NOT NULL ORDER BY first_sequence
            """, (rs, row) -> new long[]{rs.getLong(1),rs.getLong(2)}, candidate.run(), candidate.attempt());
        long next = 1;
        for (long[] receipt : receipts) {
            if (receipt[0] != next) throw new IllegalArgumentException("Receipt gap");
            next = receipt[1] + 1;
        }
        if (next - 1 != candidate.ack()) throw new IllegalArgumentException("Incomplete receipts");

        MongoTemplate store = mongo.getObject();
        if (!"casatransit_app".equals(store.getDb().getName())) throw new IllegalArgumentException("Wrong archive database");
        Map<String, Integer> counts = new HashMap<>();
        var fingerprint = sha256();
        next = 1;
        var query = store.getCollection("simulation_events").withReadConcern(ReadConcern.MAJORITY)
            .find(Filters.and(Filters.eq("runId",candidate.run().toString()),
                Filters.eq("attemptId",candidate.attempt().toString())))
            .projection(new Document("sequence", 1).append("kind", 1).append("payloadSha256", 1).append("event", 1))
            .sort(Sorts.ascending("sequence"));
        try (var cursor = query.iterator()) {
            while (cursor.hasNext()) {
                Document event = cursor.next();
                if (event.getLong("sequence") != next++) throw new IllegalArgumentException("Event gap");
                ObjectNode envelope = json.valueToTree(event.get("event", Document.class));
                String claimed = event.getString("payloadSha256");
                JsonNode embedded = envelope.remove("payloadSha256");
                String actual = PilotExecutionAuth.sha256(new JsonCanonicalizer(envelope.toString()).getEncodedUTF8());
                if (embedded == null || !claimed.equals(embedded.asText()) || !claimed.equals(actual)) {
                    throw new IllegalArgumentException("Stored event checksum differs");
                }
                counts.merge(event.getString("kind"), 1, Integer::sum);
                fingerprint.update(HexFormat.of().parseHex(claimed));
            }
        }
        if (!counts.equals(EXPECTED) || next - 1 != candidate.ack()
                || !manifest.path("counts").equals(json.valueToTree(counts))
                || !manifest.path("eventStreamSha256").asText().equals(HexFormat.of().formatHex(fingerprint.digest()))) {
            throw new IllegalArgumentException("Archive event fingerprint differs");
        }

        transactions.executeWithoutResult(tx -> {
            int updated = jdbc.update("""
                UPDATE simulation.run SET status='COMPLETED',revision=revision+1
                WHERE id=? AND status='FINALIZING' AND archive_failure IS NULL
                """, candidate.run());
            if (updated == 1) {
                jdbc.update("""
                    INSERT INTO simulation.pilot_archive (run_id,attempt_id,manifest,manifest_sha,replay_sha)
                    VALUES (?,?,?::jsonb,?,?)
                    """, candidate.run(), candidate.attempt(), manifest.toString(),
                    PilotExecutionAuth.sha256(encoded), manifest.path("replaySha256").asText());
                jdbc.update("UPDATE simulation.execution_attempt SET state='COMPLETED' WHERE id=?", candidate.attempt());
            }
        });
    }

    private void fail(Candidate candidate, String failure) {
        transactions.executeWithoutResult(tx -> {
            int updated = jdbc.update("""
                UPDATE simulation.run SET status='FAILED',archive_failure=?,revision=revision+1
                WHERE id=? AND status='FINALIZING'
                """, failure, candidate.run());
            if (updated == 1) jdbc.update(
                "UPDATE simulation.execution_attempt SET state='FAILED',failure_code=? WHERE id=?",
                failure, candidate.attempt());
        });
    }

    static String hash(Path path) throws IOException {
        MessageDigest digester = sha256();
        try (InputStream input = new DigestInputStream(Files.newInputStream(path), digester)) {
            input.transferTo(java.io.OutputStream.nullOutputStream());
        }
        return HexFormat.of().formatHex(digester.digest());
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}

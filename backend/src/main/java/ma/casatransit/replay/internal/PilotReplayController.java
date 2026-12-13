package ma.casatransit.replay.internal;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mongodb.MongoException;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.Sorts;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bson.Document;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
class PilotReplayController {
    private static final String CASABLANCA_LIVE_RUN_ID = "11111111-1111-4111-8111-111111111111";

    private record Recorded(UUID run, UUID attempt, String replayHash) {}
    private final Path archive;
    private final JdbcTemplate jdbc;
    private final ObjectProvider<MongoTemplate> mongo;
    private final ObjectMapper json;
    private final Path root;

    PilotReplayController(@Value("${app.replay.pilot-json:}") String archive,
                          @Value("${APP_SIMULATION_WORK_ROOT:}") String root,
                          JdbcTemplate jdbc,
                          ObjectProvider<MongoTemplate> mongo,
                          ObjectMapper json) {
        this.archive = archive.isBlank() ? null : Path.of(archive);
        this.root = root.isBlank() ? null : Path.of(root).toAbsolutePath().normalize();
        this.jdbc = jdbc;
        this.mongo = mongo;
        this.json = json;
    }

    @GetMapping(value = "/api/v1/staff/replay/pilot", produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Resource> replay() throws IOException {
        MongoTemplate target = mongo.getIfAvailable();
        if (target != null) {
            try {
                List<Document> frameDocs = new ArrayList<>();
                target.getCollection("telemetry_frames")
                    .find(Filters.eq("runId", CASABLANCA_LIVE_RUN_ID))
                    .sort(Sorts.descending("revision"))
                    .limit(60)
                    .into(frameDocs);
                if (!frameDocs.isEmpty()) {
                    java.util.Collections.reverse(frameDocs);
                    Document newest = frameDocs.getLast();
                    Map<String, String> stopNames = loadStopNamesFromPostgres();
                    List<Map<String, Object>> frames = new ArrayList<>(frameDocs.size());
                    for (Document fr : frameDocs) {
                        var vehicles = fr.getList("vehicles", Document.class, List.of());
                        frames.add(Map.of(
                            "seconds", ((Number) fr.getOrDefault("seconds", 0)).intValue(),
                            "vehicles", vehicles
                        ));
                    }
                    Map<String, Object> payload = new LinkedHashMap<>();
                    payload.put("run", CASABLANCA_LIVE_RUN_ID);
                    payload.put("serviceDate", "2026-05-08");
                    payload.put("serviceOriginSeconds", ((Number) newest.getOrDefault("serviceOriginSeconds", 27000)).intValue());
                    payload.put("engineVersion", newest.getOrDefault("engineVersion", "Eclipse SUMO 1.29.0"));
                    payload.put("storage", "MongoDB 8.0");
                    payload.put("stopNames", stopNames);
                    payload.put("frames", frames);
                    byte[] bytes = json.writeValueAsBytes(payload);
                    return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                        .contentType(MediaType.APPLICATION_JSON).body(new ByteArrayResource(bytes));
                }
            } catch (MongoException ignored) {
                // Fall back to finalized file archive if configured.
            }
        }
        if (root != null) {
            var recorded = jdbc.query("""
                SELECT r.id,a.attempt_id,a.replay_sha FROM simulation.pilot_archive a
                JOIN simulation.run r ON r.id=a.run_id WHERE r.status='COMPLETED'
                ORDER BY r.created_at DESC, r.id DESC LIMIT 1
                """, (rs, row) -> new Recorded(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                    rs.getString(3))).stream().findFirst();
            if (recorded.isPresent()) {
                var item = recorded.get();
                Path replay = root.resolve(item.run().toString()).resolve(item.attempt().toString()).resolve("final-replay.json");
                if (!Files.isRegularFile(replay) || Files.size(replay) > 16L * 1024 * 1024) {
                    throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Finalized replay unavailable");
                }
                byte[] data = Files.readAllBytes(replay);
                try {
                    String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
                    if (!digest.equals(item.replayHash())) {
                        throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Finalized replay checksum differs");
                    }
                } catch (java.security.NoSuchAlgorithmException impossible) {
                    throw new IllegalStateException(impossible);
                }
                return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_JSON)
                    .body(new ByteArrayResource(data));
            }
        }
        if (archive == null || !Files.isRegularFile(archive) || Files.size(archive) > 8L * 1024 * 1024) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Pilot replay archive unavailable");
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
            .contentType(MediaType.APPLICATION_JSON).body(new FileSystemResource(archive));
    }

    private Map<String, String> loadStopNamesFromPostgres() {
        Map<String, String> stopNames = new LinkedHashMap<>();
        jdbc.query("""
            SELECT p.id, item->>'id', item->>'name', ord
            FROM transport.route_pattern p, jsonb_array_elements(p.stops) WITH ORDINALITY AS data(item, ord)
            """, rs -> {
                String patternId = rs.getObject(1, UUID.class).toString();
                String sourceStopId = rs.getString(2);
                String name = rs.getString(3);
                int idx = rs.getInt(4) - 1;
                if (sourceStopId != null && name != null) {
                    stopNames.putIfAbsent(sourceStopId, name);
                    String patternStopId = UUID.nameUUIDFromBytes((patternId + "/" + idx).getBytes(StandardCharsets.UTF_8)).toString();
                    stopNames.put(patternStopId, name);
                }
            });
        return stopNames;
    }
}

package ma.casatransit.transport.internal;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@EnableScheduling
class NetworkImportJobs {
    record Notice(String severity, String code, long count) {}
    record Status(UUID id, String status, String sourceSha256, int lineCount, String error, UUID versionId, List<Notice> notices) {}
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final NetworkCatalogue catalogue;
    private final Path validator;

    NetworkImportJobs(JdbcTemplate jdbc, ObjectMapper json, NetworkCatalogue catalogue,
                      @Value("${app.network.import.validator:}") String path) {
        this.jdbc = jdbc;
        this.json = json;
        this.catalogue = catalogue;
        this.validator = path.isBlank() ? null : Path.of(path);
    }

    Status submit(String source, String name, byte[] archive) {
        if (validator == null || !Files.isRegularFile(validator)) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "GTFS validator unavailable");
        }
        if (!source.matches("[a-z0-9][a-z0-9-]{0,79}") || name.isBlank() || name.length() > 160
                || archive.length == 0 || archive.length > GtfsCatalogueReader.MAX_ZIP_BYTES) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid dataset or archive");
        }
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO transport.network_import(id,source_key,dataset_name,status,archive) VALUES (?,?,?,'pending',?)",
            id, source, name, archive);
        return status(id);
    }

    @Scheduled(fixedDelayString = "${app.network.import.poll-ms:3000}")
    @Transactional
    public void validateNext() throws Exception {
        if (validator == null) return;
        var ids = jdbc.queryForList("""
            SELECT id FROM transport.network_import WHERE status='pending'
            ORDER BY created_at,id LIMIT 1 FOR UPDATE SKIP LOCKED
            """, UUID.class);
        if (ids.isEmpty()) return;
        var id = ids.getFirst();
        var bytes = jdbc.queryForObject("SELECT archive FROM transport.network_import WHERE id=?", byte[].class, id);
        GtfsCatalogueReader.Preview preview;
        try {
            preview = new GtfsCatalogueReader(json, validator).read(bytes).preview();
        } catch (GtfsCatalogueReader.InvalidFeed invalid) {
            jdbc.update("UPDATE transport.network_import SET status='rejected',archive=NULL,preview=cast(? AS jsonb),error=? WHERE id=?",
                json.createObjectNode().set("report", invalid.report).toString(), "Le validateur a rejeté ce fichier.", id);
            return;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw interrupted;
        } catch (Exception failure) {
            jdbc.update("UPDATE transport.network_import SET status='rejected',archive=NULL,error=? WHERE id=?",
                "Échec de la validation du fichier GTFS.", id);
            return;
        }
        jdbc.update("UPDATE transport.network_import SET status='ready',preview=cast(? AS jsonb) WHERE id=?",
            json.writeValueAsString(preview), id);
    }

    Status status(UUID id) {
        return jdbc.query("""
            SELECT status,preview->>'hash',coalesce(jsonb_array_length(preview->'lines'),0),error,version_id,
                   jsonb_path_query_array(preview,'$.report.notices[*]')::text AS notices
            FROM transport.network_import WHERE id=?
            """, (rs, n) -> new Status(id, rs.getString(1), rs.getString(2), rs.getInt(3),
                rs.getString(4), rs.getObject(5, UUID.class), notices(rs.getString("notices"))), id).stream().findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown import"));
    }

    private List<Notice> notices(String raw) {
        if (raw == null) return List.of();
        try {
            var result = new java.util.ArrayList<Notice>();
            for (var item : json.readTree(raw)) {
                result.add(new Notice(item.path("severity").asText(), item.path("code").asText(), item.path("totalNotices").asLong()));
            }
            return result;
        } catch (com.fasterxml.jackson.core.JsonProcessingException invalid) {
            throw new IllegalStateException("Invalid stored validator report", invalid);
        }
    }

    @Transactional
    public Status confirm(UUID id, String expectedHash) throws Exception {
        var rows = jdbc.queryForList("SELECT source_key,dataset_name,preview::text,archive FROM transport.network_import WHERE id=? FOR UPDATE", id);
        var current = status(id);
        if (!("ready".equals(current.status()) || "confirmed".equals(current.status()))
                || !current.sourceSha256().equals(expectedHash)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Validated preview required");
        }
        if (current.versionId() != null) return current;
        var row = rows.getFirst();
        var preview = json.readValue((String) row.get("preview"), GtfsCatalogueReader.Preview.class);
        var parsed = new GtfsCatalogueReader(json, validator).read((byte[]) row.get("archive"), preview);
        UUID version = catalogue.store((String) row.get("source_key"), (String) row.get("dataset_name"), parsed);
        jdbc.update("UPDATE transport.network_import SET status='confirmed',version_id=?,archive=NULL WHERE id=?", version, id);
        return status(id);
    }
}
